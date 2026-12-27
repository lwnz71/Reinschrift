package io.github.lwnz71.reinschrift.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Kind { MESSAGE, DICTATION }

data class Entry(
    val id: String,
    val time: Long,
    val kind: Kind,
    val summary: String = "",
    /** Alle Informationen, nach Themen in Stichpunkte gegliedert. */
    val points: String = "",
    val text: String = "",
    /** Gesetzt, wenn die Verarbeitung fehlschlug; [audio] erlaubt dann einen neuen Versuch. */
    val error: String = "",
    val audio: List<String> = emptyList(),
)

/** Die letzten Ergebnisse, nur lokal in der App gespeichert. */
class History(dir: File) {
    private val file = File(dir, "history.json")
    private val _entries = MutableStateFlow(load())
    val entries = _entries.asStateFlow()

    /** Fügt den Eintrag oben ein oder ersetzt den mit derselben Kennung. */
    @Synchronized
    fun put(entry: Entry) {
        val old = _entries.value
        val index = old.indexOfFirst { it.id == entry.id }
        save(if (index >= 0) old.toMutableList().also { it[index] = entry } else listOf(entry) + old)
    }

    @Synchronized
    fun remove(id: String) = save(_entries.value.filter { it.id != id })

    @Synchronized
    fun clear() = save(emptyList())

    private fun save(all: List<Entry>) {
        val kept = all.take(MAX)
        val inUse = kept.flatMap { it.audio }.toSet()
        _entries.value.flatMap { it.audio }.filter { it !in inUse }.forEach { File(it).delete() }

        val temp = File(file.path + ".tmp")
        temp.writeText(JSONArray(kept.map(::toJson)).toString())
        temp.renameTo(file)
        _entries.value = kept
    }

    private fun load(): List<Entry> = runCatching {
        val array = JSONArray(file.readText())
        List(array.length()) { fromJson(array.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun toJson(e: Entry) = JSONObject()
        .put("id", e.id).put("time", e.time).put("kind", e.kind.name)
        .put("summary", e.summary).put("points", e.points).put("text", e.text)
        .put("error", e.error).put("audio", JSONArray(e.audio))

    private fun fromJson(o: JSONObject): Entry {
        val audio = o.getJSONArray("audio")
        return Entry(
            id = o.getString("id"),
            time = o.getLong("time"),
            kind = Kind.valueOf(o.getString("kind")),
            summary = o.getString("summary"),
            // Fehlt in Einträgen vor Version 0.4
            points = o.optString("points"),
            text = o.getString("text"),
            error = o.getString("error"),
            audio = List(audio.length(), audio::getString),
        )
    }

    private companion object {
        const val MAX = 50
    }
}
