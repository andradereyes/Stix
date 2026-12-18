package cl.andradereyes.stix.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Movie
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import cl.andradereyes.stix.UserError
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/** Algo de donde sacar fotogramas: foto, GIF, WebP animado o video. */
interface FrameSource : AutoCloseable {
    val width: Int
    val height: Int

    /** 0 si es una imagen fija. */
    val durationMs: Long

    /** El bitmap devuelto puede reutilizarse en la siguiente llamada. */
    fun frameAt(ms: Long): Bitmap

    /**
     * Fotogramas de varios momentos (ms, en orden creciente), de lado mayor cercano a [maxSide].
     * Si [onFrame] devuelve false o [cancelled] da true, se detiene.
     * El bitmap puede reutilizarse después de la llamada.
     */
    fun framesAt(
        timesMs: List<Long>,
        maxSide: Int,
        cancelled: () -> Boolean = { false },
        onFrame: (Int, Bitmap) -> Boolean,
    ) {
        for ((i, t) in timesMs.withIndex()) {
            if (cancelled() || !onFrame(i, frameAt(t))) return
        }
    }

    /** Archivo de video con su pista de sonido, si la tiene. */
    val audioFile: File? get() = null

    /** Archivo del que salió, para guardarlo y poder volver a editar el sticker. */
    val file: File? get() = null

    override fun close() {}
}

/** Lado mayor con que se guardan los fotogramas de fuentes animadas que no son video. */
private const val ANIM_SIDE = 720

class StillSource(private val bitmap: Bitmap, override val file: File? = null) : FrameSource {
    override val width = bitmap.width
    override val height = bitmap.height
    override val durationMs = 0L
    override fun frameAt(ms: Long) = bitmap
}

class VideoSource(override val file: File) : FrameSource {
    private val mmr = MediaMetadataRetriever()
    override val audioFile: File? by lazy { file.takeIf { AudioClip.hasAudio(it) } }
    override val durationMs: Long
    private val first: Bitmap
    private val rotation: Int

    init {
        try {
            mmr.setDataSource(file.absolutePath)
            durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?.takeIf { it > 0 }
                ?: extractorDurationMs(file)
            rotation = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            first = grab(0)
                ?: grab(100)
                ?: runCatching { mmr.getFrameAtIndex(0) }.getOrNull()?.let(::shrink)
                ?: throw UserError("No pude leer ese video (${describe(file)})")
        } catch (e: Throwable) {
            runCatching { mmr.release() }
            throw e
        }
    }

    override val width = first.width
    override val height = first.height

    /** Algunos WebM y MP4 fragmentados no dicen su duración en los metadatos. */
    private fun extractorDurationMs(file: File): Long {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(file.absolutePath)
            (0 until ex.trackCount).maxOfOrNull { i ->
                val f = ex.getTrackFormat(i)
                if (f.containsKey(MediaFormat.KEY_DURATION)) f.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
            } ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            ex.release()
        }
    }

    /** Prueba varios métodos: algunos teléfonos fallan con uno y no con otro. */
    private fun grab(ms: Long): Bitmap? {
        val us = ms * 1000
        return runCatching {
            mmr.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, MAX_SIDE, MAX_SIDE)
        }.getOrNull()
            ?: runCatching { mmr.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST) }.getOrNull()?.let(::shrink)
            ?: runCatching { mmr.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }.getOrNull()?.let(::shrink)
    }

    private fun shrink(b: Bitmap): Bitmap {
        val m = max(b.width, b.height)
        if (m <= MAX_SIDE) return b
        val f = MAX_SIDE.toFloat() / m
        return Bitmap.createScaledBitmap(b, max(1, (b.width * f).toInt()), max(1, (b.height * f).toInt()), true)
    }

    private fun describe(file: File): String {
        val mime = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: "tipo desconocido"
        val hasVideo = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) ?: "?"
        return "$mime, video=$hasVideo, ${file.length() / 1024} KB"
    }

    override fun frameAt(ms: Long): Bitmap =
        grab(ms.coerceIn(0L, max(0L, durationMs - 1))) ?: first

    /** Si la lectura de una pasada falla en este teléfono, sigue fotograma por fotograma. */
    @Volatile
    private var sequentialFailed = false

    override fun framesAt(
        timesMs: List<Long>,
        maxSide: Int,
        cancelled: () -> Boolean,
        onFrame: (Int, Bitmap) -> Boolean,
    ) {
        var done = 0
        var stopped = false
        var callerError: Throwable? = null
        if (!sequentialFailed) {
            runCatching {
                VideoFrames.read(file, timesMs, min(maxSide, MAX_SIDE), rotation, cancelled) { i, b ->
                    done = i + 1
                    try {
                        onFrame(i, b).also { if (!it) stopped = true }
                    } catch (e: Throwable) {
                        callerError = e
                        throw e
                    }
                }
            }.onFailure { if (callerError == null) sequentialFailed = true }
        }
        callerError?.let { throw it }
        if (stopped) return
        for (i in done until timesMs.size) {
            if (cancelled() || !onFrame(i, frameAt(timesMs[i]))) return
        }
    }

    override fun close() {
        runCatching { mmr.release() }
    }

    private companion object {
        const val MAX_SIDE = 720
    }
}

@Suppress("DEPRECATION")
class GifSource(override val file: File) : FrameSource {
    private val movie: Movie = file.inputStream().buffered().use { Movie.decodeStream(it) }
        ?: throw UserError("No pude leer ese GIF")
    private val scale = min(1f, ANIM_SIDE.toFloat() / max(1, max(movie.width(), movie.height())))
    override val width = max(1, (movie.width() * scale).toInt())
    override val height = max(1, (movie.height() * scale).toInt())
    override val durationMs = movie.duration().toLong()
    private val buffer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(buffer).apply { scale(scale, scale) }

    override fun frameAt(ms: Long): Bitmap {
        buffer.eraseColor(0)
        movie.setTime(if (durationMs > 0) (ms % durationMs).toInt() else 0)
        movie.draw(canvas, 0f, 0f)
        return buffer
    }
}

/** WebP animado (stickers de Telegram, GIFs de algunas páginas): arma cada cuadro sobre un lienzo. */
class WebpSource(private val anim: AnimatedWebp.Animation, override val file: File? = null) : FrameSource {
    private val scale = min(1f, ANIM_SIDE.toFloat() / max(anim.width, anim.height))
    override val width = max(1, (anim.width * scale).toInt())
    override val height = max(1, (anim.height * scale).toInt())
    private val durations = anim.frames.map { if (it.durationMs <= 10) 100 else it.durationMs }
    private val starts = durations.runningFold(0L) { acc, d -> acc + d }
    override val durationMs = starts.last()
    private val buffer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(buffer).apply { scale(scale, scale) }
    private val clear = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var current = -1

    override fun frameAt(ms: Long): Bitmap {
        val t = if (durationMs > 0) ms.mod(durationMs) else 0L
        val target = (starts.indexOfLast { it <= t }).coerceIn(0, anim.frames.size - 1)
        if (target < current) {
            buffer.eraseColor(0)
            current = -1
        }
        while (current < target) {
            if (current >= 0) {
                val prev = anim.frames[current]
                if (prev.dispose) canvas.drawRect(rectOf(prev), clear)
            }
            current++
            draw(anim.frames[current])
        }
        return buffer
    }

    private fun rectOf(f: AnimatedWebp.SourceFrame) =
        RectF(f.x.toFloat(), f.y.toFloat(), (f.x + f.w).toFloat(), (f.y + f.h).toFloat())

    private fun draw(f: AnimatedWebp.SourceFrame) {
        val bmp = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(f.webp))) { d, _, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull() ?: return
        if (!f.blend) canvas.drawRect(rectOf(f), clear)
        canvas.drawBitmap(bmp, null, rectOf(f), paint)
        bmp.recycle()
    }
}

object Sources {
    private val IMAGE_BRANDS = setOf("heic", "heix", "hevc", "mif1", "msf1", "avif", "avis")

    fun open(file: File): FrameSource {
        val head = ByteArray(16)
        val read = file.inputStream().use { it.read(head) }
        if (read < 12) throw UserError("El archivo está vacío o dañado")
        fun ascii(offset: Int, len: Int) = String(head, offset, len, Charsets.US_ASCII)

        val isGif = ascii(0, 4) == "GIF8"
        val isWebp = ascii(0, 4) == "RIFF" && ascii(8, 4) == "WEBP"
        val isMp4Family = ascii(4, 4) == "ftyp"
        val isImageBrand = isMp4Family && ascii(8, 4).lowercase() in IMAGE_BRANDS
        val isWebm = head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() && head[2] == 0xDF.toByte()

        return when {
            isGif -> {
                val gif = GifSource(file)
                if (gif.durationMs > 0) gif else StillSource(gif.frameAt(0).copy(Bitmap.Config.ARGB_8888, false), file)
            }
            isWebp -> AnimatedWebp.read(file.readBytes())?.let { WebpSource(it, file) } ?: StillSource(decodeStill(file), file)
            (isMp4Family && !isImageBrand) || isWebm -> VideoSource(file)
            else -> runCatching { StillSource(decodeStill(file), file) }
                .getOrElse { runCatching { VideoSource(file) }.getOrElse { throw UserError("No reconozco ese archivo") } }
        }
    }

    private fun decodeStill(file: File): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val m = max(w, h)
            if (m > 1600) {
                val f = 1600f / m
                d.setTargetSize(max(1, (w * f).toInt()), max(1, (h * f).toInt()))
            }
        }
}
