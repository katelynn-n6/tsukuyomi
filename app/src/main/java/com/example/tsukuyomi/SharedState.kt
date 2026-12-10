package com.example.tsukuyomi

import androidx.compose.runtime.mutableStateOf

// Shared state between the two screens. Simple global for phase 1;
// we'll swap in a proper ViewModel once the basics are proven.
object SharedState {
    val topScreenTaps = mutableStateOf(0)
    val bottomScreenTaps = mutableStateOf(0)
    val lastWordTapped = mutableStateOf<String?>(null)
}
