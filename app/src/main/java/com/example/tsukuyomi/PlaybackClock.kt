package com.example.tsukuyomi

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// Fake playback clock used before any video is loaded.
class PlaybackClock(private val scope: CoroutineScope) : Clock {

    override var positionMs by mutableLongStateOf(0L)
        private set
    override var playing by mutableStateOf(false)
        private set

    init {
        scope.launch {
            while (isActive) {
                if (playing) positionMs += TICK_MS
                delay(TICK_MS)
            }
        }
    }

    override fun toggle() { playing = !playing }
    override fun pause() { playing = false }
    override fun seekBy(deltaMs: Long) { positionMs = (positionMs + deltaMs).coerceAtLeast(0) }
    override fun seekTo(positionMs: Long) { this.positionMs = positionMs.coerceAtLeast(0) }

    companion object { private const val TICK_MS = 100L }
}
