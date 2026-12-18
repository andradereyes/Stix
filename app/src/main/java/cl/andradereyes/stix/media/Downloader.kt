package cl.andradereyes.stix.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import cl.andradereyes.stix.UserError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Convierte un link (tweet, post, página o archivo directo) en un archivo local.
 *
 * - X / Twitter: API pública de FxTwitter (api.fxtwitter.com), con d.fixupx.com de respaldo.
 * - Instagram, TikTok, Reddit, Bluesky: se prueba primero el servicio "fix" de embeds de cada red.
 * - Cualquier otra página: se busca og:video / og:image en el HTML.
 * - Links directos a imagen o video: se descargan tal cual.
 */
object Downloader {

    private val URL_REGEX = Regex("""https?://[^\s<>"']+""")
    private const val UA_BROWSER =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"

    // Los servicios de embeds devuelven las etiquetas og:video a los bots de vista previa.
    private const val UA_PREVIEW = "Mozilla/5.0 (compatible; Discordbot/2.0; +https://discordapp.com)"
    private const val MAX_BYTES = 60L * 1024 * 1024
    private const val THUMB_MAX_BYTES = 2 * 1024 * 1024
    private const val THUMB_SIDE = 200
    private const val PROGRESS_INTERVAL_NS = 60_000_000L

    enum class Stage { SEARCH, DOWNLOAD, OPEN }

    private data class ProbeResult(val mediaUrl: String, val thumbUrl: String?)

    private val TWITTER_HOSTS = listOf(
        "twitter.com", "x.com", "fxtwitter.com", "fixupx.com", "vxtwitter.com", "fixvx.com",
    )
    private val FIXERS = mapOf(
        "instagram.com" to "kkinstagram.com",
        "tiktok.com" to "tnktok.com",
        "reddit.com" to "rxddit.com",
        "bsky.app" to "fxbsky.app",
    )

    fun extractUrl(text: String): String? =
        URL_REGEX.find(text)?.value?.trimEnd('.', ',', ')', ']', '!', '?')

    /**
     * Descarga el medio del link y lo abre con [reader]. Si una URL candidata falla
     * (descarga o lectura), prueba la siguiente.
     */
    suspend fun <T> fetch(
        url: String,
        dir: File,
        onStage: (Stage, String, String?, Float?) -> Unit,
        onThumb: (Bitmap) -> Unit = {},
        reader: (File) -> T,
    ): T = withContext(Dispatchers.IO) {
        val uri = Uri.parse(url)
        val host = (uri.host ?: throw UserError("Ese link no es válido"))
            .lowercase().removePrefix("www.").removePrefix("mobile.").removePrefix("m.")
        onStage(Stage.SEARCH, "Buscando el video", host, null)
        coroutineScope {
            var thumbJob: Job? = null
            fun startThumb(thumbUrl: String?) {
                val clean = thumbUrl?.takeIf { it.startsWith("http") } ?: return
                if (thumbJob != null) return
                thumbJob = CoroutineScope(Dispatchers.IO).launch {
                    val bmp = try {
                        downloadThumb(clean)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (bmp != null) onThumb(bmp)
                }
            }
            try {
                val candidates = if (TWITTER_HOSTS.any { host == it || host.endsWith(".$it") }) {
                    twitterCandidates(uri, ::startThumb)
                } else {
                    listOf(genericMedia(uri, host, ::startThumb))
                }
                // Se guarda el primer error: suele ser el más informativo.
                var firstError: Exception? = null
                for ((i, media) in candidates.distinct().withIndex()) {
                    try {
                        val label = if (i == 0) "Descargando" else "Probando otra calidad"
                        onStage(Stage.DOWNLOAD, label, null, null)
                        val file = download(media, dir) { downloaded, total ->
                            if (total > 0) {
                                val detail = "${formatMb(downloaded)} de ${formatMb(total)} MB"
                                val p = (downloaded.toFloat() / total).coerceIn(0f, 1f)
                                onStage(Stage.DOWNLOAD, label, detail, p)
                            } else {
                                onStage(Stage.DOWNLOAD, label, "${formatMb(downloaded)} MB", null)
                            }
                        }
                        onStage(Stage.OPEN, "Abriendo", null, 1f)
                        return@coroutineScope reader(file)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (firstError == null) firstError = e
                    }
                }
                throw firstError ?: UserError("No pude descargar nada de ese link")
            } finally {
                thumbJob?.cancel()
            }
        }
    }

    /** URLs a probar para un tweet, de la más confiable a la menos. */
    private fun twitterCandidates(uri: Uri, onThumbUrl: (String?) -> Unit): List<String> {
        val path = uri.path ?: ""
        val id = Regex("""/status(?:es)?/(\d+)""").find(path)?.groupValues?.get(1)
            ?: throw UserError("No encontré el tweet en ese link")
        val index = Regex("""/(?:photo|video)/(\d+)""").find(path)?.groupValues?.get(1)?.toIntOrNull()
        val out = mutableListOf<String>()

        // API v2 (respuesta en "status") y v1 (respuesta en "tweet"), por si una de las dos cambia.
        var sawPost = false
        for (api in listOf("https://api.fxtwitter.com/2/status/$id", "https://api.fxtwitter.com/status/$id")) {
            val json = runCatching { JSONObject(readText(api)) }.getOrNull() ?: continue
            val post = json.optJSONObject("status") ?: json.optJSONObject("tweet") ?: continue
            sawPost = true
            val items = mediaItems(post).ifEmpty {
                // Si el tweet cita a otro que sí tiene el video, se usa ese.
                post.optJSONObject("quote")?.let { mediaItems(it) } ?: emptyList()
            }
            if (items.isNotEmpty()) {
                val chosen = items[((index ?: 1) - 1).coerceIn(0, items.size - 1)]
                onThumbUrl(thumbUrlFor(chosen))
                out += urlsFor(chosen)
            }
        }
        if (sawPost && out.isEmpty()) throw UserError("Ese tweet no tiene fotos ni videos")
        // Respaldo: enlaces directos de los servicios de embeds.
        out += "https://d.fixupx.com$path"
        out += "https://d.fxtwitter.com$path"
        return out
    }

    private fun thumbUrlFor(item: JSONObject): String? {
        for (key in listOf("thumbnail_url", "thumbnail")) {
            val u = item.optString(key)
            if (u.startsWith("http")) return u
        }
        return null
    }

    private fun mediaItems(post: JSONObject): List<JSONObject> {
        val media = post.optJSONObject("media") ?: return emptyList()
        for (key in listOf("all", "videos", "photos")) {
            val arr = media.optJSONArray(key) ?: continue
            val items = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            if (items.isNotEmpty()) return items
        }
        return emptyList()
    }

    /**
     * Orden de prueba: MP4 de calidad media primero (descarga rápida y casi siempre H.264,
     * que Android lee sin problemas), después los más pesados, y al final la URL principal.
     * Nunca listas HLS (.m3u8).
     */
    private fun urlsFor(item: JSONObject): List<String> {
        val out = mutableListOf<String>()
        val variants = item.optJSONArray("variants") ?: item.optJSONArray("formats")
        if (variants != null) {
            val mp4 = (0 until variants.length())
                .mapNotNull { variants.optJSONObject(it) }
                .filter {
                    val u = it.optString("url")
                    u.startsWith("http") && !u.contains(".m3u8") &&
                        (it.optString("content_type") == "video/mp4" || it.optString("container") == "mp4" ||
                            u.substringBefore('?').endsWith(".mp4"))
                }
            val (light, heavy) = mp4.partition { it.optLong("bitrate", 0) <= 2_500_000 }
            light.sortedByDescending { it.optLong("bitrate", 0) }.forEach { out += it.optString("url") }
            heavy.sortedBy { it.optLong("bitrate", 0) }.forEach { out += it.optString("url") }
        }
        item.optString("url").takeIf { it.startsWith("http") && !it.contains(".m3u8") }?.let { out += it }
        return out
    }

    private fun genericMedia(uri: Uri, host: String, onThumbUrl: (String?) -> Unit): String {
        val candidates = buildList {
            FIXERS.entries.firstOrNull { host == it.key || host.endsWith("." + it.key) }?.let {
                add(uri.buildUpon().authority(it.value).build().toString())
            }
            add(uri.toString())
        }
        for (c in candidates) {
            val found = runCatching { probe(c) }.getOrNull()
            if (found != null) {
                onThumbUrl(found.thumbUrl)
                return found.mediaUrl
            }
        }
        throw UserError("No encontré un video o una imagen en ese link")
    }

    /** Devuelve la URL del medio si la página lo es o lo declara en sus etiquetas og. */
    private fun probe(url: String): ProbeResult? {
        val conn = open(url, UA_PREVIEW)
        try {
            val type = conn.contentType?.lowercase() ?: ""
            if (type.startsWith("image/") || type.startsWith("video/")) {
                return ProbeResult(conn.url.toString(), null)
            }
            if (!type.contains("html")) return null
            val html = conn.inputStream.use { String(readLimited(it, 1_500_000)) }
            return findMeta(html, conn.url)
        } finally {
            conn.disconnect()
        }
    }

    private val META = Regex("""<meta\s[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATTR = Regex("""([a-zA-Z:_-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")

    private fun findMeta(html: String, base: URL): ProbeResult? {
        val tags = HashMap<String, String>()
        META.findAll(html).forEach { m ->
            val attrs = ATTR.findAll(m.value).associate {
                it.groupValues[1].lowercase() to it.groupValues[2].ifEmpty { it.groupValues[3] }
            }
            val key = (attrs["property"] ?: attrs["name"])?.lowercase() ?: return@forEach
            val content = attrs["content"]?.takeIf { it.isNotBlank() } ?: return@forEach
            tags.putIfAbsent(key, content.replace("&amp;", "&"))
        }
        val videoOrder = listOf("og:video:secure_url", "og:video:url", "og:video", "twitter:player:stream")
        val imageOrder = listOf("og:image:secure_url", "og:image", "twitter:image", "twitter:image:src")
        // Las listas de streaming (HLS, DASH) no se pueden abrir como archivo: mejor la imagen.
        val video = videoOrder.firstNotNullOfOrNull { key -> tags[key]?.takeUnless(::isStreamList) }
        val image = imageOrder.firstNotNullOfOrNull { key -> tags[key]?.takeUnless(::isStreamList) }
        val found = video ?: image ?: return null
        val mediaUrl = URL(base, found).toString()
        val thumbUrl = image?.let { runCatching { URL(base, it).toString() }.getOrNull() }
            ?.takeIf { it != mediaUrl }
        return ProbeResult(mediaUrl, thumbUrl)
    }

    private fun isStreamList(url: String): Boolean {
        val path = url.substringBefore('?').lowercase()
        return path.endsWith(".m3u8") || path.endsWith(".mpd")
    }

    private fun download(url: String, dir: File, onProgress: (Long, Long) -> Unit): File {
        val conn = open(url, UA_BROWSER)
        try {
            val type = conn.contentType?.lowercase() ?: ""
            if (type.contains("html") || type.contains("mpegurl") || type.contains("dash+xml")) {
                throw UserError("Ese link no lleva a un video o una imagen")
            }
            val length = conn.contentLengthLong
            if (length > MAX_BYTES) throw UserError("El archivo es demasiado grande")
            if (length > 0) onProgress(0L, length)
            val file = File(dir, "in_${System.currentTimeMillis()}")
            conn.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    var lastReport = System.nanoTime() - PROGRESS_INTERVAL_NS
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) throw UserError("El archivo es demasiado grande")
                        out.write(buf, 0, n)
                        val now = System.nanoTime()
                        if (now - lastReport >= PROGRESS_INTERVAL_NS) {
                            lastReport = now
                            onProgress(total, length)
                        }
                    }
                    if (total > 0) onProgress(total, length)
                }
            }
            return file
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadThumb(url: String): Bitmap? {
        val conn = open(url, UA_BROWSER, connectTimeoutMs = 5_000, readTimeoutMs = 8_000)
        try {
            val type = conn.contentType?.lowercase() ?: ""
            if (type.contains("html")) return null
            val length = conn.contentLengthLong
            if (length > THUMB_MAX_BYTES) return null
            val bytes = conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (out.size() + n > THUMB_MAX_BYTES) return null
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            if (bytes.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / (sample * 2) >= THUMB_SIDE) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            val thumb = StickerRenderer.thumb(decoded, THUMB_SIDE)
            if (thumb !== decoded) decoded.recycle()
            return thumb
        } finally {
            conn.disconnect()
        }
    }

    private fun formatMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f", mb).replace('.', ',')
    }

    private fun readText(url: String): String {
        val conn = open(url, "Stix/1.0 (Android)")
        try {
            return conn.inputStream.use { String(readLimited(it, 2_000_000)) }
        } finally {
            conn.disconnect()
        }
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < limit) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Abre la conexión siguiendo redirecciones (también de http a https). */
    private fun open(
        url: String,
        ua: String,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 30_000,
    ): HttpURLConnection {
        var current = URL(url)
        repeat(6) {
            val c = (current.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Accept", "*/*")
            }
            val code = c.responseCode
            if (code in 300..399) {
                val location = c.getHeaderField("Location")
                c.disconnect()
                if (location == null) throw UserError("El sitio respondió algo raro")
                current = URL(current, location)
                return@repeat
            }
            if (code >= 400) {
                c.disconnect()
                throw UserError("El sitio respondió con error $code")
            }
            return c
        }
        throw UserError("Demasiadas redirecciones")
    }
}
