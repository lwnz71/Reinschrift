package io.github.lwnz71.reinschrift.engine

/**
 * Teilt lange Aufnahmen an der leisesten Stelle, damit das lokale Modell
 * wenig Speicher braucht und keine Wörter zerschnitten werden.
 */
class ChunkSplitter(
    private val minSeconds: Int = 15,
    private val maxSeconds: Int = 25,
    private val onChunk: (samples: FloatArray, sampleRate: Int) -> Unit,
) {
    private var buffer = FloatArray(0)
    private var size = 0
    private var rate = 0

    fun add(samples: FloatArray, sampleRate: Int) {
        if (rate != sampleRate) {
            finish()
            rate = sampleRate
            buffer = FloatArray(maxSeconds * rate + rate)
        }
        var offset = 0
        while (offset < samples.size) {
            val count = minOf(samples.size - offset, buffer.size - size)
            samples.copyInto(buffer, size, offset, offset + count)
            size += count
            offset += count
            if (size >= maxSeconds * rate) emit(quietest())
        }
    }

    fun finish() {
        if (size > 0) emit(size)
    }

    private fun emit(end: Int) {
        onChunk(buffer.copyOf(end), rate)
        buffer.copyInto(buffer, 0, end, size)
        size -= end
    }

    /** Mitte des leisesten Zehntelsekunden-Fensters im erlaubten Bereich. */
    private fun quietest(): Int {
        val frame = rate / 10
        var best = maxSeconds * rate
        var bestEnergy = Float.MAX_VALUE
        for (start in minSeconds * rate..maxSeconds * rate - frame step frame) {
            var energy = 0f
            for (i in start until start + frame) energy += buffer[i] * buffer[i]
            if (energy < bestEnergy) {
                bestEnergy = energy
                best = start + frame / 2
            }
        }
        return best
    }
}
