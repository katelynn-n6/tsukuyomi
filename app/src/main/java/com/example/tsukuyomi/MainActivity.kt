package com.example.tsukuyomi

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.example.tsukuyomi.ui.theme.TsukuyomiTheme
import kotlinx.coroutines.launch

/**
 * Top screen (the Thor's default display). Video playback placeholder
 * for now (phase 4); projects the subtitle UI onto the bottom screen.
 */
class MainActivity : ComponentActivity() {

    private var presentation: Presentation? = null
    private lateinit var clock: PlaybackClock
    private var cues: List<SubtitleCue> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        cues = SrtParser.parse(
            assets.open("sample.srt").bufferedReader().use { it.readText() }
        )
        clock = PlaybackClock(lifecycleScope)

        // Load Kuromoji, then JMdict, in the background (takes ~10-20s total).
        lifecycleScope.launch {
            JapaneseTokenizer.load()
            JmdictDictionary.load(this@MainActivity)
        }

        setContent {
            TsukuyomiTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    VideoScreen(clock, cues, Modifier.padding(innerPadding))
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        showBottomScreen()
    }

    override fun onPause() {
        super.onPause()
        presentation?.dismiss()
        presentation = null
    }

    private fun showBottomScreen() {
        val manager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val secondary = manager.displays.firstOrNull { display ->
            display.flags and Display.FLAG_PRESENTATION != 0
        } ?: return

        presentation = DictionaryPresentation(this, secondary, clock, cues)
            .also { it.show() }
    }
}

@Composable
fun VideoScreen(clock: PlaybackClock, cues: List<SubtitleCue>, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("☾", fontSize = 64.sp, color = MaterialTheme.colorScheme.primary)
            Text("Video", fontSize = 32.sp, color = MaterialTheme.colorScheme.onBackground)
            Text(
                "${if (clock.playing) "Playing" else "Paused"} at ${formatTime(clock.positionMs)}",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Subtitle file: ${cues.size} cues loaded",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Last word tapped (bottom): ${SharedState.selectedWord.value?.surface ?: "—"}",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
