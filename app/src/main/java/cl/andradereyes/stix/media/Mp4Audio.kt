package cl.andradereyes.stix.media

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/**
 * Escribe un .m4a mínimo (AAC en MP4) sin lista de edición, como lo exige WhatsApp,
 * y revisa un archivo con las mismas reglas antes de entregarlo.
 */
object Mp4Audio {
    private const val SAMPLES_PER_FRAME = 1024
    private val RATES = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)

    fun audioSpecificConfig(rate: Int): ByteArray {
        val idx = RATES.indexOf(rate).let { if (it < 0) 4 else it }
        val objectType = 2 // AAC LC
        val channels = 1
        val v = (objectType shl 11) or (idx shl 7) or (channels shl 3)
        return byteArrayOf((v shr 8).toByte(), v.toByte())
    }

    fun write(csd: ByteArray, frames: List<ByteArray>, rate: Int): ByteArray {
        val samples = frames.size.toLong() * SAMPLES_PER_FRAME
        val durationMs = samples * 1000 / rate

        val ftyp = box("ftyp") {
            writeBytes("M4A ")
            writeInt(0)
            writeBytes("M4A ")
            writeBytes("mp42")
            writeBytes("isom")
        }
        val mdatPayload = frames.sumOf { it.size }
        val chunkOffset = ftyp.size + 8

        val esds = fullBox("esds") {
            val decSpecific = descriptor(0x05, csd)
            val decConfig = descriptor(0x04, bytes {
                writeByte(0x40) // MPEG-4 audio
                writeByte(0x15) // flujo de audio
                writeByte(0); writeShort(0) // tamaño de búfer
                writeInt(128_000)
                writeInt(0)
                write(decSpecific)
            })
            val sl = descriptor(0x06, byteArrayOf(0x02))
            write(descriptor(0x03, bytes {
                writeShort(1)
                writeByte(0)
                write(decConfig)
                write(sl)
            }))
        }
        val mp4a = box("mp4a") {
            write(ByteArray(6))
            writeShort(1)
            write(ByteArray(8))
            writeShort(1) // canales
            writeShort(16)
            writeShort(0)
            writeShort(0)
            writeInt(rate shl 16)
            write(esds)
        }
        val stbl = box("stbl") {
            write(fullBox("stsd") { writeInt(1); write(mp4a) })
            write(fullBox("stts") { writeInt(1); writeInt(frames.size); writeInt(SAMPLES_PER_FRAME) })
            write(fullBox("stsc") { writeInt(1); writeInt(1); writeInt(frames.size); writeInt(1) })
            write(fullBox("stsz") { writeInt(0); writeInt(frames.size); frames.forEach { writeInt(it.size) } })
            write(fullBox("stco") { writeInt(1); writeInt(chunkOffset) })
        }
        val minf = box("minf") {
            write(fullBox("smhd") { writeShort(0); writeShort(0) })
            write(box("dinf") { write(fullBox("dref") { writeInt(1); write(fullBox("url ", flags = 1) {}) }) })
            write(stbl)
        }
        val mdia = box("mdia") {
            write(fullBox("mdhd") {
                writeInt(0); writeInt(0)
                writeInt(rate)
                writeInt(samples.toInt())
                writeShort(0x55C4) // "und"
                writeShort(0)
            })
            write(fullBox("hdlr") {
                writeInt(0)
                writeBytes("soun")
                write(ByteArray(12))
                writeBytes("SoundHandler")
                writeByte(0)
            })
            write(minf)
        }
        val trak = box("trak") {
            write(fullBox("tkhd", flags = 3) {
                writeInt(0); writeInt(0)
                writeInt(1)
                writeInt(0)
                writeInt(durationMs.toInt())
                write(ByteArray(8))
                writeShort(0); writeShort(0)
                writeShort(0x0100)
                writeShort(0)
                writeMatrix()
                writeInt(0); writeInt(0)
            })
            write(mdia)
        }
        val moov = box("moov") {
            write(fullBox("mvhd") {
                writeInt(0); writeInt(0)
                writeInt(1000)
                writeInt(durationMs.toInt())
                writeInt(0x00010000)
                writeShort(0x0100)
                write(ByteArray(10))
                writeMatrix()
                write(ByteArray(24))
                writeInt(2)
            })
            write(trak)
        }

        return bytes {
            write(ftyp)
            writeInt(8 + mdatPayload)
            writeBytes("mdat")
            frames.forEach { write(it) }
            write(moov)
        }
    }

    /** null si el archivo cumple lo que pide WhatsApp; si no, el motivo. */
    fun validate(bytes: ByteArray): String? =
        runCatching { check(bytes) }.getOrElse { "archivo dañado" }

    private fun check(bytes: ByteArray): String? {
        if (bytes.size > AudioClip.MAX_BYTES) return "pesa más de 256 KB"
        val top = runCatching { children(bytes, 0, bytes.size) }.getOrNull() ?: return "archivo dañado"
        if (top.firstOrNull()?.type != "ftyp") return "no empieza con ftyp"
        if (top.none { it.type == "mdat" }) return "no tiene datos de audio"
        val moov = top.firstOrNull { it.type == "moov" } ?: return "no tiene moov"
        val all = runCatching { tree(bytes, moov) }.getOrNull() ?: return "moov dañado"
        if (all.any { it.type == "edts" || it.type == "elst" }) return "tiene lista de edición"
        val mdhd = all.firstOrNull { it.type == "mdhd" } ?: return "no tiene mdhd"
        if (mdhd.end - mdhd.body < 24 || bytes[mdhd.body].toInt() != 0) return "mdhd inesperado"
        val timescale = readInt(bytes, mdhd.body + 4 + 8)
        val duration = readInt(bytes, mdhd.body + 4 + 12).toLong() and 0xFFFFFFFFL
        if (timescale <= 0 || duration <= 0) return "sin duración"
        if (duration > timescale.toLong() * 10) return "dura más de 10 s"
        val stsd = all.firstOrNull { it.type == "stsd" } ?: return "no tiene stsd"
        if (stsd.end - stsd.body < 16 || readInt(bytes, stsd.body + 4) < 1) return "stsd vacío"
        if (String(bytes, stsd.body + 8 + 4, 4, Charsets.US_ASCII) != "mp4a") return "no es AAC"
        return null
    }

    private data class Box(val type: String, val start: Int, val end: Int) {
        val body get() = start + 8
    }

    private val CONTAINERS = setOf("moov", "trak", "mdia", "minf", "stbl", "dinf", "edts")

    private fun tree(b: ByteArray, box: Box): List<Box> {
        val out = mutableListOf<Box>()
        children(b, box.body, box.end).forEach { c ->
            out += c
            if (c.type in CONTAINERS) out += tree(b, c)
        }
        return out
    }

    private fun children(b: ByteArray, from: Int, to: Int): List<Box> {
        val out = mutableListOf<Box>()
        var p = from
        while (p + 8 <= to) {
            val size = readInt(b, p)
            require(size >= 8 && size <= to - p)
            out += Box(String(b, p + 4, 4, Charsets.US_ASCII), p, p + size)
            p += size
        }
        require(p == to)
        return out
    }

    private fun readInt(b: ByteArray, p: Int): Int =
        ((b[p].toInt() and 0xFF) shl 24) or ((b[p + 1].toInt() and 0xFF) shl 16) or
            ((b[p + 2].toInt() and 0xFF) shl 8) or (b[p + 3].toInt() and 0xFF)

    private fun bytes(block: DataOutputStream.() -> Unit): ByteArray {
        val bos = ByteArrayOutputStream()
        DataOutputStream(bos).apply(block).flush()
        return bos.toByteArray()
    }

    private fun box(type: String, block: DataOutputStream.() -> Unit): ByteArray {
        val body = bytes(block)
        return bytes {
            writeInt(8 + body.size)
            writeBytes(type)
            write(body)
        }
    }

    private fun fullBox(type: String, flags: Int = 0, block: DataOutputStream.() -> Unit): ByteArray =
        box(type) {
            writeInt(flags and 0xFFFFFF)
            block()
        }

    private fun descriptor(tag: Int, payload: ByteArray): ByteArray = bytes {
        require(payload.size < 128)
        writeByte(tag)
        writeByte(payload.size)
        write(payload)
    }

    private fun DataOutputStream.writeMatrix() {
        intArrayOf(0x00010000, 0, 0, 0, 0x00010000, 0, 0, 0, 0x40000000).forEach { writeInt(it) }
    }
}
