package cl.andradereyes.stix.media

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import cl.andradereyes.stix.UserError
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Sonidos para stickers de WhatsApp: saca un tramo de audio de un video o de un archivo,
 * lo deja en mono y normalizado, y lo entrega como .m4a (AAC) que cumple las reglas de WhatsApp
 * (github.com/WhatsApp/stickers, Android/README.md, "Sticker sounds").
 */
object AudioClip {
    /** WhatsApp acepta hasta 10 s; se deja margen para el relleno que agrega el codificador AAC. */
    const val MAX_MS = 9_500L
    const val MAX_BYTES = 256 * 1024
    private const val RATE = 44_100
    private val BITRATES = intArrayOf(64_000, 48_000, 32_000, 24_000)
    private const val TIMEOUT_US = 10_000L
    private const val DEADLINE_MS = 30_000L

    fun hasAudio(file: File): Boolean = runCatching {
        MediaExtractor().run {
            try {
                setDataSource(file.absolutePath)
                audioTrack(this) >= 0
            } finally {
                release()
            }
        }
    }.getOrDefault(false)

    fun durationMs(file: File): Long = runCatching {
        MediaExtractor().run {
            try {
                setDataSource(file.absolutePath)
                val t = audioTrack(this)
                if (t < 0) 0L else getTrackFormat(t).getLong(MediaFormat.KEY_DURATION) / 1000
            } finally {
                release()
            }
        }
    }.getOrDefault(0L)

    /** Forma de onda de todo el audio, en [bins] barras de 0 a 1. */
    fun envelope(file: File, bins: Int, totalMs: Long): FloatArray {
        val peaks = FloatArray(bins)
        if (totalMs <= 0) return peaks
        val totalUs = totalMs * 1000
        decode(file, 0L, Long.MAX_VALUE) { firstUs, rate, mono, count ->
            for (i in 0 until count) {
                val us = firstUs + i * 1_000_000L / rate
                val b = (us * bins / totalUs).toInt()
                if (b in 0 until bins) peaks[b] = max(peaks[b], abs(mono[i]))
            }
        }
        val top = peaks.maxOrNull() ?: 0f
        if (top > 0f) for (i in peaks.indices) peaks[i] = peaks[i] / top
        return peaks
    }

    /** Sonido listo para WhatsApp, del tramo [startMs, startMs + lenMs) del archivo. */
    fun make(file: File, startMs: Long, lenMs: Long): ByteArray {
        val len = min(lenMs, MAX_MS)
        if (len < 200) throw UserError("El tramo de sonido es muy corto")
        var srcRate = RATE
        val samples = FloatList()
        val startUs = startMs * 1000
        val endUs = startUs + len * 1000
        decode(file, startUs, endUs) { firstUs, rate, mono, count ->
            srcRate = rate
            for (i in 0 until count) {
                val us = firstUs + i * 1_000_000L / rate
                if (us in startUs until endUs) samples.add(mono[i])
            }
        }
        if (samples.size == 0) throw UserError("Ese tramo no tiene sonido")
        var pcm = samples.toArray()
        if (srcRate != RATE) pcm = resample(pcm, srcRate, RATE)
        val maxSamples = (MAX_MS * RATE / 1000).toInt()
        if (pcm.size > maxSamples) pcm = pcm.copyOf(maxSamples)
        if (pcm.size < RATE / 5) throw UserError("El tramo de sonido es muy corto")

        val peak = pcm.maxOf { abs(it) }
        if (peak < 0.002f) throw UserError("Ese tramo está en silencio")
        val gain = min(0.89f / peak, 4f)
        val fade = min(RATE / 100, pcm.size / 4)
        val shorts = ShortArray(pcm.size) { i ->
            val edge = min(i, pcm.size - 1 - i)
            val f = if (edge < fade) edge.toFloat() / fade else 1f
            (pcm[i] * gain * f * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }

        for (bitrate in BITRATES) {
            val (csd, frames) = encodeAac(shorts, RATE, bitrate)
            val bytes = Mp4Audio.write(csd, frames, RATE)
            if (Mp4Audio.validate(bytes) == null) return bytes
        }
        throw UserError("No pude dejar el sonido como lo pide WhatsApp")
    }

    private fun audioTrack(ex: MediaExtractor): Int =
        (0 until ex.trackCount).firstOrNull {
            ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: -1

    private fun interface Sink {
        fun chunk(firstUs: Long, rate: Int, mono: FloatArray, count: Int)
    }

    /** Decodifica el audio entre [startUs] y [endUs] y lo entrega en mono, por trozos. */
    private fun decode(file: File, startUs: Long, endUs: Long, sink: Sink) {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(file.absolutePath)
            val track = audioTrack(ex)
            if (track < 0) throw UserError("Ese archivo no tiene sonido")
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            if (startUs > 0) ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val dec = try {
                MediaCodec.createDecoderByType(mime)
            } catch (e: Exception) {
                throw UserError("No puedo leer el sonido de ese archivo")
            }
            codec = dec
            dec.configure(format, null, null, 0)
            dec.start()

            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE, RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 1)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            var mono = FloatArray(0)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            val deadline = System.currentTimeMillis() + DEADLINE_MS

            while (true) {
                if (System.currentTimeMillis() > deadline) throw UserError("El sonido tardó demasiado en procesarse")
                if (!inputDone) {
                    val i = dec.dequeueInputBuffer(0)
                    if (i >= 0) {
                        val buf = dec.getInputBuffer(i)!!
                        val n = try {
                            ex.readSampleData(buf, 0)
                        } catch (e: IllegalArgumentException) {
                            throw UserError("No puedo leer el sonido de ese archivo")
                        }
                        if (n < 0 || ex.sampleTime > endUs) {
                            dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = dec.dequeueOutputBuffer(info, TIMEOUT_US)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = dec.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    if (encoding != AudioFormat.ENCODING_PCM_16BIT && encoding != AudioFormat.ENCODING_PCM_FLOAT) {
                        throw UserError("No puedo leer el sonido de ese archivo")
                    }
                } else if (o >= 0) {
                    val buf = dec.getOutputBuffer(o)!!
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    buf.order(ByteOrder.nativeOrder())
                    val ch = max(1, channels)
                    val frames = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) info.size / 4 / ch else info.size / 2 / ch
                    if (mono.size < frames) mono = FloatArray(frames)
                    if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                        val fb = buf.asFloatBuffer()
                        for (k in 0 until frames) {
                            var s = 0f
                            for (c in 0 until ch) s += fb.get(k * ch + c)
                            mono[k] = s / ch
                        }
                    } else {
                        val sb = buf.asShortBuffer()
                        for (k in 0 until frames) {
                            var s = 0f
                            for (c in 0 until ch) s += sb.get(k * ch + c) / 32768f
                            mono[k] = s / ch
                        }
                    }
                    if (frames > 0 && info.presentationTimeUs < endUs) sink.chunk(info.presentationTimeUs, rate, mono, frames)
                    dec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            ex.release()
        }
    }

    private fun resample(src: FloatArray, from: Int, to: Int): FloatArray {
        val n = (src.size.toLong() * to / from).toInt()
        return FloatArray(n) { i ->
            val pos = i.toDouble() * from / to
            val a = pos.toInt().coerceAtMost(src.size - 1)
            val b = (a + 1).coerceAtMost(src.size - 1)
            val t = (pos - a).toFloat()
            src[a] * (1 - t) + src[b] * t
        }
    }

    /** Codifica PCM mono de 16 bits a AAC-LC. Devuelve la configuración del códec y los cuadros. */
    private fun encodeAac(pcm: ShortArray, rate: Int, bitrate: Int): Pair<ByteArray, List<ByteArray>> {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var csd: ByteArray? = null
        val frames = ArrayList<ByteArray>()
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var pos = 0
            var inputDone = false
            val deadline = System.currentTimeMillis() + DEADLINE_MS
            while (true) {
                if (System.currentTimeMillis() > deadline) throw UserError("El sonido tardó demasiado en procesarse")
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(0)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        buf.clear()
                        buf.order(ByteOrder.nativeOrder())
                        val n = min(pcm.size - pos, buf.remaining() / 2)
                        val pts = pos * 1_000_000L / rate
                        if (n <= 0) {
                            codec.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            for (k in 0 until n) buf.putShort(pcm[pos + k])
                            codec.queueInputBuffer(i, 0, n * 2, pts, 0)
                            pos += n
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                if (o >= 0) {
                    val buf = codec.getOutputBuffer(o)!!
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val bytes = ByteArray(info.size).also { buf.get(it) }
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        if (bytes.isNotEmpty()) csd = bytes
                    } else if (bytes.isNotEmpty()) {
                        frames += bytes
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && csd == null) {
                    codec.outputFormat.getByteBuffer("csd-0")?.duplicate()?.let { b ->
                        if (b.remaining() > 0) csd = ByteArray(b.remaining()).also { b.get(it) }
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
        if (frames.isEmpty()) throw UserError("No pude codificar el sonido")
        return (csd ?: Mp4Audio.audioSpecificConfig(rate)) to frames
    }

    private class FloatList {
        private var data = FloatArray(RATE)
        var size = 0
            private set

        fun add(v: Float) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }

        fun toArray(): FloatArray = data.copyOf(size)
    }
}
