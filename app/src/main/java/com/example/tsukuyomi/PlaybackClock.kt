package com.example.tsukuyomi

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// Fake playback clock for phase 2: ticks positionMs forward while playing.
// Phase 4 replaces this with Media3's real player position.
class PlaybackClock(private val scope: CoroutineScope) {

    var positionMs by mutableLongStateOf(0L)
        private set
    var playing by mutableStateOf(false)
        private set

    init {
        scope.launch {
            while (isActive) {
                if (playing) positionMs += TICK_MS
                delay(TICK_MS)
            }
        }
    }

    fun toggle() { playing = !playing }
    fun pause() { playing = false }
    fun seekBy(deltaMs: Long) { positionMs = (positionMs + deltaMs).coerceAtLeast(0) }

    companion object { private const val TICK_MS = 100L }
}
