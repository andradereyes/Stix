package cl.andradereyes.stix.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Un pack de WhatsApp. WhatsApp no deja mezclar stickers animados y fijos en el mismo pack. */
data class Pack(
    val id: String,
    val name: String,
    val animated: Boolean,
    val version: Int,
    val stickers: List<String>,
    /** Versión que se mandó a WhatsApp la última vez. Si es menor que [version], hay que actualizar. */
    val sentVersion: Int = 0,
    /** Sticker → archivo .m4a con su sonido. */
    val sounds: Map<String, String> = emptyMap(),
    /**
     * Versión de WhatsApp que rechazó este pack con sonidos. Mientras sea la instalada,
     * el pack se entrega sin sonidos; al actualizar WhatsApp se vuelve a intentar con ellos.
     */
    val soundsRejectedBy: String? = null,
    /** Sticker → nombre interno en la app (no se manda a WhatsApp). */
    val titles: Map<String, String> = emptyMap(),
) {
    val needsUpdate get() = version > sentVersion
    val hasSounds get() = sounds.isNotEmpty()
    fun titleOf(name: String): String =
        titles[name] ?: stickers.indexOf(name).let { if (it >= 0) "Sticker ${it + 1}" else "Sticker" }
}

/**
 * Guarda los stickers en la memoria interna de la app:
 * files/packs/index.json y files/packs/<id>/<sticker>.webp (+ .m4a) + tray.png
 */
class StickerStore(context: Context) {

    private val root = File(context.filesDir, "packs").apply { mkdirs() }
    private val index = File(root, "index.json")

    fun packDir(id: String) = File(root, id)
    fun stickerFile(packId: String, name: String) = File(packDir(packId), name)
    fun trayFile(packId: String) = File(packDir(packId), TRAY)

    fun packs(): List<Pack> = synchronized(LOCK) { readPacks() }

    private fun readPacks(): List<Pack> {
        if (!index.exists()) return emptyList()
        val arr = runCatching { JSONArray(index.readText()) }.getOrElse { return emptyList() }
        // Un pack dañado no esconde los demás.
        return (0 until arr.length()).mapNotNull { i ->
            runCatching {
                val o = arr.getJSONObject(i)
                val st = o.getJSONArray("stickers")
                val snd = o.optJSONObject("sounds")
                val ttl = o.optJSONObject("titles")
                Pack(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    animated = o.getBoolean("animated"),
                    version = o.getInt("version"),
                    stickers = List(st.length()) { st.getString(it) },
                    sentVersion = o.optInt("sentVersion", 0),
                    sounds = snd?.keys()?.asSequence()?.associateWith { snd.getString(it) } ?: emptyMap(),
                    soundsRejectedBy = o.optString("soundsRejectedBy").ifEmpty { null },
                    titles = ttl?.keys()?.asSequence()?.associateWith { ttl.getString(it) } ?: emptyMap(),
                )
            }.getOrNull()
        }
    }

    fun add(bytes: ByteArray, animated: Boolean, sound: ByteArray? = null): Pack = synchronized(LOCK) { addLocked(bytes, animated, sound) }

    private fun addLocked(bytes: ByteArray, animated: Boolean, sound: ByteArray?): Pack {
        val packs = packs().toMutableList()
        var pack = packs.lastOrNull { it.animated == animated && it.stickers.size < MAX_PER_PACK }
        if (pack == null) {
            val n = packs.count { it.animated == animated } + 1
            pack = Pack(
                id = "stix_${if (animated) "a" else "s"}_${System.currentTimeMillis()}",
                name = if (animated) "Animados $n" else "Stickers $n",
                animated = animated,
                version = 0,
                stickers = emptyList(),
            )
            packs += pack
        }
        packDir(pack.id).mkdirs()
        val stamp = System.currentTimeMillis()
        val name = "s$stamp.webp"
        stickerFile(pack.id, name).writeBytes(bytes)
        val soundName = sound?.let { "s$stamp.m4a".also { n -> stickerFile(pack.id, n).writeBytes(it) } }

        val updated = pack.copy(
            version = pack.version + 1,
            stickers = pack.stickers + name,
            sounds = if (soundName != null) pack.sounds + (name to soundName) else pack.sounds,
        )
        packs[packs.indexOfFirst { it.id == updated.id }] = updated
        if (!trayFile(updated.id).exists()) makeTray(updated)
        write(packs)
        return updated
    }

    fun replace(packId: String, name: String, bytes: ByteArray, sound: ByteArray? = null): Pack? =
        synchronized(LOCK) { replaceLocked(packId, name, bytes, sound) }

    private fun replaceLocked(packId: String, name: String, bytes: ByteArray, sound: ByteArray?): Pack? {
        val packs = packs().toMutableList()
        val i = packs.indexOfFirst { it.id == packId }
        if (i < 0) return null
        val pack = packs[i]
        if (name !in pack.stickers) return null

        packDir(pack.id).mkdirs()
        stickerFile(pack.id, name).writeBytes(bytes)

        val stem = name.removeSuffix(".webp")
        val soundName = "$stem.m4a"
        val prevSound = pack.sounds[name]
        val newSounds = if (sound != null) {
            if (prevSound != null && prevSound != soundName) stickerFile(pack.id, prevSound).delete()
            stickerFile(pack.id, soundName).writeBytes(sound)
            pack.sounds + (name to soundName)
        } else {
            stickerFile(pack.id, soundName).delete()
            if (prevSound != null && prevSound != soundName) stickerFile(pack.id, prevSound).delete()
            pack.sounds - name
        }

        val updated = pack.copy(
            version = pack.version + 1,
            sounds = newSounds,
        )
        packs[i] = updated
        if (updated.stickers.firstOrNull() == name) makeTray(updated)
        write(packs)
        return updated
    }

    fun delete(packId: String, name: String) = synchronized(LOCK) { deleteLocked(packId, name) }

    private fun deleteLocked(packId: String, name: String) {
        val packs = packs().toMutableList()
        val i = packs.indexOfFirst { it.id == packId }
        if (i < 0) return
        val pack = packs[i]
        val remaining = pack.stickers - name
        // Primero el índice y después los archivos: así nunca queda listado un archivo que no existe.
        if (remaining.isEmpty()) {
            packs.removeAt(i)
            write(packs)
            packDir(pack.id).deleteRecursively()
        } else {
            val updated = pack.copy(
                version = pack.version + 1,
                stickers = remaining,
                sounds = pack.sounds - name,
                titles = pack.titles - name,
            )
            packs[i] = updated
            write(packs)
            stickerFile(pack.id, name).delete()
            pack.sounds[name]?.let { stickerFile(pack.id, it).delete() }
            val stem = name.removeSuffix(".webp")
            if (stem.isNotEmpty()) {
                packDir(pack.id).listFiles { f -> f.name.startsWith("$stem.") }?.forEach { it.delete() }
            }
            if (pack.stickers.firstOrNull() == name) makeTray(updated)
        }
    }

    /** Cambia el nombre que muestra WhatsApp. Devuelve false si el nombre no sirve. */
    fun rename(packId: String, newName: String): Boolean {
        val clean = cleanName(newName) ?: return false
        update(packId) { if (it.name == clean) it else it.copy(name = clean, version = it.version + 1) }
        return true
    }

    /** Cambia el nombre interno del sticker (solo en la app, no se manda a WhatsApp). */
    fun renameSticker(packId: String, name: String, title: String): Boolean {
        val clean = cleanName(title) ?: return false
        update(packId) {
            if (name !in it.stickers || it.titles[name] == clean) it
            else it.copy(titles = it.titles + (name to clean))
        }
        return true
    }

    fun markSent(packId: String) = update(packId) { it.copy(sentVersion = it.version) }

    /** WhatsApp [whatsAppVersion] rechazó el pack con sonidos: se entrega sin ellos y con versión nueva. */
    fun rejectSounds(packId: String, whatsAppVersion: String) =
        update(packId) { it.copy(soundsRejectedBy = whatsAppVersion, version = it.version + 1) }

    private fun update(packId: String, change: (Pack) -> Pack) = synchronized(LOCK) { updateLocked(packId, change) }

    private fun updateLocked(packId: String, change: (Pack) -> Pack) {
        val packs = packs().toMutableList()
        val i = packs.indexOfFirst { it.id == packId }
        if (i < 0) return
        packs[i] = change(packs[i])
        write(packs)
    }

    /** Ícono del pack: primer fotograma del primer sticker, 96x96 PNG. */
    private fun makeTray(pack: Pack) {
        val first = pack.stickers.firstOrNull() ?: return
        runCatching {
            val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(stickerFile(pack.id, first))) { d, _, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                d.setTargetSize(TRAY_SIZE, TRAY_SIZE)
            }
            trayFile(pack.id).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun write(packs: List<Pack>) {
        val arr = JSONArray()
        packs.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("animated", p.animated)
                    .put("version", p.version)
                    .put("stickers", JSONArray(p.stickers))
                    .put("sentVersion", p.sentVersion)
                    .put("sounds", JSONObject(p.sounds))
                    .put("soundsRejectedBy", p.soundsRejectedBy ?: "")
                    .put("titles", JSONObject(p.titles))
            )
        }
        val tmp = File(root, "index.json.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(index)) {
            tmp.copyTo(index, overwrite = true)
            tmp.delete()
        }
    }

    companion object {
        /** La app y el proveedor que lee WhatsApp tienen cada uno su StickerStore: comparten este candado. */
        private val LOCK = Any()

        const val TRAY = "tray.png"
        const val TRAY_SIZE = 96
        const val MAX_PER_PACK = 30
        const val MIN_PER_PACK = 3
        const val MAX_NAME = 128

        fun cleanName(raw: String): String? =
            raw.replace(Regex("\\s+"), " ").trim().take(MAX_NAME).ifEmpty { null }
    }
}
