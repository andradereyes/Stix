package cl.andradereyes.stix.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/** Recorta un video MP4 sin volver a codificarlo. */
object VideoTrim {

    /**
     * Copia de [src] a [out] lo que va de [fromMs] a [toMs], empezando en el cuadro clave anterior.
     * Devuelve en qué ms del original empieza la copia, o null si no se pudo.
     */
    fun trim(src: File, out: File, fromMs: Long, toMs: Long): Long? {
        val ex = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            ex.setDataSource(src.absolutePath)
            var video = -1
            for (i in 0 until ex.trackCount) {
                if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                    video = i
                    break
                }
            }
            if (video < 0) return null

            val baseUs = MediaExtractor().run {
                try {
                    setDataSource(src.absolutePath)
                    selectTrack(video)
                    seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    sampleTime.coerceAtLeast(0L)
                } finally {
                    release()
                }
            }

            val m = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            val tracks = HashMap<Int, Int>()
            var maxInput = 1 shl 20
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                val added = runCatching { m.addTrack(f) }.getOrNull() ?: if (i == video) return null else continue
                ex.selectTrack(i)
                tracks[i] = added
                if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) maxInput = maxOf(maxInput, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            }
            val vf = ex.getTrackFormat(video)
            if (vf.containsKey(MediaFormat.KEY_ROTATION)) m.setOrientationHint(vf.getInteger(MediaFormat.KEY_ROTATION))
            m.start()

            ex.seekTo(baseUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val buf = ByteBuffer.allocateDirect(maxInput)
            val info = MediaCodec.BufferInfo()
            val endUs = toMs * 1000
            var wroteVideo = false
            while (true) {
                val track = ex.sampleTrackIndex
                if (track < 0) break
                val t = ex.sampleTime
                if (t > endUs) break
                val dst = tracks[track]
                if (dst != null && t >= baseUs) {
                    buf.clear()
                    val size = ex.readSampleData(buf, 0)
                    if (size < 0) break
                    val key = ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    if (track == video && !wroteVideo && !key) {
                        ex.advance()
                        continue
                    }
                    info.set(0, size, t - baseUs, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    m.writeSampleData(dst, buf, info)
                    if (track == video) wroteVideo = true
                }
                if (!ex.advance()) break
            }
            m.stop()
            return if (wroteVideo) baseUs / 1000 else null
        } catch (e: Exception) {
            return null
        } finally {
            runCatching { muxer?.release() }
            ex.release()
        }
    }
}
