package com.example.tsukuyomi

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.ichi2.anki.FlashCardsContract
import com.ichi2.anki.api.AddContentApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// One mined card, ready for Anki.
data class MineCard(
    val word: TokenWord,
    val sentence: String,
    val source: String,
    val reading: String,
    val meaning: String
)

// Wrap the mined word in a gold span so it stands out on the Anki card.
// AnkiDroid renders fields as HTML, so a plain span is all it takes.
fun highlightWordIn(sentence: String, surface: String): String =
    if (surface.isBlank() || !sentence.contains(surface)) sentence
    else sentence.replaceFirst(
        surface, "<span style=\"color:#e8b64a;font-weight:700\">$surface</span>"
    )

// Exports mined cards to AnkiDroid via its ContentProvider API.
object AnkiExporter {

    const val MODEL_NAME = "Tsukuyomi"
    private val FIELDS = arrayOf(
        "Expression", "Reading", "Meaning", "Sentence", "Screenshot", "Audio", "Source"
    )

    fun isInstalled(context: Context): Boolean =
        context.packageManager.getLaunchIntentForPackage("com.ichi2.anki") != null

    fun hasPermission(context: Context): Boolean =
        androidx.core.content.ContextCompat.checkSelfPermission(
            context, FlashCardsContract.READ_WRITE_PERMISSION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    suspend fun export(
        context: Context,
        card: MineCard,
        frame: Bitmap?,
        audio: File? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val api = AddContentApi(context)

            val modelId = findOrCreateModel(api)
                ?: error("could not create the Tsukuyomi note type in AnkiDroid")
            val deckId = findOrCreateDeck(api)
                ?: error("could not create the Tsukuyomi deck in AnkiDroid")

            val screenshotField = frame?.let { saveFrame(context, it) }?.let { uri ->
                // AnkiDroid reads the file from its own process; grant it read
                // access to our FileProvider URI.
                context.grantUriPermission(
                    "com.ichi2.anki", uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                api.addMediaFromUri(uri, "tsukuyomi_${card.word.baseForm}", "image")
            } ?: ""

            val audioField = audio?.let { file ->
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    context, "${context.packageName}.fileprovider", file
                )
                context.grantUriPermission(
                    "com.ichi2.anki", uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                api.addMediaFromUri(uri, "tsukuyomi_audio_${card.word.baseForm}", "audio")
            } ?: ""

            val fields = arrayOf(
                card.word.surface,
                card.reading,
                card.meaning,
                card.sentence,
                screenshotField,
                audioField,
                card.source
            )
            api.addNote(modelId, deckId, fields, setOf("tsukuyomi"))
                ?: error("AnkiDroid rejected the note")
        }
    }

    private fun findOrCreateModel(api: AddContentApi): Long? {
        val existing = api.getModelList(FIELDS.size)?.entries
            ?.firstOrNull { it.value == MODEL_NAME }?.key
        if (existing != null) return existing
        return api.addNewCustomModel(
            name = MODEL_NAME,
            fields = FIELDS,
            cards = arrayOf("Tsukuyomi"),
            qfmt = arrayOf("{{Expression}}"),
            afmt = arrayOf(
                "{{FrontSide}}<hr id=answer>" +
                    "{{Reading}}<br>{{Meaning}}<br>" +
                    "{{Sentence}}<br>{{Screenshot}}{{Audio}}" +
                    "<br><small>{{Source}}</small>"
            ),
            css = null,
            did = null,
            sortf = null
        )
    }

    private fun findOrCreateDeck(api: AddContentApi): Long? {
        val existing = api.deckList?.entries
            ?.firstOrNull { it.value == Settings.deckName }?.key
        return existing ?: api.addNewDeck(Settings.deckName)
    }

    private fun saveFrame(context: Context, frame: Bitmap): Uri? {
        val dir = File(context.cacheDir, "frames").apply { mkdirs() }
        val file = File(dir, "frame_${System.currentTimeMillis()}.png")
        file.outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 90, it) }
        return androidx.core.content.FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
    }
}
