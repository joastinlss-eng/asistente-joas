package com.cobra.asistente

import org.json.JSONArray
import org.json.JSONObject

/** Herramientas que la app le ofrece a Claude (sección 5 del documento). */
object Tools {
    private fun t(
        name: String, desc: String,
        vararg props: Triple<String, String, String>,
        required: List<String> = emptyList()
    ): JSONObject {
        val p = JSONObject()
        props.forEach { (k, type, d) -> p.put(k, JSONObject().put("type", type).put("description", d)) }
        val schema = JSONObject().put("type", "object").put("properties", p)
        if (required.isNotEmpty()) schema.put("required", JSONArray(required))
        return JSONObject().put("name", name).put("description", desc).put("input_schema", schema)
    }

    private fun s(k: String, d: String) = Triple(k, "string", d)
    private fun b(k: String, d: String) = Triple(k, "boolean", d)

    fun all(): JSONArray = JSONArray(listOf(
        t("play_music", "Busca y reproduce música en el reproductor del usuario.",
            s("consulta", "Canción, artista, género o ánimo. Vacío para reanudar."),
            s("app", "Reproductor (Spotify, YouTube Music...). Vacío = el preferido.")),
        t("media_control", "Controla la reproducción: pausa, continuar, siguiente, anterior, subir_volumen, bajar_volumen, silenciar.",
            s("accion", "pausa | continuar | siguiente | anterior | subir_volumen | bajar_volumen | silenciar"),
            required = listOf("accion")),
        t("make_call", "Llama por teléfono o por una app (WhatsApp, Telegram...).",
            s("contacto", "Nombre del contacto o un número."),
            s("app", "Vacío = llamada normal; o WhatsApp, Telegram, Messenger..."),
            b("altavoz", "true = altavoz, false = sin altavoz. Omite si no lo dijo."),
            b("video", "true para videollamada por app."),
            required = listOf("contacto")),
        t("answer_call", "Contesta la llamada entrante.",
            b("altavoz", "true = en altavoz.")),
        t("end_call", "Cuelga la llamada activa o rechaza la entrante."),
        t("open_chat", "Abre el chat de una persona para escribirle (WhatsApp, Telegram, SMS...).",
            s("app", "App de mensajes. Vacío = la preferida."),
            s("contacto", "Nombre del contacto."),
            required = listOf("contacto")),
        t("draft_message", "Escribe el borrador del mensaje SIN enviarlo. La app lo lee en voz alta y pregunta si está conforme.",
            s("texto", "Texto completo del mensaje."),
            required = listOf("texto")),
        t("edit_draft", "Reemplaza el borrador con el texto completo ya modificado según lo que pidió el usuario.",
            s("texto", "Texto completo NUEVO del borrador."),
            required = listOf("texto")),
        t("send_message", "Pulsa Enviar. SOLO si hay un borrador y el usuario acaba de confirmar con una orden clara."),
        t("navigate_to", "Abre la ruta en la app de navegación, calcula tiempo y distancia, o cancela la ruta.",
            s("destino", "Lugar de destino (vacío para estimar o cancelar)."),
            s("app", "Waze, Google Maps u otra. Vacío = la preferida."),
            s("accion", "ir (por defecto) | estimar (cuánto falta) | cancelar")),
        t("open_app", "Abre una app instalada o una pantalla de ajustes (ej. 'ajustes de wifi').",
            s("nombre", "Nombre de la app o ajuste."),
            required = listOf("nombre")),
        t("camera_action", "Controla la cámara.",
            s("accion", "abrir | foto | grabar | parar"),
            s("camara", "frontal | trasera (vacío = la última usada)"),
            Triple("segundos", "integer", "Temporizador para la foto."),
            required = listOf("accion")),
        t("set_preference", "Guarda un ajuste. Claves: music_app, nav_app, msg_app, speaker (siempre|nunca|preguntar), speech_rate (0.5-2.0), speech_pitch (0.5-2.0), avatar (mostrar|ocultar), avatar_size (dp, 40-140), confirm (siempre|solo sensibles), wake_word, wake_enabled (si|no).",
            s("clave", "Nombre del ajuste."),
            s("valor", "Valor."),
            required = listOf("clave", "valor")),
        t("speak", "Habla al usuario. Úsala cuando necesites una respuesta suya (espera_respuesta=true).",
            s("texto", "Lo que se dirá."),
            b("espera_respuesta", "true si haces una pregunta y la app debe escuchar la respuesta."),
            required = listOf("texto")),
        t("clear_history", "Borra el historial local de órdenes.")
    ))
}
