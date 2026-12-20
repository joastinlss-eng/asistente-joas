package com.cobra.asistente

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import kotlin.math.abs

/** Servicio en primer plano: avatar flotante, asistente y escucha de llamadas. */
class CobraService : Service() {
    companion object { var instance: CobraService? = null }

    lateinit var assistant: Assistant
    private lateinit var wm: WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var bubble: BubbleView? = null
    private var params: WindowManager.LayoutParams? = null
    private var menu: View? = null
    private var recording = false
    private var currentPhase = Phase.REPOSO

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("cobra", "Asistente Cobra", NotificationManager.IMPORTANCE_LOW))
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, n)

        assistant = Assistant(this) { p -> currentPhase = p; bubble?.setPhase(p) }
        ContextCompat.registerReceiver(
            this, phoneReceiver, IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )
        applyAvatarPref()
        assistant.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "LISTEN" -> assistant.startListening()
            "TOGGLE" -> {
                Prefs.set(this, "avatar", if (bubble == null) "mostrar" else "ocultar")
                applyAvatarPref()
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(): Notification {
        fun pi(code: Int, action: String) = PendingIntent.getService(
            this, code, Intent(this, CobraService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE
        )
        val open = PendingIntent.getActivity(this, 3, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val icon = Icon.createWithResource(this, android.R.drawable.ic_btn_speak_now)
        return Notification.Builder(this, "cobra")
            .setContentTitle("Asistente Cobra activo")
            .setContentText("Toca la cobra o usa Escuchar")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(icon, "Escuchar", pi(1, "LISTEN")).build())
            .addAction(Notification.Action.Builder(icon, "Mostrar/ocultar", pi(2, "TOGGLE")).build())
            .setOngoing(true)
            .build()
    }

    private val phoneReceiver = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(c: Context, i: Intent) {
            Calls.onState(
                this@CobraService,
                i.getStringExtra(TelephonyManager.EXTRA_STATE),
                i.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER),
                assistant
            )
        }
    }

    // ---------- Avatar ----------

    fun applyAvatarPref() { if (Prefs.get(this, "avatar") == "ocultar") hideBubble() else showBubble() }
    fun rebuildBubble() { hideBubble(); applyAvatarPref() }
    fun setRecording(b: Boolean) { recording = b; bubble?.setRecording(b) }

    private fun showBubble() {
        if (bubble != null || !Settings.canDrawOverlays(this)) return
        val sizeDp = (Prefs.get(this, "avatar_size").toIntOrNull() ?: 64).coerceIn(40, 140)
        val size = dp(sizeDp) + dp(12)
        val v = BubbleView(this)
        v.setPhase(currentPhase)
        v.setRecording(recording)
        val lp = WindowManager.LayoutParams(
            size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = dp(200) }
        v.setOnTouchListener(touch)
        wm.addView(v, lp)
        bubble = v
        params = lp
    }

    private fun hideBubble() {
        hideMenu()
        bubble?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        bubble = null
    }

    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var moved = false
    private var longFired = false
    private val longRun = Runnable { longFired = true; showMenu() }

    private val touch = View.OnTouchListener { v, e ->
        val lp = params
        if (lp != null) {
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y
                    moved = false; longFired = false
                    main.postDelayed(longRun, 500)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!moved && (abs(dx) > dp(8) || abs(dy) > dp(8))) { moved = true; main.removeCallbacks(longRun) }
                    if (moved) {
                        lp.x = (startX + dx).toInt()
                        lp.y = (startY + dy).toInt()
                        wm.updateViewLayout(v, lp)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(longRun)
                    if (moved) snap(lp, v)
                    else if (!longFired) {
                        hideMenu()
                        if (currentPhase == Phase.ESCUCHANDO) assistant.stopAll() else assistant.startListening()
                    }
                }
                MotionEvent.ACTION_CANCEL -> main.removeCallbacks(longRun)
            }
        }
        true
    }

    private fun snap(lp: WindowManager.LayoutParams, v: View) {
        val sw = resources.displayMetrics.widthPixels
        val sh = resources.displayMetrics.heightPixels
        val target = if (lp.x + lp.width / 2 < sw / 2) 0 else sw - lp.width
        lp.y = lp.y.coerceIn(0, sh - lp.height)
        ValueAnimator.ofInt(lp.x, target).apply {
            duration = 180
            addUpdateListener {
                lp.x = it.animatedValue as Int
                try { wm.updateViewLayout(v, lp) } catch (e: Exception) {}
            }
        }.start()
    }

    // ---------- Menú rápido (toque largo) ----------

    private fun showMenu() {
        hideMenu()
        val lp0 = params ?: return
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xF20E1A14.toInt())
            setPadding(dp(8), dp(8), dp(8), dp(8))
            minimumWidth = dp(140)
        }
        fun item(label: String, f: () -> Unit) {
            box.addView(TextView(this).apply {
                text = label
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 16f
                setPadding(dp(8), dp(10), dp(8), dp(10))
                setOnClickListener { hideMenu(); f() }
            })
        }
        item("Ajustes") { openMain(null) }
        item("Historial") { openMain("history") }
        item("Ocultar") { Prefs.set(this, "avatar", "ocultar"); hideBubble() }
        item("Cerrar") { stopSelf() }
        box.setOnTouchListener { _, ev -> if (ev.action == MotionEvent.ACTION_OUTSIDE) hideMenu(); false }
        val sw = resources.displayMetrics.widthPixels
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (lp0.x < sw / 2) lp0.x + lp0.width else lp0.x - dp(150)
            y = lp0.y
        }
        wm.addView(box, lp)
        menu = box
    }

    private fun hideMenu() {
        menu?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        menu = null
    }

    private fun openMain(what: String?) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("open", what)
        )
    }

    override fun onDestroy() {
        try { unregisterReceiver(phoneReceiver) } catch (e: Exception) {}
        hideBubble()
        assistant.shutdown()
        instance = null
        super.onDestroy()
    }
}
