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
    // AI breakdown of the current line (gamepad B), shown on the
    // bottom screen. explainLoading flags an in-flight request.
    val explanation = mutableStateOf<Explanation?>(null)
    val explainLoading = mutableStateOf(false)
    // Per-video script digest (premise, cast, style) sent along as
    // context on every explain call; cached on disk per video.
    val videoDigest = mutableStateOf<String?>(null)
}
