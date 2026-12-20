package com.cobra.asistente

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** Pantalla de permisos, ajustes e historial (sección 6 del documento). */
class MainActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private lateinit var historyView: TextView
    private lateinit var wakeCheck: CheckBox
    private val fields = linkedMapOf<String, EditText>()

    private fun perms(): Array<String> {
        val l = mutableListOf(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG,
            Manifest.permission.SEND_SMS, Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 33) l += Manifest.permission.POST_NOTIFICATIONS
        if (Build.VERSION.SDK_INT < 29) l += Manifest.permission.WRITE_EXTERNAL_STORAGE
        return l.toTypedArray()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }
        setContentView(ScrollView(this).apply { addView(root) })

        fun title(t: String, size: Float = 18f) {
            root.addView(TextView(this).apply {
                text = t; textSize = size; setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(16), 0, dp(6))
            })
        }
        fun btn(t: String, f: () -> Unit) {
            root.addView(Button(this).apply { text = t; setOnClickListener { f() } })
        }

        title("Asistente Cobra", 24f)
        status = TextView(this)
        root.addView(status)

        title("1. Activar permisos")
        btn("Conceder permisos (voz, contactos, llamadas, SMS, cámara, ubicación)") {
            ActivityCompat.requestPermissions(this, perms(), 1)
        }
        btn("Permiso para mostrar la cobra sobre otras apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        btn("Servicio de accesibilidad (WhatsApp y botones de otras apps)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        btn("Acceso a notificaciones (llamadas de otras apps)") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        btn("Quitar optimización de batería") {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        root.addView(TextView(this).apply {
            text = "Nota (Android 13 o superior): si la accesibilidad o las notificaciones salen bloqueadas, ve a Ajustes > Apps > Asistente Cobra > menú ⋮ > \"Permitir ajustes restringidos\" y vuelve a intentar."
            textSize = 12f
        })

        title("2. Encender")
        btn("Iniciar Cobra") {
            when {
                !has(Manifest.permission.RECORD_AUDIO) -> toast("Primero concede los permisos (micrófono).")
                !Settings.canDrawOverlays(this) -> toast("Falta el permiso para mostrar sobre otras apps.")
                else -> {
                    ContextCompat.startForegroundService(this, Intent(this, CobraService::class.java))
                    root.postDelayed({ refresh() }, 600)
                }
            }
        }
        btn("Detener Cobra") {
            stopService(Intent(this, CobraService::class.java))
            root.postDelayed({ refresh() }, 600)
        }

        title("3. Ajustes")
        fun field(label: String, key: String, secret: Boolean = false) {
            root.addView(TextView(this).apply { text = label; textSize = 13f })
            val e = EditText(this).apply {
                setText(Prefs.get(this@MainActivity, key))
                setSingleLine()
                inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                else InputType.TYPE_CLASS_TEXT
            }
            fields[key] = e
            root.addView(e)
        }
        field("Clave de API de Claude (o deja vacía si usas tu servidor)", "apiKey", true)
        field("Dirección del servidor (por defecto la API de Anthropic)", "baseUrl")
        field("Modelo", "model")
        field("Clave de la API de rutas de Google (opcional, para el tiempo estimado)", "routesKey", true)
        field("Palabra de activación", "wake_word")
        field("Código de país para números sin +  (Perú = 51)", "country_code")
        wakeCheck = CheckBox(this).apply {
            text = "Escuchar siempre la palabra de activación (experimental, gasta batería)"
            isChecked = Prefs.get(this@MainActivity, "wake_enabled") == "si"
        }
        root.addView(wakeCheck)
        btn("Guardar ajustes") {
            fields.forEach { (k, e) -> Prefs.set(this, k, e.text.toString().trim()) }
            Prefs.set(this, "wake_enabled", if (wakeCheck.isChecked) "si" else "no")
            CobraService.instance?.assistant?.start()
            toast("Guardado")
        }
        root.addView(TextView(this).apply {
            text = "El reproductor, la app de navegación, la app de mensajes, el altavoz y la voz se configuran hablando (\"Usa Spotify como reproductor\")."
            textSize = 12f
        })

        title("4. Escribir una orden (alternativa a la voz)")
        val cmd = EditText(this).apply { hint = "Ej.: pon música de salsa" }
        root.addView(cmd)
        btn("Enviar orden") {
            val a = CobraService.instance?.assistant
            val t = cmd.text.toString().trim()
            when {
                a == null -> toast("Inicia Cobra primero.")
                t.isEmpty() -> {}
                else -> { a.handle(t); cmd.setText("") }
            }
        }

        title("5. Historial")
        historyView = TextView(this).apply { textSize = 12f }
        root.addView(historyView)
        btn("Borrar historial") { History.clear(this); refresh() }
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    private fun mark(ok: Boolean) = if (ok) "✔" else "✘"

    private fun refresh() {
        val perm = perms().all { has(it) }
        val overlay = Settings.canDrawOverlays(this)
        val acc = (Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
            .contains(packageName)
        val notif = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        val bat = (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)
        status.text = mark(perm) + " Permisos    " + mark(overlay) + " Superposición\n" +
            mark(acc) + " Accesibilidad    " + mark(notif) + " Notificaciones\n" +
            mark(bat) + " Batería sin restricción    " + mark(CobraService.instance != null) + " Cobra encendida"
        historyView.text = History.read(this).ifBlank { "(vacío)" }
    }

    override fun onResume() { super.onResume(); refresh() }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); refresh() }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }
}
