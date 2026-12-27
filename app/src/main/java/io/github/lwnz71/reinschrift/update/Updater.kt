package io.github.lwnz71.reinschrift.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.lwnz71.reinschrift.BuildConfig
import io.github.lwnz71.reinschrift.UserError
import io.github.lwnz71.reinschrift.data.Settings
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

    /** Liefert eine neuere Version oder null, wenn alles aktuell ist. */
    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        val json = get("https://api.github.com/repos/${BuildConfig.REPOSITORY}/releases/latest", "application/vnd.github+json")
            .use { response ->
                when (response.code) {
                    200 -> JSONObject(response.body.string())
                    401 -> throw UserError("Das GitHub-Token ist ungültig oder abgelaufen.")
                    404 -> throw UserError(
                        "Keine Version gefunden. Ist das Repository privat, braucht die App ein GitHub-Token.",
                    )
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

    private fun get(url: String, accept: String): Response {
        val request = Request.Builder().url(url).header("Accept", accept)
        val token = settings.githubToken
        if (token.isNotEmpty()) request.header("Authorization", "Bearer $token")
        return http.newCall(request.build()).execute()
    }

    companion object {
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
