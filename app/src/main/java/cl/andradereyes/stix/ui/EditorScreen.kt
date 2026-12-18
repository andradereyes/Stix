package cl.andradereyes.stix.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.drawable.AnimatedImageDrawable
import android.media.MediaPlayer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.rounded.CropRotate
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.DpOffset
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Hd
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cl.andradereyes.stix.EditorState
import cl.andradereyes.stix.SoundMode
import cl.andradereyes.stix.media.LoopMode
import cl.andradereyes.stix.media.Motion
import cl.andradereyes.stix.media.StickerRenderer
import cl.andradereyes.stix.media.Transform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    ed: EditorState,
    onAnimated: (Boolean) -> Unit,
    onRange: (Long, Long) -> Unit,
    onFrame: (Long) -> Unit,
    onPreparePlay: () -> Unit,
    onLoop: (LoopMode) -> Unit,
    onMotion: (Motion) -> Unit,
    onSoft: (Boolean) -> Unit,
    onZoom: (Long, Long) -> Unit,
    onTransform: (Transform) -> Unit,
    onSoundOff: () -> Unit,
    onSoundVideo: () -> Unit,
    onPickSound: () -> Unit,
    onSoundOffset: (Long) -> Unit,
    onClose: () -> Unit,
    onSave: (Transform) -> Unit,
) {
    val w = ed.source.width
    val h = ed.source.height
    val haptic = LocalHapticFeedback.current

    // Posición que se ve (con imán) y la "cruda" que siguen los dedos.
    var shown by remember(ed.source) { mutableStateOf(ed.transform) }
    var raw by remember(ed.source) { mutableStateOf(ed.transform) }
    var snap by remember { mutableStateOf<Snap?>(null) }

    // Historial para deshacer y rehacer.
    val history = remember(ed.source) { mutableStateListOf(ed.transform) }
    var index by remember(ed.source) { mutableIntStateOf(0) }
    fun commit(t: Transform) {
        if (history[index] == t) return
        while (history.size > index + 1) history.removeAt(history.size - 1)
        history.add(t)
        index = history.size - 1
        shown = t
        raw = t
        onTransform(t)
    }
    fun jump(to: Int) {
        index = to
        shown = history[to]
        raw = history[to]
        onTransform(history[to])
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    // Reproducción dentro del editor, con el sonido elegido.
    var playing by remember(ed.source) { mutableStateOf(false) }
    var frame by remember(ed.source) { mutableIntStateOf(0) }
    var soundMenu by remember { mutableStateOf(false) }
    var tray by remember(ed.source) { mutableStateOf<Tray?>(null) }
    // Segundo que se muestra arriba del lienzo al tocar o arrastrar la tira.
    var scrubS by remember { mutableStateOf<Float?>(null) }
    var lastScrubS by remember { mutableFloatStateOf(0f) }
    var scrubAt by remember { mutableLongStateOf(0L) }
    fun scrub(s: Float) {
        scrubS = s
        lastScrubS = s
        scrubAt = System.nanoTime()
    }
    LaunchedEffect(scrubAt) {
        if (scrubS == null) return@LaunchedEffect
        delay(SCRUB_LABEL_MS)
        scrubS = null
    }
    val frames = ed.playFrames
    val animatedMode = ed.animatedMode
    val range = ed.soundRange
    val player = rememberPlayer(ed.sound.file)
    val currentRange by rememberUpdatedState(range)

    fun playSound() {
        val r = currentRange ?: return
        player?.runCatching {
            seekTo(r.first, MediaPlayer.SEEK_CLOSEST)
            start()
        }
    }
    fun pauseSound() {
        player?.runCatching { if (isPlaying) pause() }
    }

    // Mientras se cargan, se reproducen los cuadros que ya están listos.
    val shownFrames: List<Bitmap>? = frames ?: ed.partialFrames.takeIf { it.isNotEmpty() }
    val currentFrames by rememberUpdatedState(shownFrames)
    val frameMs by rememberUpdatedState(ed.playFrameMs)
    LaunchedEffect(playing, frames, range, player) {
        frame = 0
        if (!playing) {
            pauseSound()
            return@LaunchedEffect
        }
        if (animatedMode) {
            var elapsed = 0L
            var started = false
            while (true) {
                val list = currentFrames
                if (list == null) {
                    delay(WAIT_FRAMES_MS)
                    continue
                }
                if (!started) {
                    started = true
                    playSound()
                }
                delay(frameMs)
                elapsed += frameMs
                if (range != null && elapsed >= range.second) pauseSound()
                if (frame + 1 >= list.size) {
                    frame = 0
                    elapsed = 0
                    playSound()
                } else {
                    frame++
                }
            }
        } else if (range != null) {
            playSound()
            delay(range.second)
            pauseSound()
            playing = false
        }
    }
    LaunchedEffect(playing, frames == null) {
        if (playing && frames == null && animatedMode) onPreparePlay()
    }
    val playing2 = playing && animatedMode && shownFrames != null
    val playheadMs: Long? = when {
        !playing2 -> null
        frames != null -> ed.playTimes.getOrNull(frame % frames.size)
        else -> ed.startMs + frame * ed.playFrameMs
    }
    if (!animatedMode && range == null && playing) playing = false
    val bitmap: Bitmap = if (playing2) shownFrames!![frame % shownFrames.size] else ed.preview

    // Si el sticker real ya está hecho, al reproducir se ve ese, tal cual quedará en WhatsApp.
    val realBytes = if (animatedMode && ed.realReady) ed.real?.bytes else null
    val realDrawable = rememberAnimated(realBytes)
    val showReal = playing && realDrawable != null
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(showReal, realDrawable) {
        if (!showReal) return@LaunchedEffect
        realDrawable.start()
        try {
            while (true) withFrameMillis { tick = it }
        } finally {
            realDrawable.stop()
        }
    }

    val topBar: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Cerrar") }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (ed.canAnimate) {
                    SingleChoiceSegmentedButtonRow {
                        SegmentedButton(
                            selected = ed.animated,
                            onClick = { onAnimated(true) },
                            shape = SegmentedButtonDefaults.itemShape(0, 2),
                            icon = {},
                        ) { Icon(Icons.Rounded.Movie, contentDescription = "Animado", modifier = Modifier.size(20.dp)) }
                        SegmentedButton(
                            selected = !ed.animated,
                            onClick = { onAnimated(false) },
                            shape = SegmentedButtonDefaults.itemShape(1, 2),
                            icon = {},
                        ) { Icon(Icons.Rounded.Image, contentDescription = "Fijo", modifier = Modifier.size(20.dp)) }
                    }
                }
            }
            Box {
                FilledIconButton(onClick = { onSave(shown) }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Check, contentDescription = "Listo")
                }
                // Puntito verde: el sticker final ya está hecho y se guarda al tiro.
                val ready by animateFloatAsState(
                    if (realBytes != null) 1f else 0f,
                    spring(dampingRatio = 0.45f, stiffness = 500f),
                    label = "ready",
                )
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(14.dp)
                        .graphicsLayer {
                            scaleX = ready
                            scaleY = ready
                        }
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .padding(2.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.tertiary),
                )
            }
        }
    }

    // Lienzo: un dedo mueve, dos dedos hacen zoom y giran, doble toque alterna ajustar/llenar.
    val canvas: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier, contentAlignment = Alignment.Center) {
            val c = MaterialTheme.colorScheme
            val guideColor = c.primary
            Box(
                Modifier
                    .padding(16.dp)
                    .widthIn(max = 560.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(28.dp))
                    .checkerboard(c.surfaceContainerHigh, c.surfaceContainerHighest)
                    .border(1.dp, c.outlineVariant, RoundedCornerShape(28.dp))
            ) {
                val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) }
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(ed.source) {
                            detectTapGestures(onDoubleTap = {
                                val fill = max(w, h).toFloat() / max(1, min(w, h))
                                val toFill = shown.scale < (1f + fill) / 2f
                                commit(shown.copy(scale = if (toFill) fill else 1f, offsetX = 0f, offsetY = 0f))
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            })
                        }
                        .pointerInput(ed.source) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var moved = false
                                var lastKey: Any? = null
                                do {
                                    val event = awaitPointerEvent()
                                    val zoom = event.calculateZoom()
                                    val rotation = event.calculateRotation()
                                    val pan = event.calculatePan()
                                    if (zoom != 1f || rotation != 0f || pan != Offset.Zero) {
                                        val side = size.width.toFloat()
                                        val centroid = event.calculateCentroid(useCurrent = false)
                                        val pivot = if (centroid == Offset.Unspecified) Offset(0.5f, 0.5f)
                                        else Offset(centroid.x / side, centroid.y / side)
                                        raw = Snapping.applyGesture(
                                            raw,
                                            Offset(pan.x / side, pan.y / side),
                                            zoom,
                                            rotation,
                                            pivot,
                                        )
                                        val s = Snapping.snap(raw, w, h)
                                        // Vibra un poquito cada vez que algo "engancha".
                                        if (s.any && s.key != lastKey) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        lastKey = if (s.any) s.key else null
                                        shown = s.t
                                        snap = s
                                        moved = true
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                } while (event.changes.any { it.pressed })
                                snap = null
                                if (moved) commit(shown)
                            }
                        }
                ) {
                    if (showReal && tick > 0L) {
                        realDrawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                        drawIntoCanvas { realDrawable.draw(it.nativeCanvas) }
                    } else {
                        val m = StickerRenderer.matrix(bitmap.width, bitmap.height, shown, size.width)
                        drawIntoCanvas { it.nativeCanvas.drawBitmap(bitmap, m, paint) }
                    }

                    // Guías del imán.
                    snap?.let { s ->
                        val stroke = 1.5.dp.toPx()
                        s.vGuides.forEach { x ->
                            val px = (x * size.width).coerceIn(stroke, size.width - stroke)
                            drawLine(guideColor, Offset(px, 0f), Offset(px, size.height), stroke)
                        }
                        s.hGuides.forEach { y ->
                            val py = (y * size.height).coerceIn(stroke, size.height - stroke)
                            drawLine(guideColor, Offset(0f, py), Offset(size.width, py), stroke)
                        }
                    }
                }

                // El segundo que se tocó o se está arrastrando en la tira.
                AnimatedVisibility(
                    visible = scrubS != null && snap == null,
                    enter = fadeIn(tween(120)),
                    exit = fadeOut(tween(250)),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
                ) {
                    Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.6f), contentColor = Color.White) {
                        Text(
                            fmt(lastScrubS),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }

                // Ángulo mientras giras (como en Canva).
                val angle = (((shown.rotation % 360f) + 360f) % 360f).roundToInt() % 360
                if (snap != null && angle != 0) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.6f),
                        contentColor = Color.White,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
                    ) {
                        Text(
                            "$angle°",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }

                // Encuadre, deshacer y rehacer: lo que cambia la imagen vive en el lienzo.
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.55f),
                    contentColor = Color.White,
                    modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
                ) {
                    Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        CapsuleButton(Icons.Rounded.CropRotate, "Encuadre", on = tray == Tray.FRAME) {
                            tray = if (tray == Tray.FRAME) null else Tray.FRAME
                        }
                        CapsuleButton(Icons.AutoMirrored.Rounded.Undo, "Deshacer", enabled = index > 0) { jump(index - 1) }
                        CapsuleButton(Icons.AutoMirrored.Rounded.Redo, "Rehacer", enabled = index < history.size - 1) {
                            jump(index + 1)
                        }
                    }
                }

                // Play / pausa para ver (y oír) cómo queda.
                if (animatedMode || range != null) {
                    // Parte al instante con los cuadros listos; lo que falta se ve cargando bajo la tira.
                    FilledIconButton(
                        onClick = { playing = !playing },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(13.dp).size(48.dp),
                    ) {
                        Icon(
                            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playing) "Pausa" else "Reproducir",
                        )
                    }
                }
            }
        }
    }

    // Tarjeta del tramo: lo que cambia el tiempo (y el sonido) vive aquí.
    val clipCard: @Composable () -> Unit = {
        val c = MaterialTheme.colorScheme
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = c.surfaceContainerLow,
            border = BorderStroke(1.dp, c.outlineVariant),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        ) {
            Column(Modifier.padding(horizontal = 6.dp, vertical = 14.dp)) {
                AnimatedVisibility(tray == Tray.FRAME) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        Tool(Icons.Rounded.FitScreen, "Ajustar") { commit(Transform(rotation = shown.rotation, flip = shown.flip)) }
                        Tool(Icons.Rounded.Crop, "Llenar") {
                            commit(shown.copy(scale = max(w, h).toFloat() / max(1, min(w, h)), offsetX = 0f, offsetY = 0f))
                        }
                        Tool(Icons.AutoMirrored.Rounded.RotateRight, "Girar") {
                            commit(shown.copy(rotation = (((shown.rotation / 90f).roundToInt() + 1) * 90 % 360).toFloat()))
                        }
                        Tool(Icons.Rounded.Flip, "Voltear") { commit(shown.copy(flip = !shown.flip)) }
                    }
                }

                val totalS = ed.source.durationMs / 1000f
                val actionsSound: @Composable RowScope.() -> Unit = {
                    SoundButton(
                        mode = ed.sound.mode,
                        hasVideoSound = ed.videoAudio != null,
                        expanded = soundMenu,
                        onExpand = { soundMenu = it },
                        onPick = { choice ->
                            soundMenu = false
                            playing = false
                            when (choice) {
                                SoundMode.NONE -> onSoundOff()
                                SoundMode.VIDEO -> onSoundVideo()
                                SoundMode.FILE -> onPickSound()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                if (animatedMode) {
                    val maxLen = StickerRenderer.maxClipMs(ed.loop) / 1000f
                    var range2 by remember(ed.source, ed.loop) {
                        mutableStateOf(ed.startMs / 1000f..ed.endMs / 1000f)
                    }
                    val clip = range2.endInclusive - range2.start
                    AnimatedVisibility(tray == Tray.MOTION) {
                        MotionRow(ed, (clip * 1000).toLong(), onMotion = {
                            playing = false
                            onMotion(it)
                        }, onSoft = {
                            playing = false
                            onSoft(it)
                        })
                    }
                    val limit = ed.maxMsFor(ed.motion) / 1000f
                    val cutFrom = min(range2.endInclusive, range2.start + limit)
                    fun commitRange() = onRange((range2.start * 1000).toLong(), (range2.endInclusive * 1000).toLong())

                    // Parte del video que se ve en la tira; los videos largos abren con zoom.
                    var view by remember(ed.source) {
                        val span = if (totalS > ZOOM_LONG_S) ZOOM_LONG_S else totalS
                        val mid = (range2.start + range2.endInclusive) / 2
                        val a = (mid - span / 2).coerceIn(0f, max(0f, totalS - span))
                        mutableStateOf(a..(a + span))
                    }
                    fun minSpan(len: Float) = min(totalS, max(ZOOM_MIN_S, len * 1.25f))
                    fun follow(r: ClosedFloatingPointRange<Float>) {
                        var span = max(view.endInclusive - view.start, minSpan(r.endInclusive - r.start))
                        span = min(span, totalS)
                        var a = view.start
                        if (r.start < a) a = r.start
                        if (r.endInclusive > a + span) a = r.endInclusive - span
                        a = a.coerceIn(0f, max(0f, totalS - span))
                        if (a != view.start || a + span != view.endInclusive) view = a..(a + span)
                    }
                    LaunchedEffect(range2) { follow(range2) }
                    LaunchedEffect(view) { onZoom((view.start * 1000).toLong(), (view.endInclusive * 1000).toLong()) }
                    val v0 = view.start
                    val span = (view.endInclusive - view.start).coerceAtLeast(0.01f)
                    fun vf(s: Float) = (s - v0) / span
                    val zoomed = span < totalS - 0.05f
                    AnimatedVisibility(zoomed) {
                        ZoomMap(
                            viewFrom = v0 / totalS,
                            viewTo = view.endInclusive / totalS,
                            start = range2.start / totalS,
                            end = range2.endInclusive / totalS,
                        )
                    }
                    Filmstrip(
                        ed.filmstrip,
                        start = vf(range2.start),
                        end = vf(range2.endInclusive),
                        loaded = if (ed.loadingPlayback) ed.playProgress else null,
                        zoomLayer = ed.zoomWindow?.takeIf { ed.zoomStrip.isNotEmpty() }?.let { (a, b) ->
                            StripLayer(ed.zoomStrip, a / 1000f / totalS, b / 1000f / totalS)
                        },
                        viewFrom = v0 / totalS,
                        viewTo = view.endInclusive / totalS,
                        // Tocar o arrastrar la tira deja la selección centrada donde está el dedo.
                        onSeek = { f, final ->
                            playing = false
                            val w = view.endInclusive - view.start
                            if (!final && w < totalS) {
                                // Con el dedo en un borde, la vista avanza de a poco hacia ese lado.
                                val push = when {
                                    f > 0.92f -> w * 0.015f
                                    f < 0.08f -> -w * 0.015f
                                    else -> 0f
                                }
                                if (push != 0f) {
                                    val a = (view.start + push).coerceIn(0f, max(0f, totalS - w))
                                    view = a..(a + w)
                                }
                            }
                            val at = view.start + f * w
                            var s = (at - clip / 2).coerceIn(0f, max(0f, totalS - clip))
                            if (!final && clip <= w) s = s.coerceIn(view.start, view.endInclusive - clip)
                            range2 = s..(s + clip)
                            follow(range2)
                            if (final) commitRange()
                            onFrame((s * 1000).toLong())
                            scrub(s)
                        },
                        onDragEnd = { commitRange() },
                        onPinch = { z ->
                            val mid = (range2.start + range2.endInclusive) / 2
                            val ns = ((view.endInclusive - view.start) / z).coerceIn(minSpan(clip), totalS)
                            val a = (mid - ns / 2).coerceIn(0f, max(0f, totalS - ns))
                            view = a..(a + ns)
                        },
                        cutFrom = vf(cutFrom),
                        marker = playheadMs?.let { vf(it / 1000f) },
                    )
                    if (ed.sound.mode == SoundMode.VIDEO) {
                        Wave(
                            ed.sound.envelope,
                            start = range2.start / totalS,
                            end = range2.endInclusive / totalS,
                            viewFrom = v0 / totalS,
                            viewTo = view.endInclusive / totalS,
                        )
                    }
                    RangeSlider(
                        value = range2,
                        onValueChange = { r ->
                            range2 = if (r.endInclusive - r.start <= maxLen) r
                            else if (r.start != range2.start) r.start..(r.start + maxLen)
                            else (r.endInclusive - maxLen)..r.endInclusive
                            playing = false
                        },
                        onValueChangeFinished = {
                            onRange((range2.start * 1000).toLong(), (range2.endInclusive * 1000).toLong())
                        },
                        valueRange = view,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    HandleLabels(
                        start = vf(range2.start).coerceIn(0f, 1f),
                        end = vf(range2.endInclusive).coerceIn(0f, 1f),
                        startText = fmt(range2.start),
                        endText = fmt(range2.endInclusive),
                    )
                    val loopFactor = if (ed.loop == LoopMode.BOOMERANG) 2 else 1
                    LengthLabel(
                        len = min(clip, limit) * loopFactor,
                        max = limit * loopFactor,
                        capped = clip > limit + 0.05f,
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LoopButton(ed.loop, Modifier.weight(1f)) {
                            playing = false
                            onLoop(LoopMode.entries[(ed.loop.ordinal + 1) % LoopMode.entries.size])
                        }
                        actionsSound()
                        MotionButton(ed, open = tray == Tray.MOTION, modifier = Modifier.weight(1f)) {
                            tray = if (tray == Tray.MOTION) null else Tray.MOTION
                        }
                    }
                } else {
                    if (ed.canAnimate) {
                        var pos by remember(ed.source) { mutableFloatStateOf(ed.previewMs / 1000f) }
                        Filmstrip(ed.filmstrip, marker = pos / totalS)
                        if (ed.sound.mode == SoundMode.VIDEO) {
                            val len = (range?.second ?: 0L) / 1000f
                            Wave(ed.sound.envelope, start = pos / totalS, end = min(1f, (pos + len) / totalS))
                        }
                        Slider(
                            value = pos,
                            onValueChange = {
                                pos = it
                                playing = false
                            },
                            onValueChangeFinished = { onFrame((pos * 1000).toLong()) },
                            valueRange = 0f..totalS,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                        HandleLabels(start = pos / totalS, end = null, startText = fmt(pos), endText = null)
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Row(Modifier.fillMaxWidth(0.34f)) { actionsSound() }
                    }
                }

                // Audio aparte: se arrastra la onda para elegir qué parte suena.
                if (ed.sound.mode == SoundMode.FILE && range != null && ed.sound.durationMs > 0) {
                    val total = ed.sound.durationMs.toFloat()
                    Wave(
                        ed.sound.envelope,
                        start = range.first / total,
                        end = (range.first + range.second) / total,
                        tall = true,
                        onDrag = { fraction ->
                            playing = false
                            onSoundOffset((ed.sound.offsetMs + fraction * total).toLong())
                        },
                    )
                    TimeLabels(
                        left = "${fmt(range.first / 1000f)} – ${fmt((range.first + range.second) / 1000f)}",
                        right = fmt(total / 1000f),
                    )
                }
            }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding()) {
            val wide = maxWidth > maxHeight && maxWidth >= 600.dp
            if (wide) {
                // Horizontal o tablet: lienzo a la izquierda, controles a la derecha.
                Row(Modifier.fillMaxSize()) {
                    canvas(Modifier.weight(1f).fillMaxHeight())
                    Column(
                        Modifier
                            .widthIn(min = 340.dp, max = 460.dp)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        topBar()
                        clipCard()
                        Spacer(Modifier.height(16.dp))
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    topBar()
                    canvas(Modifier.weight(1f).fillMaxWidth())
                    clipCard()
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

/** Reproductor del sonido elegido; se libera al cambiar de archivo o salir del editor. */
@Composable
private fun rememberPlayer(file: File?): MediaPlayer? {
    val player = remember(file) {
        file?.let { f -> runCatching { MediaPlayer().apply { setDataSource(f.path); prepare() } }.getOrNull() }
    }
    DisposableEffect(player) { onDispose { player?.release() } }
    return player
}

private enum class Tray { FRAME, MOTION }

private const val WAIT_FRAMES_MS = 30L
private const val SCRUB_LABEL_MS = 1_100L

@Composable
private fun CapsuleButton(
    icon: ImageVector,
    label: String,
    on: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (on) c.primary else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (on) c.onPrimary else Color.White.copy(alpha = if (enabled) 1f else 0.35f),
            modifier = Modifier.size(20.dp),
        )
    }
}

/** Botón de la fila de acciones: alto fijo, mismo ancho que sus vecinos. */
@Composable
private fun ActionButton(
    modifier: Modifier,
    container: Color,
    content: Color,
    border: Color? = null,
    onClick: () -> Unit,
    body: @Composable RowScope.() -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .height(44.dp)
            .clip(shape)
            .background(container)
            .then(if (border != null) Modifier.border(1.5.dp, border, shape) else Modifier)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides content) { body() }
    }
}

@Composable
private fun LoopButton(loop: LoopMode, modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val active = loop != LoopMode.NORMAL
    val (icon, label) = when (loop) {
        LoopMode.NORMAL -> Icons.AutoMirrored.Rounded.ArrowForward to "Normal"
        LoopMode.BOOMERANG -> Icons.Rounded.SwapHoriz to "Bumerán"
        LoopMode.CROSSFADE -> Icons.Rounded.Gradient to "Fundido"
    }
    ActionButton(
        modifier,
        container = if (active) c.primary else c.surfaceContainerHigh,
        content = if (active) c.onPrimary else c.onSurfaceVariant,
        onClick = onClick,
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
    }
}

/** Sonido: al tocarlo se abre un cuadro justo encima con las tres opciones. */
@Composable
private fun SoundButton(
    mode: SoundMode,
    hasVideoSound: Boolean,
    expanded: Boolean,
    onExpand: (Boolean) -> Unit,
    onPick: (SoundMode) -> Unit,
    modifier: Modifier,
) {
    val c = MaterialTheme.colorScheme
    val on = mode != SoundMode.NONE
    Box(modifier) {
        ActionButton(
            Modifier.fillMaxWidth(),
            container = if (on) c.tertiary else c.surfaceContainerHigh,
            content = if (on) c.onTertiary else c.onSurfaceVariant,
            border = if (expanded && !on) c.primary else null,
            onClick = { onExpand(!expanded) },
        ) {
            Icon(
                when (mode) {
                    SoundMode.NONE -> Icons.AutoMirrored.Rounded.VolumeOff
                    SoundMode.VIDEO -> Icons.Rounded.MusicNote
                    SoundMode.FILE -> Icons.Rounded.LibraryMusic
                },
                contentDescription = "Sonido",
                modifier = Modifier.size(20.dp),
            )
            when (mode) {
                SoundMode.NONE -> Unit
                SoundMode.VIDEO -> ActionText("Video")
                SoundMode.FILE -> ActionText("Audio")
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpand(false) },
            shape = RoundedCornerShape(18.dp),
            containerColor = c.surfaceContainerHigh,
            offset = DpOffset(0.dp, 6.dp),
        ) {
            SoundItem(Icons.AutoMirrored.Rounded.VolumeOff, "Sin sonido", mode == SoundMode.NONE) { onPick(SoundMode.NONE) }
            SoundItem(Icons.Rounded.Movie, "Del video", mode == SoundMode.VIDEO, enabled = hasVideoSound) {
                onPick(SoundMode.VIDEO)
            }
            SoundItem(Icons.Rounded.LibraryMusic, "Elegir audio", mode == SoundMode.FILE) { onPick(SoundMode.FILE) }
        }
    }
}

@Composable
private fun SoundItem(icon: ImageVector, label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    DropdownMenuItem(
        text = { Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
        onClick = onClick,
        enabled = enabled,
        leadingIcon = { Icon(icon, contentDescription = null, tint = if (selected) c.primary else c.onSurfaceVariant) },
        trailingIcon = if (selected) {
            { Icon(Icons.Rounded.Check, contentDescription = null, tint = c.primary) }
        } else {
            null
        },
        modifier = Modifier
            .padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) c.primary.copy(alpha = 0.14f) else Color.Transparent),
    )
}

/** Modo de movimiento: «Auto» con chispa, o el modo que elegiste en azul. Abre la fila de modos. */
@Composable
private fun MotionButton(ed: EditorState, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val manual = ed.chosenMotion
    val accent = if (manual != null) c.primary else c.tertiary
    ActionButton(
        modifier,
        container = accent.copy(alpha = if (open) 0.24f else 0.14f),
        content = accent,
        border = accent.copy(alpha = if (open) 1f else 0.45f),
        onClick = onClick,
    ) {
        if (manual == null) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = "Automático", modifier = Modifier.size(18.dp))
            ActionText("Auto")
        } else {
            Icon(motionIcon(manual), contentDescription = motionName(manual), modifier = Modifier.size(18.dp))
            ActionText(fmt(ed.maxMsFor(manual) / 1000f))
        }
    }
}

@Composable
private fun ActionText(text: String) {
    Spacer(Modifier.width(6.dp))
    Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
}

/** Inicio y fin del tramo, cada uno justo debajo de su manija; no se salen ni se pisan. */
@Composable
private fun HandleLabels(start: Float, end: Float?, startText: String, endText: String?) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.labelMedium
    Layout(
        content = {
            Text(startText, style = style, color = color)
            if (endText != null) Text(endText, style = style, color = color)
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
        val width = constraints.maxWidth
        // El riel del deslizador empieza y termina a medio botón del borde.
        val inset = 10.dp.roundToPx()
        val track = (width - inset * 2).coerceAtLeast(1)
        fun centerAt(f: Float) = inset + (track * f).roundToInt()
        val a = placeables[0]
        var ax = (centerAt(start) - a.width / 2).coerceIn(0, (width - a.width).coerceAtLeast(0))
        val b = placeables.getOrNull(1)
        var bx = 0
        if (b != null && end != null) {
            bx = (centerAt(end) - b.width / 2).coerceIn(0, (width - b.width).coerceAtLeast(0))
            val gap = 6.dp.roundToPx()
            val overlap = ax + a.width + gap - bx
            if (overlap > 0) {
                ax = (ax - overlap / 2).coerceAtLeast(0)
                bx = (ax + a.width + gap).coerceAtMost((width - b.width).coerceAtLeast(0))
            }
        }
        val height = placeables.maxOf { it.height }
        layout(width, height) {
            a.place(ax, 0)
            b?.place(bx, 0)
        }
    }
}

/** Largo del sticker al centro: «7.8 s de 10 s»; en madera si el modo acorta el tramo. */
@Composable
private fun LengthLabel(len: Float, max: Float, capped: Boolean) {
    val c = MaterialTheme.colorScheme
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = if (capped) c.secondary else c.onSurface)) {
                append(fmt(len))
            }
            withStyle(SpanStyle(color = c.onSurfaceVariant)) { append(" de ${fmt(max)}") }
        },
        style = MaterialTheme.typography.labelLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    )
}

@Composable
private fun Tool(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(icon, contentDescription = label)
    }
}

/** Miniaturas que cubren el tramo [from, to] del video (fracciones del total). */
private class StripLayer(val thumbs: List<Bitmap>, val from: Float, val to: Float)

/**
 * Miniaturas del video; oscurece lo que queda fuera del tramo elegido o marca el fotograma.
 * Con zoom muestra solo [viewFrom, viewTo] del video; las demás posiciones son fracciones
 * de lo que se ve. Tocar o arrastrar entrega dónde está el dedo; dos dedos cambian el zoom.
 */
private const val ZOOM_LONG_S = 30f
private const val ZOOM_MIN_S = 12f

@Composable
private fun Filmstrip(
    thumbs: List<Bitmap>,
    start: Float = 0f,
    end: Float = 1f,
    cutFrom: Float = end,
    marker: Float? = null,
    /** Cuánto de la vista previa ya está listo (0..1), o null si no se está cargando. */
    loaded: Float? = null,
    zoomLayer: StripLayer? = null,
    viewFrom: Float = 0f,
    viewTo: Float = 1f,
    onSeek: ((Float, Boolean) -> Unit)? = null,
    onDragEnd: (() -> Unit)? = null,
    onPinch: ((Float) -> Unit)? = null,
) {
    val accent = MaterialTheme.colorScheme.primary
    val cutColor = MaterialTheme.colorScheme.error
    val loadColor = MaterialTheme.colorScheme.tertiary
    val empty = MaterialTheme.colorScheme.surfaceContainerHigh
    val cut = end - cutFrom > 0.004f
    val selecting = start > 0.001f || end < 0.999f
    val seek by rememberUpdatedState(onSeek)
    val dragEnd by rememberUpdatedState(onDragEnd)
    val pinch by rememberUpdatedState(onPinch)
    val haptic = LocalHapticFeedback.current
    val base = remember(thumbs) { thumbs.map { it.asImageBitmap() } }
    val zoomThumbs = zoomLayer?.thumbs
    val zoomImages = remember(zoomThumbs) { zoomThumbs?.map { it.asImageBitmap() }.orEmpty() }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .height(48.dp)
            .then(
                if (onSeek == null) {
                    Modifier
                } else {
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val w = size.width.toFloat()
                            fun at(x: Float) = (x / w).coerceIn(0f, 1f)
                            // 0: todavía no se sabe, 1: arrastre, 2: zoom con dos dedos
                            var mode = 0
                            while (true) {
                                val ev = awaitPointerEvent()
                                val pressed = ev.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                if (pressed.size >= 2 && pinch != null) {
                                    mode = 2
                                    val z = ev.calculateZoom()
                                    if (z != 1f) pinch?.invoke(z)
                                    ev.changes.forEach { it.consume() }
                                } else if (mode == 0) {
                                    val c = pressed[0]
                                    if (kotlin.math.abs(c.position.x - down.position.x) > viewConfiguration.touchSlop) {
                                        mode = 1
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        seek?.invoke(at(down.position.x), false)
                                        seek?.invoke(at(c.position.x), false)
                                        c.consume()
                                    }
                                } else if (mode == 1) {
                                    val c = pressed[0]
                                    if (c.positionChanged()) seek?.invoke(at(c.position.x), false)
                                    c.consume()
                                }
                            }
                            when (mode) {
                                0 -> {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    seek?.invoke(at(down.position.x), true)
                                }
                                1 -> dragEnd?.invoke()
                            }
                        }
                    }
                }
            )
            .clip(RoundedCornerShape(14.dp))
            .drawWithContent {
                val span = (viewTo - viewFrom).coerceAtLeast(1e-4f)
                fun drawLayer(images: List<androidx.compose.ui.graphics.ImageBitmap>, from: Float, to: Float) {
                    if (images.isEmpty()) return
                    val cell = (to - from) / images.size
                    images.forEachIndexed { i, img ->
                        val l = ((from + cell * i - viewFrom) / span * size.width)
                        val r = ((from + cell * (i + 1) - viewFrom) / span * size.width)
                        if (r < 0f || l > size.width) return@forEachIndexed
                        val cw = r - l
                        // Recorte centrado para llenar la celda sin deformar.
                        val cellRatio = cw / size.height
                        val imgRatio = img.width.toFloat() / img.height
                        val (sw, sh) = if (imgRatio > cellRatio) {
                            (img.height * cellRatio).toInt().coerceAtLeast(1) to img.height
                        } else {
                            img.width to (img.width / cellRatio).toInt().coerceAtLeast(1)
                        }
                        drawImage(
                            img,
                            srcOffset = androidx.compose.ui.unit.IntOffset((img.width - sw) / 2, (img.height - sh) / 2),
                            srcSize = androidx.compose.ui.unit.IntSize(sw, sh),
                            dstOffset = androidx.compose.ui.unit.IntOffset(l.roundToInt(), 0),
                            dstSize = androidx.compose.ui.unit.IntSize((r.roundToInt() - l.roundToInt()).coerceAtLeast(1), size.height.roundToInt()),
                        )
                    }
                }
                drawRect(empty)
                drawLayer(base, 0f, 1f)
                if (zoomLayer != null) drawLayer(zoomImages, zoomLayer.from, zoomLayer.to)
                drawContent()
                val dim = Color.Black.copy(alpha = 0.55f)
                val s = start.coerceIn(0f, 1f)
                val e = end.coerceIn(0f, 1f)
                drawRect(dim, Offset.Zero, Size(size.width * s, size.height))
                drawRect(dim, Offset(size.width * e, 0f), Size(size.width * (1f - e), size.height))
                if (selecting) {
                    // Marco de la selección, para que se vea qué parte se puede arrastrar.
                    val stroke = 3.dp.toPx()
                    drawRoundRect(
                        accent,
                        topLeft = Offset(size.width * start + stroke / 2, stroke / 2),
                        size = Size(size.width * (end - start) - stroke, size.height - stroke),
                        cornerRadius = CornerRadius(12.dp.toPx()),
                        style = Stroke(stroke),
                    )
                }
                if (loaded != null) {
                    // Hasta dónde ya se puede reproducir.
                    val from = size.width * start
                    val to = from + size.width * (cutFrom - start) * loaded.coerceIn(0f, 1f)
                    val h = 3.dp.toPx()
                    drawRect(loadColor, Offset(from, size.height - h), Size(to - from, h))
                }
                if (cut) {
                    // Lo que el modo elegido deja fuera: rayado.
                    val left = size.width * cutFrom
                    val right = size.width * end
                    drawRect(Color.Black.copy(alpha = 0.35f), Offset(left, 0f), Size(right - left, size.height))
                    clipRect(left, 0f, right, size.height) {
                        val step = 9.dp.toPx()
                        var x = left - size.height
                        while (x < right) {
                            drawLine(
                                cutColor.copy(alpha = 0.75f),
                                Offset(x, size.height),
                                Offset(x + size.height, 0f),
                                2.dp.toPx(),
                            )
                            x += step
                        }
                    }
                    drawLine(cutColor, Offset(left, 0f), Offset(left, size.height), 2.dp.toPx())
                }
                if (marker != null && marker in 0f..1f) {
                    val x = (size.width * marker).coerceIn(2.dp.toPx(), size.width - 2.dp.toPx())
                    drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 5.dp.toPx())
                    drawLine(accent, Offset(x, 0f), Offset(x, size.height), 3.dp.toPx())
                }
            }
    ) {
        if (thumbs.isEmpty()) Box(Modifier.fillMaxSize().shimmer())
        if (cut) {
            val l = cutFrom.coerceIn(0f, 1f)
            val r = end.coerceIn(l, 1f)
            if (r - l > 0.01f) {
                Row(Modifier.fillMaxSize()) {
                    if (l > 0f) Spacer(Modifier.weight(l))
                    Box(Modifier.weight(r - l).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    if (r < 1f) Spacer(Modifier.weight(1f - r))
                }
            }
        }
    }
}

/** Con zoom: dónde está lo que se ve (gris) y la selección (azul) dentro del video entero. */
@Composable
private fun ZoomMap(viewFrom: Float, viewTo: Float, start: Float, end: Float) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val win = MaterialTheme.colorScheme.onSurfaceVariant
    val sel = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 8.dp).height(8.dp)) {
        val h = 4.dp.toPx()
        val y = (size.height - h) / 2
        drawRoundRect(track, Offset(0f, y), Size(size.width, h), CornerRadius(h / 2))
        drawRoundRect(
            win.copy(alpha = 0.7f),
            Offset(size.width * viewFrom, 0f),
            Size(size.width * (viewTo - viewFrom), size.height),
            CornerRadius(size.height / 2),
        )
        drawRoundRect(sel, Offset(size.width * start, y), Size((size.width * (end - start)).coerceAtLeast(h), h), CornerRadius(h / 2))
    }
}
/**
 * Forma de onda del sonido; lo que queda fuera de [start, end] se apaga.
 * Con [onDrag], arrastrar mueve el tramo (entrega cuánto se movió, como fracción del total).
 */
@Composable
private fun Wave(
    envelope: FloatArray?,
    start: Float,
    end: Float,
    tall: Boolean = false,
    viewFrom: Float = 0f,
    viewTo: Float = 1f,
    onDrag: ((Float) -> Unit)? = null,
) {
    val on = MaterialTheme.colorScheme.tertiary
    val off = MaterialTheme.colorScheme.outlineVariant
    val drag by rememberUpdatedState(onDrag)
    var width by remember { mutableFloatStateOf(1f) }
    Canvas(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .padding(top = 6.dp)
            .height(if (tall) 44.dp else 22.dp)
            .then(
                if (onDrag == null) Modifier
                else Modifier.pointerInput(Unit) {
                    detectHorizontalDragGestures { change, amount ->
                        change.consume()
                        drag?.invoke(amount / width)
                    }
                }
            )
    ) {
        width = size.width
        val env = envelope
        if (env == null || env.isEmpty()) {
            drawRoundRect(off, cornerRadius = CornerRadius(4.dp.toPx()))
            return@Canvas
        }
        // Con zoom solo se dibujan las barras del tramo visible.
        val i0 = (viewFrom * env.size).toInt().coerceIn(0, env.size - 1)
        val i1 = kotlin.math.ceil(viewTo * env.size).toInt().coerceIn(i0 + 1, env.size)
        val count = i1 - i0
        val gap = 2.dp.toPx()
        val bar = (size.width - gap * (count - 1)) / count
        for (i in i0 until i1) {
            val v = env[i]
            val x = (i - i0) * (bar + gap)
            val mid = (i + 0.5f) / env.size
            val hgt = max(size.height * 0.12f, size.height * v)
            drawRoundRect(
                if (mid in start..end) on else off,
                topLeft = Offset(x, (size.height - hgt) / 2),
                size = Size(bar, hgt),
                cornerRadius = CornerRadius(bar / 2),
            )
        }
    }
}

@Composable
private fun TimeLabels(left: String, right: String, rightColor: Color? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text(left, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Text(
            right,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = rightColor ?: Color.Unspecified,
        )
    }
}

/** Largo, equilibrado o fluido: la chispa marca el que eligió la app, el azul el que elegiste tú. */
@Composable
private fun MotionRow(ed: EditorState, lenMs: Long, onMotion: (Motion) -> Unit, onSoft: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    val measured = ed.plan != null
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Motion.entries.forEach { m ->
            val manual = ed.chosenMotion == m
            val auto = measured && ed.chosenMotion == null && ed.autoMotion == m
            val maxMs = ed.maxMsFor(m)
            val cuts = measured && maxMs < lenMs - 50
            val accent = when {
                manual -> c.primary
                auto -> c.tertiary
                else -> null
            }
            val shape = RoundedCornerShape(14.dp)
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(shape)
                        .background(accent?.copy(alpha = 0.14f) ?: c.surfaceContainerHigh)
                        .then(if (accent != null) Modifier.border(1.5.dp, accent, shape) else Modifier)
                        .clickable(enabled = measured) { onMotion(m) }
                        .alpha(if (measured) 1f else 0.45f),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        motionIcon(m),
                        contentDescription = motionName(m),
                        tint = accent ?: c.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    if (measured) {
                        Spacer(Modifier.width(6.dp))
                        if (cuts && accent == null) {
                            Icon(
                                Icons.Rounded.ContentCut,
                                contentDescription = null,
                                tint = c.error,
                                modifier = Modifier.size(15.dp),
                            )
                        } else {
                            Text(
                                fmt(maxMs / 1000f),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (accent != null) c.onSurface else c.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (auto) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 4.dp, y = (-6).dp)
                            .size(17.dp)
                            .clip(CircleShape)
                            .background(c.tertiary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = "Automático", tint = c.onTertiary, modifier = Modifier.size(11.dp))
                    }
                }
            }
        }
    }
    // Nítido o suave: suave pesa menos y deja más segundos en cada modo.
    Row(
        Modifier
            .align(Alignment.CenterHorizontally)
            .padding(top = 10.dp)
            .clip(CircleShape)
            .background(c.surfaceContainerHigh)
            .padding(3.dp),
    ) {
        listOf(false to Icons.Rounded.Hd, true to Icons.Rounded.BlurOn).forEach { (soft, icon) ->
            val on = ed.soft == soft
            Box(
                Modifier
                    .size(width = 48.dp, height = 30.dp)
                    .clip(CircleShape)
                    .background(if (on) c.surfaceContainerHighest else Color.Transparent)
                    .clickable(enabled = !on) { onSoft(soft) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    icon,
                    contentDescription = if (soft) "Suave" else "Nítido",
                    tint = if (on) c.onSurface else c.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
    }
}

private fun motionIcon(m: Motion) = when (m) {
    Motion.LONG -> Icons.Rounded.Schedule
    Motion.BALANCED -> Icons.Rounded.Waves
    Motion.FLUID -> Icons.Rounded.Animation
}

private fun motionName(m: Motion) = when (m) {
    Motion.LONG -> "Largo"
    Motion.BALANCED -> "Equilibrado"
    Motion.FLUID -> "Fluido"
}

/** Decodifica el sticker real (WebP animado) para mostrarlo en el lienzo. */
@Composable
private fun rememberAnimated(bytes: ByteArray?): AnimatedImageDrawable? {
    var drawable by remember(bytes) { mutableStateOf<AnimatedImageDrawable?>(null) }
    LaunchedEffect(bytes) {
        drawable = bytes?.let { b ->
            withContext(Dispatchers.Default) {
                runCatching {
                    ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(b))) as? AnimatedImageDrawable
                }.getOrNull()
            }
        }
    }
    return drawable
}

private fun fmt(seconds: Float) = String.format(Locale.ROOT, "%.1f s", seconds)
