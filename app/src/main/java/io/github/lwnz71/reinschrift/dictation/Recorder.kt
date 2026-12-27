package io.github.lwnz71.reinschrift.dictation

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import io.github.lwnz71.reinschrift.engine.Wav
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.math.abs

/** Nimmt Sprache als WAV-Datei auf, reicht sie nebenbei stückweise weiter und pausiert laufende Musik. */
class Recorder(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).build())
        .build()

    private class Run(val file: File, val worker: Thread)

    @Volatile private var active = false
    private var run: Run? = null

    /** Lautstärke des letzten Stücks zwischen 0 und 1. */
    @Volatile var level = 0f
        private set

    /** [onChunk] und [onLimit] werden aus dem Aufnahme-Thread aufgerufen. */
    @SuppressLint("MissingPermission")
    fun start(onChunk: (ByteArray) -> Unit, onLimit: () -> Unit) {
        check(run == null)
        val size = AudioRecord.getMinBufferSize(Wav.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC, Wav.RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(size, CHUNK_BYTES * 10),
        )
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED)
            audio.requestAudioFocus(focus)
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        } catch (e: Exception) {
            record.release()
            audio.abandonAudioFocusRequest(focus)
            throw e
        }
        active = true
        val file = File(context.cacheDir, "${UUID.randomUUID()}.wav")
        run = Run(file, thread(name = "Aufnahme") { capture(record, file, onChunk, onLimit) })
    }

    private fun capture(record: AudioRecord, file: File, onChunk: (ByteArray) -> Unit, onLimit: () -> Unit) {
        RandomAccessFile(file, "rw").use { output ->
            output.write(Wav.header(0))
            var bytes = 0
            while (active) {
                val chunk = ByteArray(CHUNK_BYTES)
                val count = record.read(chunk, 0, chunk.size)
                if (count <= 0) break
                output.write(chunk, 0, count)
                bytes += count
                level = peak(chunk, count)
                onChunk(if (count == chunk.size) chunk else chunk.copyOf(count))
                if (bytes >= MAX_BYTES) {
                    onLimit()
                    break
                }
            }
            output.seek(0)
            output.write(Wav.header(bytes))
        }
        record.release()
    }

    private fun peak(chunk: ByteArray, count: Int): Float {
        var max = 0
        for (i in 1 until count step 2) max = maxOf(max, abs(chunk[i].toInt()))
        return max / 128f
    }

    /** Beendet die Aufnahme und wartet kurz auf das letzte Stück; null, wenn sie zu kurz war. */
    fun stop(): File? {
        val finished = run ?: return null
        run = null
        active = false
        finished.worker.join()
        level = 0f
        audio.abandonAudioFocusRequest(focus)
        if (finished.file.length() >= MIN_BYTES) return finished.file
        finished.file.delete()
        return null
    }

    private companion object {
        /** Eine Zehntelsekunde, wie von Gemini Live empfohlen. */
        const val CHUNK_BYTES = Wav.RATE / 10 * 2
        const val MIN_BYTES = CHUNK_BYTES * 4

        /** Sieben Minuten passen auch ohne Live-Verbindung in eine einzelne Gemini-Anfrage. */
        const val MAX_BYTES = Wav.RATE * 2 * 60 * 7
    }
}
