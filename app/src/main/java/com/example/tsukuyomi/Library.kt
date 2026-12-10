package com.example.tsukuyomi

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Saved per-video state: paired subtitles, sync offset, watch position.
// One JSON file in the app's private storage; keyed by video URI string.
object Library {

    data class Entry(
        val videoUri: String,
        val videoName: String?,
        var subsUri: String?,
        var subsName: String?,
        var enSubsUri: String?,
        var enSubsName: String?,
        var subOffsetMs: Long,
        var enSubOffsetMs: Long = 0L,
        var positionMs: Long,
        var lastWatched: Long = 0L
    )

    private val entries = mutableMapOf<String, Entry>()
    private var file: File? = null

    fun init(context: Context) {
        file = File(context.filesDir, "library.json")
        load()
    }

    fun find(videoUri: Uri): Entry? = entries[videoUri.toString()]

    fun upsert(entry: Entry) {
        entries[entry.videoUri] = entry
        save()
        SharedState.libraryVersion.value++
    }

    fun remove(videoUri: String) {
        entries.remove(videoUri)
        save()
        SharedState.libraryVersion.value++
    }

    // Most recently watched first, for the setup screen's resume list.
    fun recent(): List<Entry> =
        entries.values.filter { it.lastWatched > 0 }.sortedByDescending { it.lastWatched }

    private fun load() {
        val f = file ?: return
        if (!f.exists()) return
        runCatching {
            val array = JSONArray(f.readText())
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val entry = Entry(
                    videoUri = obj.getString("videoUri"),
                    videoName = obj.optString("videoName"),
                    subsUri = obj.optString("subsUri").ifEmpty { null },
                    subsName = obj.optString("subsName").ifEmpty { null },
                    enSubsUri = obj.optString("enSubsUri").ifEmpty { null },
                    enSubsName = obj.optString("enSubsName").ifEmpty { null },
                    subOffsetMs = obj.optLong("subOffsetMs"),
                    enSubOffsetMs = obj.optLong("enSubOffsetMs"),
                    positionMs = obj.optLong("positionMs"),
                    lastWatched = obj.optLong("lastWatched")
                )
                entries[entry.videoUri] = entry
            }
        }
    }

    private fun save() {
        val f = file ?: return
        val array = JSONArray()
        entries.values.forEach { e ->
            array.put(
                JSONObject()
                    .put("videoUri", e.videoUri)
                    .put("videoName", e.videoName ?: "")
                    .put("subsUri", e.subsUri ?: "")
                    .put("subsName", e.subsName ?: "")
                    .put("enSubsUri", e.enSubsUri ?: "")
                    .put("enSubsName", e.enSubsName ?: "")
                    .put("subOffsetMs", e.subOffsetMs)
                    .put("enSubOffsetMs", e.enSubOffsetMs)
                    .put("positionMs", e.positionMs)
                    .put("lastWatched", e.lastWatched)
            )
        }
        runCatching { f.writeText(array.toString()) }
    }
}
