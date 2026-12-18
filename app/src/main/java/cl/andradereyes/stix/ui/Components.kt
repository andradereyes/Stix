package cl.andradereyes.stix.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.mutableIntStateOf
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cl.andradereyes.stix.Busy
import cl.andradereyes.stix.BusyStage
import cl.andradereyes.stix.Notice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** Fondo de cuadritos para que se note qué parte del sticker es transparente. */
fun Modifier.checkerboard(light: Color, dark: Color, cell: Dp = 12.dp): Modifier = drawBehind {
    val c = cell.toPx()
    drawRect(light)
    val cols = (size.width / c).toInt() + 1
    val rows = (size.height / c).toInt() + 1
    for (y in 0 until rows) for (x in 0 until cols) {
        if ((x + y) % 2 == 1) drawRect(dark, Offset(x * c, y * c), Size(c, c))
    }
}

/** Brillo que recorre un bloque mientras carga (skeleton). */
fun Modifier.shimmer(): Modifier = composed {
    val base = MaterialTheme.colorScheme.surfaceContainerHighest
    val highlight = MaterialTheme.colorScheme.surfaceBright
    val x by rememberInfiniteTransition(label = "shimmer").animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)),
        label = "x",
    )
    drawBehind {
        val w = size.width
        drawRect(
            Brush.linearGradient(
                colors = listOf(base, highlight, base),
                start = Offset(w * x - w, 0f),
                end = Offset(w * x, size.height),
            )
        )
    }
}

/** Fondo de papel: color del tema con una trama de puntitos muy suave. */
@Composable
fun PaperBackground(modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val dot = c.onSurface.copy(alpha = 0.045f)
    Canvas(modifier.fillMaxSize().background(c.surface)) {
        val step = 6.dp.toPx()
        val points = ArrayList<Offset>()
        var y = step / 2
        while (y < size.height) {
            var x = step / 2
            while (x < size.width) {
                points += Offset(x, y)
                x += step
            }
            y += step
        }
        drawPoints(points, PointMode.Points, dot, strokeWidth = 1.2.dp.toPx(), cap = StrokeCap.Round)
    }
}

/**
 * Aviso corto abajo, sobre la barra. Se va solo o al tocarlo. Los avisos se muestran de a uno.
 */
@Composable
fun NoticeHost(notices: Flow<Notice>, modifier: Modifier = Modifier) {
    val queue = remember { Channel<Notice>(Channel.UNLIMITED) }
    var current by remember { mutableStateOf<Notice?>(null) }
    var visible by remember { mutableStateOf(false) }
    val dismiss = remember { Channel<Unit>(Channel.CONFLATED) }
    LaunchedEffect(notices) { notices.collect { queue.send(it) } }
    LaunchedEffect(Unit) {
        for (n in queue) {
            while (dismiss.tryReceive().isSuccess) Unit
            current = n
            visible = true
            withTimeoutOrNull(NOTICE_MS + n.text.length * 25L) { dismiss.receive() }
            visible = false
            delay(220)
        }
    }
    val c = MaterialTheme.colorScheme
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 } + scaleIn(tween(220), 0.92f),
        exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { it / 2 },
        modifier = modifier,
    ) {
        val n = current ?: return@AnimatedVisibility
        Surface(
            shape = CircleShape,
            color = c.inverseSurface,
            contentColor = c.inverseOnSurface,
            shadowElevation = 8.dp,
            modifier = Modifier
                .widthIn(max = 480.dp)
                .clip(CircleShape)
                .clickable { dismiss.trySend(Unit) },
        ) {
            Row(
                Modifier.padding(start = 12.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (n.ok) Icons.Rounded.CheckCircle else Icons.Rounded.Info,
                    contentDescription = null,
                    tint = noticeTint(n.ok, onDark = c.inverseSurface.luminance() < 0.5f),
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(n.text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private const val NOTICE_MS = 2_000L

/** Verde hoja si salió bien, madera si es un aviso; en el tono que se lee sobre el fondo de la píldora. */
private fun noticeTint(ok: Boolean, onDark: Boolean): Color = when {
    ok && onDark -> Color(0xFF9CC58F)
    ok -> Color(0xFF4F8A4A)
    onDark -> Color(0xFFD9B38C)
    else -> Color(0xFF9A6B3F)
}

/** Muestra un sticker WebP; si es animado, se mueve. Mientras carga, muestra un skeleton. */
@Composable
fun StickerImage(file: File, modifier: Modifier = Modifier) {
    var drawable by remember(file.path) { mutableStateOf<Drawable?>(null) }
    LaunchedEffect(file.path) {
        drawable = withContext(Dispatchers.IO) {
            runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) }.getOrNull()
        }
    }
    val alpha by animateFloatAsState(if (drawable != null) 1f else 0f, tween(250), label = "fade")
    Box(modifier) {
        if (drawable == null) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).shimmer())
        AndroidView(
            factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
            update = { view ->
                if (view.drawable !== drawable) {
                    view.setImageDrawable(drawable)
                    (drawable as? AnimatedImageDrawable)?.start()
                }
            },
            modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha },
        )
    }
}

/**
 * Tarjeta de "trabajando": una forma que gira y cambia de color; cuando ya hay cuadros del video,
 * aparecen dentro de la misma forma con un fundido, sin corte. Abajo, la etapa y una barra ondulada.
 */
@Composable
fun BusyOverlay(busy: Busy, onCancel: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.3f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 16.dp,
        ) {
            Column(
                modifier = Modifier
                    .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 8.dp)
                    .width(220.dp)
                    .animateContentSize(tween(200)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MorphBlob(busy.frames, Modifier.size(92.dp))
                AnimatedContent(
                    targetState = busy.label to busy.stage,
                    transitionSpec = {
                        (fadeIn(tween(350)) + slideInVertically(tween(350)) { it / 3 }) togetherWith
                            (fadeOut(tween(250)) + slideOutVertically(tween(250)) { -it / 3 })
                    },
                    label = "label",
                ) { (label, stage) ->
                    val icon = when (stage) {
                        BusyStage.SEARCH -> Icons.Rounded.TravelExplore
                        BusyStage.DOWNLOAD -> Icons.Rounded.Download
                        BusyStage.OPEN -> Icons.Rounded.Movie
                        null -> null
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (icon != null) {
                            Icon(
                                icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            label,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                if (busy.detail != null || busy.stage == BusyStage.DOWNLOAD) {
                    Text(
                        busy.detail.orEmpty(),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
                WavyProgress(busy.progress, Modifier.fillMaxWidth().padding(top = 14.dp).height(12.dp))
                TextButton(onClick = onCancel, modifier = Modifier.padding(top = 6.dp)) { Text("Cancelar") }
            }
        }
    }
}

/** Forma orgánica que gira y cambia de color; con [frames], los muestra adentro pasando como un GIF. */
@Composable
fun MorphBlob(frames: List<Bitmap>, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val palette = listOf(c.primary, c.tertiary, c.secondary, c.error)
    val transition = rememberInfiniteTransition(label = "blob")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3000, easing = LinearEasing)),
        label = "phase",
    )
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(6000, easing = LinearEasing)),
        label = "spin",
    )
    val images = remember(frames) { frames.map { it.asImageBitmap() } }
    val shown by animateFloatAsState(
        if (images.isEmpty()) 0f else 1f,
        tween(1000, easing = FastOutSlowInEasing),
        label = "shown",
    )
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(images) {
        index = 0
        while (images.size > 1) {
            delay(BLOB_FRAME_MS)
            index = (index + 1) % images.size
        }
    }
    val path = remember { Path() }
    Canvas(modifier) {
        blobPath(path, size, phase, spin, settle = shown)
        val k = phase * palette.size
        val i = k.toInt() % palette.size
        val color = lerp(palette[i], palette[(i + 1) % palette.size], k - k.toInt())
        clipPath(path) {
            drawRect(color)
            val img = images.getOrNull(index % max(1, images.size))
            if (img != null && shown > 0f) {
                // Entra un poco más grande y se asienta mientras aparece.
                val zoom = 1.35f - 0.35f * shown
                val cover = max(size.width / img.width, size.height / img.height) * zoom
                val w = img.width * cover
                val h = img.height * cover
                drawImage(
                    img,
                    dstOffset = IntOffset(((size.width - w) / 2).toInt(), ((size.height - h) / 2).toInt()),
                    dstSize = IntSize(w.toInt(), h.toInt()),
                    alpha = shown,
                    filterQuality = FilterQuality.Medium,
                )
            }
        }
    }
}

private const val BLOB_FRAME_MS = 120L

/**
 * Contorno que respira: un círculo con ondas suaves que se mueven y giran.
 * Con [settle] en 1 queda quieto como un cuadrado de puntas redondas, para mostrar el video.
 */
private fun blobPath(path: Path, size: Size, phase: Float, spin: Float, settle: Float) {
    path.reset()
    val cx = size.width / 2
    val cy = size.height / 2
    val radius = min(cx, cy) * 0.86f
    val p = phase * 2 * PI.toFloat()
    val rot = spin * 2 * PI.toFloat()
    val steps = 96
    for (s in 0..steps) {
        val a = s * 2 * PI.toFloat() / steps
        val wobble = 0.07f * sin(3 * (a - rot) + p) + 0.05f * sin(2 * (a - rot) - 2 * p) + 0.03f * sin(5 * (a - rot) + 3 * p)
        val ca = abs(cos(a))
        val sa = abs(sin(a))
        // Superelipse: un cuadrado con las puntas bien redondeadas.
        val square = radius * 0.98f / (ca.pow(4) + sa.pow(4)).pow(0.25f)
        val r = radius * (1f + wobble) * (1f - settle) + square * settle
        val x = cx + r * cos(a)
        val y = cy + r * sin(a)
        if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
}

/** Barra ondulada: lo avanzado ondea, lo que falta es una línea recta. Sin [progress], una ola recorre la barra. */
@Composable
fun WavyProgress(progress: Float?, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val transition = rememberInfiniteTransition(label = "wave")
    val shift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "shift",
    )
    val sweep by transition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing)),
        label = "sweep",
    )
    val shown by animateFloatAsState(progress ?: 0f, tween(250), label = "p")
    val path = remember { Path() }
    Canvas(modifier) {
        val stroke = 2.5.dp.toPx()
        val wave = 24.dp.toPx()
        val amp = 3.dp.toPx()
        val gap = 4.dp.toPx()
        val mid = size.height / 2
        val (from, to) = if (progress != null) 0f to size.width * shown
        else (size.width * sweep).coerceAtLeast(0f) to (size.width * (sweep + 0.35f)).coerceAtMost(size.width)
        // Lo que no ondea: la vía recta, con un respiro a cada lado de la ola.
        if (to - from <= 1f) {
            drawLine(c.surfaceVariant, Offset(0f, mid), Offset(size.width, mid), stroke, StrokeCap.Round)
        } else {
            if (from - gap > 0f) {
                drawLine(c.surfaceVariant, Offset(0f, mid), Offset(from - gap, mid), stroke, StrokeCap.Round)
            }
            if (to + gap < size.width) {
                drawLine(c.surfaceVariant, Offset(to + gap, mid), Offset(size.width, mid), stroke, StrokeCap.Round)
            }
            path.reset()
            var x = from
            while (x <= to) {
                val y = mid + amp * sin(((x / wave) - shift) * 2 * PI.toFloat())
                if (x == from) path.moveTo(x, y) else path.lineTo(x, y)
                x += 1.5f
            }
            drawPath(path, c.primary, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}
