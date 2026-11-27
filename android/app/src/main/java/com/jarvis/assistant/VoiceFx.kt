package com.jarvis.assistant

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

/**
 * Efeito de "voz de IA": pega a fala gerada pelo celular e adiciona um leve timbre metálico
 * (ecos muito curtos) e um pouco de ambiência, como os assistentes dos filmes.
 */
object VoiceFx {

    /** Toca o arquivo WAV com o efeito e só retorna quando terminar de falar. */
    fun playBlocking(wav: File) {
        val (pcm, rate) = readWav(wav) ?: return
        val out = process(pcm, rate)
        val bytes = out.size * 2
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(bytes)
            .build()
        try {
            track.write(out, 0, out.size)
            track.play()
            Thread.sleep(out.size * 1000L / rate + 150)
        } finally {
            try { track.stop() } catch (_: Exception) {}
            track.release()
        }
    }

    private fun process(x: ShortArray, rate: Int): ShortArray {
        val d1 = (rate * 0.011).toInt()   // ecos curtíssimos = timbre metálico
        val d2 = (rate * 0.023).toInt()
        val d3 = (rate * 0.071).toInt()   // ambiência
        val tail = d3 * 3
        val y = FloatArray(x.size + tail)
        for (n in y.indices) {
            val s = if (n < x.size) x[n].toFloat() else 0f
            var v = s
            if (n >= d1 && n - d1 < x.size) v += 0.32f * x[n - d1]
            if (n >= d2 && n - d2 < x.size) v += 0.20f * x[n - d2]
            if (n >= d3) v += 0.22f * y[n - d3]   // realimentação suave
            y[n] = v
        }
        var peak = 1f
        for (v in y) peak = max(peak, abs(v))
        val g = 0.92f * Short.MAX_VALUE / peak
        return ShortArray(y.size) { (y[it] * g).toInt().coerceIn(-32768, 32767).toShort() }
    }

    /** Lê um WAV PCM de 16 bits (mono ou estéreo). */
    private fun readWav(f: File): Pair<ShortArray, Int>? {
        if (!f.exists() || f.length() < 44) return null
        val buf = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var rate = 22050
        var channels = 1
        var bits = 16
        while (pos + 8 <= buf.limit()) {
            val id = String(ByteArray(4) { buf.get(pos + it) }, Charsets.US_ASCII)
            val size = buf.getInt(pos + 4)
            val body = pos + 8
            if (id == "fmt ") {
                channels = buf.getShort(body + 2).toInt()
                rate = buf.getInt(body + 4)
                bits = buf.getShort(body + 14).toInt()
            } else if (id == "data") {
                if (bits != 16) return null
                val len = minOf(size, buf.limit() - body)
                val frames = len / (2 * channels)
                val out = ShortArray(frames) { buf.getShort(body + it * 2 * channels) }
                return out to rate
            }
            pos = body + size + (size and 1)
        }
        return null
    }
}
