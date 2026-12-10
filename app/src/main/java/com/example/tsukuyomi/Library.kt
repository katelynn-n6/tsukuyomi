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
        var subOffsetMs: Long,
        var positionMs: Long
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
    }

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
                    subOffsetMs = obj.optLong("subOffsetMs"),
                    positionMs = obj.optLong("positionMs")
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
                    .put("subOffsetMs", e.subOffsetMs)
                    .put("positionMs", e.positionMs)
            )
        }
        runCatching { f.writeText(array.toString()) }
    }
}
