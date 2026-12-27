package io.github.lwnz71.reinschrift.engine

import android.app.DownloadManager
import android.content.Context
import androidx.core.content.edit
import androidx.core.net.toUri
import io.github.lwnz71.reinschrift.UserError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** Lädt das Sprachmodell Parakeet v3 und prüft es, bevor es verwendet wird. */
class LocalModel(private val context: Context) {
    sealed interface State {
        data object Missing : State
        data class Loading(val percent: Int, val waiting: Boolean) : State
        data object Ready : State
        data class Failed(val message: String) : State
    }

    private class Part(val name: String, val size: Long, val sha256: String)

    private val parts = listOf(
        Part("encoder.int8.onnx", 653_312_901, "75746d7d8c3c386eb12e4a853f97bc821c577f2635aba078777ed3466c5dfd2f"),
        Part("decoder.int8.onnx", 11_845_274, "0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5"),
        Part("joiner.int8.onnx", 6_355_277, "cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98"),
        Part("tokens.txt", 93_939, "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d"),
    )

    private val dir = File(context.filesDir, "parakeet").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)
    private val downloads = context.getSystemService(DownloadManager::class.java)
    private val lock = Mutex()

    val ready get() = parts.all { file(it.name).length() == it.size }

    fun file(name: String) = File(dir, name)

    /** Übernimmt fertige Downloads und liefert den aktuellen Stand. */
    suspend fun refresh(): State = lock.withLock { withContext(Dispatchers.IO) { currentState() } }

    suspend fun download() = lock.withLock {
        withContext(Dispatchers.IO) {
            cancelDownloads()
            if (context.filesDir.usableSpace < NEEDED_SPACE) {
                throw UserError("Zu wenig Speicher: Es werden kurzzeitig etwa 1,5 GB gebraucht.")
            }
            parts.filterNot { file(it.name).length() == it.size }.forEach { part ->
                val request = DownloadManager.Request("$BASE/${part.name}".toUri())
                    .setTitle("Reinschrift: Sprachmodell")
                    .setDescription(part.name)
                    .setAllowedOverMetered(false)
                    .setDestinationInExternalFilesDir(context, null, part.name)
                prefs.edit { putLong(part.name, downloads.enqueue(request)) }
            }
        }
    }

    suspend fun delete() = lock.withLock {
        withContext(Dispatchers.IO) {
            cancelDownloads()
            dir.listFiles()?.forEach(File::delete)
        }
    }

    private fun cancelDownloads() {
        prefs.all.values.filterIsInstance<Long>().forEach { downloads.remove(it) }
        prefs.edit { clear() }
        parts.forEach { File(context.getExternalFilesDir(null), it.name).delete() }
    }

    private fun currentState(): State {
        if (ready) return State.Ready
        if (prefs.all.isEmpty()) return State.Missing
        var loaded = 0L
        var waiting = false
        for (part in parts) {
            if (file(part.name).length() == part.size) {
                loaded += part.size
                continue
            }
            val id = prefs.getLong(part.name, -1)
            downloads.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
                if (!cursor.moveToFirst()) return failed("Der Download wurde abgebrochen.")
                fun column(name: String) = cursor.getLong(cursor.getColumnIndexOrThrow(name))
                loaded += column(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR).coerceAtLeast(0)
                when (column(DownloadManager.COLUMN_STATUS).toInt()) {
                    DownloadManager.STATUS_SUCCESSFUL ->
                        if (!adopt(part)) return failed("Der Download war beschädigt. Bitte neu laden.")
                    DownloadManager.STATUS_FAILED -> return failed("Der Download ist fehlgeschlagen.")
                    DownloadManager.STATUS_PAUSED -> waiting = true
                }
            }
        }
        if (ready) {
            cancelDownloads()
            return State.Ready
        }
        return State.Loading((loaded * 100 / parts.sumOf { it.size }).toInt(), waiting)
    }

    private fun failed(message: String): State {
        cancelDownloads()
        return State.Failed(message)
    }

    /** Kopiert den Download in den geschützten App-Speicher und vergleicht dabei die Prüfsumme. */
    private fun adopt(part: Part): Boolean {
        val source = File(context.getExternalFilesDir(null), part.name)
        val temp = File(dir, part.name + ".part")
        val digest = MessageDigest.getInstance("SHA-256")
        val copied = runCatching {
            source.inputStream().use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 20)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
        }.isSuccess
        val valid = copied && digest.digest().toHexString() == part.sha256 && temp.renameTo(file(part.name))
        if (!valid) temp.delete()
        source.delete()
        return valid
    }

    private companion object {
        const val NEEDED_SPACE = 1_500_000_000L

        /** Fester Stand, damit die Prüfsummen passen. */
        const val BASE = "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8" +
            "/resolve/1b9656b62082e659d631466eedad15e7fa75b2e0"
    }
}
