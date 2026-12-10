package com.example.tsukuyomi

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.atilika.kuromoji.ipadic.Tokenizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.lang.Character.UnicodeScript

// Kuromoji wrapper. Loading the embedded dictionary takes a few seconds,
// so it happens in the background at app start; until then we fall back
// to splitting on spaces.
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

    fun tokenize(text: String): List<String> {
        val t = tokenizer ?: return text.split(' ').filter { it.isNotBlank() }
        return t.tokenize(text).map { it.surface }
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
