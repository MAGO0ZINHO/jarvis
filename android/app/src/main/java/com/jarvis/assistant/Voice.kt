package com.jarvis.assistant

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Spacer

/** Escolha e ajuste da voz do Jarvis (usa as vozes instaladas no celular, grátis). */
object JarvisVoice {
    const val SAMPLE = "Às suas ordens, senhor. Todos os sistemas estão operacionais."
    const val DEFAULT_PITCH = 0.85f
    const val DEFAULT_RATE = 1.05f

    fun ptVoices(voices: Set<Voice>?): List<Voice> = voices.orEmpty()
        .filter { it.locale.language == "pt" && !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
        .sortedWith(compareBy({ it.locale.country != "BR" }, { it.isNetworkConnectionRequired }, { it.name }))

    /** Tenta escolher uma voz masculina em português do Brasil. */
    fun defaultVoice(voices: Set<Voice>?): Voice? {
        val list = ptVoices(voices)
        return list.firstOrNull { it.name.contains("ptd") && !it.isNetworkConnectionRequired }
            ?: list.firstOrNull { it.name.contains("ptd") }
            ?: list.firstOrNull { it.name.contains("male", true) && !it.name.contains("female", true) }
            ?: list.firstOrNull()
    }

    fun label(v: Voice): String {
        val country = if (v.locale.country == "BR") "Brasil" else if (v.locale.country == "PT") "Portugal" else v.locale.country
        val online = if (v.isNetworkConnectionRequired) " · online" else ""
        return "$country · ${v.name.substringAfter("x-").substringBefore("-")}$online"
    }

    /** Aplica a voz escolhida, o tom e a velocidade antes de falar. */
    fun apply(tts: TextToSpeech, prefs: JarvisPrefs) {
        tts.setPitch(prefs.pitch)
        tts.setSpeechRate(prefs.rate)
        val voices = try { tts.voices } catch (_: Exception) { null } ?: return
        val chosen = voices.firstOrNull { it.name == prefs.voiceName } ?: defaultVoice(voices)
        if (chosen != null && tts.voice?.name != chosen.name) tts.voice = chosen
    }
}

@Composable
fun VoicePanel(prefs: JarvisPrefs) {
    val ctx = LocalContext.current
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    var voices by remember { mutableStateOf(listOf<Voice>()) }
    var selected by remember { mutableStateOf(prefs.voiceName) }
    var pitch by remember { mutableFloatStateOf(prefs.pitch) }
    var rate by remember { mutableFloatStateOf(prefs.rate) }
    var fx by remember { mutableStateOf(prefs.voiceFx) }
    val cache = ctx.cacheDir

    DisposableEffect(Unit) {
        val holder = arrayOfNulls<TextToSpeech>(1)
        holder[0] = TextToSpeech(ctx) { status ->
            val e = holder[0]
            if (status == TextToSpeech.SUCCESS && e != null) {
                e.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) {
                        val f = java.io.File(cache, "teste_voz.wav")
                        if (id == "teste_fx" && f.exists()) Thread { try { VoiceFx.playBlocking(f) } catch (_: Exception) {} }.start()
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) {}
                })
                voices = JarvisVoice.ptVoices(e.voices)
                if (selected.isBlank()) selected = JarvisVoice.defaultVoice(e.voices)?.name ?: ""
                tts = e
            }
        }
        onDispose { holder[0]?.shutdown() }
    }

    fun test() {
        val e = tts ?: return
        voices.firstOrNull { it.name == selected }?.let { e.voice = it }
        e.setPitch(pitch)
        e.setSpeechRate(rate)
        if (fx) e.synthesizeToFile(JarvisVoice.SAMPLE, null, java.io.File(cache, "teste_voz.wav"), "teste_fx")
        else e.speak(JarvisVoice.SAMPLE, TextToSpeech.QUEUE_FLUSH, null, "teste")
    }

    val sliderColors = SliderDefaults.colors(
        thumbColor = HudCyan,
        activeTrackColor = HudCyan,
        inactiveTrackColor = HudCyan.copy(alpha = 0.2f),
    )

    HudPanel {
        HudLabel("Voz do Jarvis")
        Text("Tom: ${"%.2f".format(pitch)} (menor = mais grave)", color = HudText, fontFamily = HudFont, fontSize = 12.sp)
        Slider(pitch, { pitch = it; prefs.pitch = it }, valueRange = 0.5f..1.5f, colors = sliderColors)
        Text("Velocidade: ${"%.2f".format(rate)}", color = HudText, fontFamily = HudFont, fontSize = 12.sp)
        Slider(rate, { rate = it; prefs.rate = it }, valueRange = 0.5f..1.6f, colors = sliderColors)

        HudButton(if (fx) "Efeito voz de IA: LIGADO" else "Efeito voz de IA: DESLIGADO", Modifier.fillMaxWidth()) {
            fx = !fx; prefs.voiceFx = fx; test()
        }
        Row {
            HudButton("Testar voz", Modifier.weight(1f), primary = true) { test() }
            Spacer(Modifier.width(10.dp))
            HudButton("Padrão", Modifier.weight(1f)) {
                pitch = JarvisVoice.DEFAULT_PITCH; prefs.pitch = pitch
                rate = JarvisVoice.DEFAULT_RATE; prefs.rate = rate
                selected = tts?.let { JarvisVoice.defaultVoice(it.voices)?.name } ?: ""
                prefs.voiceName = selected
                test()
            }
        }

        if (voices.isEmpty()) {
            Text(
                "Nenhuma voz em português encontrada. Instale ou atualize \"Serviços de voz do Google\" na Play Store.",
                color = HudText.copy(alpha = 0.7f), fontFamily = HudFont, fontSize = 12.sp,
            )
        } else {
            Text("Toque numa voz para ouvir:", color = HudText.copy(alpha = 0.7f), fontFamily = HudFont, fontSize = 12.sp)
            voices.forEach { v ->
                val isSel = v.name == selected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(CutCornerShape(6.dp))
                        .background(if (isSel) HudCyan.copy(alpha = 0.15f) else Color.Transparent)
                        .clickable { selected = v.name; prefs.voiceName = v.name; test() }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (isSel) "◉ " else "○ ", color = HudCyan, fontFamily = HudFont, fontSize = 13.sp)
                    Text(JarvisVoice.label(v), color = if (isSel) HudCyan else HudText, fontFamily = HudFont, fontSize = 13.sp)
                }
            }
        }
    }
}
