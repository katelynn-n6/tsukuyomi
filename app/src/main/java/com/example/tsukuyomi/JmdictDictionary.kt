package com.example.tsukuyomi

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// JMdict loaded from a compact JSONL asset, indexed for O(1) lookups.
// ~219k entries held in memory; the Thor has RAM to spare.
object JmdictDictionary {

    data class Entry(val kanji: List<String>, val kana: List<String>, val senses: List<String>)

    var ready by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set

    private val entries = ArrayList<Entry>(220_000)
    private val index = HashMap<String, MutableList<Int>>(600_000)

    suspend fun load(context: Context) {
        withContext(Dispatchers.IO) {
            context.assets.open("jmdict.jsonl").bufferedReader().useLines { lines ->
                var count = 0
                for (line in lines) {
                    val obj = JSONObject(line)
                    val kanji = obj.optJSONArray("k").toStringList()
                    val kana = obj.optJSONArray("r").toStringList()
                    val senses = obj.optJSONArray("s").toStringList()
                    if (kanji.isEmpty() && kana.isEmpty()) continue
                    val id = entries.size
                    entries.add(Entry(kanji, kana, senses))
                    kanji.forEach { addIndex(it, id) }
                    // Kana keys indexed as-is and as hiragana, since
                    // Kuromoji gives readings in katakana.
                    kana.forEach {
                        addIndex(it, id)
                        addIndex(kataToHira(it), id)
                    }
                    count++
                    if (count % 10_000 == 0) progress = count / 219_426f
                }
            }
            // Proof-of-life: log one lookup, plus a particle to check its entry.
            val school = lookup("学校").firstOrNull()
            val particle = lookup("は", preferKanaOnly = true).firstOrNull()
            Log.d(
                "Tsukuyomi",
                "jmdict ready: ${school?.kanji?.first()} = ${school?.senses?.first()}" +
                    " | particle は = ${particle?.senses?.first()}"
            )
            ready = true
        }
    }

    fun lookup(form: String, preferKanaOnly: Boolean = false): List<Entry> {
        val ids = index[form] ?: return emptyList()
        val found = ids.map { entries[it] }
        // Particles and other function words are kana-only entries;
        // kanji homophones like 羽/端 must not drown them out.
        return if (preferKanaOnly) found.sortedByDescending { it.kanji.isEmpty() } else found
    }

    private fun addIndex(key: String, id: Int) {
        index.getOrPut(key) { mutableListOf() }.add(id)
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return List(length()) { optString(it) }
    }
}
