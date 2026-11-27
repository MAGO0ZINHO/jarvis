package com.jarvis.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** O "cerebro": manda o pedido para o Claude, executa as ferramentas e devolve a resposta falada. */
class Brain(
    private val prefs: JarvisPrefs,
    private val tools: Tools,
    private val local: LocalBrain,
    say: (String) -> Unit = {},
) {

    private val groq = GroqBrain(prefs, tools)
    private val free = FreeAiBrain(say)

    // Guarda as ultimas falas (so texto) para o Jarvis entender continuacoes
    private val history = mutableListOf<JSONObject>()

    private fun systemPrompt(): String {
        val agora = SimpleDateFormat("EEEE, dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date())
        return """
            Voce e o Jarvis, assistente pessoal por voz do usuario, inspirado no assistente do Homem de Ferro.
            Fale em portugues do Brasil, com respostas curtas (1 ou 2 frases), elegantes e um toque de humor.
            Sua resposta sera lida em voz alta: nao use markdown, listas, emojis nem links.
            Use as ferramentas para executar pedidos no celular e no PC. Se o usuario pedir algo no PC
            e ele estiver desligado, ligue-o primeiro com ligar_pc e depois execute o pedido.
            Antes de desligar ou reiniciar o PC, so execute se o pedido for claro.
            Agora e: $agora.
        """.trimIndent()
    }

    fun ask(userText: String): String {
        // 1) Comandos conhecidos (ligar PC, abrir app...) rodam na hora, mesmo sem internet
        if (!local.looksLikeQuestion(userText)) {
            local.tryAsk(userText)?.let { return it }
        }
        // 2) Perguntas e pedidos livres vão para a IA (sempre existe uma: a grátis, sem chave)
        return try {
            when {
                prefs.claudeKey.isNotBlank() -> askClaude(userText)
                prefs.groqKey.isNotBlank() -> try { groq.ask(userText) } catch (e: Exception) { free.ask(userText) }
                else -> free.ask(userText)
            }
        } catch (e: java.net.UnknownHostException) {
            local.tryAsk(userText) ?: "Estou sem internet para responder perguntas agora, senhor. Os comandos do PC e do celular continuam funcionando."
        } catch (e: Exception) {
            local.tryAsk(userText) ?: "A inteligência gratuita está ocupada agora, senhor. Tente de novo em um minuto, ou coloque a chave grátis da Groq nas Configurações para respostas sem espera."
        }
    }

    private fun askClaude(userText: String): String {

        val messages = JSONArray()
        history.takeLast(10).forEach { messages.put(it) }
        messages.put(JSONObject().put("role", "user").put("content", userText))

        var finalText = "Pronto."
        for (step in 0 until 8) {
            val resp = call(messages)
            val content = resp.getJSONArray("content")
            messages.put(JSONObject().put("role", "assistant").put("content", content))

            val text = StringBuilder()
            val results = JSONArray()
            for (i in 0 until content.length()) {
                val block = content.getJSONObject(i)
                when (block.getString("type")) {
                    "text" -> text.append(block.getString("text"))
                    "tool_use" -> {
                        val name = block.getString("name")
                        val input = block.optJSONObject("input") ?: JSONObject()
                        JarvisLog.add("🔧 $name $input")
                        val result = JSONObject().put("type", "tool_result").put("tool_use_id", block.getString("id"))
                        try {
                            result.put("content", tools.execute(name, input))
                        } catch (e: Exception) {
                            result.put("content", "Erro: ${e.message}").put("is_error", true)
                        }
                        results.put(result)
                    }
                }
            }

            if (resp.optString("stop_reason") != "tool_use" || results.length() == 0) {
                if (text.isNotBlank()) finalText = text.toString().trim()
                break
            }
            messages.put(JSONObject().put("role", "user").put("content", results))
        }

        history.add(JSONObject().put("role", "user").put("content", userText))
        history.add(JSONObject().put("role", "assistant").put("content", finalText))
        while (history.size > 10) history.removeAt(0)
        return finalText
    }

    private fun call(messages: JSONArray): JSONObject {
        if (prefs.claudeKey.isBlank()) throw IllegalStateException("configure a chave da API Claude no app")
        val body = JSONObject()
            .put("model", prefs.model.ifBlank { "claude-haiku-5-5" })
            .put("max_tokens", 1024)
            .put("system", systemPrompt())
            .put("tools", tools.definitions)
            .put("messages", messages)

        val c = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 15_000
        c.readTimeout = 60_000
        c.doOutput = true
        c.setRequestProperty("x-api-key", prefs.claudeKey.trim())
        c.setRequestProperty("anthropic-version", "2023-06-01")
        c.setRequestProperty("content-type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) throw IOException("API Claude respondeu $code: ${text.take(200)}")
        return JSONObject(text)
    }
}
