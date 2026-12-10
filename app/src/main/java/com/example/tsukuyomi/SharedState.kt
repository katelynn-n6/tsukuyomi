package com.example.tsukuyomi

import androidx.compose.runtime.mutableStateOf

// Shared state between the two screens. Simple globals for now;
// we'll swap in a proper ViewModel when the app grows.
object SharedState {
    val selectedWord = mutableStateOf<TokenWord?>(null)
    // Base forms already sent to Anki this session, for chip tinting.
    val minedWords = mutableStateOf(setOf<String>())
    // Whether the bottom screen's subtitle-sync panel is expanded.
    val syncControlsVisible = mutableStateOf(false)
    // Whether the paired English subtitle line is drawn.
    val enVisible = mutableStateOf(true)
    // Whether the sync tools (nudge / starts-here) target EN or JP.
    val syncTargetEn = mutableStateOf(false)
    // Whether the JMdict gloss card is expanded (no English subs on hand).
    val glossVisible = mutableStateOf(false)
    // Bumped whenever the per-video library changes, so the recent
    // list recomposes without manual plumbing.
    val libraryVersion = mutableStateOf(0)
}
