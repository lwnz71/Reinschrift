package io.github.lwnz71.reinschrift.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** WAV-Dateikopf für einkanaligen 16-Bit-Ton. */
object Wav {
    /** Abtastrate eigener Aufnahmen. */
    const val RATE = 16_000

    fun header(dataBytes: Int, rate: Int = RATE): ByteArray =
        ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(dataBytes)
            .array()
}
