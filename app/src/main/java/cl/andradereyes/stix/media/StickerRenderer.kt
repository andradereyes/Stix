package cl.andradereyes.stix.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import cl.andradereyes.stix.UserError
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Posición de la imagen dentro del sticker.
 * scale = 1 significa "cabe entera"; offset es una fracción del lado del sticker.
 */
data class Transform(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val rotation: Float = 0f,
    val flip: Boolean = false,
)

/** Cómo termina la animación para que el bucle se vea bien. */
enum class LoopMode {
    /** Tal cual. */
    NORMAL,

    /** Va hacia adelante y vuelve hacia atrás. Dura el doble que el tramo elegido. */
    BOOMERANG,

    /** El final se funde con el inicio, así el bucle no tiene corte. */
    CROSSFADE,
}

object StickerRenderer {
    const val SIZE = 512
    private const val MAX_STATIC_BYTES = 100 * 1024
    private const val MAX_ANIM_BYTES = 500 * 1024
    /** Duración máxima del sticker terminado (lo que permite WhatsApp). */
    const val MAX_ANIM_MS = 10_000L
    /** Tramo que se propone al abrir un video: corto, para que salga fluido. */
    const val DEFAULT_CLIP_MS = 5_000L
    private const val MIN_FRAME_MS = 20
    private const val SOURCE_SIDE = 720

    /** Cuadros por segundo posibles, de más fluido a menos. */
    val FPS_STEPS = listOf(24, 20, 15, 12, 10, 8, 6)

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** Tramo máximo que se puede elegir según el modo (el bumerán dura el doble). */
    fun maxClipMs(loop: LoopMode) = if (loop == LoopMode.BOOMERANG) MAX_ANIM_MS / 2 else MAX_ANIM_MS

    /** Cuántos fotogramas del final se funden con el inicio. */
    fun fadeFrames(n: Int) = (n * 0.3).roundToInt().coerceIn(1, max(1, n - 1))

    /** Dibuja [over] encima de [base] con transparencia [alpha] (0..1). */
    fun blendInto(base: Bitmap, over: Bitmap, alpha: Float) {
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = (alpha * 255).roundToInt().coerceIn(0, 255) }
        val c = Canvas(base)
        if (over.width == base.width && over.height == base.height) {
            c.drawBitmap(over, 0f, 0f, p)
        } else {
            c.drawBitmap(over, null, android.graphics.Rect(0, 0, base.width, base.height), p)
        }
    }

    /** La misma matriz se usa para la vista previa (out = tamaño en pantalla) y para el archivo (out = 512). */
    fun matrix(srcW: Int, srcH: Int, t: Transform, out: Float): Matrix {
        val s = out / max(srcW, srcH) * t.scale
        return Matrix().apply {
            postTranslate(-srcW / 2f, -srcH / 2f)
            postScale(if (t.flip) -s else s, s)
            postRotate(t.rotation)
            postTranslate(out / 2f + t.offsetX * out, out / 2f + t.offsetY * out)
        }
    }

    fun render(src: Bitmap, t: Transform, into: Bitmap? = null): Bitmap {
        val out = into ?: Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        out.eraseColor(0)
        Canvas(out).drawBitmap(src, matrix(src.width, src.height, t, SIZE.toFloat()), paint)
        return out
    }

    private fun compress(bmp: Bitmap, quality: Int): ByteArray =
        ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, it) }.toByteArray()

    fun encodeStatic(bmp: Bitmap): ByteArray {
        var last = ByteArray(0)
        for (q in listOf(95, 85, 75, 60, 45, 30, 15)) {
            last = compress(bmp, q)
            if (last.size <= MAX_STATIC_BYTES) return last
        }
        return last
    }

    /** El bumerán repite casi todos los fotogramas: el archivo final pesa casi el doble. */
    private fun weight(loop: LoopMode) = if (loop == LoopMode.BOOMERANG) 2.0 else 1.0

    /**
     * Cuántos cuadros por segundo caben en 500 KB para este tramo: comprime unos pocos cuadros de
     * muestra y calcula. Es una estimación; al crear el sticker se baja más si no cabe.
     */
    suspend fun estimateFps(source: FrameSource, startMs: Long, endMs: Long, loop: LoopMode): Int {
        val duration = (endMs - startMs).coerceIn(200L, maxClipMs(loop))
        val fill = Transform(scale = max(source.width, source.height).toFloat() / max(1, min(source.width, source.height)))
        val canvas = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val samples = 5
        val times = List(samples) { i -> startMs + duration * (2 * i + 1) / (2 * samples) }
        var bytes = 0L
        var count = 0
        val job = currentCoroutineContext()[Job]
        source.framesAt(times, SOURCE_SIDE) { _, bmp ->
            render(bmp, fill, canvas)
            bytes += compress(canvas, ESTIMATE_QUALITY).size
            count++
            job?.isActive != false
        }
        currentCoroutineContext().ensureActive()
        if (count == 0) return FPS_STEPS.last()
        val perFrame = bytes.toDouble() / count
        val fits = MAX_ANIM_BYTES * 0.9 / weight(loop) / perFrame
        val fps = fits / (duration / 1000.0)
        return FPS_STEPS.firstOrNull { it <= fps } ?: FPS_STEPS.last()
    }

    private const val ESTIMATE_QUALITY = 60

    /**
     * WhatsApp pide WebP animado de 512x512, máximo 500 KB y 10 s.
     * Parte en [fps] y baja calidad y luego fps hasta que quepa. Si un intento se pasa por mucho,
     * salta varios niveles. onProgress recibe (número de intento, avance 0..1).
     */
    suspend fun encodeAnimated(
        source: FrameSource,
        t: Transform,
        startMs: Long,
        endMs: Long,
        loop: LoopMode,
        fps: Int,
        onProgress: (Int, Float) -> Unit,
    ): ByteArray {
        val duration = (endMs - startMs).coerceIn(200L, maxClipMs(loop))
        val canvas = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val steps = FPS_STEPS.filter { it <= fps }.ifEmpty { listOf(FPS_STEPS.last()) }
        val plans = steps.flatMapIndexed { i, f ->
            if (i == 0) listOf(f to 75, f to 60, f to 45) else listOf(f to 40, f to 28)
        } + (FPS_STEPS.last() to 15)
        val weight = weight(loop)
        val job = currentCoroutineContext()[Job]

        var pi = 0
        var attempt = 0
        while (pi < plans.size) {
            val (f, quality) = plans[pi]
            val n = max(2, (duration * f / 1000.0).roundToInt())
            val frameMs = max(MIN_FRAME_MS, (duration / n).toInt())
            val fade = if (loop == LoopMode.CROSSFADE) fadeFrames(n) else 0
            var first: Bitmap? = null
            val frames = ArrayList<ByteArray>(n)
            var total = 0L
            var projected = 0.0
            val times = List(n) { i -> startMs + i.toLong() * frameMs }
            source.framesAt(times, SOURCE_SIDE) { i, bmp ->
                if (job?.isActive == false) return@framesAt false
                render(bmp, t, canvas)
                if (loop == LoopMode.CROSSFADE) {
                    if (i == 0) first = canvas.copy(Bitmap.Config.ARGB_8888, false)
                    val k = i - (n - fade)
                    if (k >= 0) first?.let { blendInto(canvas, it, (k + 1f) / (fade + 1f)) }
                }
                val bytes = compress(canvas, quality)
                frames += bytes
                total += bytes.size
                onProgress(attempt, (i + 1f) / n)
                if (total * weight > MAX_ANIM_BYTES) {
                    projected = total.toDouble() * weight * n / (i + 1)
                    false
                } else {
                    true
                }
            }
            currentCoroutineContext().ensureActive()
            attempt++
            if (projected > 0) {
                pi += when {
                    projected > 3.0 * MAX_ANIM_BYTES -> 3
                    projected > 1.7 * MAX_ANIM_BYTES -> 2
                    else -> 1
                }
                continue
            }
            val sequence = if (loop == LoopMode.BOOMERANG && frames.size > 2) {
                frames + frames.subList(1, frames.size - 1).asReversed()
            } else {
                frames
            }
            val out = AnimatedWebp.assemble(sequence, SIZE, SIZE, frameMs)
            if (out.size <= MAX_ANIM_BYTES) return out
            pi++
        }
        throw UserError("Quedó muy pesado. Prueba con un clip más corto.")
    }

    /** Copia reducida de un fotograma (para miniaturas y la vista previa animada). */
    fun thumb(b: Bitmap, maxSide: Int): Bitmap {
        val m = max(b.width, b.height)
        if (m <= maxSide) return b.copy(Bitmap.Config.ARGB_8888, false)
        val f = maxSide.toFloat() / m
        return Bitmap.createScaledBitmap(b, max(1, (b.width * f).toInt()), max(1, (b.height * f).toInt()), true)
    }
}
