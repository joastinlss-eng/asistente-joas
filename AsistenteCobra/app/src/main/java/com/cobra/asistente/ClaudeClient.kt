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
        val modelName = Prefs.get(ctx, "model")
        if (modelName.startsWith("gemini", ignoreCase = true)) {
            return callGemini(ctx, modelName, system, messages, tools)
        }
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

    // ---------- Gemini (plan gratuito de Google AI Studio) ----------

    private fun upperTypes(s: Any?): Any? {
        if (s is JSONObject) {
            val o = JSONObject()
            val keys = s.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = s.get(k)
                if (k == "type" && v is String) o.put(k, v.uppercase()) else o.put(k, upperTypes(v))
            }
            return o
        }
        if (s is JSONArray) {
            val a = JSONArray()
            for (i in 0 until s.length()) a.put(upperTypes(s.get(i)))
            return a
        }
        return s
    }

    private fun callGemini(ctx: Context, model: String, system: String, messages: JSONArray, tools: JSONArray): JSONObject {
        val key = Prefs.get(ctx, "apiKey")
        if (key.isBlank()) throw RuntimeException("Falta la clave de API. Ponla en Ajustes.")
        val custom = Prefs.get(ctx, "baseUrl").trimEnd('/')
        val base = if (custom.isBlank() || custom.contains("api.anthropic.com"))
            "https://generativelanguage.googleapis.com" else custom

        // id de herramienta -> nombre (Gemini pide el nombre en la respuesta)
        val names = HashMap<String, String>()
        for (i in 0 until messages.length()) {
            val c = messages.getJSONObject(i).opt("content")
            if (c is JSONArray) {
                for (j in 0 until c.length()) {
                    val b = c.getJSONObject(j)
                    if (b.optString("type") == "tool_use") names[b.getString("id")] = b.getString("name")
                }
            }
        }

        val contents = JSONArray()
        for (i in 0 until messages.length()) {
            val m = messages.getJSONObject(i)
            val role = if (m.getString("role") == "assistant") "model" else "user"
            val parts = JSONArray()
            val c = m.get("content")
            if (c is JSONArray) {
                for (j in 0 until c.length()) {
                    val b = c.getJSONObject(j)
                    when (b.optString("type")) {
                        "text" -> parts.put(JSONObject().put("text", b.getString("text")))
                        "tool_use" -> parts.put(JSONObject().put("functionCall",
                            JSONObject().put("name", b.getString("name")).put("args", b.getJSONObject("input"))))
                        "tool_result" -> parts.put(JSONObject().put("functionResponse",
                            JSONObject().put("name", names[b.getString("tool_use_id")] ?: "tool")
                                .put("response", JSONObject().put("result", b.optString("content", "ok")))))
                    }
                }
            } else {
                parts.put(JSONObject().put("text", c.toString()))
            }
            if (parts.length() > 0) contents.put(JSONObject().put("role", role).put("parts", parts))
        }

        val decls = JSONArray()
        for (i in 0 until tools.length()) {
            val t = tools.getJSONObject(i)
            val d = JSONObject().put("name", t.getString("name")).put("description", t.getString("description"))
            val schema = t.getJSONObject("input_schema")
            val propCount = schema.optJSONObject("properties")?.length() ?: 0
            if (propCount > 0) d.put("parameters", upperTypes(schema))
            decls.put(d)
        }

        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", decls)))
            .put("generationConfig", JSONObject().put("maxOutputTokens", 4096))
        val headers = mapOf("content-type" to "application/json", "x-goog-api-key" to key)
        val resp = JSONObject(Http.post("$base/v1beta/models/$model:generateContent", headers, body.toString()))

        val out = JSONArray()
        val cands = resp.optJSONArray("candidates")
        if (cands != null && cands.length() > 0) {
            val parts = cands.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val p = parts.getJSONObject(i)
                    if (p.has("functionCall")) {
                        val fc = p.getJSONObject("functionCall")
                        out.put(JSONObject().put("type", "tool_use")
                            .put("id", "call_" + System.nanoTime() + "_" + i)
                            .put("name", fc.getString("name"))
                            .put("input", fc.optJSONObject("args") ?: JSONObject()))
                    } else if (p.has("text") && !p.optBoolean("thought", false)) {
                        out.put(JSONObject().put("type", "text").put("text", p.getString("text")))
                    }
                }
            }
        }
        return JSONObject().put("content", out)
    }
}
