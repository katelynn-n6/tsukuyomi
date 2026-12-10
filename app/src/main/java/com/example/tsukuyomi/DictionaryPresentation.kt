package com.example.tsukuyomi

import android.app.Presentation
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
    // Keep the last line on screen between cues (no strobing), but dim
    // it once its time has passed so it reads as "previous".
    val current = cues.lastOrNull { it.startMs <= pos }
    val stale = current != null && pos >= current.endMs
    val wordAlpha = if (stale) 0.45f else 1f

    // A new subtitle line clears whatever was selected in the old one.
    LaunchedEffect(current) {
        SharedState.selectedWord.value = null
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Transport bar: seek buttons hugging the centered play control.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PillButton("« 10s", { clock.seekBy(-10_000) })
                PillButton(
                    label = if (clock.playing) "Pause" else "Play",
                    onClick = { clock.toggle() },
                    highlight = !clock.playing,
                    icon = {
                        val iconColor = if (!clock.playing)
                            MaterialTheme.colorScheme.onSecondary
                        else MaterialTheme.colorScheme.onSurface
                        if (clock.playing) PauseIcon(iconColor) else PlayIcon(iconColor)
                    }
                )
                PillButton("10s »", { clock.seekBy(10_000) })
            }

            // Current subtitle line, tokenized by Kuromoji (real Japanese,
            // no spaces needed). While dictionaries load we show progress.
            if (!JapaneseTokenizer.ready) {
                Text("Loading tokenizer…")
            } else if (!JmdictDictionary.ready) {
                Text("Loading dictionary… ${(JmdictDictionary.progress * 100).toInt()}%")
            } else if (current == null) {
                Text(
                    "— press Play —",
                    fontSize = 20.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val words = remember(current.text) {
                    JapaneseTokenizer.tokenizeWords(current.text)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    words.forEach { word ->
                        if (isClickableWord(word.surface)) {
                            // Tappable words get chips; the selected one turns gold.
                            val selected = SharedState.selectedWord.value == word
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        (if (selected) MaterialTheme.colorScheme.secondary
                                        else MaterialTheme.colorScheme.primaryContainer)
                                            .copy(alpha = wordAlpha)
                                    )
                                    .clickable {
                                        clock.pause()
                                        SharedState.selectedWord.value = word
                                    }
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = word.surface,
                                    fontSize = 30.sp,
                                    color = (if (selected) MaterialTheme.colorScheme.onSecondary
                                    else MaterialTheme.colorScheme.onPrimaryContainer)
                                        .copy(alpha = wordAlpha)
                                )
                            }
                        } else {
                            Text(
                                text = word.surface,
                                fontSize = 30.sp,
                                color = MaterialTheme.colorScheme.onBackground
                                    .copy(alpha = wordAlpha)
                            )
                        }
                    }
                }
            }

            // Word detail panel: real JMdict lookups via the token's base form.
            SharedState.selectedWord.value?.let { word ->
                val matches = remember(word) { lookupWord(word) }
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(word.surface, fontSize = 26.sp, color = MaterialTheme.colorScheme.primary)
                        if (word.baseForm != word.surface && word.baseForm != "*") {
                            Text(
                                "dictionary form: ${word.baseForm}",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (matches.isEmpty()) {
                            Text("No dictionary entry found.", fontSize = 14.sp)
                        }
                        matches.take(2).forEach { entry ->
                            val headword = entry.kanji.firstOrNull() ?: entry.kana.first()
                            val kana = entry.kana.joinToString("・")
                            // Only show what's new: skip the headword when it
                            // repeats the tapped word, and skip kana that just
                            // restates it.
                            if (headword != word.surface) {
                                Text(
                                    "$headword $kana",
                                    fontSize = 18.sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            } else if (kana != word.surface) {
                                Text(
                                    kana,
                                    fontSize = 18.sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }
                            entry.senses.take(4).forEach { sense ->
                                Text(
                                    "• $sense",
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// Look up a tapped token: base form first, then the surface, then the reading.
// Particles prefer kana-only entries so は gives the particle, not 羽 (feather).
private fun lookupWord(word: TokenWord): List<JmdictDictionary.Entry> {
    val base = word.baseForm.takeIf { it.isNotBlank() && it != "*" } ?: word.surface
    return JmdictDictionary.lookup(base, preferKanaOnly = word.isParticle)
        .ifEmpty { JmdictDictionary.lookup(word.surface, preferKanaOnly = word.isParticle) }
        .ifEmpty {
            word.reading.takeIf { it.isNotBlank() }
                ?.let { JmdictDictionary.lookup(kataToHira(it)) } ?: emptyList()
        }
}

// Soft rounded pill button; gold when it's the main action.
@Composable
fun PillButton(
    label: String,
    onClick: () -> Unit,
    highlight: Boolean = false,
    icon: (@Composable () -> Unit)? = null
) {
    val contentColor = if (highlight) MaterialTheme.colorScheme.onSecondary
    else MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (highlight) MaterialTheme.colorScheme.secondary
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            icon?.invoke()
            Text(
                label,
                fontSize = 20.sp,
                color = contentColor,
                modifier = if (icon != null) Modifier.padding(start = 8.dp) else Modifier
            )
        }
    }
}

// Hand-drawn player icons: drawn as shapes, so no font can make them orange.
@Composable
fun PlayIcon(color: Color) {
    Canvas(Modifier.size(width = 12.dp, height = 16.dp)) {
        val path = Path().apply {
            moveTo(0f, 0f)
            lineTo(size.width, size.height / 2)
            lineTo(0f, size.height)
            close()
        }
        drawPath(path, color)
    }
}

@Composable
fun PauseIcon(color: Color) {
    Canvas(Modifier.size(width = 12.dp, height = 16.dp)) {
        val barWidth = size.width / 4
        drawRect(
            color = color,
            topLeft = Offset(0f, 0f),
            size = Size(barWidth, size.height)
        )
        drawRect(
            color = color,
            topLeft = Offset(size.width - barWidth, 0f),
            size = Size(barWidth, size.height)
        )
    }
}
