package com.example.tsukuyomi

import android.app.Presentation
import android.os.Bundle
import android.view.Display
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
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
    private val activity: MainActivity,
    display: Display
) : Presentation(activity, display) {

    // Exposed for the debug capture receiver.
    var composeView: ComposeView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Touch works, but the bottom window never takes key focus — so
        // gamepad buttons always reach the activity instead of clicking
        // whatever was last tapped down here.
        window?.setFlags(
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        )
        val view = ComposeView(activity).apply {
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnDetachedFromWindow
            )
            // Dialogs don't get these wired automatically; borrow the activity's.
            setViewTreeLifecycleOwner(activity)
            setViewTreeViewModelStoreOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
            setContent {
                TsukuyomiTheme {
                    val clock = activity.clockState.value
                    if (clock != null) {
                        DictionaryScreen(
                            clock = clock,
                            cues = activity.cuesState.value,
                            enCues = activity.enCuesState.value,
                            enSubOffsetMs = activity.enSubOffsetMs.value,
                            videoLoaded = activity.videoLoaded.value,
                            subsPicked = activity.subsPicked.value,
                            subOffsetMs = activity.subOffsetMs.value,
                            onNudgeSubs = activity::nudgeSubs,
                            onAlignSubs = activity::alignSubsToNow,
                            onExportToAnki = activity::exportToAnki
                        )
                    }
                }
            }
        }
        composeView = view
        setContentView(view)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DictionaryScreen(
    clock: Clock,
    cues: List<SubtitleCue>,
    enCues: List<SubtitleCue> = emptyList(),
    videoLoaded: Boolean,
    subsPicked: Boolean,
    subOffsetMs: Long = 0,
    enSubOffsetMs: Long = 0,
    onNudgeSubs: (Long) -> Unit = {},
    onAlignSubs: () -> Unit = {},
    onExportToAnki: (TokenWord) -> Unit = {}
) {
    val pos = clock.positionMs + subOffsetMs
    // Keep the last line on screen between cues — no strobing, no dimming.
    val current = cues.lastOrNull { it.startMs <= pos }
    // English runs on its own sync, defaulting to zero offset.
    val currentEn = enCues.lastOrNull { it.startMs <= clock.positionMs + enSubOffsetMs }

    // A new subtitle line clears whatever was selected in the old one,
    // plus any AI breakdown belonging to the previous line.
    LaunchedEffect(current) {
        SharedState.selectedWord.value = null
        SharedState.explanation.value = null
        SharedState.explainLoading.value = false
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
            if (!videoLoaded) {
                // Setup mode: this screen is a preview pane.
                if (!subsPicked) {
                    Text(
                        "☾  Pick your episode on the top screen",
                        fontSize = 20.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        "字幕 · preview",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    cues.take(4).forEach { cue ->
                        Text(
                            "${formatTime(cue.startMs)}   ${cue.text}",
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 2
                        )
                    }
                }
            } else {

            // Subtitle controls live behind the [=] mark and unfold onto
            // this same line; the EN chip (or gloss) stays right-aligned.
            val syncShown = SharedState.syncControlsVisible.value
            Row(
                modifier = Modifier.height(48.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconCircleButton(
                    onClick = { SharedState.syncControlsVisible.value = !syncShown }
                ) {
                    if (syncShown) ChevronLeftIcon(MaterialTheme.colorScheme.onSurfaceVariant)
                    else SubsIconLines(MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (syncShown) {
                    Text(
                        "JP",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Switch(
                        checked = SharedState.syncTargetEn.value,
                        onCheckedChange = { SharedState.syncTargetEn.value = it }
                    )
                    Text(
                        "EN",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // Flag = the start point; the nudges step around it.
                    ChipButton("−", onClick = { onNudgeSubs(+500) })
                    ChipButton(
                        label = if (SharedState.syncTargetEn.value) "EN" else "JP",
                        onClick = onAlignSubs,
                        highlight = true,
                        icon = { FlagIcon(MaterialTheme.colorScheme.secondary) }
                    )
                    ChipButton("+", onClick = { onNudgeSubs(-500) })
                    // The offset being nudged, right beside the buttons.
                    Text(
                        subOffsetLabel(
                            if (SharedState.syncTargetEn.value) enSubOffsetMs else subOffsetMs
                        ),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.weight(1f))
                // Toggle the paired English line; gloss covers lines
                // that have no English to check against.
                if (enCues.isNotEmpty()) {
                    ChipButton(
                        label = "EN",
                        onClick = { SharedState.enVisible.value = !SharedState.enVisible.value },
                        highlight = SharedState.enVisible.value
                    )
                } else if (videoLoaded && current != null) {
                    ChipButton(
                        label = "gloss",
                        onClick = { SharedState.glossVisible.value = !SharedState.glossVisible.value },
                        highlight = SharedState.glossVisible.value
                    )
                }
            }

            // (Video transport lives on the top screen now — this screen
            // is just the text workspace.)

            // Paired English line, shown above the words for a quick check.
            if (enCues.isNotEmpty()) {
                if (SharedState.enVisible.value) {
                    currentEn?.let { en ->
                        Text(
                            en.text,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (SharedState.glossVisible.value && current != null) {
                GlossCard(current.text)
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
                            // Selected word turns gold; mined words keep a
                            // faint gold tint afterward.
                            val selected = SharedState.selectedWord.value == word
                            val mined = SharedState.minedWords.value.contains(word.baseForm)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when {
                                            selected -> MaterialTheme.colorScheme.secondary
                                            mined -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
                                            else -> MaterialTheme.colorScheme.primaryContainer
                                        }
                                    )
                                    .clickable {
                                        // Tap the selected word again to
                                        // deselect it; a new word switches.
                                        if (SharedState.selectedWord.value == word) {
                                            SharedState.selectedWord.value = null
                                        } else {
                                            clock.pause()
                                            SharedState.selectedWord.value = word
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = word.surface,
                                    fontSize = 30.sp,
                                    color = if (selected) MaterialTheme.colorScheme.onSecondary
                                    else MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        } else {
                            Text(
                                text = word.surface,
                                fontSize = 30.sp,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
            }

            // Word detail panel: real JMdict lookups via the token's base form.
            // Fixed height so the layout never jumps between words; long
            // entry lists scroll inside. ＋Anki lives in the header.
            SharedState.selectedWord.value?.let { word ->
                val matches = remember(word) { lookupWord(word) }
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    word.surface,
                                    fontSize = 26.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (word.baseForm != word.surface && word.baseForm != "*") {
                                    Text(
                                        "dictionary form: ${word.baseForm}",
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            // One-tap export: word + sentence + video frame -> AnkiDroid.
                            ChipButton(
                                "＋ Anki",
                                onClick = { onExportToAnki(word) },
                                highlight = true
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
            } // selectedWord.let

            // AI breakdown of the line (gamepad B). New line clears it.
            if (SharedState.explainLoading.value) {
                Text(
                    "thinking…",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            SharedState.explanation.value?.let { ex ->
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            "解説 · AI",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (ex.translation.isNotBlank()) {
                            Text(
                                ex.translation,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        if (ex.wordRole.isNotBlank()) {
                            Text(
                                ex.wordRole,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        ex.grammar.forEach { (point, explain) ->
                            Text(
                                point,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                explain,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            } // video mode
        }
    }
}

// Chevron pointing left: collapse/back mark for the sync panel.
@Composable
fun ChevronLeftIcon(color: Color) {
    Canvas(Modifier.size(16.dp)) {
        val stroke = 3.dp.toPx()
        drawLine(
            color,
            Offset(size.width * 0.65f, size.height * 0.2f),
            Offset(size.width * 0.3f, size.height * 0.5f),
            stroke, StrokeCap.Round
        )
        drawLine(
            color,
            Offset(size.width * 0.3f, size.height * 0.5f),
            Offset(size.width * 0.65f, size.height * 0.8f),
            stroke, StrokeCap.Round
        )
    }
}

// Compact quiet chip for secondary tools (subtitle sync etc.).
@Composable
fun ChipButton(
    label: String,
    onClick: () -> Unit,
    highlight: Boolean = false,
    icon: (@Composable () -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (highlight) MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            icon?.invoke()
            Text(
                label,
                fontSize = 14.sp,
                color = if (highlight) MaterialTheme.colorScheme.secondary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// Small pennant flag: "mark this spot" for the starts-here button.
@Composable
fun FlagIcon(color: Color) {
    Canvas(Modifier.size(width = 12.dp, height = 14.dp)) {
        val stroke = 2.dp.toPx()
        val poleX = size.width * 0.25f
        drawLine(
            color,
            Offset(poleX, size.height * 0.06f),
            Offset(poleX, size.height * 0.98f),
            stroke, StrokeCap.Round
        )
        val pennant = Path().apply {
            moveTo(poleX, size.height * 0.06f)
            lineTo(size.width, size.height * 0.32f)
            lineTo(poleX, size.height * 0.6f)
            close()
        }
        drawPath(pennant, color)
    }
}

// Look up a tapped token: base form first, then the surface, then the reading.
// Particles prefer kana-only entries so は gives the particle, not 羽 (feather).
fun lookupWord(word: TokenWord): List<JmdictDictionary.Entry> {
    val base = word.baseForm.takeIf { it.isNotBlank() && it != "*" } ?: word.surface
    return JmdictDictionary.lookup(base, preferKanaOnly = word.isParticle)
        .ifEmpty { JmdictDictionary.lookup(word.surface, preferKanaOnly = word.isParticle) }
        .ifEmpty {
            word.reading.takeIf { it.isNotBlank() }
                ?.let { JmdictDictionary.lookup(kataToHira(it)) } ?: emptyList()
        }
}

// Best-effort meaning when no English subs are on hand: each word with
// its first JMdict sense, straight from the data we already have loaded.
@Composable
fun GlossCard(text: String) {
    val glosses = remember(text) { buildGloss(text) }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        // Height follows the glosses; width stays constant.
        Column(
            Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                "gloss",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (glosses.isEmpty()) {
                Text("No words to gloss.", fontSize = 14.sp)
            } else {
                glosses.forEach { (surface, sense) ->
                    Text(
                        "$surface — $sense",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }
    }
}

fun buildGloss(text: String): List<Pair<String, String>> =
    JapaneseTokenizer.tokenizeWords(text)
        .filter { isClickableWord(it.surface) }
        .distinctBy { it.surface }
        .mapNotNull { token ->
            lookupWord(token).firstOrNull()?.let { entry ->
                val sense = entry.senses.firstOrNull().orEmpty()
                if (sense.isBlank()) null else token.surface to sense
            }
        }

// Soft rounded pill button; gold when it's the main action.
@Composable
fun PillButton(
    label: String,
    onClick: () -> Unit,
    highlight: Boolean = false,
    icon: (@Composable () -> Unit)? = null,
    compact: Boolean = false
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
            .padding(
                horizontal = if (compact) 18.dp else 24.dp,
                vertical = if (compact) 10.dp else 14.dp
            )
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            icon?.invoke()
            Text(
                label,
                fontSize = if (compact) 16.sp else 20.sp,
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

// Compact signed offset: "+100s" means subs pushed later.
private fun subOffsetLabel(offsetMs: Long): String {
    val seconds = kotlin.math.abs(offsetMs) / 1000.0
    val text = if (seconds % 1.0 == 0.0) seconds.toInt().toString() else seconds.toString()
    return if (offsetMs >= 0) "-$text s" else "+$text s"
}
