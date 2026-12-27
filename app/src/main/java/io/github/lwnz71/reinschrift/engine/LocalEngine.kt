package io.github.lwnz71.reinschrift.engine

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import io.github.lwnz71.reinschrift.UserError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.time.Duration.Companion.minutes

/** Erkennt Sprache vollständig auf dem Gerät. */
class LocalEngine(private val model: LocalModel, private val scope: CoroutineScope) {
    private val lock = Mutex()
    private var recognizer: OfflineRecognizer? = null
    private var unload: Job? = null

    /** Lädt das Modell schon während des Sprechens, damit der Text schneller da ist. */
    fun warmUp() {
        scope.launch {
            if (model.ready) runCatching { use { } }
        }
    }

    suspend fun transcribe(files: List<File>): Transcript {
        if (model.refresh() != LocalModel.State.Ready) {
            throw UserError("Das lokale Sprachmodell ist noch nicht geladen. Das geht in den Einstellungen.")
        }
        val texts = use { recognizer ->
            files.map { file ->
                val pieces = mutableListOf<String>()
                val splitter = ChunkSplitter { samples, rate -> pieces += recognizer.recognize(samples, rate) }
                AudioDecoder.decode(file, splitter::add)
                splitter.finish()
                TextCleaner.clean(pieces.filter(String::isNotBlank).joinToString(" "))
            }
        }
        return Transcript(summary = "", text = texts.filter(String::isNotEmpty).joinToString("\n\n"))
    }

    private suspend fun <T> use(block: (OfflineRecognizer) -> T): T = lock.withLock {
        unload?.cancel()
        try {
            withContext(Dispatchers.Default) { block(recognizer ?: load().also { recognizer = it }) }
        } finally {
            // Das Modell belegt viel Arbeitsspeicher, deshalb nach kurzer Pause wieder freigeben
            unload = scope.launch {
                delay(3.minutes)
                lock.withLock {
                    recognizer?.release()
                    recognizer = null
                }
            }
        }
    }

    private fun load() = OfflineRecognizer(
        config = OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = model.file("encoder.int8.onnx").path,
                    decoder = model.file("decoder.int8.onnx").path,
                    joiner = model.file("joiner.int8.onnx").path,
                ),
                tokens = model.file("tokens.txt").path,
                modelType = "nemo_transducer",
                numThreads = 4,
            ),
        ),
    )

    private fun OfflineRecognizer.recognize(samples: FloatArray, rate: Int): String {
        val stream = createStream()
        try {
            stream.acceptWaveform(samples, rate)
            decode(stream)
            return getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }
}
