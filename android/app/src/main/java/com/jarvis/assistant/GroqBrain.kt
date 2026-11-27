package com.jarvis.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * IA GRATUITA no estilo ChatGPT, usando a API da Groq (plano grátis, sem cartão).
 * Responde qualquer pergunta e também usa as ferramentas do Jarvis (PC, apps, alarmes…).
 */
class GroqBrain(private val prefs: JarvisPrefs, private val tools: Tools) {

    private val history = mutableListOf<JSONObject>()

    /** Converte as ferramentas do Jarvis para o formato que a Groq entende. */
    private val openAiTools: JSONArray by lazy {
        val out = JSONArray()
        for (i in 0 until tools.definitions.length()) {
            val t = tools.definitions.getJSONObject(i)
            out.put(
                JSONObject().put("type", "function").put(
                    "function",
                    JSONObject()
                        .put("name", t.getString("name"))
                        .put("description", t.getString("description"))
                        .put("parameters", t.getJSONObject("input_schema")),
                ),
            )
        }
        out
    }

    private fun systemPrompt(): String {
        val agora = SimpleDateFormat("EEEE, dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date())
        return """
            Você é o Jarvis, assistente pessoal por voz, educado, inteligente e com um leve humor britânico.
            Chame o usuário de "senhor". Responda SEMPRE em português do Brasil.
            Você responde qualquer pergunta (conhecimento geral, explicações, contas, conselhos, ideias), como um assistente completo.
            Suas respostas serão faladas em voz alta: seja claro e direto, no máximo 4 frases, a menos que peçam mais detalhes.
            Não use markdown, listas com símbolos, emojis nem links.
            Para ações no celular ou no computador, use as ferramentas disponíveis. Se o PC estiver desligado e o pedido for no PC, ligue-o antes.
            Agora é: $agora.
        """.trimIndent()
    }

    fun ask(userText: String): String {
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", systemPrompt()))
        history.takeLast(12).forEach { messages.put(it) }
        messages.put(JSONObject().put("role", "user").put("content", userText))

        var answer = "Pronto, senhor."
        var useTools = true
        var step = 0
        while (step < 6) {
            step++
            val msg = try {
                call(messages, useTools)
            } catch (e: IOException) {
                // Alguns modelos falham ao chamar ferramentas: tenta de novo só conversando
                if (useTools && e.message?.contains("400") == true) { useTools = false; continue }
                throw e
            }
            val calls = msg.optJSONArray("tool_calls")
            if (calls == null || calls.length() == 0) {
                answer = msg.optString("content", "").trim().ifBlank { answer }
                break
            }
            messages.put(msg)
            for (i in 0 until calls.length()) {
                val c = calls.getJSONObject(i)
                val fn = c.getJSONObject("function")
                val args = try { JSONObject(fn.optString("arguments", "{}").ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
                JarvisLog.add("🔧 ${fn.getString("name")} $args")
                val result = try { tools.execute(fn.getString("name"), args) } catch (e: Exception) { "Erro: ${e.message}" }
                messages.put(JSONObject().put("role", "tool").put("tool_call_id", c.getString("id")).put("content", result))
            }
        }

        history.add(JSONObject().put("role", "user").put("content", userText))
        history.add(JSONObject().put("role", "assistant").put("content", answer))
        while (history.size > 12) history.removeAt(0)
        return answer
    }

    private fun call(messages: JSONArray, useTools: Boolean): JSONObject {
        val body = JSONObject()
            .put("model", prefs.groqModel.ifBlank { "llama-3.3-70b-versatile" })
            .put("messages", messages)
            .put("temperature", 0.6)
            .put("max_tokens", 700)
        if (useTools) body.put("tools", openAiTools).put("tool_choice", "auto")

        val c = URL("https://api.groq.com/openai/v1/chat/completions").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 15_000
        c.readTimeout = 60_000
        c.doOutput = true
        c.setRequestProperty("Authorization", "Bearer ${prefs.groqKey.trim()}")
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code == 401) throw IOException("chave da Groq inválida")
        if (code == 429) throw IOException("limite grátis da Groq atingido, tente em um minuto")
        if (code !in 200..299) throw IOException("Groq respondeu $code: ${text.take(160)}")
        return JSONObject(text).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
    }
}
