package cl.andradereyes.stix.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.drawable.AnimatedImageDrawable
import android.media.MediaPlayer
import androidx.compose.animation.core.animateFloatAsState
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
    var shown by remember(ed.source) { mutableStateOf(Transform()) }
    var raw by remember(ed.source) { mutableStateOf(Transform()) }
    var snap by remember { mutableStateOf<Snap?>(null) }

    // Historial para deshacer y rehacer.
    val history = remember(ed.source) { mutableStateListOf(Transform()) }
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
    var soundSheet by remember { mutableStateOf(false) }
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

    LaunchedEffect(playing, frames, range, player) {
        frame = 0
        if (!playing) {
            pauseSound()
            return@LaunchedEffect
        }
        if (animatedMode && frames != null) {
            var elapsed = 0L
            playSound()
            while (true) {
                delay(ed.playFrameMs)
                elapsed += ed.playFrameMs
                if (range != null && elapsed >= range.second) pauseSound()
                frame = (frame + 1) % frames.size
                if (frame == 0) {
                    elapsed = 0
                    playSound()
                }
            }
        } else if (!animatedMode && range != null) {
            playSound()
            delay(range.second)
            pauseSound()
            playing = false
        }
    }
    LaunchedEffect(playing, frames == null) {
        if (playing && frames == null && animatedMode) onPreparePlay()
    }
    val playheadMs: Long? = if (playing && frames != null && animatedMode) ed.playTimes.getOrNull(frame % frames.size) else null
    if (!animatedMode && range == null && playing) playing = false
    val bitmap: Bitmap = if (playing && frames != null && animatedMode) frames[frame % frames.size] else ed.preview

    // Si el sticker real ya está hecho, al reproducir se ve ese, tal cual quedará en WhatsApp.
    val realBytes = if (animatedMode && ed.realReady) ed.real?.bytes else null
    val realDrawable = rememberAnimated(realBytes)
    val showReal = playing && realDrawable != null
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(showReal, realDrawable) {
        if (!showReal || realDrawable == null) return@LaunchedEffect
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
            FilledIconButton(onClick = { onSave(shown) }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Check, contentDescription = "Listo")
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
                    if (showReal && realDrawable != null && tick > 0L) {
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

                if (realBytes != null && snap == null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary,
                        modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                    ) {
                        Row(
                            Modifier.padding(start = 8.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Verified, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Real", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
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

                // Play / pausa para ver (y oír) cómo queda.
                if (animatedMode || range != null) {
                    // Mientras se prepara la vista previa, un anillo se va llenando alrededor del play.
                    val preparing = animatedMode && frames == null
                    val progress by animateFloatAsState(
                        if (preparing) ed.playProgress else 1f,
                        tween(250),
                        label = "ring",
                    )
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(10.dp).size(54.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (preparing) {
                            CircularProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxSize(),
                                strokeWidth = 3.dp,
                                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                                strokeCap = StrokeCap.Round,
                                gapSize = 0.dp,
                            )
                        }
                        FilledIconButton(
                            onClick = { playing = !playing },
                            modifier = Modifier.size(if (preparing) 42.dp else 48.dp),
                            colors = if (preparing) {
                                IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                IconButtonDefaults.filledIconButtonColors()
                            },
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
    }

    val tools: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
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
            Tool(Icons.AutoMirrored.Rounded.Undo, "Deshacer", enabled = index > 0) { jump(index - 1) }
            Tool(Icons.AutoMirrored.Rounded.Redo, "Rehacer", enabled = index < history.size - 1) { jump(index + 1) }
        }
    }

    // Tiempo: bucle + sonido + tira de fotogramas + rango (animado) o fotograma elegido (fijo).
    val timeline: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                if (animatedMode) {
                    LoopChip(Icons.AutoMirrored.Rounded.ArrowForward, "Normal", ed.loop == LoopMode.NORMAL) {
                        onLoop(LoopMode.NORMAL)
                    }
                    LoopChip(Icons.Rounded.SwapHoriz, "Bumerán", ed.loop == LoopMode.BOOMERANG) {
                        onLoop(LoopMode.BOOMERANG)
                    }
                    LoopChip(Icons.Rounded.Gradient, "Fundido", ed.loop == LoopMode.CROSSFADE) {
                        onLoop(LoopMode.CROSSFADE)
                    }
                }
                SoundChip(ed.sound.mode) { soundSheet = true }
            }

            if (ed.canAnimate) {
                val totalS = ed.source.durationMs / 1000f
                if (ed.animated) {
                    val maxLen = StickerRenderer.maxClipMs(ed.loop) / 1000f
                    var range2 by remember(ed.source, ed.loop) {
                        mutableStateOf(ed.startMs / 1000f..ed.endMs / 1000f)
                    }
                    val clip = range2.endInclusive - range2.start
                    MotionRow(ed, (clip * 1000).toLong(), onMotion = {
                        playing = false
                        onMotion(it)
                    })
                    val limit = ed.maxMsFor(ed.motion) / 1000f
                    val cutFrom = min(range2.endInclusive, range2.start + limit)
                    Filmstrip(
                        ed.filmstrip,
                        start = range2.start / totalS,
                        end = range2.endInclusive / totalS,
                        cutFrom = cutFrom / totalS,
                        marker = playheadMs?.let { it / 1000f / totalS },
                    )
                    if (ed.sound.mode == SoundMode.VIDEO) {
                        Wave(ed.sound.envelope, start = range2.start / totalS, end = range2.endInclusive / totalS)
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
                        valueRange = 0f..totalS,
                    )
                    val loopFactor = if (ed.loop == LoopMode.BOOMERANG) 2 else 1
                    TimeLabels(
                        left = playheadMs?.let { "▶ ${fmt(it / 1000f)}" }
                            ?: "${fmt(range2.start)} – ${fmt(range2.endInclusive)}",
                        right = "${fmt(min(clip, limit) * loopFactor)} / ${fmt(limit * loopFactor)}",
                        rightColor = if (clip > limit + 0.05f) MaterialTheme.colorScheme.secondary else null,
                    )
                } else {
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
                    )
                    TimeLabels(left = fmt(pos), right = fmt(totalS))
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
                        tools()
                        timeline()
                        Spacer(Modifier.height(16.dp))
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    topBar()
                    canvas(Modifier.weight(1f).fillMaxWidth())
                    tools()
                    Spacer(Modifier.height(14.dp))
                    timeline()
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    if (soundSheet) {
        SoundSheet(
            mode = ed.sound.mode,
            hasVideoSound = ed.videoAudio != null,
            onPick = { choice ->
                soundSheet = false
                playing = false
                when (choice) {
                    SoundMode.NONE -> onSoundOff()
                    SoundMode.VIDEO -> onSoundVideo()
                    SoundMode.FILE -> onPickSound()
                }
            },
            onDismiss = { soundSheet = false },
        )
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

@Composable
private fun LoopChip(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp)) },
        shape = CircleShape,
    )
}

@Composable
private fun SoundChip(mode: SoundMode, onClick: () -> Unit) {
    val on = mode != SoundMode.NONE
    FilterChip(
        selected = on,
        onClick = onClick,
        leadingIcon = {
            Icon(
                if (on) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                contentDescription = "Sonido",
                modifier = Modifier.size(18.dp),
            )
        },
        label = {
            when (mode) {
                SoundMode.NONE -> Unit
                SoundMode.VIDEO -> Text("Video")
                SoundMode.FILE -> Text("Audio")
            }
        },
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.tertiary,
            selectedLabelColor = MaterialTheme.colorScheme.onTertiary,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onTertiary,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SoundSheet(mode: SoundMode, hasVideoSound: Boolean, onPick: (SoundMode) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 480.dp)) {
                SoundOption(Icons.AutoMirrored.Rounded.VolumeOff, "Sin sonido", mode == SoundMode.NONE) {
                    onPick(SoundMode.NONE)
                }
                SoundOption(Icons.Rounded.Movie, "Del video", mode == SoundMode.VIDEO, enabled = hasVideoSound) {
                    onPick(SoundMode.VIDEO)
                }
                SoundOption(Icons.Rounded.LibraryMusic, "Elegir audio", mode == SoundMode.FILE) {
                    onPick(SoundMode.FILE)
                }
            }
        }
    }
}

@Composable
private fun SoundOption(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(18.dp))
            .then(if (selected) Modifier.background(c.surfaceContainerHigh) else Modifier)
            .then(if (selected) Modifier.border(2.dp, c.primary, RoundedCornerShape(18.dp)) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(12.dp)
            .alpha(if (enabled) 1f else 0.38f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (selected) c.primary else c.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = if (selected) c.onPrimary else c.onSurface)
        }
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = c.primary)
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(icon, contentDescription = label)
    }
}

/** Miniaturas del video; oscurece lo que queda fuera del tramo elegido o marca el fotograma. */
@Composable
private fun Filmstrip(
    thumbs: List<Bitmap>,
    start: Float = 0f,
    end: Float = 1f,
    cutFrom: Float = end,
    marker: Float? = null,
) {
    val accent = MaterialTheme.colorScheme.primary
    val cutColor = MaterialTheme.colorScheme.error
    val cut = end - cutFrom > 0.004f
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .drawWithContent {
                drawContent()
                val dim = Color.Black.copy(alpha = 0.55f)
                drawRect(dim, Offset.Zero, Size(size.width * start, size.height))
                drawRect(dim, Offset(size.width * end, 0f), Size(size.width * (1f - end), size.height))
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
                if (marker != null) {
                    val x = (size.width * marker).coerceIn(2.dp.toPx(), size.width - 2.dp.toPx())
                    drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 5.dp.toPx())
                    drawLine(accent, Offset(x, 0f), Offset(x, size.height), 3.dp.toPx())
                }
            }
    ) {
        if (thumbs.isEmpty()) {
            Box(Modifier.fillMaxSize().shimmer())
        } else {
            Row(Modifier.fillMaxSize()) {
                thumbs.forEach { b ->
                    Image(
                        bitmap = b.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }
        if (cut) {
            Row(Modifier.fillMaxSize()) {
                if (cutFrom > 0f) Spacer(Modifier.weight(cutFrom))
                Box(Modifier.weight(end - cutFrom).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                if (end < 1f) Spacer(Modifier.weight(1f - end))
            }
        }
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
        val gap = 2.dp.toPx()
        val bar = (size.width - gap * (env.size - 1)) / env.size
        env.forEachIndexed { i, v ->
            val x = i * (bar + gap)
            val mid = (x + bar / 2) / size.width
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
private fun MotionRow(ed: EditorState, lenMs: Long, onMotion: (Motion) -> Unit) {
    val c = MaterialTheme.colorScheme
    val measured = ed.plan != null
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 4.dp, bottom = 12.dp),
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
