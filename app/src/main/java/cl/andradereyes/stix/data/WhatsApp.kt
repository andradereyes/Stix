package cl.andradereyes.stix.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

object WhatsApp {
    private val PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")

    fun authority(ctx: Context) = ctx.packageName + ".stickercontentprovider"

    private fun installed(ctx: Context): List<String> = PACKAGES.filter {
        try {
            ctx.packageManager.getPackageInfo(it, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    private const val CONSUMER = "com.whatsapp"
    private val SOUNDS_FROM = listOf(2, 26, 48, 10)

    /** Versión instalada de una app de WhatsApp, o null si no está. */
    fun version(ctx: Context, pkg: String = CONSUMER): String? = try {
        ctx.packageManager.getPackageInfo(pkg, 0).versionName
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /**
     * Si a [caller] le conviene recibir sonidos de este pack. Solo WhatsApp normal desde 2.26.48.10;
     * WhatsApp Business rechaza los packs con sonido, y si una versión ya rechazó este pack, tampoco.
     */
    fun soundsFor(ctx: Context, caller: String?, pack: Pack): Boolean {
        if (!pack.hasSounds || caller != CONSUMER) return false
        val v = version(ctx, CONSUMER) ?: return false
        return supportsSounds(v) && v != pack.soundsRejectedBy
    }

    fun supportsSounds(versionName: String): Boolean {
        val parts = versionName.split('.').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        for (i in SOUNDS_FROM.indices) {
            val a = parts.getOrElse(i) { 0 }
            if (a != SOUNDS_FROM[i]) return a > SOUNDS_FROM[i]
        }
        return true
    }

    /** Intent oficial para agregar (o actualizar) un pack. null si WhatsApp no está instalado. */
    fun addIntent(ctx: Context, pack: Pack): Intent? {
        val pkg = installed(ctx).firstOrNull() ?: return null
        return Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK").apply {
            putExtra("sticker_pack_id", pack.id)
            putExtra("sticker_pack_authority", authority(ctx))
            putExtra("sticker_pack_name", pack.name)
            setPackage(pkg)
        }
    }

    /** Pregunta a WhatsApp si el pack ya está agregado. */
    fun isAdded(ctx: Context, pack: Pack): Boolean {
        for (pkg in installed(ctx)) {
            val uri = Uri.Builder()
                .scheme("content")
                .authority("$pkg.provider.sticker_whitelist_check")
                .appendPath("is_whitelisted")
                .appendQueryParameter("authority", authority(ctx))
                .appendQueryParameter("identifier", pack.id)
                .build()
            val added = runCatching {
                ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    c.moveToFirst() && c.getInt(c.getColumnIndexOrThrow("result")) == 1
                } ?: false
            }.getOrDefault(false)
            if (added) return true
        }
        return false
    }
}
