package com.cobra.asistente

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.view.KeyEvent

object Apps {
    private val known = mapOf(
        "whatsapp" to "com.whatsapp", "whatsapp business" to "com.whatsapp.w4b",
        "waze" to "com.waze", "google maps" to "com.google.android.apps.maps",
        "maps" to "com.google.android.apps.maps", "spotify" to "com.spotify.music",
        "youtube music" to "com.google.android.apps.youtube.music",
        "youtube" to "com.google.android.youtube", "telegram" to "org.telegram.messenger",
        "messenger" to "com.facebook.orca", "instagram" to "com.instagram.android",
        "facebook" to "com.facebook.katana", "tiktok" to "com.zhiliaoapp.musically"
    )

    private fun installed(ctx: Context, pkg: String): Boolean =
        try { ctx.packageManager.getApplicationInfo(pkg, 0); true } catch (e: Exception) { false }

    @Suppress("DEPRECATION")
    fun find(ctx: Context, name: String): String? {
        val n = norm(name)
        if (n.isBlank()) return null
        known[n]?.let { if (installed(ctx, it)) return it }
        val pm = ctx.packageManager
        val apps = pm.getInstalledApplications(0).filter { pm.getLaunchIntentForPackage(it.packageName) != null }
        apps.firstOrNull { norm(pm.getApplicationLabel(it).toString()) == n }?.let { return it.packageName }
        apps.firstOrNull { norm(pm.getApplicationLabel(it).toString()).contains(n) }?.let { return it.packageName }
        return null
    }

    fun launch(ctx: Context, pkg: String): Boolean {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return true
    }
}

object Media {
    fun key(c: Context, code: Int) {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}
