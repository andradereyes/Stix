package cl.andradereyes.stix.data

import cl.andradereyes.stix.media.LoopMode
import cl.andradereyes.stix.media.Motion
import cl.andradereyes.stix.media.Transform
import org.json.JSONObject
import java.io.File

/**
 * Lo necesario para volver a abrir un sticker en el editor tal como quedó.
 * Se guarda junto al sticker: <stem>.src (el original o el tramo usado), <stem>.edit.json
 * y, si el sonido venía de un archivo aparte, <stem>.snd. Los tiempos son del archivo .src.
 */
data class EditRecord(
    val animated: Boolean,
    val startMs: Long,
    val endMs: Long,
    val previewMs: Long,
    val loop: LoopMode,
    val motion: Motion?,
    val soft: Boolean,
    val transform: Transform,
    /** NONE, VIDEO o FILE. */
    val sound: String,
    val soundOffsetMs: Long,
) {
    fun toJson(): String = JSONObject()
        .put("v", 1)
        .put("animated", animated)
        .put("start", startMs)
        .put("end", endMs)
        .put("preview", previewMs)
        .put("loop", loop.name)
        .put("motion", motion?.name ?: "")
        .put("soft", soft)
        .put("scale", transform.scale.toDouble())
        .put("ox", transform.offsetX.toDouble())
        .put("oy", transform.offsetY.toDouble())
        .put("rot", transform.rotation.toDouble())
        .put("flip", transform.flip)
        .put("sound", sound)
        .put("soundOffset", soundOffsetMs)
        .toString()

    companion object {
        fun stem(sticker: String) = sticker.removeSuffix(".webp")
        fun sourceFile(dir: File, sticker: String) = File(dir, "${stem(sticker)}.src")
        fun jsonFile(dir: File, sticker: String) = File(dir, "${stem(sticker)}.edit.json")
        fun soundFile(dir: File, sticker: String) = File(dir, "${stem(sticker)}.snd")

        fun exists(dir: File, sticker: String) = sourceFile(dir, sticker).exists() && jsonFile(dir, sticker).exists()

        fun read(dir: File, sticker: String): EditRecord? = runCatching {
            val o = JSONObject(jsonFile(dir, sticker).readText())
            EditRecord(
                animated = o.getBoolean("animated"),
                startMs = o.getLong("start"),
                endMs = o.getLong("end"),
                previewMs = o.optLong("preview", 0),
                loop = LoopMode.valueOf(o.getString("loop")),
                motion = o.optString("motion").takeIf { it.isNotEmpty() }?.let { Motion.valueOf(it) },
                soft = o.optBoolean("soft", false),
                transform = Transform(
                    scale = o.optDouble("scale", 1.0).toFloat(),
                    offsetX = o.optDouble("ox", 0.0).toFloat(),
                    offsetY = o.optDouble("oy", 0.0).toFloat(),
                    rotation = o.optDouble("rot", 0.0).toFloat(),
                    flip = o.optBoolean("flip", false),
                ),
                sound = o.optString("sound", "NONE"),
                soundOffsetMs = o.optLong("soundOffset", 0),
            )
        }.getOrNull()
    }
}
