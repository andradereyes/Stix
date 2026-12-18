package cl.andradereyes.stix.ui

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.rounded.Info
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cl.andradereyes.stix.Busy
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

/** Tres "stickers" que saltan y giran: el indicador de carga de la app. */
@Composable
fun StickerLoader(modifier: Modifier = Modifier) {
    val colors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.secondary,
    )
    val transition = rememberInfiniteTransition(label = "loader")
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        colors.forEachIndexed { i, color ->
            val t by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(620, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                    initialStartOffset = StartOffset(i * 140),
                ),
                label = "b$i",
            )
            Box(
                Modifier
                    .size(18.dp)
                    .graphicsLayer {
                        translationY = -14.dp.toPx() * t
                        rotationZ = -12f + 24f * t
                        scaleX = 0.9f + 0.15f * t
                        scaleY = 0.9f + 0.15f * t
                    }
                    .clip(RoundedCornerShape(6.dp))
                    .background(color)
            )
        }
    }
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

/** Tarjeta de "trabajando": dice en qué etapa va y, si se sabe, cuánto falta. */
@Composable
fun BusyOverlay(busy: Busy, onCancel: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 12.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 26.dp).width(240.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                StickerLoader(Modifier.height(44.dp).padding(top = 14.dp))
                AnimatedContent(
                    targetState = busy.label,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) },
                    label = "label",
                ) { label ->
                    Text(
                        label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                    )
                }
                val p = busy.progress
                val shown by animateFloatAsState(p ?: 0f, tween(180), label = "p")
                Box(Modifier.fillMaxWidth().height(28.dp), contentAlignment = Alignment.Center) {
                    if (p != null) {
                        LinearProgressIndicator(
                            progress = { shown },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            strokeCap = StrokeCap.Round,
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                    }
                }
                TextButton(onClick = onCancel) { Text("Cancelar") }
            }
        }
    }
}
