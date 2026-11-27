package com.jarvis.assistant

import android.content.Context
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService

/**
 * "Ei Jarvis" SEM CHAVE e SEM INTERNET, usando o Vosk (reconhecimento de voz offline).
 * O modelo em português é baixado durante a compilação e vai dentro do app.
 */
class VoskWake(private val ctx: Context, private val onWake: () -> Unit) {

    private var model: Model? = null
    private var service: SpeechService? = null
    @Volatile var ready = false
        private set
    private var loading = false
    var listening = false
        private set

    // "jarvis" pode não existir no vocabulário em português; "jarbas" soa igual e existe.
    private val grammar = "[\"ei jarvis\", \"jarvis\", \"ei jarbas\", \"jarbas\", \"[unk]\"]"
    private val wakeWords = listOf("jarvis", "jarbas", "jarvas", "javis")

    fun load(onReady: () -> Unit) {
        if (ready || loading) return
        loading = true
        StorageService.unpack(
            ctx, "model-pt", "model",
            { m ->
                model = m; ready = true; loading = false
                JarvisLog.add("🎙️ Ouvido offline pronto: diga \"Ei Jarvis\"")
                onReady()
            },
            { e ->
                loading = false
                JarvisLog.add("⚠️ Ouvido offline indisponível: ${e.message}")
            },
        )
    }

    fun start() {
        val m = model ?: return
        if (listening) return
        try {
            val rec = Recognizer(m, 16000f, grammar)
            service = SpeechService(rec, 16000f).also { it.startListening(listener) }
            listening = true
        } catch (e: Exception) {
            JarvisLog.add("⚠️ Não consegui ouvir: ${e.message}")
        }
    }

    fun stop() {
        try { service?.stop() } catch (_: Exception) {}
        try { service?.shutdown() } catch (_: Exception) {}
        service = null
        listening = false
    }

    fun release() {
        stop()
        try { model?.close() } catch (_: Exception) {}
        model = null
        ready = false
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) = check(hypothesis, "partial")
        override fun onResult(hypothesis: String?) = check(hypothesis, "text")
        override fun onFinalResult(hypothesis: String?) {}
        override fun onError(exception: Exception?) {
            JarvisLog.add("⚠️ Erro no ouvido offline: ${exception?.message}")
        }
        override fun onTimeout() {}
    }

    private fun check(hypothesis: String?, field: String) {
        if (!listening || hypothesis == null) return
        val text = try { JSONObject(hypothesis).optString(field) } catch (_: Exception) { "" }
        if (wakeWords.any { text.contains(it) }) {
            listening = false
            onWake()
        }
    }
}
