package com.jarvis.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * IA gratuita SEM CHAVE (Pollinations.ai): responde qualquer pergunta, sem cadastro.
 * Tenta mais de um endereço, porque serviços gratuitos às vezes mudam ou ficam lentos.
 */
class FreeAiBrain(private val say: (String) -> Unit) {

    private val history = mutableListOf<JSONObject>()

    private fun systemPrompt(): String {
        val agora = SimpleDateFormat("EEEE, dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date())
        return "Você é o Jarvis, assistente pessoal por voz, educado, inteligente e com um leve humor britânico. " +
            "Chame o usuário de senhor. Responda sempre em português do Brasil, de forma clara e direta, " +
            "em no máximo 4 frases, a menos que peçam mais detalhes. A resposta será falada em voz alta: " +
            "não use markdown, listas com símbolos, emojis nem links. Agora é $agora."
    }

    fun ask(question: String): String {
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", systemPrompt()))
        history.takeLast(8).forEach { messages.put(it) }
        messages.put(JSONObject().put("role", "user").put("content", question))

        // Sem chave, o serviço aceita 1 resposta a cada ~45s por internet: se bater no limite, espera e tenta de novo.
        val models = listOf("openai", "mistral", "openai")
        var lastError: Exception = IOException("sem resposta")
        var warned = false
        for (model in models) {
            try {
                val answer = clean(chat("https://text.pollinations.ai/openai", messages, model))
                if (answer.isNotBlank() && !refused(answer)) {
                    history.add(JSONObject().put("role", "user").put("content", question))
                    history.add(JSONObject().put("role", "assistant").put("content", answer))
                    while (history.size > 8) history.removeAt(0)
                    return answer
                }
                lastError = IOException("resposta bloqueada pelo filtro")
                waitLimit(46, warned).also { warned = true }
            } catch (e: FreeLimit) {
                lastError = e
                waitLimit(e.seconds, warned).also { warned = true }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError
    }

    class FreeLimit(val seconds: Int) : IOException("limite grátis")

    private fun waitLimit(seconds: Int, warned: Boolean) {
        if (!warned) say("Um instante, senhor, estou pensando.")
        Thread.sleep((seconds.coerceIn(1, 50) + 1) * 1000L)
    }

    private fun refused(a: String) =
        a.length < 90 && Regex("(?i)(i'?m sorry|cannot assist|can't help|não posso ajudar com isso)").containsMatchIn(a)

    /** Formato de chat (compatível com OpenAI). */
    private fun chat(url: String, messages: JSONArray, model: String): String {
        val body = JSONObject().put("model", model).put("messages", messages).put("private", true)
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 10_000
        c.readTimeout = 45_000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val text = read(c)
        return JSONObject(text).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
    }

    /** Formato simples: a pergunta vai no endereço e a resposta volta em texto. */
    private fun simple(base: String, question: String): String {
        val q = URLEncoder.encode(question, "UTF-8").replace("+", "%20")
        val sys = URLEncoder.encode(systemPrompt(), "UTF-8").replace("+", "%20")
        val c = URL("$base$q?model=openai&private=true&system=$sys").openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 45_000
        return read(c)
    }

    private fun read(c: HttpURLConnection): String {
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code == 402 || code == 429) {
            val secs = Regex("(?i)(?:after|wait)\\s+(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 45
            throw FreeLimit(secs)
        }
        if (code !in 200..299) throw IOException("IA grátis respondeu $code")
        return text
    }

    /** Remove anúncios e formatação que não fazem sentido falados. */
    private fun clean(raw: String): String {
        var t = raw.trim()
        val cut = Regex("\\n\\s*-{3,}[\\s\\S]*", RegexOption.IGNORE_CASE).find(t)
        if (cut != null && cut.value.contains("pollinations", true)) t = t.substring(0, cut.range.first)
        t = t.lines().filterNot { it.contains("pollinations.ai", true) || it.contains("🌸") }.joinToString("\n")
        return t.replace(Regex("[*#_`]+"), "").replace(Regex("\\n{2,}"), "\n").trim()
    }
}
