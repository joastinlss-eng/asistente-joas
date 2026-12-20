package com.cobra.asistente

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Entrada (SpeechRecognizer) y salida (TextToSpeech) de voz. Todo en el hilo principal. */
class Voice(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pending = 0
    private var onIdle: (() -> Unit)? = null
    private var recognizer: SpeechRecognizer? = null
    private var token = 0
    var lastSpoken = ""

    init {
        tts = TextToSpeech(ctx) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.let { t ->
                    val r = t.setLanguage(Locale.forLanguageTag("es-PE"))
                    if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                        t.setLanguage(Locale("es"))
                    }
                    t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) { main.post { finishOne() } }
                        @Deprecated("Deprecated in Java")
                        override fun onError(id: String?) { main.post { finishOne() } }
                    })
                    ttsReady = true
                }
            }
        }
    }

    private fun finishOne() {
        pending = maxOf(0, pending - 1)
        if (pending == 0) {
            val cb = onIdle
            onIdle = null
            cb?.invoke()
        }
    }

    fun speak(text: String, done: (() -> Unit)? = null) {
        lastSpoken = text
        val t = tts
        if (t == null || !ttsReady) { done?.invoke(); return }
        t.setSpeechRate(Prefs.get(ctx, "speech_rate").toFloatOrNull() ?: 1f)
        t.setPitch(Prefs.get(ctx, "speech_pitch").toFloatOrNull() ?: 1f)
        pending++
        if (done != null) onIdle = done
        t.speak(text, TextToSpeech.QUEUE_ADD, null, "u" + System.nanoTime())
    }

    fun stopSpeaking() {
        tts?.stop()
        pending = 0
        onIdle = null
    }

    fun listen(cb: (String?) -> Unit) {
        cancelListen()
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { cb(null); return }
        val my = ++token
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(b: Bundle?) {}
            override fun onEvent(t: Int, b: Bundle?) {}
            override fun onError(e: Int) {
                if (my == token) { release(); cb(null) }
            }
            override fun onResults(b: Bundle?) {
                if (my != token) return
                val text = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                release()
                cb(text)
            }
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-PE")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        r.startListening(i)
    }

    private fun release() {
        val r = recognizer
        recognizer = null
        main.post { try { r?.destroy() } catch (e: Exception) {} }
    }

    fun cancelListen() {
        token++
        try { recognizer?.cancel() } catch (e: Exception) {}
        release()
    }

    fun shutdown() {
        cancelListen()
        stopSpeaking()
        tts?.shutdown()
        tts = null
    }
}
