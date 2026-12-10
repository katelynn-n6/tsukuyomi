package com.example.tsukuyomi

import android.app.Presentation
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.tsukuyomi.ui.theme.TsukuyomiTheme

/**
 * The bottom-screen UI: current subtitle with tappable words.
 * Tapping a word pauses playback — the core sentence-mining gesture.
 */
class DictionaryPresentation(
    private val activity: ComponentActivity,
    display: Display,
    private val clock: PlaybackClock,
    private val cues: List<SubtitleCue>
) : Presentation(activity, display) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val composeView = ComposeView(activity).apply {
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnDetachedFromWindow
            )
            // Dialogs don't get these wired automatically; borrow the activity's.
            setViewTreeLifecycleOwner(activity)
            setViewTreeViewModelStoreOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
            setContent {
                TsukuyomiTheme {
                    DictionaryScreen(clock, cues)
                }
            }
        }
        setContentView(composeView)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DictionaryScreen(clock: PlaybackClock, cues: List<SubtitleCue>) {
    val pos = clock.positionMs
    val current = cues.firstOrNull { pos >= it.startMs && pos < it.endMs }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Playback controls
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { clock.toggle() }) {
                    Text(if (clock.playing) "Pause" else "Play")
                }
                Button(onClick = { clock.seekBy(-10_000) }) { Text("« 10s") }
                Button(onClick = { clock.seekBy(10_000) }) { Text("10s »") }
                Text(
                    "${formatTime(pos)} ${if (clock.playing) "▶" else "⏸"}",
                    modifier = Modifier.padding(top = 12.dp)
                )
            }

            // Current subtitle line, tokenized by Kuromoji (real Japanese,
            // no spaces needed). Until the dictionary loads we split on spaces.
            if (!JapaneseTokenizer.ready) {
                Text("Loading tokenizer…")
            } else if (current == null) {
                Text("— no subtitle at ${formatTime(pos)} —")
            } else {
                val words = remember(current.text) {
                    JapaneseTokenizer.tokenize(current.text)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    words.forEach { word ->
                        val wordModifier =
                            if (isClickableWord(word)) Modifier.clickable {
                                clock.pause()
                                SharedState.lastWordTapped.value = word
                            } else Modifier
                        Text(
                            text = word,
                            fontSize = 30.sp,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = wordModifier
                        )
                    }
                }
            }

            // Word detail panel (dictionary lookup arrives in phase 3).
            SharedState.lastWordTapped.value?.let { word ->
                Surface(tonalElevation = 4.dp) {
                    Column(Modifier.padding(16.dp)) {
                        Text(word, fontSize = 24.sp)
                        Text(
                            "Reading, meaning, and Anki export arrive in phases 3 and 5.",
                            fontSize = 14.sp
                        )
                    }
                }
            }
        }
    }
}
