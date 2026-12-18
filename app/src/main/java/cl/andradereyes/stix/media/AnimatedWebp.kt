package cl.andradereyes.stix.media

import java.io.ByteArrayOutputStream

/**
 * Arma un WebP animado a partir de fotogramas WebP fijos (los que genera Bitmap.compress).
 * Android no trae codificador de WebP animado, pero el formato es solo un contenedor RIFF:
 * VP8X + ANIM + un ANMF por fotograma con los datos ALPH/VP8/VP8L de cada imagen.
 * Especificación: developers.google.com/speed/webp/docs/riff_container
 */
object AnimatedWebp {

    private class Chunk(val fourcc: String, val data: ByteArray)

    private fun parseChunks(webp: ByteArray): List<Chunk> {
        require(
            webp.size >= 12 &&
                String(webp, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(webp, 8, 4, Charsets.US_ASCII) == "WEBP"
        ) { "No es WebP" }
        val out = mutableListOf<Chunk>()
        var p = 12
        while (p + 8 <= webp.size) {
            val cc = String(webp, p, 4, Charsets.US_ASCII)
            val size = le32(webp, p + 4)
            val start = p + 8
            val end = (start + size).coerceAtMost(webp.size)
            out += Chunk(cc, webp.copyOfRange(start, end))
            p = start + size + (size and 1)
        }
        return out
    }

    /**
     * Un cuadro de la animación: una imagen WebP que se pinta en (x, y) del lienzo y dura [durationMs].
     * Si no cubre el lienzo entero, lo de afuera se queda como estaba en el cuadro anterior.
     */
    class Frame(val webp: ByteArray, val x: Int, val y: Int, val w: Int, val h: Int, var durationMs: Int)

    fun assemble(frames: List<ByteArray>, width: Int, height: Int, frameMs: Int): ByteArray =
        assemble(frames.map { Frame(it, 0, 0, width, height, frameMs) }, width, height)

    fun assemble(frames: List<Frame>, width: Int, height: Int): ByteArray {
        val body = ByteArrayOutputStream()

        val vp8x = ByteArray(10)
        vp8x[0] = (0x10 or 0x02).toByte() // alfa + animación
        put24(vp8x, 4, width - 1)
        put24(vp8x, 7, height - 1)
        writeChunk(body, "VP8X", vp8x)

        writeChunk(body, "ANIM", ByteArray(6)) // fondo transparente, loop infinito

        for (frame in frames) {
            val payload = ByteArrayOutputStream()
            require(frame.x % 2 == 0 && frame.y % 2 == 0) { "La posición de un cuadro debe ser par" }
            val header = ByteArray(16)
            put24(header, 0, frame.x / 2)
            put24(header, 3, frame.y / 2)
            put24(header, 6, frame.w - 1)
            put24(header, 9, frame.h - 1)
            put24(header, 12, frame.durationMs)
            header[15] = 0x02 // sin mezcla: el cuadro reemplaza lo que había en su rectángulo
            payload.write(header)
            parseChunks(frame.webp)
                .filter { it.fourcc == "ALPH" || it.fourcc == "VP8 " || it.fourcc == "VP8L" }
                .forEach { writeChunk(payload, it.fourcc, it.data) }
            writeChunk(body, "ANMF", payload.toByteArray())
        }

        val bytes = body.toByteArray()
        val out = ByteArrayOutputStream(bytes.size + 12)
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(le32Bytes(bytes.size + 4))
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        return out.toByteArray()
    }

    /** Un cuadro leído de un WebP animado, como imagen WebP suelta que Android sabe abrir. */
    class SourceFrame(
        val webp: ByteArray,
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int,
        val durationMs: Int,
        /** Se pinta encima de lo que había (si no, reemplaza su rectángulo). */
        val blend: Boolean,
        /** Al pasar al siguiente cuadro, su rectángulo vuelve a quedar transparente. */
        val dispose: Boolean,
    )

    class Animation(val width: Int, val height: Int, val frames: List<SourceFrame>)

    /** Lee un WebP animado; null si es un WebP fijo o no se entiende. */
    fun read(bytes: ByteArray): Animation? = runCatching {
        val chunks = parseChunks(bytes)
        val vp8x = chunks.firstOrNull { it.fourcc == "VP8X" } ?: return null
        if (vp8x.data.size < 10 || vp8x.data[0].toInt() and 0x02 == 0) return null
        val width = u24(vp8x.data, 4) + 1
        val height = u24(vp8x.data, 7) + 1
        val frames = chunks.filter { it.fourcc == "ANMF" && it.data.size > 16 }.map { anmf ->
            val d = anmf.data
            val w = u24(d, 6) + 1
            val h = u24(d, 9) + 1
            val flags = d[15].toInt()
            val sub = parseSubChunks(d, 16)
            SourceFrame(
                webp = standalone(sub, w, h),
                x = u24(d, 0) * 2,
                y = u24(d, 3) * 2,
                w = w,
                h = h,
                durationMs = u24(d, 12),
                blend = flags and 0x02 == 0,
                dispose = flags and 0x01 != 0,
            )
        }
        if (frames.size < 2) null else Animation(width, height, frames)
    }.getOrNull()

    private fun parseSubChunks(b: ByteArray, from: Int): List<Chunk> {
        val out = mutableListOf<Chunk>()
        var p = from
        while (p + 8 <= b.size) {
            val size = le32(b, p + 4)
            val start = p + 8
            if (size < 0 || start + size > b.size) break
            out += Chunk(String(b, p, 4, Charsets.US_ASCII), b.copyOfRange(start, start + size))
            p = start + size + (size and 1)
        }
        return out
    }

    /** Arma un WebP fijo con los datos de imagen de un cuadro. */
    private fun standalone(sub: List<Chunk>, w: Int, h: Int): ByteArray {
        val alph = sub.firstOrNull { it.fourcc == "ALPH" }
        val image = sub.first { it.fourcc == "VP8 " || it.fourcc == "VP8L" }
        val body = ByteArrayOutputStream()
        if (alph != null && image.fourcc == "VP8 ") {
            val vp8x = ByteArray(10)
            vp8x[0] = 0x10
            put24(vp8x, 4, w - 1)
            put24(vp8x, 7, h - 1)
            writeChunk(body, "VP8X", vp8x)
            writeChunk(body, "ALPH", alph.data)
        }
        writeChunk(body, image.fourcc, image.data)
        val bytes = body.toByteArray()
        val out = ByteArrayOutputStream(bytes.size + 12)
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(le32Bytes(bytes.size + 4))
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        return out.toByteArray()
    }

    private fun u24(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16)

    private fun writeChunk(out: ByteArrayOutputStream, fourcc: String, data: ByteArray) {
        out.write(fourcc.toByteArray(Charsets.US_ASCII))
        out.write(le32Bytes(data.size))
        out.write(data)
        if (data.size and 1 == 1) out.write(0)
    }

    private fun le32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun le32Bytes(v: Int) = byteArrayOf(
        (v and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(),
        ((v shr 24) and 0xFF).toByte(),
    )

    private fun put24(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v shr 8) and 0xFF).toByte()
        b[o + 2] = ((v shr 16) and 0xFF).toByte()
    }
}
