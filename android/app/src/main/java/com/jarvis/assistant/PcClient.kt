package com.jarvis.assistant

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Conversa com o jarvis_pc_server.py rodando no PC. */
class PcClient(private val prefs: JarvisPrefs) {

    private fun base() = "http://${prefs.pcIp.trim()}:${prefs.pcPort.trim()}"

    /** Retorna null se o PC estiver desligado/inacessivel. */
    fun status(timeoutMs: Int = 2500): JSONObject? =
        try { request("GET", "/status", null, timeoutMs) } catch (e: Exception) { null }

    fun command(action: String, args: JSONObject): JSONObject {
        val body = JSONObject().put("action", action).put("args", args)
        return request("POST", "/command", body, 10_000)
    }

    fun waitOnline(maxSeconds: Int): Boolean {
        val end = System.currentTimeMillis() + maxSeconds * 1000L
        while (System.currentTimeMillis() < end) {
            if (status() != null) return true
            Thread.sleep(3000)
        }
        return false
    }

    private fun request(method: String, path: String, body: JSONObject?, timeoutMs: Int): JSONObject {
        val c = URL(base() + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.setRequestProperty("Authorization", "Bearer ${prefs.pcToken.trim()}")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: "{}"
        if (code !in 200..299) throw IOException("PC respondeu $code: $text")
        return JSONObject(text)
    }
}
