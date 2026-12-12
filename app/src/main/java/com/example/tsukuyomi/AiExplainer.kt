package com.example.tsukuyomi

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

// One AI breakdown of the current line, from the explain Worker.
data class Explanation(
    val sentence: String,
    val translation: String,
    val wordRole: String,
    val grammar: List<Pair<String, String>>
)

// Calls the Cloudflare Worker that fronts the LLM. The app holds no
// model key; the endpoint alone decides where the thinking happens.
object AiExplainer {

    suspend fun explain(
        word: TokenWord?,
        sentence: String,
        // Per-video digest from the Worker; may still be null while it
        // is being generated the first time a script is seen.
        context: String? = null,
        // Paired official English line, when she has EN subs loaded.
        enLine: String? = null,
        // Up to two preceding JP lines, for speaker and flow context.
        previous: String? = null
    ): Result<Explanation> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().put("sentence", sentence)
            if (!context.isNullOrBlank()) body.put("context", context)
            if (!enLine.isNullOrBlank()) body.put("en", enLine)
            if (!previous.isNullOrBlank()) body.put("previous", previous)
            word?.let {
                body.put("word", it.surface)
                if (it.baseForm.isNotBlank() && it.baseForm != "*") body.put("base", it.baseForm)
                if (it.reading.isNotBlank()) body.put("reading", it.reading)
                lookupWord(it).firstOrNull()?.senses?.firstOrNull()
                    ?.takeIf { s -> s.isNotBlank() }
                    ?.let { s -> body.put("gloss", s) }
            }

            // Blank setting falls back to the build's baked-in URL.
            val base = Settings.aiEndpoint.ifBlank { BuildConfig.EXPLAIN_URL }
            val conn = URL(base.trim().trimEnd('/') + "/explain")
                .openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 90_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }

            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) error("HTTP $code: ${text.take(200)}")

            val obj = JSONObject(text)
            Explanation(
                sentence = sentence,
                translation = obj.optString("translation"),
                wordRole = obj.optString("word_role"),
                grammar = obj.optJSONArray("grammar")?.let { arr ->
                    List(arr.length()) { i ->
                        val g = arr.optJSONObject(i)
                        (g?.optString("point").orEmpty()) to
                            (g?.optString("explain").orEmpty())
                    }
                } ?: emptyList()
            )
        }
    }

    // One-time pass per video: the Worker reads the whole script and
    // returns a compact digest (premise, cast, style) as raw JSON text.
    suspend fun digest(script: String, enScript: String? = null): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = Settings.aiEndpoint.ifBlank { BuildConfig.EXPLAIN_URL }
                val conn = URL(base.trim().trimEnd('/') + "/digest")
                    .openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 10_000
                conn.readTimeout = 60_000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use {
                    val body = JSONObject().put("script", script)
                    if (!enScript.isNullOrBlank()) body.put("en_script", enScript)
                    it.write(body.toString().toByteArray())
                }

                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) error("HTTP $code: ${text.take(200)}")
                // Prove it parsed before caching: premise must exist.
                JSONObject(text).getString("premise")
                text
            }
        }
}

// Per-video digest cache on disk, so rewatches never re-call the Worker.
object DigestStore {
    private fun fileFor(context: Context, key: String): File =
        File(File(context.filesDir, "digests").apply { mkdirs() }, key.hashCode().toString())

    fun load(context: Context, key: String): String? =
        fileFor(context, key).takeIf { it.exists() }?.readText()

    fun save(context: Context, key: String, digest: String) {
        fileFor(context, key).writeText(digest)
    }
}

// Per-line explanation cache: every explained line replays free and
// instantly, on-device, even offline.
object ExplainStore {
    private fun fileFor(context: Context, videoKey: String, sentence: String): File =
        File(
            File(context.filesDir, "explains").apply { mkdirs() },
            (videoKey + "|" + sentence).hashCode().toString()
        )

    fun load(context: Context, videoKey: String, sentence: String): Explanation? =
        fileFor(context, videoKey, sentence).takeIf { it.exists() }?.let { f ->
            runCatching {
                val o = JSONObject(f.readText())
                Explanation(
                    sentence = sentence,
                    translation = o.optString("translation"),
                    wordRole = o.optString("word_role"),
                    grammar = o.optJSONArray("grammar")?.let { arr ->
                        List(arr.length()) { i ->
                            val g = arr.optJSONObject(i)
                            (g?.optString("point").orEmpty()) to
                                (g?.optString("explain").orEmpty())
                        }
                    } ?: emptyList()
                )
            }.getOrNull()
        }

    fun save(context: Context, videoKey: String, sentence: String, ex: Explanation) {
        runCatching {
            val arr = JSONArray()
            ex.grammar.forEach { (point, explain) ->
                arr.put(JSONObject().put("point", point).put("explain", explain))
            }
            val o = JSONObject()
                .put("translation", ex.translation)
                .put("word_role", ex.wordRole)
                .put("grammar", arr)
            fileFor(context, videoKey, sentence).writeText(o.toString())
        }
    }
}
