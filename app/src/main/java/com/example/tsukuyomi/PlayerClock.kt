package com.example.tsukuyomi

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// What the subtitle UI needs from a time source.
interface Clock {
    val positionMs: Long
    val playing: Boolean
    val durationMs: Long get() = 0
    fun toggle()
    fun pause()
    fun seekBy(deltaMs: Long)
    fun seekTo(positionMs: Long)
}

// Clock backed by the real Media3 player. Position polls at 200ms,
// which is plenty for subtitle sync.
class PlayerClock(
    private val player: Player,
    scope: CoroutineScope
) : Clock {

    override var positionMs by mutableLongStateOf(0L)
        private set
    override var playing by mutableStateOf(false)
        private set
    override var durationMs by mutableLongStateOf(0L)
        private set

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        })
        scope.launch {
            while (isActive) {
                positionMs = player.currentPosition
                durationMs = player.duration.coerceAtLeast(0)
                delay(200)
            }
        }
    }

    override fun toggle() { player.playWhenReady = !player.playWhenReady }
    override fun pause() { player.playWhenReady = false }
    override fun seekBy(deltaMs: Long) {
        player.seekTo((player.currentPosition + deltaMs).coerceAtLeast(0))
    }
    override fun seekTo(positionMs: Long) {
        player.seekTo(positionMs.coerceAtLeast(0))
    }
}
