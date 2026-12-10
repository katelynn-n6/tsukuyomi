package com.example.tsukuyomi

import androidx.compose.runtime.mutableStateOf

// Shared state between the two screens. Simple global for now;
// we'll swap in a proper ViewModel when the app grows.
object SharedState {
    val selectedWord = mutableStateOf<TokenWord?>(null)
}
