package io.github.lwnz71.reinschrift.dictation

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaRecorder
import java.io.File
import java.util.UUID

/** Nimmt Sprache platzsparend als Ogg/Opus auf und pausiert dabei laufende Musik. */
class Recorder(private val context: Context, private val onLimit: () -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).build())
        .build()
    private var recorder: MediaRecorder? = null
    private var file: File? = null

    val running get() = recorder != null

    /** Lautstärke zwischen 0 und 1 seit dem letzten Aufruf. */
    val level get() = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0) / 32767f

    fun start() {
        check(!running)
        val target = File(context.cacheDir, "${UUID.randomUUID()}.ogg")
        val new = MediaRecorder(context)
        try {
            new.setAudioSource(MediaRecorder.AudioSource.MIC)
            new.setOutputFormat(MediaRecorder.OutputFormat.OGG)
            new.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
            new.setAudioChannels(1)
            new.setAudioSamplingRate(16_000)
            new.setAudioEncodingBitRate(32_000)
            new.setMaxDuration(MAX_MS)
            new.setOutputFile(target)
            new.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) onLimit()
            }
            new.prepare()
            audio.requestAudioFocus(focus)
            new.start()
        } catch (e: Exception) {
            new.release()
            audio.abandonAudioFocusRequest(focus)
            target.delete()
            throw e
        }
        recorder = new
        file = target
    }

    /** Beendet die Aufnahme; null, wenn sie zu kurz war. */
    fun stop(): File? {
        val active = recorder ?: return null
        // stop() wirft einen Fehler, wenn noch kein Ton angekommen ist
        val valid = runCatching { active.stop() }.isSuccess
        active.release()
        audio.abandonAudioFocusRequest(focus)
        recorder = null
        if (valid) return file
        file?.delete()
        return null
    }

    fun cancel() {
        stop()?.delete()
    }

    private companion object {
        const val MAX_MS = 10 * 60 * 1000
    }
}
