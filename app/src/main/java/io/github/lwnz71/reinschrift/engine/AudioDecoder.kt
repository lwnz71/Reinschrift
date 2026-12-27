package io.github.lwnz71.reinschrift.engine

import android.media.AudioFormat.ENCODING_PCM_16BIT
import android.media.AudioFormat.ENCODING_PCM_FLOAT
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import io.github.lwnz71.reinschrift.UserError
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Dekodiert Audiodateien stückweise zu Mono-Samples in ihrer eigenen Abtastrate. */
object AudioDecoder {
    private const val TIMEOUT_US = 10_000L

    fun decode(file: File, onSamples: (samples: FloatArray, sampleRate: Int) -> Unit) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw UserError("Die Datei enthält keinen Ton.")
            extractor.selectTrack(track)
            val input = extractor.getTrackFormat(track)
            codec = MediaCodec.createDecoderByType(input.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(input, null, null, 0)
            codec.start()
            run(extractor, codec, onSamples)
        } catch (e: UserError) {
            throw e
        } catch (e: Exception) {
            throw UserError("Dieses Audioformat kann nicht gelesen werden.", e)
        } finally {
            codec?.release()
            extractor.release()
        }
    }

    private fun run(extractor: MediaExtractor, codec: MediaCodec, onSamples: (FloatArray, Int) -> Unit) {
        val info = MediaCodec.BufferInfo()
        var format = codec.outputFormat
        var inputDone = false
        while (true) {
            if (!inputDone) {
                val index = codec.dequeueInputBuffer(TIMEOUT_US)
                if (index >= 0) {
                    val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                format = codec.outputFormat
            } else if (index >= 0) {
                if (info.size > 0) {
                    val buffer = codec.getOutputBuffer(index)!!
                    buffer.position(info.offset).limit(info.offset + info.size)
                    val encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING, ENCODING_PCM_16BIT)
                    val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    onSamples(toMono(buffer, channels, encoding), format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }
    }

    internal fun toMono(buffer: ByteBuffer, channels: Int, encoding: Int): FloatArray {
        val data = buffer.order(ByteOrder.nativeOrder())
        val next: () -> Float
        val count: Int
        if (encoding == ENCODING_PCM_FLOAT) {
            count = data.remaining() / 4
            next = { data.getFloat() }
        } else {
            count = data.remaining() / 2
            next = { data.getShort() / 32768f }
        }
        return FloatArray(count / channels) {
            var sum = 0f
            repeat(channels) { sum += next() }
            sum / channels
        }
    }

    /** Wandelt Formate, die Gemini nicht kennt (z. B. AMR), in WAV um. */
    fun toWav(file: File, maxBytes: Int): ByteArray {
        val pcm = ByteArrayOutputStream()
        var rate = 16_000
        decode(file) { samples, sampleRate ->
            rate = sampleRate
            if (pcm.size() + samples.size * 2 > maxBytes) throw UserError(TOO_LARGE)
            val bytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            samples.forEach { bytes.putShort((it * 32767).toInt().coerceIn(-32768, 32767).toShort()) }
            pcm.write(bytes.array())
        }
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + pcm.size()).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(pcm.size())
        return header.array() + pcm.toByteArray()
    }

    const val TOO_LARGE = "Die Aufnahme ist zu groß für Gemini. Mit „Lokal arbeiten“ geht es ohne diese Grenze."
}
