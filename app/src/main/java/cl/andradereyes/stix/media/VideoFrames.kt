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
     * Entrega en [onFrame] el fotograma que se ve en cada momento de [timesMs] (en orden creciente),
     * con su lado mayor de a lo más [maxSide]. Si [onFrame] devuelve false, se detiene.
     * Devuelve cuántos momentos alcanzó a entregar.
     */
    fun read(
        file: File,
        timesMs: List<Long>,
        maxSide: Int,
        rotation: Int,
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

            val dec = MediaCodec.createDecoderByType(mime)
            codec = dec
            dec.configure(format, null, null, 0)
            dec.start()
            ex.seekTo(timesMs.first() * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var last: Bitmap? = null
            val deadline = System.currentTimeMillis() + DEADLINE_MS
            while (next < timesMs.size) {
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
                val wanted = next < timesMs.size && timesMs[next] * 1000 < pts + halfFrameUs
                if (info.size > 0 && wanted) {
                    val image = dec.getOutputImage(o) ?: error("sin imagen")
                    val bmp = image.use { toBitmap(it, maxSide, rotation) }
                    last = bmp
                    while (next < timesMs.size && timesMs[next] * 1000 < pts + halfFrameUs) {
                        if (!onFrame(next, bmp)) {
                            dec.releaseOutputBuffer(o, false)
                            return next
                        }
                        next++
                    }
                }
                dec.releaseOutputBuffer(o, false)
                if (eos) break
            }
            // Lo que pida más allá del final del video ve el último fotograma.
            val tail = last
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

    /** YUV 4:2:0 a ARGB, achicando de paso. Solo calcula los píxeles de salida. */
    private fun toBitmap(image: Image, maxSide: Int, rotation: Int): Bitmap {
        require(image.format == ImageFormat.YUV_420_888) { "formato ${image.format}" }
        val crop = image.cropRect
        val w = crop.width()
        val h = crop.height()
        val f = min(1f, maxSide.toFloat() / max(w, h))
        val ow = max(1, (w * f).roundToInt())
        val oh = max(1, (h * f).roundToInt())

        val (yp, up, vp) = image.planes
        val y = ByteArray(yp.buffer.remaining()).also { yp.buffer.get(it) }
        val u = ByteArray(up.buffer.remaining()).also { up.buffer.get(it) }
        val v = ByteArray(vp.buffer.remaining()).also { vp.buffer.get(it) }
        val yRow = yp.rowStride
        val yPix = yp.pixelStride
        val uRow = up.rowStride
        val uPix = up.pixelStride
        val vRow = vp.rowStride
        val vPix = vp.pixelStride

        val out = IntArray(ow * oh)
        for (oy in 0 until oh) {
            val sy = crop.top + oy * h / oh
            val cy = sy / 2
            for (ox in 0 until ow) {
                val sx = crop.left + ox * w / ow
                val cx = sx / 2
                val yy = ((y[sy * yRow + sx * yPix].toInt() and 0xFF) - 16).coerceAtLeast(0) * 1192
                val uu = (u[cy * uRow + cx * uPix].toInt() and 0xFF) - 128
                val vv = (v[cy * vRow + cx * vPix].toInt() and 0xFF) - 128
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
