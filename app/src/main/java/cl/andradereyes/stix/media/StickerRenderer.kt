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
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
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

/** Cómo se reparte el espacio de 500 KB: más largo o más fluido. */
enum class Motion(val fps: Int?) {
    /** Todo el tramo, con los cuadros por segundo que alcancen. */
    LONG(null),
    BALANCED(15),
    FLUID(24),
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
     * Lo que cabe en 500 KB: el espacio se reparte entre duración y cuadros por segundo.
     * [keyBytes] es el primer cuadro (completo) y [deltaBytes] lo que pesa en promedio cada cuadro
     * siguiente, ambos medidos a [ESTIMATE_QUALITY]. Se calcula a [PLAN_QUALITY], la calidad que el
     * creador del sticker acepta antes de empezar a quitar cuadros.
     */
    data class ClipPlan(val keyBytes: Double, val deltaBytes: Double, val loop: LoopMode) {
        private fun frames(soft: Boolean): Double {
            val scale = exp((planQuality(soft) - ESTIMATE_QUALITY) / QUALITY_SLOPE)
            val budget = MAX_ANIM_BYTES * 0.9 / weight(loop) - keyBytes * scale
            return 1 + max(0.0, budget) / max(1.0, deltaBytes * scale)
        }

        /** Tramo más largo (ms) que cabe a [fps] cuadros por segundo. */
        fun maxMsAt(fps: Int, soft: Boolean): Long =
            min(maxClipMs(loop), (frames(soft) / fps * 1000).toLong()).coerceAtLeast(500L)

        /** Los cuadros por segundo que caben en un tramo de [ms]. */
        fun fpsFor(ms: Long, soft: Boolean): Int {
            val fps = frames(soft) / (ms.coerceAtLeast(200L) / 1000.0)
            return FPS_STEPS.firstOrNull { it <= fps } ?: FPS_STEPS.last()
        }
    }

    /**
     * Mide cuánto pesa en promedio un cuadro de este tramo: arma unos pocos cuadros seguidos
     * del medio del tramo de la misma forma que el sticker final. Es una estimación;
     * al crear el sticker se mide el peso real.
     */
    suspend fun analyze(source: FrameSource, startMs: Long, endMs: Long, loop: LoopMode, t: Transform): ClipPlan {
        val duration = (endMs - startMs).coerceIn(200L, maxClipMs(loop))
        val n = 8
        val step = 1000L / 15
        val first = (startMs + duration / 2 - n * step / 2).coerceAtLeast(startMs)
        val times = List(n) { i -> min(first + i * step, startMs + duration - 1) }
        val packer = FramePacker(diff = loop != LoopMode.BOOMERANG, quality = ESTIMATE_QUALITY, frameMs = step.toInt())
        val canvas = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val job = currentCoroutineContext()[Job]
        var key = 0L
        source.framesAt(times, SOURCE_SIDE, { job?.isActive == false }) { i, bmp ->
            render(bmp, t, canvas)
            packer.add(canvas)
            if (i == 0) key = packer.total
            job?.isActive != false
        }
        currentCoroutineContext().ensureActive()
        val deltas = max(1, packer.count - 1)
        return ClipPlan(
            keyBytes = max(1.0, key.toDouble()),
            deltaBytes = max(1.0, (packer.total - key).toDouble() / deltas),
            loop = loop,
        )
    }

    private const val ESTIMATE_QUALITY = 60
    private const val PLAN_QUALITY = 42
    private const val SOFT_PLAN_QUALITY = 22
    private fun planQuality(soft: Boolean) = (if (soft) SOFT_PLAN_QUALITY else PLAN_QUALITY).toDouble()

    /** El peso de WebP cambia más o menos e veces cada 24 puntos de calidad. */
    private const val QUALITY_SLOPE = 24.0
    private const val MIN_QUALITY = 35
    private const val SOFT_MIN_QUALITY = 16
    private const val FLOOR_QUALITY = 10

    /**
     * Arma los cuadros de una animación. Con [diff], cada cuadro guarda solo el rectángulo que
     * cambió respecto de lo que ya se ve, y los cuadros iguales al anterior alargan su duración
     * en vez de repetirse.
     */
    private class FramePacker(val diff: Boolean, val quality: Int, val frameMs: Int) {
        val frames = ArrayList<AnimatedWebp.Frame>()
        var total = 0L
        var count = 0
        private val shown = IntArray(SIZE * SIZE)
        private val cur = IntArray(SIZE * SIZE)

        fun add(canvas: Bitmap) {
            count++
            canvas.getPixels(cur, 0, SIZE, 0, 0, SIZE, SIZE)
            if (!diff || frames.isEmpty()) {
                full(canvas)
                return
            }
            var x0 = SIZE
            var y0 = SIZE
            var x1 = -1
            var y1 = -1
            for (y in 0 until SIZE) {
                val row = y * SIZE
                for (x in 0 until SIZE) {
                    if (changed(shown[row + x], cur[row + x])) {
                        if (x < x0) x0 = x
                        if (x > x1) x1 = x
                        if (y < y0) y0 = y
                        if (y > y1) y1 = y
                    }
                }
            }
            if (x1 < 0) {
                frames.last().durationMs += frameMs
                return
            }
            x0 -= x0 and 1
            y0 -= y0 and 1
            val w = x1 - x0 + 1
            val h = y1 - y0 + 1
            if (w * h > SIZE * SIZE * 0.6) {
                full(canvas)
                return
            }
            val part = Bitmap.createBitmap(canvas, x0, y0, w, h)
            val bytes = compress(part, quality)
            part.recycle()
            for (y in y0..y1) System.arraycopy(cur, y * SIZE + x0, shown, y * SIZE + x0, w)
            frames += AnimatedWebp.Frame(bytes, x0, y0, w, h, frameMs)
            total += bytes.size
        }

        private fun full(canvas: Bitmap) {
            val bytes = compress(canvas, quality)
            System.arraycopy(cur, 0, shown, 0, cur.size)
            frames += AnimatedWebp.Frame(bytes, 0, 0, SIZE, SIZE, frameMs)
            total += bytes.size
        }

        /** Cambio visible: no cuenta el ruido leve de la compresión del video. */
        private fun changed(a: Int, b: Int): Boolean {
            if (a == b) return false
            val da = abs((a ushr 24) - (b ushr 24))
            if (da > 8) return true
            val d = abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)) +
                abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)) +
                abs((a and 0xFF) - (b and 0xFF))
            return d > 36
        }
    }

    /**
     * WhatsApp pide WebP animado de 512x512, máximo 500 KB y 10 s.
     * Parte en [fps] con buena calidad y, según cuánto se pase, calcula la calidad que debería
     * caber; si tendría que bajar demasiado, baja los cuadros por segundo.
     * onProgress recibe (número de intento, avance 0..1).
     */
    suspend fun encodeAnimated(
        source: FrameSource,
        t: Transform,
        startMs: Long,
        endMs: Long,
        loop: LoopMode,
        fps: Int,
        soft: Boolean,
        onProgress: (Int, Float) -> Unit,
    ): ByteArray {
        val duration = (endMs - startMs).coerceIn(200L, maxClipMs(loop))
        val canvas = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val weight = weight(loop)
        val job = currentCoroutineContext()[Job]
        var f = FPS_STEPS.firstOrNull { it <= fps } ?: FPS_STEPS.last()
        val minQuality = if (soft) SOFT_MIN_QUALITY else MIN_QUALITY
        var q = if (soft) 55 else 80

        for (attempt in 0 until 8) {
            val n = max(2, (duration * f / 1000.0).roundToInt())
            val frameMs = max(MIN_FRAME_MS, (duration / n).toInt())
            val fade = if (loop == LoopMode.CROSSFADE) fadeFrames(n) else 0
            var first: Bitmap? = null
            val packer = FramePacker(diff = loop != LoopMode.BOOMERANG, quality = q, frameMs = frameMs)
            var projected = 0.0
            val times = List(n) { i -> startMs + i.toLong() * frameMs }
            source.framesAt(times, SOURCE_SIDE, { job?.isActive == false }) { i, bmp ->
                if (job?.isActive == false) return@framesAt false
                render(bmp, t, canvas)
                if (loop == LoopMode.CROSSFADE) {
                    if (i == 0) first = canvas.copy(Bitmap.Config.ARGB_8888, false)
                    val k = i - (n - fade)
                    if (k >= 0) first?.let { blendInto(canvas, it, (k + 1f) / (fade + 1f)) }
                }
                packer.add(canvas)
                onProgress(attempt, (i + 1f) / n)
                if (packer.total * weight > MAX_ANIM_BYTES) {
                    projected = packer.total.toDouble() * weight * n / (i + 1)
                    false
                } else {
                    true
                }
            }
            currentCoroutineContext().ensureActive()

            if (projected == 0.0) {
                val frames = packer.frames
                val sequence = if (loop == LoopMode.BOOMERANG && frames.size > 2) {
                    frames + frames.subList(1, frames.size - 1).asReversed()
                } else {
                    frames
                }
                val out = AnimatedWebp.assemble(sequence, SIZE, SIZE)
                if (out.size <= MAX_ANIM_BYTES) return out
                projected = out.size.toDouble()
            }

            // El peso de WebP baja más o menos parejo con el logaritmo de la calidad pedida.
            val next = q - (QUALITY_SLOPE * ln(projected / (MAX_ANIM_BYTES * 0.95))).roundToInt() - 2
            if (next >= minQuality || f == FPS_STEPS.last()) {
                if (q <= FLOOR_QUALITY) break
                q = next.coerceIn(FLOOR_QUALITY, q - 1)
            } else {
                f = FPS_STEPS.firstOrNull { it < f } ?: FPS_STEPS.last()
                q = max(next + 15, minQuality + 10).coerceAtMost(if (soft) 55 else 75)
            }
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
