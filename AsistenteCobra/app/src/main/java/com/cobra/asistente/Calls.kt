package com.cobra.asistente

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import android.telephony.TelephonyManager

object Calls {
    var speakerOnConnect: Boolean? = null
    var nativeRinging = false
    private var ringNumber: String? = null
    private val h = Handler(Looper.getMainLooper())

    val ANSWER = listOf("contestar", "responder", "answer", "aceptar", "accept")
    val DECLINE = listOf("rechazar", "decline", "colgar", "reject", "finalizar", "hang up", "end call", "terminar")

    fun setSpeaker(ctx: Context, on: Boolean) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= 31) {
            if (on) {
                val d = am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (d != null) am.setCommunicationDevice(d)
            } else am.clearCommunicationDevice()
        }
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = on
    }

    fun applySpeakerLater(ctx: Context, on: Boolean, ms: Long) {
        h.postDelayed({ try { setSpeaker(ctx, on) } catch (e: Exception) {} }, ms)
    }

    /** Eventos de llamada normal (broadcast PHONE_STATE). */
    @Suppress("DEPRECATION")
    fun onState(ctx: Context, st: String?, num: String?, a: Assistant) {
        when (st) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                nativeRinging = true
                if (num != null) ringNumber = num
                h.removeCallbacksAndMessages(null)
                h.postDelayed({
                    val who = ringNumber?.let { Contacts.nameFor(ctx, it) } ?: "un número desconocido"
                    a.incoming(who, "teléfono")
                }, 700)
            }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                nativeRinging = false
                h.removeCallbacksAndMessages(null)
                a.callEnded()
                speakerOnConnect?.let { applySpeakerLater(ctx, it, 1200) }
            }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                nativeRinging = false
                ringNumber = null
                h.removeCallbacksAndMessages(null)
                a.callEnded()
                speakerOnConnect = null
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun answer(ctx: Context, speaker: Boolean?): String {
        val sp = speaker ?: when (Prefs.get(ctx, "speaker")) { "siempre" -> true; "nunca" -> false; else -> null }
        if (nativeRinging) {
            if (!ctx.has(Manifest.permission.ANSWER_PHONE_CALLS)) return "Falta el permiso para contestar llamadas."
            (ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).acceptRingingCall()
            speakerOnConnect = sp
            return "Contestando la llamada" + (if (sp == true) " en altavoz." else ".")
        }
        val sbn = CobraNotificationListener.current
        if (sbn != null && CobraNotificationListener.act(sbn, ANSWER)) {
            if (sp != null) applySpeakerLater(ctx, sp, 3500)
            return "Contestando la llamada" + (if (sp == true) " en altavoz." else ".")
        }
        return "No hay ninguna llamada entrante."
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun hangup(ctx: Context): String {
        if (ctx.has(Manifest.permission.ANSWER_PHONE_CALLS)) {
            try {
                val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                if (tm.endCall()) return "Llamada finalizada."
            } catch (e: Exception) { }
        }
        val sbn = CobraNotificationListener.current
        if (sbn != null && CobraNotificationListener.act(sbn, DECLINE)) return "Llamada finalizada."
        if (Ui.tryClick(listOf("Finalizar llamada", "Colgar", "End call", "Leave call"))) return "Colgué la llamada."
        return "No hay ninguna llamada activa."
    }
}

/** Detecta llamadas entrantes de otras apps (WhatsApp, Telegram...) por su notificación. */
class CobraNotificationListener : NotificationListenerService() {
    companion object {
        var current: StatusBarNotification? = null
        private var announcedKey: String? = null

        fun act(sbn: StatusBarNotification, words: List<String>): Boolean {
            val acts = sbn.notification.actions ?: return false
            val x = acts.firstOrNull { ac -> words.any { norm(ac.title?.toString() ?: "").contains(it) } } ?: return false
            return try { x.actionIntent.send(); true } catch (e: Exception) { false }
        }
    }

    private val main = Handler(Looper.getMainLooper())

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification
        if (n.category != Notification.CATEGORY_CALL) return
        val pkg = sbn.packageName
        val tm = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        if (pkg == packageName || pkg == tm.defaultDialerPackage ||
            pkg.contains("incallui") || pkg.contains("dialer") || pkg.contains("telecom")) return
        current = sbn
        val incoming = n.actions?.any { ac -> Calls.ANSWER.any { norm(ac.title?.toString() ?: "").contains(it) } } == true
        if (incoming && announcedKey != sbn.key) {
            announcedKey = sbn.key
            val who = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "alguien"
            val app = try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
            } catch (e: Exception) { pkg }
            main.post { CobraService.instance?.assistant?.incoming(who, app) }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.key == current?.key) {
            current = null
            announcedKey = null
            main.post { CobraService.instance?.assistant?.callEnded() }
        }
    }
}
