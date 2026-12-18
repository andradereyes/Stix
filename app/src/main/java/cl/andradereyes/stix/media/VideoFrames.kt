package cl.andradereyes.stix.media

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Lee fotogramas de un video de una sola pasada, en orden. Es mucho más rápido que pedir cada
 * fotograma por separado, porque no vuelve a buscar y decodificar desde el fotograma clave cada vez.
 */
internal object VideoFrames {
    private const val TIMEOUT_US = 10_000L
    private const val DEADLINE_MS = 60_000L

    /**
     * Entrega en [onFrame] el fotograma que se ve en cada momento de [timesMs] (en orden creciente):
     * el último que empezó antes de ese momento, aunque el video tenga cuadros de duración variable.
     * Lado mayor de a lo más [maxSide]. Si [onFrame] devuelve false o [cancelled] da true, se detiene.
     * Devuelve cuántos momentos alcanzó a entregar.
     */
    fun read(
        file: File,
        timesMs: List<Long>,
        maxSide: Int,
        rotation: Int,
        cancelled: () -> Boolean,
        onFrame: (Int, Bitmap) -> Boolean,
    ): Int {
        if (timesMs.isEmpty()) return 0
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        var next = 0
        try {
            ex.setDataSource(file.absolutePath)
            val track = (0 until ex.trackCount).first {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            val fps = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrNull()
                    ?: runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE).roundToInt() }.getOrDefault(30)
            } else 30
            val halfFrameUs = 500_000L / max(1, fps)
            val aspect = pixelAspect(format)

            val dec = MediaCodec.createDecoderByType(mime)
            codec = dec
            dec.configure(format, null, null, 0)
            dec.start()
            ex.seekTo(timesMs.first() * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            // Último fotograma ya convertido: es el que se ve hasta que empiece el siguiente.
            var prev: Bitmap? = null
            val deadline = System.currentTimeMillis() + DEADLINE_MS
            while (next < timesMs.size) {
                if (cancelled()) return next
                if (System.currentTimeMillis() > deadline) error("tiempo agotado")
                if (!inputDone) {
                    val i = dec.dequeueInputBuffer(0)
                    if (i >= 0) {
                        val n = ex.readSampleData(dec.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = dec.dequeueOutputBuffer(info, TIMEOUT_US)
                if (o < 0) continue
                val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                val pts = info.presentationTimeUs
                if (info.size > 0) {
                    // Los momentos que quedan antes de este cuadro muestran el anterior.
                    val before = prev
                    if (before != null) {
                        while (next < timesMs.size && timesMs[next] * 1000 < pts - halfFrameUs) {
                            if (!onFrame(next, before)) {
                                dec.releaseOutputBuffer(o, false)
                                return next
                            }
                            next++
                        }
                    }
                    if (next < timesMs.size) {
                        val image = dec.getOutputImage(o) ?: error("sin imagen")
                        val bmp = image.use { toBitmap(it, maxSide, rotation, aspect) }
                        prev = bmp
                        while (next < timesMs.size && timesMs[next] * 1000 < pts + halfFrameUs) {
                            if (!onFrame(next, bmp)) {
                                dec.releaseOutputBuffer(o, false)
                                return next
                            }
                            next++
                        }
                    }
                }
                dec.releaseOutputBuffer(o, false)
                if (eos) break
            }
            // Lo que pida más allá del final del video ve el último fotograma.
            val tail = prev
            if (tail != null) {
                while (next < timesMs.size) {
                    if (!onFrame(next, tail)) return next
                    next++
                }
            }
            return next
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            ex.release()
        }
    }

    /** Ancho de un píxel respecto de su alto (videos anamórficos de algunas cámaras). */
    private fun pixelAspect(format: MediaFormat): Float {
        val sw = runCatching { format.getInteger("sar-width") }.getOrDefault(1)
        val sh = runCatching { format.getInteger("sar-height") }.getOrDefault(1)
        if (sw <= 0 || sh <= 0) return 1f
        return (sw.toFloat() / sh).coerceIn(0.25f, 4f)
    }

    /**
     * YUV 4:2:0 a ARGB, achicando de paso. Solo lee los píxeles de salida, directo del búfer,
     * así que cuesta lo mismo con un video 4K que con uno chico.
     */
    private fun toBitmap(image: Image, maxSide: Int, rotation: Int, aspect: Float): Bitmap {
        require(image.format == ImageFormat.YUV_420_888) { "formato ${image.format}" }
        val crop = image.cropRect
        val w = crop.width()
        val h = crop.height()
        val shownW = max(1f, w * aspect)
        val f = min(1f, maxSide / max(shownW, h.toFloat()))
        val ow = max(1, (shownW * f).roundToInt())
        val oh = max(1, (h * f).roundToInt())

        val (yp, up, vp) = image.planes
        val y = yp.buffer
        val u = up.buffer
        val v = vp.buffer
        val yRow = yp.rowStride
        val yPix = yp.pixelStride
        val uRow = up.rowStride
        val uPix = up.pixelStride
        val vRow = vp.rowStride
        val vPix = vp.pixelStride
        val yMax = y.limit() - 1
        val uMax = u.limit() - 1
        val vMax = v.limit() - 1

        val out = IntArray(ow * oh)
        for (oy in 0 until oh) {
            val sy = crop.top + oy * h / oh
            val cy = sy / 2
            for (ox in 0 until ow) {
                val sx = crop.left + ox * w / ow
                val cx = sx / 2
                val yy = ((y.get(min(yMax, sy * yRow + sx * yPix)).toInt() and 0xFF) - 16).coerceAtLeast(0) * 1192
                val uu = (u.get(min(uMax, cy * uRow + cx * uPix)).toInt() and 0xFF) - 128
                val vv = (v.get(min(vMax, cy * vRow + cx * vPix)).toInt() and 0xFF) - 128
                val r = ((yy + 1634 * vv) shr 10).coerceIn(0, 255)
                val g = ((yy - 833 * vv - 400 * uu) shr 10).coerceIn(0, 255)
                val b = ((yy + 2066 * uu) shr 10).coerceIn(0, 255)
                out[oy * ow + ox] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val bmp = Bitmap.createBitmap(out, ow, oh, Bitmap.Config.ARGB_8888)
        if (rotation % 360 == 0) return bmp
        return Bitmap.createBitmap(bmp, 0, 0, ow, oh, Matrix().apply { postRotate(rotation.toFloat()) }, true)
    }
}
