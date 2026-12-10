package com.example.tsukuyomi

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File

// App-wide settings, persisted as settings.json in private storage.
object Settings {
    // AnkiDroid deck new cards land in.
    var deckName by mutableStateOf("Tsukuyomi")
    // Video subtitle size on the top screen, in sp.
    var subtitleSize by mutableStateOf(26f)
    // Start playing the moment Start is tapped (false: begin paused).
    var autoplay by mutableStateOf(true)

    private var file: File? = null

    fun init(context: Context) {
        file = File(context.filesDir, "settings.json")
        runCatching {
            val obj = JSONObject(file!!.readText())
            deckName = obj.optString("deckName", deckName)
            subtitleSize = obj.optDouble("subtitleSize", subtitleSize.toDouble()).toFloat()
            autoplay = obj.optBoolean("autoplay", autoplay)
        }
    }

    // Call after any change; writes are tiny, so just rewrite.
    fun persist() {
        val f = file ?: return
        runCatching {
            f.writeText(
                JSONObject()
                    .put("deckName", deckName)
                    .put("subtitleSize", subtitleSize.toDouble())
                    .put("autoplay", autoplay)
                    .toString()
            )
        }
    }
}
