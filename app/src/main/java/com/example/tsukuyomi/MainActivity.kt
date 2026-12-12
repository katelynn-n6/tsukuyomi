package com.example.tsukuyomi

import android.app.Presentation
import android.util.Log
import android.widget.Toast
import android.content.Context
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.TextureView
import androidx.core.app.ActivityCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.lifecycleScope
import com.ichi2.anki.FlashCardsContract
import com.ichi2.anki.api.AddContentApi
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.example.tsukuyomi.ui.theme.TsukuyomiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Top screen (the Thor's default display): video playback via Media3.
 * Before a video is chosen, shows the picker. The bottom screen
 * (DictionaryPresentation) reads clock/cues from our state directly.
 */
class MainActivity : ComponentActivity() {

    // The capture receiver needs the live presentation; a simple static
    // reference is fine for a debug-only tool.
    companion object {
        @Volatile var currentPresentation: DictionaryPresentation? = null
    }

    private var presentation: Presentation? = null
    private lateinit var player: Player
    private lateinit var playerClock: PlayerClock
    private lateinit var fakeClock: PlaybackClock

    // The bottom screen reads these; swapping the clock swaps time sources.
    val clockState = mutableStateOf<Clock?>(null)
    val cuesState = mutableStateOf<List<SubtitleCue>>(emptyList())
    val videoLoaded = mutableStateOf(false)
    val videoAspect = mutableStateOf(16f / 9f)

    // Setup state: what's picked, before anything starts playing.
    val videoName = mutableStateOf<String?>(null)
    val subsName = mutableStateOf<String?>(null)
    val subsPicked = mutableStateOf(false)
    val enSubsName = mutableStateOf<String?>(null)
    val enSubsPicked = mutableStateOf(false)
    val enCuesState = mutableStateOf<List<SubtitleCue>>(emptyList())
    val subOffsetMs = mutableStateOf(0L)
    // English keeps its own sync, so one bad SRT never drags the other.
    val enSubOffsetMs = mutableStateOf(0L)
    // Shared with VideoScreen so the gamepad can toggle the control bar.
    val controlsVisible = mutableStateOf(false)

    // Video frame surface, for Anki screenshot capture.
    private var videoTextureView: TextureView? = null
    private var pendingAnkiExport: TokenWord? = null

    // Current session's picks, for the per-video library.
    private var currentVideoUri: Uri? = null
    private var currentSubsUri: Uri? = null
    private var currentEnSubsUri: Uri? = null

    // True while one of OUR overlays (picker, permission dialog) covers us;
    // lets onStop tell them apart from the user leaving the app.
    private var overlayLaunch = false

    private val openVideo = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        overlayLaunch = false
        if (uri != null) onVideoPicked(uri)
    }

    private val openSubtitles = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        overlayLaunch = false
        if (uri != null) onSubtitlesPicked(uri)
    }

    private val openEnglishSubtitles = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        overlayLaunch = false
        if (uri != null) onEnglishSubsPicked(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        player = ExoPlayer.Builder(this).build()
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoAspect.value = videoSize.width.toFloat() / videoSize.height
                }
            }
        })
        playerClock = PlayerClock(player, lifecycleScope)
        fakeClock = PlaybackClock(lifecycleScope)
        clockState.value = fakeClock

        // Per-video library: remembered subs, offsets, and positions.
        Library.init(this)
        Settings.init(this)

        // Load Kuromoji, then JMdict, in the background.
        lifecycleScope.launch {
            JapaneseTokenizer.load()
            JmdictDictionary.load(this@MainActivity)
        }

        setContent {
            TsukuyomiTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    VideoScreen(
                        player = player,
                        clock = clockState.value ?: fakeClock,
                        cues = cuesState.value,
                        enCues = enCuesState.value,
                        enSubOffsetMs = enSubOffsetMs.value,
                        videoLoaded = videoLoaded.value,
                        videoAspect = videoAspect.value,
                        videoName = videoName.value,
                        subsName = subsName.value,
                        enSubsName = enSubsName.value,
                        subOffsetMs = subOffsetMs.value,
                        controlsVisible = controlsVisible,
                        onStart = ::startVideo,
                        onExit = ::exitToSetup,
                        onResume = ::resumeRecent,
                        onRemove = Library::remove,
                        onTextureReady = { videoTextureView = it },
                        onOpenVideo = { pickVideo() },
                        onOpenSubtitles = { pickSubtitles() },
                        onOpenEnglishSubtitles = { pickEnglishSubtitles() },
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }

    fun pickVideo() {
        overlayLaunch = true
        openVideo.launch(arrayOf("video/*"))
    }

    fun pickSubtitles() {
        overlayLaunch = true
        openSubtitles.launch(
            arrayOf("application/x-subrip", "application/octet-stream", "text/plain")
        )
    }

    fun pickEnglishSubtitles() {
        overlayLaunch = true
        openEnglishSubtitles.launch(
            arrayOf("application/x-subrip", "application/octet-stream", "text/plain")
        )
    }

    // Jump straight back into a previously-watched video, playing.
    fun resumeRecent(videoUri: String) {
        val uri = runCatching { Uri.parse(videoUri) }.getOrNull() ?: return
        onVideoPicked(uri)
        startVideo()
    }

    // One-tap resync: the first subtitle starts right now. The JP/EN
    // selector on the bottom screen picks which track gets moved.
    fun alignSubsToNow() {
        val targetEn = SharedState.syncTargetEn.value
        val cues = if (targetEn) enCuesState.value else cuesState.value
        val first = cues.firstOrNull() ?: return
        val pos = clockState.value?.positionMs ?: return
        if (targetEn) enSubOffsetMs.value = first.startMs - pos
        else subOffsetMs.value = first.startMs - pos
    }

    // Half-second nudges, likewise aimed by the JP/EN selector.
    fun nudgeSubs(deltaMs: Long) {
        if (SharedState.syncTargetEn.value) enSubOffsetMs.value += deltaMs
        else subOffsetMs.value += deltaMs
    }

    // Immersive mode: no status bar, no nav bar, video on pure black.
    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    // Pick without playing: the setup flow starts the video later.
    // A previously-watched video restores its subs, sync, and position.
    private fun onVideoPicked(uri: Uri) {
        currentVideoUri = uri
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        videoName.value = displayName(uri)
        android.util.Log.d("Tsukuyomi", "video picked: ${videoName.value}")
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()

        val saved = Library.find(uri)
        if (saved != null) {
            currentSubsUri = saved.subsUri?.let(Uri::parse)
            subsName.value = saved.subsName
            subsPicked.value = saved.subsUri != null
            currentEnSubsUri = saved.enSubsUri?.let(Uri::parse)
            enSubsName.value = saved.enSubsName
            enSubsPicked.value = saved.enSubsUri != null
            subOffsetMs.value = saved.subOffsetMs
            enSubOffsetMs.value = saved.enSubOffsetMs
            currentSubsUri?.let { subUri ->
                runCatching {
                    val raw = contentResolver.openInputStream(subUri)
                        ?.bufferedReader()?.use { it.readText() }
                    if (raw != null) cuesState.value = SrtParser.parse(raw)
                }
            }
            currentEnSubsUri?.let { enUri ->
                runCatching {
                    val raw = contentResolver.openInputStream(enUri)
                        ?.bufferedReader()?.use { it.readText() }
                    if (raw != null) enCuesState.value = SrtParser.parse(raw)
                }
            }
            if (saved.positionMs > 0) player.seekTo(saved.positionMs)
        } else {
            // A brand-new video starts clean: no stale subs from the last one.
            currentSubsUri = null
            subsName.value = null
            subsPicked.value = false
            currentEnSubsUri = null
            enSubsName.value = null
            enSubsPicked.value = false
            cuesState.value = emptyList()
            enCuesState.value = emptyList()
            subOffsetMs.value = 0
            enSubOffsetMs.value = 0
        }
        player.playWhenReady = videoLoaded.value
        prepareDigest()
    }

    private fun onSubtitlesPicked(uri: Uri) {
        currentSubsUri = uri
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        subsName.value = displayName(uri)
        subsPicked.value = true
        // A fresh pairing starts un-synced; "Subs start here" fixes it.
        subOffsetMs.value = 0
        val raw = contentResolver.openInputStream(uri)
            ?.bufferedReader()?.use { it.readText() } ?: return
        cuesState.value = SrtParser.parse(raw)
        prepareDigest()
        persistLibraryState()
    }

    // Optional English subs: same parsing, its own cue list, shared sync.
    private fun onEnglishSubsPicked(uri: Uri) {
        currentEnSubsUri = uri
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        enSubsName.value = displayName(uri)
        enSubsPicked.value = true
        SharedState.enVisible.value = true
        val raw = contentResolver.openInputStream(uri)
            ?.bufferedReader()?.use { it.readText() } ?: return
        enCuesState.value = SrtParser.parse(raw)
        persistLibraryState()
    }

    // Remember subs/offset/position for the current video.
    private fun persistLibraryState() {
        val uri = currentVideoUri ?: return
        val entry = Library.find(uri)
            ?: Library.Entry(
                videoUri = uri.toString(),
                videoName = videoName.value,
                subsUri = null,
                subsName = null,
                enSubsUri = null,
                enSubsName = null,
                subOffsetMs = 0,
                enSubOffsetMs = 0,
                positionMs = 0
            )
        entry.subsUri = currentSubsUri?.toString()
        entry.subsName = subsName.value
        entry.enSubsUri = currentEnSubsUri?.toString()
        entry.enSubsName = enSubsName.value
        entry.subOffsetMs = subOffsetMs.value
        entry.enSubOffsetMs = enSubOffsetMs.value
        entry.positionMs = if (videoLoaded.value) player.currentPosition else entry.positionMs
        entry.lastWatched = System.currentTimeMillis()
        Library.upsert(entry)
    }

    private fun startVideo() {
        player.playWhenReady = Settings.autoplay
        clockState.value = playerClock
        videoLoaded.value = true
        hideSystemBars()
    }

    // Back out of the video to the setup screen.
    private fun exitToSetup() {
        persistLibraryState()
        player.pause()
        videoLoaded.value = false
    }

    private val audioManager by lazy {
        getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    /**
     * Sentence-stepping, the mining-friendly replacement for ±10s seeks.
     * Right lands on the next line's start; left replays the current line
     * (if it just ended or is well underway) or steps to the previous one.
     * Both pause, so fast lines can be caught and tapped; A resumes.
     */
    private fun jumpCue(forward: Boolean) {
        val cues = cuesState.value
        val clock = clockState.value ?: return
        if (cues.isEmpty()) {
            clock.seekBy(if (forward) 10_000 else -10_000)
            return
        }
        val pos = clock.positionMs + subOffsetMs.value
        val current = cues.lastOrNull { it.startMs <= pos }
        val target = when {
            forward -> cues.firstOrNull { it.startMs > pos }
            current == null -> cues.firstOrNull()
            // The line already ended (or is well underway): replay it.
            pos > current.endMs || pos - current.startMs > 1_000 -> current
            // Just started this line: step back to the one before.
            else -> cues.lastOrNull { it.startMs < current.startMs } ?: cues.first()
        }
        target?.let {
            clock.seekTo(it.startMs - subOffsetMs.value)
            clock.pause()
        }
    }

    // AYN Thor gamepad -> video controls.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // B never quits the app: setup swallows it, video uses it for
        // AI explain. Leaving the video is the dedicated Back key's job.
        if (keyCode == KeyEvent.KEYCODE_BUTTON_B && !videoLoaded.value) return true
        if (keyCode == KeyEvent.KEYCODE_BACK && videoLoaded.value) {
            exitToSetup()
            return true
        }
        if (!videoLoaded.value) return super.onKeyDown(keyCode, event)
        val clock = clockState.value
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (event.repeatCount == 0) jumpCue(forward = false)
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (event.repeatCount == 0) jumpCue(forward = true)
                return true
            }
            // Coarse seeking survives on the shoulders and triggers.
            KeyEvent.KEYCODE_BUTTON_L1 -> { clock?.seekBy(-10_000); return true }
            KeyEvent.KEYCODE_BUTTON_R1 -> { clock?.seekBy(10_000); return true }
            KeyEvent.KEYCODE_BUTTON_L2 -> { clock?.seekBy(-10_000); return true }
            KeyEvent.KEYCODE_BUTTON_R2 -> { clock?.seekBy(10_000); return true }
            KeyEvent.KEYCODE_DPAD_UP -> { volume(+1); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { volume(-1); return true }
            KeyEvent.KEYCODE_BUTTON_A -> { clock?.toggle(); return true }
            // B sends the line to the explain Worker; the breakdown
            // lands on the bottom screen under the word panel.
            KeyEvent.KEYCODE_BUTTON_B -> { explainCurrentSentence(); return true }
            // X toggles the English line while you watch — no reaching
            // for the bottom screen. Controls appear on screen tap.
            KeyEvent.KEYCODE_BUTTON_X -> {
                SharedState.enVisible.value = !SharedState.enVisible.value
                return true
            }
            // Y exports the tapped word — the most common action, so it
            // gets the most natural button. Resync lives on the [=] panel.
            KeyEvent.KEYCODE_BUTTON_Y -> {
                val word = SharedState.selectedWord.value
                if (word != null) {
                    exportToAnki(word)
                } else {
                    Toast.makeText(this, "tap a word first", Toast.LENGTH_SHORT).show()
                }
                return true
            }
            else -> return super.onKeyDown(keyCode, event)
        }
    }

    // The d-pad and left stick both move the video: a tap steps one
    // sentence (paused); keep holding and it becomes a fast scrub.
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (!videoLoaded.value) return super.onGenericMotionEvent(event)
        if (event.source and InputDevice.SOURCE_CLASS_JOYSTICK != 0) {
            val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val stickX = event.getAxisValue(MotionEvent.AXIS_X)
            val x = if (kotlin.math.abs(hatX) > kotlin.math.abs(stickX)) hatX else stickX
            val y = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            when {
                x < -0.5f -> { holdSeek(forward = false); return true }
                x > 0.5f -> { holdSeek(forward = true); return true }
                y < -0.5f -> { stopHoldSeek(); volume(+1); return true }
                y > 0.5f -> { stopHoldSeek(); volume(-1); return true }
                else -> stopHoldSeek()
            }
        }
        return super.onGenericMotionEvent(event)
    }

    // First touch steps a sentence; holding past ~0.6s scrubs ~25x.
    private fun holdSeek(forward: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (hatHeldSince != 0L) return
        hatHeldSince = now
        jumpCue(forward)
        scrubJob = lifecycleScope.launch {
            delay(600)
            val clock = clockState.value ?: return@launch
            while (isActive) {
                clock.seekBy(if (forward) 2_500 else -2_500)
                delay(100)
            }
        }
    }

    private fun stopHoldSeek() {
        hatHeldSince = 0L
        scrubJob?.cancel()
        scrubJob = null
    }

    private var hatHeldSince = 0L
    private var scrubJob: kotlinx.coroutines.Job? = null

    private fun volume(direction: Int) {
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (direction > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI
        )
    }

    private fun currentCueText(): String {
        val pos = (clockState.value?.positionMs ?: 0L) + subOffsetMs.value
        return cuesState.value.lastOrNull { it.startMs <= pos }?.text ?: ""
    }

    // Gamepad B: ask the Worker for a breakdown of the current line.
    // The selected word rides along as context when there is one.
    private fun explainCurrentSentence() {
        val sentence = currentCueText()
        if (sentence.isBlank()) {
            Toast.makeText(this, "no line to explain", Toast.LENGTH_SHORT).show()
            return
        }
        // One request at a time: impatient re-presses must not stack.
        if (SharedState.explainLoading.value) return
        // Already-explained lines answer instantly and cost nothing.
        val videoKey = currentVideoUri?.toString() ?: ""
        ExplainStore.load(this, videoKey, sentence)?.let {
            SharedState.explanation.value = it
            return
        }
        if (Settings.aiEndpoint.isBlank() && BuildConfig.EXPLAIN_URL.isBlank()) {
            Toast.makeText(this, "set the AI URL in settings", Toast.LENGTH_SHORT).show()
            return
        }
        // The paired English line, if EN subs are loaded — same offset
        // as the on-screen pairing, so it matches what she sees.
        val enLine = enCuesState.value.lastOrNull {
            it.startMs <= (clockState.value?.positionMs ?: 0L) + enSubOffsetMs.value
        }?.text
        // Up to two earlier lines: who's speaking, what preceded.
        val pos = (clockState.value?.positionMs ?: 0L) + subOffsetMs.value
        val previous = cuesState.value.filter { it.startMs <= pos }
            .takeLast(3).dropLast(1).joinToString("\n") { it.text }
        SharedState.explainLoading.value = true
        lifecycleScope.launch {
            AiExplainer.explain(
                SharedState.selectedWord.value,
                sentence,
                SharedState.videoDigest.value,
                enLine,
                previous
            )
                .onSuccess {
                    ExplainStore.save(this@MainActivity, videoKey, sentence, it)
                    SharedState.explanation.value = it
                }
                .onFailure {
                    // Keep the reason visible while the feature is new.
                    Log.w("Tsukuyomi", "explain failed", it)
                    Toast.makeText(
                        this@MainActivity,
                        "explain failed: ${it.message?.take(80)}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            SharedState.explainLoading.value = false
        }
    }

    // One background pass when subs arrive: the Worker reads the whole
    // script and returns a compact digest, cached per video on disk.
    // Explains then carry it as context, so the model knows the cast.
    private fun prepareDigest() {
        val uri = currentVideoUri ?: return
        val cues = cuesState.value
        if (cues.isEmpty()) {
            SharedState.videoDigest.value = null
            return
        }
        // "|v2" busts older caches: digests without the EN script.
        val key = uri.toString() + "|v2"
        DigestStore.load(this, key)?.let {
            SharedState.videoDigest.value = it
            return
        }
        lifecycleScope.launch {
            val script = cues.joinToString("\n") { it.text }.take(50_000)
            // EN subs ride along for name romanization and grounding.
            val enScript = enCuesState.value.takeIf { it.isNotEmpty() }
                ?.joinToString("\n") { it.text }?.take(50_000)
            AiExplainer.digest(script, enScript)
                .onSuccess {
                    DigestStore.save(this@MainActivity, key, it)
                    SharedState.videoDigest.value = it
                }
                .onFailure { Log.w("Tsukuyomi", "digest failed", it) }
        }
    }

    // Send the selected word to AnkiDroid with its sentence and frame.
    fun exportToAnki(word: TokenWord) {
        if (!AnkiExporter.isInstalled(this)) {
            Toast.makeText(this, "AnkiDroid not installed", Toast.LENGTH_SHORT).show()
            return
        }
        if (!AnkiExporter.hasPermission(this)) {
            pendingAnkiExport = word
            overlayLaunch = true
            ActivityCompat.requestPermissions(
                this, arrayOf(FlashCardsContract.READ_WRITE_PERMISSION), 501
            )
            return
        }
        lifecycleScope.launch {
            val match = lookupWord(word).firstOrNull()
            val card = MineCard(
                word = word,
                sentence = highlightWordIn(currentCueText(), word.surface),
                source = "${videoName.value ?: "video"} · ${formatTime(clockState.value?.positionMs ?: 0)}",
                reading = match?.kana?.joinToString("・") ?: kataToHira(word.reading),
                meaning = match?.senses?.take(3)?.joinToString("; ") ?: "(no entry)"
            )
            val frame = videoTextureView?.bitmap
            // Slice the current line's real audio from the video (cue ±0.5s,
            // capped at 15s); a silent card still exports if this fails.
            val audio = withContext(Dispatchers.IO) {
                val cue = cuesState.value.lastOrNull {
                    it.startMs <= (clockState.value?.positionMs ?: 0L) + subOffsetMs.value
                }
                val uri = currentVideoUri
                if (cue == null || uri == null) null else {
                    val start = (cue.startMs - subOffsetMs.value - 500).coerceAtLeast(0)
                    val end = (cue.endMs - subOffsetMs.value + 500)
                        .coerceAtMost(start + 15_000)
                        .coerceAtLeast(start + 1_000)
                    AudioSlicer.extract(this@MainActivity, uri, start, end)
                }
            }
            AnkiExporter.export(this@MainActivity, card, frame, audio)
                .onSuccess {
                    SharedState.minedWords.value =
                        SharedState.minedWords.value + word.baseForm
                    Toast.makeText(this@MainActivity, "Added to Anki ☾", Toast.LENGTH_SHORT).show()
                }
                .onFailure {
                    Toast.makeText(this@MainActivity, "Anki export failed", Toast.LENGTH_SHORT).show()
                }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        overlayLaunch = false
        if (requestCode == 501 && grantResults.firstOrNull() ==
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingAnkiExport?.let { exportToAnki(it) }
        }
        pendingAnkiExport = null
    }

    override fun onStop() {
        super.onStop()
        if (videoLoaded.value) persistLibraryState()
        // Only release the bottom screen when the user genuinely leaves;
        // our own pickers/dialogs keep it alive.
        if (!overlayLaunch) {
            presentation?.dismiss()
            presentation = null
            currentPresentation = null
        }
    }

    private fun displayName(uri: Uri): String? {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) return cursor.getString(idx)
        }
        return uri.lastPathSegment
    }

    override fun onResume() {
        super.onResume()
        // The app is always immersive: no status bar or nav line anywhere.
        hideSystemBars()
        showBottomScreen()
    }

    override fun onDestroy() {
        super.onDestroy()
        presentation?.dismiss()
        presentation = null
        currentPresentation = null
        player.release()
    }

    private fun showBottomScreen() {
        // Keep the current presentation if it's still showing — so the
        // bottom screen stays ours while pickers/overlays pause us.
        if (presentation?.isShowing == true) return
        presentation?.dismiss()
        val manager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val secondary = manager.displays.firstOrNull { display ->
            display.flags and Display.FLAG_PRESENTATION != 0
        } ?: return

        presentation = DictionaryPresentation(this, secondary).also {
            it.show()
            currentPresentation = it
        }
    }
}

@Composable
fun VideoScreen(
    player: Player,
    clock: Clock,
    cues: List<SubtitleCue>,
    enCues: List<SubtitleCue> = emptyList(),
    videoLoaded: Boolean,
    videoAspect: Float,
    videoName: String?,
    subsName: String?,
    enSubsName: String? = null,
    subOffsetMs: Long,
    enSubOffsetMs: Long = 0L,
    controlsVisible: MutableState<Boolean>,
    onStart: () -> Unit,
    onExit: () -> Unit,
    onResume: (String) -> Unit = {},
    onRemove: (String) -> Unit = {},
    onTextureReady: (TextureView) -> Unit,
    onOpenVideo: () -> Unit,
    onOpenSubtitles: () -> Unit,
    onOpenEnglishSubtitles: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier.fillMaxSize()
    ) {
        if (!videoLoaded) {
            // Setup: centered cards, pick both files at leisure, then Start.
            // Compact + scrollable: the Thor's landscape screens are short.
            // Settings hides behind a gear at the top right.
            var settingsOpen by remember { mutableStateOf(false) }
            Box(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(
                    12.dp, Alignment.CenterVertically
                ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("☾", fontSize = 40.sp, color = MaterialTheme.colorScheme.secondary)
                Text("月読", fontSize = 28.sp, color = MaterialTheme.colorScheme.onBackground)
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(0.85f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FileCard(
                        title = "映像 · Video",
                        filename = videoName,
                        icon = { PlayIcon(Color.White) },
                        onClick = onOpenVideo,
                        highlight = videoName == null,
                        modifier = Modifier.weight(1f)
                    )
                    FileCard(
                        title = "字幕 · Subtitles",
                        filename = subsName,
                        icon = { SubsIconLines(Color.White) },
                        onClick = onOpenSubtitles,
                        modifier = Modifier.weight(1f)
                    )
                }
                // English is optional, so it gets a slimmer line of its own.
                EnglishCard(filename = enSubsName, onClick = onOpenEnglishSubtitles)
                Spacer(Modifier.height(14.dp))
                // Always visible: gold and live once a video is chosen,
                // dimmed and inert until then.
                Box(Modifier.alpha(if (videoName != null) 1f else 0.4f)) {
                    PillButton(
                        label = if (videoName != null) "Start" else "Pick a video first",
                        onClick = { if (videoName != null) onStart() },
                        highlight = videoName != null,
                        compact = true,
                        icon = {
                            PlayIcon(
                                if (videoName != null) MaterialTheme.colorScheme.onSecondary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )
                }
                Spacer(Modifier.height(12.dp))
                RecentEpisodes(onResume = onResume, onRemove = onRemove)
            }
                // Gear goes after the column: later children draw on top,
                // so it isn't buried under the full-screen scrollable.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable { settingsOpen = true },
                    contentAlignment = Alignment.Center
                ) { GearIcon(MaterialTheme.colorScheme.onBackground) }
                if (settingsOpen) {
                    SettingsDialog(onDismiss = { settingsOpen = false })
                }
            }
        } else {
            // Immersive video with the subtitle mirrored over it, and a
            // transient VLC-style control bar on tap.
            val scrubPos = remember { mutableStateOf<Float?>(null) }
            LaunchedEffect(controlsVisible.value) {
                if (controlsVisible.value) {
                    delay(4000)
                    controlsVisible.value = false
                }
            }
            val pos = clock.positionMs + subOffsetMs
            val current = cues.lastOrNull { it.startMs <= pos }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable { controlsVisible.value = !controlsVisible.value },
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    modifier = Modifier.aspectRatio(videoAspect),
                    factory = { ctx ->
                        TextureView(ctx).also {
                            player.setVideoTextureView(it)
                            onTextureReady(it)
                        }
                    }
                )
                // The subtitle, mirrored so your eyes stay on the video;
                // the paired English line sits just above it, dimmer.
                current?.let { cue ->
                    val en = enCues.lastOrNull {
                        it.startMs <= clock.positionMs + enSubOffsetMs
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(
                                bottom = if (controlsVisible.value) 100.dp else 28.dp
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (SharedState.enVisible.value) {
                            en?.let {
                                SubtitleText(
                                    text = it.text,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                    fontSize = (Settings.subtitleSize * 0.6f).sp,
                                    color = Color.White.copy(alpha = 0.75f),
                                    outline = 2.dp
                                )
                            }
                        }
                        SubtitleText(text = cue.text, fontSize = Settings.subtitleSize.sp)
                    }
                }
                // Exit back to the setup screen — only while controls show.
                if (controlsVisible.value) {
                    Box(modifier = Modifier.align(Alignment.TopStart).padding(12.dp)) {
                        IconCircleButton(onClick = onExit) { XIcon(Color.White) }
                    }
                }
                if (controlsVisible.value) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.65f))
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconCircleButton(onClick = { clock.seekBy(-10_000) }) {
                                Text("«", color = Color.White, fontSize = 20.sp)
                            }
                            IconCircleButton(onClick = { clock.toggle() }) {
                                if (clock.playing) PauseIcon(Color.White) else PlayIcon(Color.White)
                            }
                            IconCircleButton(onClick = { clock.seekBy(10_000) }) {
                                Text("»", color = Color.White, fontSize = 20.sp)
                            }
                            Slider(
                                value = scrubPos.value
                                    ?: clock.positionMs.coerceAtMost(clock.durationMs).toFloat(),
                                onValueChange = { scrubPos.value = it },
                                onValueChangeFinished = {
                                    scrubPos.value?.let { player.seekTo(it.toLong()) }
                                    scrubPos.value = null
                                },
                                valueRange = 0f..(clock.durationMs.coerceAtLeast(1)).toFloat(),
                                modifier = Modifier.weight(1f),
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.secondary,
                                    activeTrackColor = MaterialTheme.colorScheme.secondary,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                                )
                            )
                            Text(
                                "${formatTime(scrubPos.value?.toLong() ?: clock.positionMs)} / ${formatTime(clock.durationMs)}",
                                fontSize = 13.sp,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

// Subtitle text with a thick, smooth black outline: black copies of
// the text placed in 16 directions, white text on top.
@Composable
fun SubtitleText(
    text: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 26.sp,
    color: Color = Color.White,
    outline: Dp = 3.dp
) {
    val outlineOffsets = (0 until 16).map { i ->
        val angle = i * (Math.PI * 2.0 / 16)
        outline * kotlin.math.cos(angle).toFloat() to
            outline * kotlin.math.sin(angle).toFloat()
    }
    Box(modifier) {
        outlineOffsets.forEach { (dx, dy) ->
            Text(
                text = text,
                fontSize = fontSize,
                color = Color.Black,
                modifier = Modifier.offset(x = dx, y = dy)
            )
        }
        Text(text = text, fontSize = fontSize, color = color)
    }
}

// Small circular tap target for video overlay controls.
@Composable
fun IconCircleButton(onClick: () -> Unit, icon: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.15f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { icon() }
}

@Composable
fun XIcon(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val width = 3.dp.toPx()
        drawLine(color, Offset(0f, 0f), Offset(size.width, size.height), width, StrokeCap.Round)
        drawLine(color, Offset(size.width, 0f), Offset(0f, size.height), width, StrokeCap.Round)
    }
}

// Settings open from the gear at the top right, as a modal.
// The dialog must live on the top screen — the bottom presentation
// window can't take keyboard focus, and the deck name needs a keyboard.
@Composable
fun SettingsDialog(onDismiss: () -> Unit) {
    // A dialog is its own window, so it needs the immersive treatment
    // separately or the nav-bar divider line shows beneath it.
    val dialogView = LocalView.current
    LaunchedEffect(Unit) {
        val window = (dialogView.parent as? DialogWindowProvider)?.window
            ?: return@LaunchedEffect
        // Edge-to-edge + no contrast scrim: otherwise Android draws a
        // white divider line at the dialog's bottom edge.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            window.setNavigationBarContrastEnforced(false)
            window.setStatusBarContrastEnforced(false)
        }
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = {},
        title = {
            Text(
                "設定 · Settings",
                color = MaterialTheme.colorScheme.onBackground
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = Settings.deckName,
                    onValueChange = {
                        Settings.deckName = it
                        Settings.persist()
                    },
                    label = { Text("Anki deck") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = Settings.aiEndpoint,
                    onValueChange = {
                        Settings.aiEndpoint = it
                        Settings.persist()
                    },
                    label = { Text("AI explain URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "Subtitle size · ${Settings.subtitleSize.toInt()}sp",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = Settings.subtitleSize,
                    onValueChange = { Settings.subtitleSize = it },
                    onValueChangeFinished = { Settings.persist() },
                    valueRange = 18f..40f,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.secondary,
                        activeTrackColor = MaterialTheme.colorScheme.secondary
                    )
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Autoplay on Start",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = Settings.autoplay,
                        onCheckedChange = {
                            Settings.autoplay = it
                            Settings.persist()
                        }
                    )
                }
            }
        }
    )
}

// Hand-drawn gear, same no-icon-font policy as the other marks:
// a thick ring with blocky teeth and a hole, so it can't read as a sun.
@Composable
fun GearIcon(color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val cx = size.width / 2
        val cy = size.height / 2
        val min = size.minDimension
        val toothOuter = min / 2
        val toothInner = min * 0.36f
        val hole = min * 0.14f
        val toothWidth = min * 0.17f
        // Blocky teeth stick straight out of the rim, not thin rays.
        for (i in 0 until 8) {
            rotate(degrees = i * 45f, pivot = Offset(cx, cy)) {
                drawRect(
                    color,
                    topLeft = Offset(cx - toothWidth / 2, cy - toothOuter),
                    size = Size(toothWidth, toothOuter - toothInner)
                )
            }
        }
        // Thick ring joining the teeth, hollow center.
        drawCircle(
            color,
            radius = (toothInner + hole) / 2,
            center = Offset(cx, cy),
            style = Stroke(width = toothInner - hole)
        )
    }
}

// Previously-watched videos, newest first: tap to reattach everything.
@Composable
fun RecentEpisodes(onResume: (String) -> Unit, onRemove: (String) -> Unit) {
    val recents = remember(SharedState.libraryVersion.value) { Library.recent() }
    if (recents.isEmpty()) return
    Column(
        modifier = Modifier.fillMaxWidth(0.85f),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            "最近 · Continue watching",
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        recents.take(6).forEach { entry ->
            RecentRow(entry, onResume, onRemove)
        }
    }
}

@Composable
fun RecentRow(
    entry: Library.Entry,
    onResume: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    // ··· opens a popover menu; forgetting still confirms in a modal.
    var menuOpen by remember { mutableStateOf(false) }
    var confirmOpen by remember { mutableStateOf(false) }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onResume(entry.videoUri) }
    ) {
        Row(
            modifier = Modifier.padding(
                start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    entry.videoName ?: "(unknown)",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    (entry.subsName?.let { "$it · " } ?: "") +
                        formatTime(entry.positionMs),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (confirmOpen) {
                AlertDialog(
                    onDismissRequest = { confirmOpen = false },
                    confirmButton = {
                        TextButton(onClick = {
                            onRemove(entry.videoUri)
                            confirmOpen = false
                        }) {
                            Text("Forget", color = MaterialTheme.colorScheme.secondary)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmOpen = false }) {
                            Text("Cancel")
                        }
                    },
                    title = { Text("Forget this episode?") },
                    text = {
                        Text(
                            entry.videoName ?: "(unknown)",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                )
            }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clickable { menuOpen = true },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "···",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Forget") },
                        onClick = {
                            menuOpen = false
                            confirmOpen = true
                        }
                    )
                }
            }
        }
    }
}

// Big tappable setup card: shows the picked file, or an invitation.
@Composable
fun FileCard(
    title: String,
    filename: String?,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    highlight: Boolean = false,
    modifier: Modifier = Modifier.fillMaxWidth(0.85f)
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (highlight) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) { icon() }
                Text(title, fontSize = 18.sp, color = MaterialTheme.colorScheme.onBackground)
            }
            Text(
                filename ?: "tap to choose",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// The optional English pairing: a slim one-line card, since most
// episodes either don't need it or get it remembered from last time.
@Composable
fun EnglishCard(filename: String?, onClick: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = Modifier
            .fillMaxWidth(0.85f)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) { SubsIconLines(Color.White, width = 14.dp, height = 11.dp) }
            Column {
                Text(
                    "英語 · English (optional)",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    filename ?: "tap to add",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// Subtitle-file icon: three lines of text, scalable for slimmer cards.
@Composable
fun SubsIconLines(color: Color, width: Dp = 20.dp, height: Dp = 16.dp) {
    Canvas(Modifier.size(width = width, height = height)) {
        val stroke = 3.dp.toPx()
        repeat(3) { i ->
            val y = size.height * (0.2f + 0.3f * i)
            val widthFraction = if (i == 1) 0.6f else 1f
            drawLine(
                color,
                Offset(0f, y),
                Offset(size.width * widthFraction, y),
                stroke,
                StrokeCap.Round
            )
        }
    }
}
