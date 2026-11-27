package com.jarvis.assistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import ai.picovoice.porcupine.Porcupine
import ai.picovoice.porcupine.PorcupineManager
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

enum class JState { OFF, IDLE, LISTENING, THINKING, SPEAKING }

/** Estado compartilhado entre o serviço e a interface. */
object JarvisLog {
    val lines = mutableStateListOf<String>()
    val running = mutableStateOf(false)
    val state = mutableStateOf(JState.OFF)
    val level = mutableStateOf(0f)
    val lastUser = mutableStateOf("")
    val lastReply = mutableStateOf("")
    val wakeTick = mutableIntStateOf(0)
    val wakeWordOn = mutableStateOf(false)
    private val main = Handler(Looper.getMainLooper())
    fun set(s: JState) = main.post { state.value = s; if (s != JState.LISTENING) level.value = 0f }
    fun add(s: String) {
        android.util.Log.i("Jarvis", s)
        main.post {
            lines.add(0, s)
            if (lines.size > 100) lines.removeAt(lines.size - 1)
        }
    }
}

/**
 * Servico em primeiro plano: fica ouvindo "Jarvis" (Porcupine), depois escuta o pedido
 * (SpeechRecognizer do Android), manda para o Brain e fala a resposta (TextToSpeech).
 */
class JarvisService : Service() {

    companion object {
        const val ACTION_START = "com.jarvis.START"
        const val ACTION_STOP = "com.jarvis.STOP"
        const val ACTION_TEXT = "com.jarvis.TEXT"
        const val ACTION_LISTEN = "com.jarvis.LISTEN"
        const val EXTRA_TEXT = "text"
        private const val CHANNEL = "jarvis"
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val fxPlayer = Executors.newSingleThreadExecutor()
    private val fxFiles = HashMap<String, java.io.File>()
    private lateinit var prefs: JarvisPrefs
    private lateinit var brain: Brain

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val pendingDone = HashMap<String, () -> Unit>()

    private var porcupine: PorcupineManager? = null
    private var vosk: VoskWake? = null
    private var wakeListening = false
    private var recognizer: SpeechRecognizer? = null
    private var busy = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = JarvisPrefs(this)
        val tools = Tools(this, prefs) { speak(it) }
        brain = Brain(prefs, tools, LocalBrain(this, tools)) { speak(it) }
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("pt", "BR")
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) {
                        val file = synchronized(fxFiles) { fxFiles.remove(id) }
                        if (file != null) {
                            // Fala gerada em arquivo: toca com o efeito de voz de IA, na ordem
                            fxPlayer.execute {
                                try { VoiceFx.playBlocking(file) } catch (_: Exception) {}
                                file.delete()
                                val cb = synchronized(pendingDone) { pendingDone.remove(id) }
                                if (cb != null) main.post(cb)
                            }
                            return
                        }
                        val cb = synchronized(pendingDone) { pendingDone.remove(id) }
                        if (cb != null) main.post(cb)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) = onDone(id)
                })
                ttsReady = true
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TEXT -> intent.getStringExtra(EXTRA_TEXT)?.let { handleText(it) }
        }
        JarvisLog.running.value = true
        startWakeWord()
        if (intent?.action == ACTION_LISTEN) onWakeWord()
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Jarvis", NotificationManager.IMPORTANCE_LOW))
        val stopPi = PendingIntent.getService(
            this, 1, Intent(this, JarvisService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val openPi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Jarvis ativo")
            .setContentText("Diga \"Jarvis\" para falar comigo")
            .setContentIntent(openPi)
            .addAction(0, "Parar", stopPi)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, n)
        }
    }

    // ---------- Palavra de ativacao ----------

    private fun startWakeWord() {
        if (busy || wakeListening) return
        JarvisLog.set(JState.IDLE)
        try {
            if (prefs.picovoiceKey.isBlank()) {
                // Sem chave: "Ei Jarvis" offline com o Vosk
                val v = vosk ?: VoskWake(applicationContext) { main.post { openApp(); onWakeWord() } }.also { vosk = it }
                if (!v.ready) {
                    v.load { main.post { startWakeWord() } }
                    return
                }
                v.start()
                wakeListening = v.listening
                JarvisLog.wakeWordOn.value = v.listening
                return
            }
            if (porcupine == null) {
                val assetFiles = assets.list("")?.toList() ?: emptyList()
                val builder = PorcupineManager.Builder()
                    .setAccessKey(prefs.picovoiceKey.trim())
                    .setSensitivity(0.65f)
                if ("ei_jarvis.ppn" in assetFiles) {
                    // Palavra personalizada "Ei Jarvis" criada no Picovoice Console (em português)
                    builder.setKeywordPath("ei_jarvis.ppn")
                    if ("porcupine_params_pt.pv" in assetFiles) builder.setModelPath("porcupine_params_pt.pv")
                    JarvisLog.add("🎙️ Palavra de ativação: \"Ei Jarvis\"")
                } else {
                    // Palavra pronta "Jarvis" (também aciona quando você diz "Ei Jarvis")
                    builder.setKeyword(Porcupine.BuiltInKeyword.JARVIS)
                    JarvisLog.add("🎙️ Palavra de ativação: \"Jarvis\"")
                }
                porcupine = builder.build(applicationContext) { _ -> main.post { openApp(); onWakeWord() } }
            }
            porcupine?.start()
            wakeListening = true
            JarvisLog.wakeWordOn.value = true
        } catch (e: Exception) {
            JarvisLog.wakeWordOn.value = false
            porcupine = null
            JarvisLog.add("⚠️ Chave Picovoice inválida ou sem internet na primeira ativação: ${e.message}")
        }
    }

    /** Traz o app para a frente (até com a tela bloqueada) quando você diz "Ei Jarvis". */
    private fun openApp() {
        if (busy) return
        JarvisLog.wakeTick.intValue++
        if (!android.provider.Settings.canDrawOverlays(this)) {
            JarvisLog.add("⚠️ Para abrir o app com a voz, ative \"Permitir abrir apps\" nas Configurações.")
            return
        }
        try {
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            )
        } catch (e: Exception) {
            JarvisLog.add("Não consegui abrir o app: ${e.message}")
        }
    }

    private fun pauseWakeWord() {
        if (!wakeListening) return
        try { porcupine?.stop() } catch (_: Exception) {}
        vosk?.stop()
        wakeListening = false
    }

    private fun onWakeWord() {
        if (busy) return
        busy = true
        pauseWakeWord()
        JarvisLog.set(JState.LISTENING)
        try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80).startTone(ToneGenerator.TONE_PROP_BEEP, 150) } catch (_: Exception) {}
        // pequena pausa para o microfone ser liberado
        main.postDelayed({ listen() }, 350)
    }

    // ---------- Escutar o pedido ----------

    private fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            JarvisLog.add("Reconhecimento de voz indisponivel neste celular.")
            done(); return
        }
        val r = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                destroyRecognizer()
                if (text.isNullOrBlank()) done() else handleText(text)
            }
            override fun onError(error: Int) {
                JarvisLog.add("Nao entendi (erro $error).")
                destroyRecognizer()
                done()
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                JarvisLog.level.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
        r.startListening(i)
    }

    private fun destroyRecognizer() {
        recognizer?.destroy()
        recognizer = null
    }

    // ---------- Processar e responder ----------

    private fun handleText(text: String) {
        busy = true
        pauseWakeWord()
        JarvisLog.add("🗣️ Voce: $text")
        JarvisLog.lastUser.value = text
        JarvisLog.lastReply.value = ""
        JarvisLog.set(JState.THINKING)
        worker.execute {
            val reply = try {
                brain.ask(text)
            } catch (e: Exception) {
                "Desculpe, ocorreu um erro: ${e.message}"
            }
            JarvisLog.add("🤖 Jarvis: $reply")
            main.post { JarvisLog.lastReply.value = reply }
            JarvisLog.set(JState.SPEAKING)
            speak(reply) { done() }
        }
    }

    /** Volta a ouvir "Jarvis" (sempre na thread principal). */
    private fun done() {
        busy = false
        startWakeWord()
    }

    private fun speak(text: String, onDone: (() -> Unit)? = null) {
        val t = tts
        if (t == null || !ttsReady || text.isBlank()) {
            onDone?.let { main.post(it) }
            return
        }
        val id = UUID.randomUUID().toString()
        if (onDone != null) synchronized(pendingDone) { pendingDone[id] = onDone }
        JarvisVoice.apply(t, prefs)
        if (prefs.voiceFx) {
            val f = java.io.File(cacheDir, "fala_$id.wav")
            synchronized(fxFiles) { fxFiles[id] = f }
            if (t.synthesizeToFile(text, null, f, id) != TextToSpeech.SUCCESS) {
                synchronized(fxFiles) { fxFiles.remove(id) }
                t.speak(text, TextToSpeech.QUEUE_ADD, null, id)
            }
        } else {
            t.speak(text, TextToSpeech.QUEUE_ADD, null, id)
        }
    }

    override fun onDestroy() {
        JarvisLog.running.value = false
        JarvisLog.set(JState.OFF)
        try { porcupine?.stop(); porcupine?.delete() } catch (_: Exception) {}
        vosk?.release()
        destroyRecognizer()
        tts?.shutdown()
        worker.shutdownNow()
        fxPlayer.shutdownNow()
        super.onDestroy()
    }
}
