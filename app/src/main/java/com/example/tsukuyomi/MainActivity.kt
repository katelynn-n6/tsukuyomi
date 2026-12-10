package com.example.tsukuyomi

import android.app.Presentation
import android.widget.Toast
import android.content.Context
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.ichi2.anki.FlashCardsContract
import com.ichi2.anki.api.AddContentApi
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.example.tsukuyomi.ui.theme.TsukuyomiTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Top screen (the Thor's default display): video playback via Media3.
 * Before a video is chosen, shows the picker. The bottom screen
 * (DictionaryPresentation) reads clock/cues from our state directly.
 */
class MainActivity : ComponentActivity() {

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
    val subOffsetMs = mutableStateOf(0L)
    // Shared with VideoScreen so the gamepad can toggle the control bar.
    val controlsVisible = mutableStateOf(false)

    // Video frame surface, for Anki screenshot capture.
    private var videoTextureView: TextureView? = null
    private var pendingAnkiExport: TokenWord? = null

    // Current session's picks, for the per-video library.
    private var currentVideoUri: Uri? = null
    private var currentSubsUri: Uri? = null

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
                        videoLoaded = videoLoaded.value,
                        videoAspect = videoAspect.value,
                        videoName = videoName.value,
                        subsName = subsName.value,
                        subOffsetMs = subOffsetMs.value,
                        controlsVisible = controlsVisible,
                        onStart = ::startVideo,
                        onExit = ::exitToSetup,
                        onTextureReady = { videoTextureView = it },
                        onOpenVideo = { pickVideo() },
                        onOpenSubtitles = { pickSubtitles() },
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

    // One-tap resync: the first subtitle starts right now.
    fun alignSubsToNow() {
        val first = cuesState.value.firstOrNull() ?: return
        val pos = clockState.value?.positionMs ?: return
        subOffsetMs.value = first.startMs - pos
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
            subOffsetMs.value = saved.subOffsetMs
            currentSubsUri?.let { subUri ->
                runCatching {
                    val raw = contentResolver.openInputStream(subUri)
                        ?.bufferedReader()?.use { it.readText() }
                    if (raw != null) cuesState.value = SrtParser.parse(raw)
                }
            }
            if (saved.positionMs > 0) player.seekTo(saved.positionMs)
        }
        player.playWhenReady = videoLoaded.value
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
                subOffsetMs = 0,
                positionMs = 0
            )
        entry.subsUri = currentSubsUri?.toString()
        entry.subsName = subsName.value
        entry.subOffsetMs = subOffsetMs.value
        entry.positionMs = if (videoLoaded.value) player.currentPosition else entry.positionMs
        Library.upsert(entry)
    }

    private fun startVideo() {
        player.playWhenReady = true
        clockState.value = playerClock
        videoLoaded.value = true
        hideSystemBars()
    }

    // Back out of the video to the setup screen.
    private fun exitToSetup() {
        persistLibraryState()
        player.pause()
        videoLoaded.value = false
        WindowCompat.getInsetsController(window, window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())
    }

    private val audioManager by lazy {
        getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    // AYN Thor gamepad -> video controls.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // B must never quit the app — leaving is Home's job. Swallow it
        // on the setup screen where Android would otherwise treat it as Back.
        if (keyCode == KeyEvent.KEYCODE_BUTTON_B && !videoLoaded.value) return true
        if (!videoLoaded.value) return super.onKeyDown(keyCode, event)
        val clock = clockState.value
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { clock?.seekBy(-10_000); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { clock?.seekBy(10_000); return true }
            KeyEvent.KEYCODE_DPAD_UP -> { volume(+1); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { volume(-1); return true }
            KeyEvent.KEYCODE_BUTTON_A -> { clock?.toggle(); return true }
            KeyEvent.KEYCODE_BUTTON_B -> { exitToSetup(); return true }
            KeyEvent.KEYCODE_BUTTON_X -> {
                controlsVisible.value = !controlsVisible.value
                return true
            }
            KeyEvent.KEYCODE_BUTTON_Y -> { alignSubsToNow(); return true }
            else -> return super.onKeyDown(keyCode, event)
        }
    }

    // Some controllers report the d-pad as joystick hat axes instead of keys.
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (!videoLoaded.value) return super.onGenericMotionEvent(event)
        if (event.source and InputDevice.SOURCE_CLASS_JOYSTICK != 0) {
            val x = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val y = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            val clock = clockState.value
            when {
                x < -0.5f -> { clock?.seekBy(-10_000); return true }
                x > 0.5f -> { clock?.seekBy(10_000); return true }
                y < -0.5f -> { volume(+1); return true }
                y > 0.5f -> { volume(-1); return true }
            }
        }
        return super.onGenericMotionEvent(event)
    }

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
                sentence = currentCueText(),
                source = "${videoName.value ?: "video"} · ${formatTime(clockState.value?.positionMs ?: 0)}",
                reading = match?.kana?.joinToString("・") ?: kataToHira(word.reading),
                meaning = match?.senses?.take(3)?.joinToString("; ") ?: "(no entry)"
            )
            val frame = videoTextureView?.bitmap
            AnkiExporter.export(this@MainActivity, card, frame)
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
        if (videoLoaded.value) hideSystemBars()
        showBottomScreen()
    }

    override fun onDestroy() {
        super.onDestroy()
        presentation?.dismiss()
        presentation = null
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

        presentation = DictionaryPresentation(this, secondary).also { it.show() }
    }
}

@Composable
fun VideoScreen(
    player: Player,
    clock: Clock,
    cues: List<SubtitleCue>,
    videoLoaded: Boolean,
    videoAspect: Float,
    videoName: String?,
    subsName: String?,
    subOffsetMs: Long,
    controlsVisible: MutableState<Boolean>,
    onStart: () -> Unit,
    onExit: () -> Unit,
    onTextureReady: (TextureView) -> Unit,
    onOpenVideo: () -> Unit,
    onOpenSubtitles: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier.fillMaxSize()
    ) {
        if (!videoLoaded) {
            // Setup: centered cards, pick both files at leisure, then Start.
            // Compact + scrollable: the Thor's landscape screens are short.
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
                Text("☾", fontSize = 40.sp, color = MaterialTheme.colorScheme.primary)
                Text("月読", fontSize = 28.sp, color = MaterialTheme.colorScheme.onBackground)
                FileCard(
                    title = "映像 · Video",
                    filename = videoName,
                    icon = { PlayIcon(Color.White) },
                    onClick = onOpenVideo,
                    highlight = videoName == null
                )
                FileCard(
                    title = "字幕 · Subtitles",
                    filename = subsName,
                    icon = { SubsIconLines(Color.White) },
                    onClick = onOpenSubtitles
                )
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
                // The subtitle, mirrored so your eyes stay on the video.
                current?.let { cue ->
                    SubtitleText(
                        text = cue.text,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(
                                bottom = if (controlsVisible.value) 100.dp else 28.dp
                            )
                    )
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
fun SubtitleText(text: String, modifier: Modifier = Modifier) {
    val outline = (0 until 16).map { i ->
        val angle = i * (Math.PI * 2.0 / 16)
        3.dp * kotlin.math.cos(angle).toFloat() to
            3.dp * kotlin.math.sin(angle).toFloat()
    }
    Box(modifier) {
        outline.forEach { (dx, dy) ->
            Text(
                text = text,
                fontSize = 26.sp,
                color = Color.Black,
                modifier = Modifier.offset(x = dx, y = dy)
            )
        }
        Text(text = text, fontSize = 26.sp, color = Color.White)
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

// Big tappable setup card: shows the picked file, or an invitation.
@Composable
fun FileCard(
    title: String,
    filename: String?,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    highlight: Boolean = false
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (highlight) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = Modifier
            .fillMaxWidth(0.85f)
            .clickable(onClick = onClick)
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

// Subtitle-file icon: three lines of text.
@Composable
fun SubsIconLines(color: Color) {
    Canvas(Modifier.size(width = 20.dp, height = 16.dp)) {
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
