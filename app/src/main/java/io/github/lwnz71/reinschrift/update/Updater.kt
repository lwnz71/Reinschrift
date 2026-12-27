package io.github.lwnz71.reinschrift.update

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import io.github.lwnz71.reinschrift.BuildConfig
import io.github.lwnz71.reinschrift.UserError
import io.github.lwnz71.reinschrift.data.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.File

data class Release(val version: String, val apkUrl: String)

/** Sucht neue Versionen in den GitHub-Releases und übergibt sie an die Android-Installation. */
class Updater(private val context: Context, private val http: OkHttpClient, private val settings: Settings) {

    /** Gefundene neuere Version, sonst null. */
    var available by mutableStateOf<Release?>(null)
        private set

    suspend fun check() {
        available = fetchNewer()
        if (available == null) settings.upToDateAt = System.currentTimeMillis()
    }

    /**
     * Prüft höchstens einmal täglich, und nur wenn die App gerade ohnehin benutzt wird.
     * Liefert true, wenn dabei eine neue Version gefunden wurde.
     */
    suspend fun checkDaily(): Boolean {
        val age = System.currentTimeMillis() - settings.upToDateAt
        if (!settings.autoUpdate || available != null || age in 0 until DAY_MS) return false
        try {
            check()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Ungefragte Prüfung: bei Fehlern still bleiben und es beim nächsten Mal versuchen
        }
        return available != null
    }

    private suspend fun fetchNewer(): Release? = withContext(Dispatchers.IO) {
        val json = get("https://api.github.com/repos/${BuildConfig.REPOSITORY}/releases/latest", "application/vnd.github+json")
            .use { response ->
                when (response.code) {
                    200 -> JSONObject(response.body.string())
                    404 -> throw UserError("Auf GitHub ist keine Version veröffentlicht.")
                    else -> throw UserError("GitHub meldet Fehler ${response.code}.")
                }
            }
        val version = json.getString("tag_name").removePrefix("v")
        if (!isNewer(version, BuildConfig.VERSION_NAME)) return@withContext null
        val assets = json.getJSONArray("assets")
        val apk = (0 until assets.length()).map(assets::getJSONObject).firstOrNull { it.getString("name").endsWith(".apk") }
            ?: throw UserError("Version $version enthält keine App-Datei.")
        Release(version, apk.getString("url"))
    }

    suspend fun install(release: Release, onProgress: (Int) -> Unit) {
        val file = File(context.cacheDir, "updates/Reinschrift-${release.version}.apk")
        withContext(Dispatchers.IO) {
            file.parentFile!!.mkdirs()
            get(release.apkUrl, "application/octet-stream").use { response ->
                if (!response.isSuccessful) throw UserError("Der Download ist fehlgeschlagen (${response.code}).")
                val total = response.body.contentLength()
                response.body.byteStream().use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(1 shl 16)
                        var done = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            done += count
                            if (total > 0) onProgress((done * 100 / total).toInt())
                        }
                    }
                }
            }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }

    private fun get(url: String, accept: String): Response =
        http.newCall(Request.Builder().url(url).header("Accept", accept).build()).execute()

    companion object {
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        fun isNewer(candidate: String, installed: String): Boolean {
            fun numbers(version: String) = version.split('.').map { it.toIntOrNull() ?: 0 }
            val new = numbers(candidate)
            val old = numbers(installed)
            for (i in 0 until maxOf(new.size, old.size)) {
                val difference = new.getOrElse(i) { 0 } - old.getOrElse(i) { 0 }
                if (difference != 0) return difference > 0
            }
            return false
        }
    }
}
