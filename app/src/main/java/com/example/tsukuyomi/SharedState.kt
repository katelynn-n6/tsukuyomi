package com.example.tsukuyomi

import androidx.compose.runtime.mutableStateOf

// Shared state between the two screens. Simple global for now;
// we'll swap in a proper ViewModel when the app grows.
object SharedState {
    val selectedWord = mutableStateOf<TokenWord?>(null)
    // Base forms already sent to Anki this session, for chip tinting.
    val minedWords = mutableStateOf(setOf<String>())
    // Whether the bottom screen's subtitle-sync row is expanded.
    val syncControlsVisible = mutableStateOf(true)
}
