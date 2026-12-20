package com.cobra.asistente

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import java.io.File
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Minúsculas, sin tildes ni signos. Sirve para comparar lo que dijo el usuario. */
fun norm(s: String): String =
    Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .replace(Regex("[^a-z0-9 ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.has(p: String): Boolean =
    ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

private val CONFIRM = Regex(
    "^(si|claro|dale|ok|okay|listo|correcto|confirmo|esta bien|perfecto)?( )?" +
        "(enviar|enviarlo|envialo|envia|mandalo|manda|mandar|estoy conforme|conforme|adelante)?" +
        "( el mensaje| mensaje)?$"
)

/** Confirmación clara ("sí", "enviar", "mándalo"...). Se valida aquí, no en Claude. */
fun isClearConfirmation(n: String): Boolean = n.isNotBlank() && CONFIRM.matches(n)

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("cobra", Context.MODE_PRIVATE)
    private val defaults = mapOf(
        "baseUrl" to "https://api.anthropic.com",
        "model" to "claude-sonnet-5-5",
        "apiKey" to "", "routesKey" to "",
        "music_app" to "", "nav_app" to "", "msg_app" to "",
        "speaker" to "preguntar", "speech_rate" to "1.0", "speech_pitch" to "1.0",
        "avatar" to "mostrar", "avatar_size" to "64", "confirm" to "solo sensibles",
        "wake_word" to "Cobra", "wake_enabled" to "no", "country_code" to "51"
    )
    fun get(c: Context, k: String): String = sp(c).getString(k, null) ?: defaults[k] ?: ""
    fun set(c: Context, k: String, v: String) { sp(c).edit().putString(k, v).apply() }
    fun summary(c: Context): String =
        listOf("music_app", "nav_app", "msg_app", "speaker", "confirm", "avatar", "wake_word")
            .joinToString(", ") { k -> k + "=" + get(c, k).ifBlank { "(sin definir)" } }
}

object History {
    private fun f(c: Context) = File(c.filesDir, "historial.txt")
    fun add(c: Context, line: String) {
        val hora = SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date())
        val old = if (f(c).exists()) f(c).readLines() else emptyList()
        val all = old + ("[" + hora + "] " + line.replace("\n", " "))
        f(c).writeText(all.takeLast(200).joinToString("\n"))
    }
    fun read(c: Context): String = if (f(c).exists()) f(c).readText() else ""
    fun clear(c: Context) { f(c).delete() }
}
