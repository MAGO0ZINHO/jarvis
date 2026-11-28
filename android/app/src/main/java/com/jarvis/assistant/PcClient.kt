package com.jarvis.assistant

import org.json.JSONObject
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL

/** Um PC encontrado na rede pela descoberta automática. */
data class FoundPc(val name: String, val ip: String, val port: Int, val ips: List<String> = emptyList())

/** Conversa com o Jarvis PC (servidor) rodando no computador. */
class PcClient(private val prefs: JarvisPrefs) {

    private fun base(ip: String = prefs.pcIp.trim(), port: String = prefs.pcPort.trim()) = "http://$ip:$port"

    /** Retorna null se o PC estiver desligado/inacessível. */
    fun status(timeoutMs: Int = 2500): JSONObject? =
        try { request("GET", "/status", null, timeoutMs) } catch (e: Exception) { null }

    fun command(action: String, args: JSONObject = JSONObject()): JSONObject {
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

    /** Procura PCs com o Jarvis PC na rede local (broadcast UDP). Chame fora da thread principal. */
    fun discover(timeoutMs: Int = 2500): List<FoundPc> {
        val found = linkedMapOf<String, FoundPc>()
        DatagramSocket().use { socket ->
            socket.broadcast = true
            socket.soTimeout = 400
            val msg = "JARVIS_DISCOVER".toByteArray()
            val targets = mutableListOf("255.255.255.255")
            WakeOnLan.broadcastFor(prefs.pcIp).drop(1).forEach { targets.add(it) }
            val end = System.currentTimeMillis() + timeoutMs
            var lastSend = 0L
            val buf = ByteArray(2048)
            while (System.currentTimeMillis() < end) {
                if (System.currentTimeMillis() - lastSend > 800) {
                    targets.forEach { ip ->
                        try { socket.send(DatagramPacket(msg, msg.size, InetAddress.getByName(ip), 8766)) } catch (_: Exception) {}
                    }
                    lastSend = System.currentTimeMillis()
                }
                try {
                    val pkt = DatagramPacket(buf, buf.size)
                    socket.receive(pkt)
                    val j = JSONObject(String(pkt.data, 0, pkt.length, Charsets.UTF_8))
                    if (j.optInt("jarvis") == 1) {
                        val ip = pkt.address.hostAddress ?: j.optString("ip")
                        val others = j.optJSONArray("ips")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
                        found[j.optString("name", ip)] = FoundPc(j.optString("name", ip), ip, j.optInt("port", 8765), others)
                    }
                } catch (_: SocketTimeoutException) {
                } catch (_: Exception) {
                }
            }
        }
        return found.values.toList()
    }

    /** Pareia com o PC usando o PIN mostrado na bandeja do Windows e salva tudo. */
    fun pair(pc: FoundPc, pin: String) {
        // Tenta o IP de onde veio a resposta e depois os outros IPs do PC
        val candidates = (listOf(pc.ip) + pc.ips).distinct()
        var timeoutErr: Exception? = null
        for (ip in candidates) {
            try {
                pairAt(pc.copy(ip = ip), pin)
                return
            } catch (e: java.net.SocketTimeoutException) {
                timeoutErr = e
            } catch (e: java.net.ConnectException) {
                timeoutErr = e
            }
        }
        throw IOException(
            "o PC não respondeu (time out). No PC, clique no ícone do Jarvis perto do relógio → " +
                "\"Liberar no Firewall\" e aceite a permissão. Confira também se o celular está no mesmo Wi-Fi, sem VPN.",
            timeoutErr,
        )
    }

    private fun pairAt(pc: FoundPc, pin: String) {
        val c = URL(base(pc.ip, pc.port.toString()) + "/pair").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 4000
        c.readTimeout = 4000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(JSONObject().put("pin", pin.trim()).toString().toByteArray()) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
        val j = JSONObject(text)
        if (code !in 200..299) throw IOException(j.optString("erro", "erro $code"))
        prefs.pcIp = pc.ip
        prefs.pcPort = pc.port.toString()
        prefs.pcToken = j.getString("token")
        prefs.pcName = j.optString("name", pc.name)
        val macs = j.optJSONArray("macs")
        if (macs != null && macs.length() > 0) {
            prefs.pcMac = (0 until macs.length()).joinToString(",") { macs.getString(it) }
        }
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
