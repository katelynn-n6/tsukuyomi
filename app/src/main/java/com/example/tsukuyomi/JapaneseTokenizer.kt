package com.example.tsukuyomi

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.atilika.kuromoji.ipadic.Tokenizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.lang.Character.UnicodeScript

// One tokenized word: what's on screen, plus its dictionary forms.
data class TokenWord(
    val surface: String,   // as it appears in the subtitle
    val baseForm: String,  // dictionary form, e.g. 行き -> 行く
    val reading: String,   // katakana reading, e.g. ガッコウ
    val isParticle: Boolean // e.g. は, を, に
)

// Kuromoji wrapper. Loading the embedded dictionary takes a few seconds,
// so it happens in the background at app start.
object JapaneseTokenizer {

    var ready by mutableStateOf(false)
        private set

    private var tokenizer: Tokenizer? = null

    suspend fun load() {
        withContext(Dispatchers.Default) {
            tokenizer = Tokenizer.Builder().build()
            // Proof-of-life: dump one tokenization to logcat.
            val sample = tokenizer?.tokenize("今日は学校に行きます。")
                ?.joinToString(" | ") { it.surface }
            Log.d("Tsukuyomi", "tokenizer ready: $sample")
            ready = true
        }
    }

    fun tokenizeWords(text: String): List<TokenWord> {
        val t = tokenizer ?: return emptyList()
        return t.tokenize(text).map { tok ->
            TokenWord(
                surface = tok.surface,
                baseForm = tok.baseForm ?: tok.surface,
                reading = tok.reading ?: "",
                isParticle = tok.allFeaturesArray.firstOrNull() == "助詞"
            )
        }
    }
}

// Words (kanji/kana/alphanumerics) are tappable; punctuation is not.
fun isClickableWord(surface: String): Boolean =
    surface.any { ch ->
        when (Character.UnicodeScript.of(ch.code)) {
            UnicodeScript.HAN,
            UnicodeScript.HIRAGANA,
            UnicodeScript.KATAKANA,
            UnicodeScript.LATIN -> true
            else -> false
        }
    }

// Convert katakana to hiragana so readings match JMdict's kana keys.
fun kataToHira(text: String): String = buildString {
    for (ch in text) {
        val code = ch.code
        append(if (code in 0x30A1..0x30F6) (code - 0x60).toChar() else ch)
    }
}
