package com.cobra.asistente

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Http {
    fun post(url: String, headers: Map<String, String>, body: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 15000
            c.readTimeout = 60000
            c.doOutput = true
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw RuntimeException("HTTP $code: " + text.take(300))
            return text
        } finally {
            c.disconnect()
        }
    }
}

/** Cliente de la API de Claude (tool calling). Si usas un servidor propio, cambia baseUrl en Ajustes. */
object ClaudeClient {
    fun call(ctx: Context, system: String, messages: JSONArray, tools: JSONArray): JSONObject {
        val base = Prefs.get(ctx, "baseUrl").trimEnd('/')
        val key = Prefs.get(ctx, "apiKey")
        if (key.isBlank() && base.contains("api.anthropic.com")) {
            throw RuntimeException("Falta la clave de API. Ponla en Ajustes.")
        }
        val body = JSONObject()
            .put("model", Prefs.get(ctx, "model"))
            .put("max_tokens", 1024)
            .put("system", system)
            .put("messages", messages)
            .put("tools", tools)
        val headers = mapOf(
            "content-type" to "application/json",
            "anthropic-version" to "2023-06-01",
            "x-api-key" to key
        )
        return JSONObject(Http.post("$base/v1/messages", headers, body.toString()))
    }
}
