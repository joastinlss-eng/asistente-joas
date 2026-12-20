package com.cobra.asistente

import android.Manifest
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.SmsManager
import android.view.KeyEvent
import android.media.AudioManager
import kotlinx.coroutines.delay
import org.json.JSONObject

private fun JSONObject.s(k: String): String = if (has(k) && !isNull(k)) optString(k) else ""
private fun JSONObject.b(k: String): Boolean? = if (has(k) && !isNull(k)) optBoolean(k) else null
private fun JSONObject.n(k: String): Int = optInt(k, 0)

private data class Res(val name: String?, val number: String?, val error: String?, val isNew: Boolean = false)

/** Módulo de acción: ejecuta en el teléfono lo que Claude pidió y devuelve el resultado como texto. */
class Actions(private val ctx: Context, private val a: Assistant) {

    suspend fun run(name: String, i: JSONObject): String = when (name) {
        "play_music" -> music(i.s("consulta"), i.s("app"))
        "media_control" -> media(i.s("accion"))
        "make_call" -> makeCall(i.s("contacto"), i.s("app"), i.b("altavoz"), i.b("video") ?: false)
        "answer_call" -> Calls.answer(ctx, i.b("altavoz"))
        "end_call" -> Calls.hangup(ctx)
        "open_chat" -> openChat(i.s("app"), i.s("contacto"))
        "draft_message", "edit_draft" -> draft(i.s("texto"))
        "send_message" -> send()
        "navigate_to" -> navigate(i.s("destino"), i.s("app"), i.s("accion"))
        "open_app" -> openApp(i.s("nombre"))
        "camera_action" -> camera(i.s("accion"), i.s("camara"), i.n("segundos"))
        "set_preference" -> setPref(i.s("clave"), i.s("valor"))
        "speak" -> {
            a.stopAfter = true
            a.say(i.s("texto"), i.b("espera_respuesta") ?: false)
            "ok"
        }
        "clear_history" -> { History.clear(ctx); "Historial borrado." }
        else -> "Herramienta desconocida: $name"
    }

    private fun newTask(i: Intent): Intent = i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    // ---------- Música ----------

    private fun music(q: String, appIn: String): String {
        val appName = appIn.ifBlank { Prefs.get(ctx, "music_app") }
        if (appName.isBlank()) return "FALTA_APP: no hay reproductor definido. Pregunta cuál usar (Spotify, YouTube Music u otro) y guárdalo con set_preference(music_app)."
        val pkg = Apps.find(ctx, appName) ?: return "No encontré la app '$appName' instalada."
        val query = q.trim()
        val generic = query.isBlank() || norm(query) in setOf("musica", "algo", "algo de musica")
        if (!generic) {
            try {
                val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                    setPackage(pkg)
                    putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                    putExtra(SearchManager.QUERY, query)
                }
                ctx.startActivity(newTask(intent))
                return "Reproduciendo '$query' en $appName."
            } catch (e: Exception) { /* sigue abajo */ }
        }
        Apps.launch(ctx, pkg)
        Handler(Looper.getMainLooper()).postDelayed({ Media.key(ctx, KeyEvent.KEYCODE_MEDIA_PLAY) }, 2500)
        return if (generic) "Abrí $appName y le di reproducir."
        else "Abrí $appName pero no pude buscar '$query' automáticamente."
    }

    private fun media(accion: String): String {
        val n = norm(accion)
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return when {
            n.contains("paus") -> { Media.key(ctx, KeyEvent.KEYCODE_MEDIA_PAUSE); "Pausado." }
            n.contains("contin") || n.contains("reanud") || n.contains("play") -> { Media.key(ctx, KeyEvent.KEYCODE_MEDIA_PLAY); "Continuando." }
            n.contains("sigu") -> { Media.key(ctx, KeyEvent.KEYCODE_MEDIA_NEXT); "Siguiente canción." }
            n.contains("anterior") -> { Media.key(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS); "Canción anterior." }
            n.contains("sub") -> { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI); "Volumen subido." }
            n.contains("baj") -> { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); "Volumen bajado." }
            n.contains("silenc") -> { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI); "Silenciado." }
            else -> "Acción de medios no reconocida: $accion"
        }
    }

    // ---------- Contactos y llamadas ----------

    private fun resolve(contact: String): Res {
        val c = contact.trim()
        if (c.isEmpty()) return Res(null, null, "Falta el nombre del contacto.")
        val onlyNumber = Contacts.digits(c).length >= 6 && c.none { it.isLetter() }
        if (onlyNumber) {
            val known = Contacts.nameFor(ctx, c)
            return Res(known, c, null, known == null)
        }
        val hits = Contacts.find(ctx, c)
        if (hits.isEmpty()) return Res(null, null, "No encontré a '$c' en tus contactos.")
        val names = hits.map { it.name }.distinct()
        if (names.size > 1) return Res(null, null, "Hay varios contactos: " + names.joinToString(", ") + ". Pregunta al usuario cuál.")
        if (hits.size > 1) return Res(hits[0].name, hits[0].number, null)
        return Res(hits[0].name, hits[0].number, null)
    }

    private suspend fun makeCall(contact: String, appIn: String, altavoz: Boolean?, video: Boolean): String {
        val r = resolve(contact)
        if (r.error != null) return r.error
        if (r.isNew && !a.confirmNow) {
            return "REQUIERE_CONFIRMACION: el número ${r.number} no está en tus contactos. Pregunta si quiere llamarlo y espera su 'sí'."
        }
        val number = r.number ?: return "No tengo número para llamar."
        Calls.speakerOnConnect = altavoz ?: when (Prefs.get(ctx, "speaker")) {
            "siempre" -> true
            "nunca" -> false
            else -> null
        }
        val app = norm(appIn)
        if (app.isBlank() || app == "telefono" || app == "llamada normal") {
            if (!ctx.has(Manifest.permission.CALL_PHONE)) return "Falta el permiso de llamadas."
            ctx.startActivity(newTask(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(number)))))
            return "Llamando a ${r.name ?: number}."
        }
        val pkg = Apps.find(ctx, appIn) ?: return "No encontré la app '$appIn' instalada."
        if (Ui.service() == null) return "Activa el servicio de accesibilidad de Cobra para llamar por apps."
        val opened = if (pkg.startsWith("com.whatsapp")) {
            ctx.startActivity(newTask(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + Contacts.intl(ctx, number))).setPackage(pkg)))
            "ok"
        } else genericOpen(pkg, contact)
        delay(2500)
        val labels = if (video) listOf("Videollamada", "Video call") else listOf("Llamada de voz", "Voice call", "Llamar")
        val ok = Ui.waitClick(labels, 8)
        if (!ok) return "Abrí el chat ($opened) pero no encontré el botón de llamada."
        delay(900)
        Ui.waitClick(listOf("Llamar", "Call"), 2)
        if (Calls.speakerOnConnect != null) Calls.applySpeakerLater(ctx, Calls.speakerOnConnect!!, 5000)
        return "Llamando a ${r.name ?: contact} por $appIn."
    }

    // ---------- Mensajes ----------

    private suspend fun openChat(appIn: String, contact: String): String {
        val appName = appIn.ifBlank { Prefs.get(ctx, "msg_app") }
        if (appName.isBlank()) return "FALTA_APP: pregunta por cuál app enviar (WhatsApp, Telegram, SMS...) y guárdalo con set_preference(msg_app)."
        val n = norm(appName)
        if (n == "sms" || n == "mensajes" || n == "mensaje de texto") {
            val r = resolve(contact)
            if (r.error != null) return r.error
            a.target = Target("sms", r.name ?: contact, r.number)
            return "Listo para escribir un SMS a ${r.name ?: r.number}."
        }
        val pkg = Apps.find(ctx, appName) ?: return "No encontré la app '$appName' instalada."
        if (pkg.startsWith("com.whatsapp")) {
            val r = resolve(contact)
            if (r.error != null) return r.error
            val num = r.number ?: return "No tengo número de ${r.name}."
            a.target = Target(pkg, r.name ?: contact, num)
            ctx.startActivity(newTask(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + Contacts.intl(ctx, num))).setPackage(pkg)))
            return "Chat de WhatsApp con ${r.name ?: contact} abierto."
        }
        a.target = Target(pkg, contact, null)
        return genericOpen(pkg, contact)
    }

    /** Para Telegram, Messenger, Instagram...: abre la app, busca el contacto y entra al chat. */
    private suspend fun genericOpen(pkg: String, contact: String): String {
        if (Ui.service() == null) return "Activa el servicio de accesibilidad de Cobra para usar esta app."
        Apps.launch(ctx, pkg)
        delay(2200)
        Ui.waitClick(listOf("Buscar", "Search"), 3)
        delay(700)
        Ui.setText(contact)
        delay(1600)
        val ok = Ui.waitClick(listOf(contact), 5, true)
        return if (ok) "Chat con $contact abierto." else "Abrí la app y busqué '$contact' pero no pude entrar al chat."
    }

    private suspend fun draft(text: String): String {
        val t = a.target ?: return "Primero usa open_chat para elegir app y contacto."
        if (text.isBlank()) return "El texto está vacío."
        when {
            t.pkg == "sms" -> {}
            t.pkg.startsWith("com.whatsapp") -> {
                val num = Contacts.intl(ctx, t.number ?: "")
                ctx.startActivity(newTask(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$num?text=" + Uri.encode(text))).setPackage(t.pkg)))
                delay(1200)
            }
            else -> if (!Ui.setText(text)) return "No pude escribir en la caja de texto (¿está abierto el chat?)."
        }
        a.draft = text
        a.waitingConfirmation = true
        a.stopAfter = true
        a.say("El mensaje dice: $text. ¿Estás conforme con el mensaje?", true)
        return "Borrador guardado y leído al usuario. No hables más; espera su respuesta."
    }

    private suspend fun send(): String {
        val text = a.draft
        val t = a.target
        if (!a.waitingConfirmation || text == null || t == null) return "BLOQUEADO: no hay un borrador esperando confirmación."
        if (!a.confirmNow) return "BLOQUEADO: el usuario no confirmó con una orden clara. Pregunta si está conforme."
        if (t.pkg == "sms") {
            if (!ctx.has(Manifest.permission.SEND_SMS)) return "Falta el permiso de SMS."
            val number = t.number ?: return "No tengo número."
            @Suppress("DEPRECATION")
            val sm = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
            sm.sendMultipartTextMessage(number, null, sm.divideMessage(text), null, null)
        } else {
            if (Ui.service() == null) return "Activa el servicio de accesibilidad de Cobra para pulsar Enviar."
            if (!Ui.waitClick(listOf("Enviar", "Send"), 6)) return "No encontré el botón Enviar. El mensaje sigue sin enviarse."
        }
        a.clearDraft()
        a.stopAfter = true
        a.say("Mensaje enviado.")
        return "Mensaje enviado."
    }

    // ---------- Navegación ----------

    private suspend fun navigate(destIn: String, appIn: String, accion: String): String {
        when (norm(accion)) {
            "cancelar" ->
                return if (Ui.tryClick(listOf("Salir", "Cerrar", "Exit", "Close", "Detener"))) "Ruta cancelada."
                else "No pude cancelar la ruta; hazlo desde la app de navegación."
            "estimar" -> {
                val d = destIn.ifBlank { Nav.lastDest }
                if (d.isBlank()) return "No hay una ruta activa."
                return Routes.estimate(ctx, d)?.let { "Faltan $it hasta $d." }
                    ?: "No pude calcular el tiempo (falta la clave de rutas o el permiso de ubicación)."
            }
        }
        if (destIn.isBlank()) return "Falta el destino."
        val appName = appIn.ifBlank { Prefs.get(ctx, "nav_app") }
        if (appName.isBlank()) return "FALTA_APP: pregunta con cuál app ir (Waze, Google Maps u otra) y guárdalo con set_preference(nav_app)."
        val pkg = Apps.find(ctx, appName) ?: return "No encontré la app '$appName' instalada."
        val est = Routes.estimate(ctx, destIn)
        Nav.lastDest = destIn
        val q = Uri.encode(destIn)
        val uri = when (pkg) {
            "com.waze" -> "waze://?q=$q&navigate=yes"
            "com.google.android.apps.maps" -> "google.navigation:q=$q"
            else -> "geo:0,0?q=$q"
        }
        ctx.startActivity(newTask(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage(pkg)))
        return "Ruta a $destIn abierta en $appName." + (if (est != null) " Tiempo estimado y distancia: $est." else "")
    }

    // ---------- Apps y ajustes del sistema ----------

    private fun openApp(name: String): String {
        val n = norm(name)
        if (n.contains("ajustes") || n.contains("configuracion")) {
            val action = when {
                n.contains("wifi") -> Settings.ACTION_WIFI_SETTINGS
                n.contains("bluetooth") -> Settings.ACTION_BLUETOOTH_SETTINGS
                n.contains("ubicacion") || n.contains("gps") -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
                n.contains("pantalla") || n.contains("brillo") -> Settings.ACTION_DISPLAY_SETTINGS
                n.contains("sonido") || n.contains("volumen") -> Settings.ACTION_SOUND_SETTINGS
                n.contains("bateria") -> Settings.ACTION_BATTERY_SAVER_SETTINGS
                n.contains("avion") -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
                n.contains("datos") || n.contains("red") -> Settings.ACTION_WIRELESS_SETTINGS
                else -> Settings.ACTION_SETTINGS
            }
            ctx.startActivity(newTask(Intent(action)))
            return "Abrí los ajustes."
        }
        val pkg = Apps.find(ctx, name) ?: return "No encontré la app '$name'."
        return if (Apps.launch(ctx, pkg)) "Abrí $name." else "No pude abrir $name."
    }

    // ---------- Cámara ----------

    private fun camera(accion: String, cam: String, secs: Int): String {
        if (!ctx.has(Manifest.permission.CAMERA)) return "Falta el permiso de cámara."
        val acc = norm(accion)
        if (acc.startsWith("par") || acc.startsWith("det")) {
            val c = CameraActivity.current
            return if (c != null && c.stopRecording()) "Grabación detenida y guardada." else "No hay ninguna grabación en curso."
        }
        val action = when {
            acc.startsWith("foto") -> "foto"
            acc.startsWith("grab") -> "grabar"
            else -> "abrir"
        }
        val i = Intent(ctx, CameraActivity::class.java)
            .putExtra("action", action).putExtra("cam", norm(cam)).putExtra("delay", secs)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        ctx.startActivity(i)
        return when (action) {
            "foto" -> if (secs > 0) "Tomaré la foto en $secs segundos." else "Tomando la foto."
            "grabar" -> "Grabando video."
            else -> "Cámara abierta."
        }
    }

    // ---------- Ajustes por voz ----------

    private fun setPref(k: String, v: String): String {
        val keys = setOf("music_app", "nav_app", "msg_app", "speaker", "speech_rate", "speech_pitch",
            "avatar", "avatar_size", "confirm", "wake_word", "wake_enabled")
        if (k !in keys) return "Clave no válida. Claves: " + keys.joinToString()
        Prefs.set(ctx, k, v)
        when (k) {
            "avatar" -> CobraService.instance?.applyAvatarPref()
            "avatar_size" -> CobraService.instance?.rebuildBubble()
            "wake_enabled" -> if (v != "si") a.voice.cancelListen()
        }
        return "Guardado: $k = $v"
    }
}
