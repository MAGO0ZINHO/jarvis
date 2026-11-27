package com.jarvis.assistant

import android.content.Context
import android.net.ConnectivityManager
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.DatagramSocket
import java.net.InetAddress

/** Envia o "pacote magico" que liga o PC. Chame fora da thread principal. */
object WakeOnLan {

    /** Aceita um ou vários MACs separados por vírgula (o servidor envia todos as placas do PC). */
    fun send(macs: String, broadcastIps: List<String>) {
        val list = macs.split(',', ';', ' ').map { it.trim() }.filter { it.isNotBlank() }
        require(list.isNotEmpty()) { "MAC do PC não configurado" }
        DatagramSocket().use { socket ->
            socket.broadcast = true
            for (mac in list) {
                val macBytes = mac.split(':', '-', '.')
                    .filter { it.isNotBlank() }
                    .map { it.toInt(16).toByte() }
                require(macBytes.size == 6) { "MAC invalido: $mac (use o formato AA:BB:CC:DD:EE:FF)" }
                val packet = ByteArray(6 + 16 * 6)
                for (i in 0 until 6) packet[i] = 0xFF.toByte()
                for (i in 6 until packet.size) packet[i] = macBytes[(i - 6) % 6]
                repeat(2) {
                    for (ip in broadcastIps) {
                        for (port in listOf(9, 7)) {
                            socket.send(DatagramPacket(packet, packet.size, InetAddress.getByName(ip), port))
                        }
                    }
                }
            }
        }
    }

    /** Endereços de broadcast da rede Wi-Fi em que o CELULAR está (calculados pela máscara real). */
    fun phoneBroadcasts(ctx: Context): List<String> = try {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val lp = cm.getLinkProperties(cm.activeNetwork)
        lp?.linkAddresses.orEmpty().mapNotNull { la ->
            val a = la.address as? Inet4Address ?: return@mapNotNull null
            val ip = a.address.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
            val mask = if (la.prefixLength == 0) 0L else (0xFFFFFFFFL shl (32 - la.prefixLength)) and 0xFFFFFFFFL
            val bc = (ip and mask) or (mask.inv() and 0xFFFFFFFFL)
            "${(bc shr 24) and 0xFF}.${(bc shr 16) and 0xFF}.${(bc shr 8) and 0xFF}.${bc and 0xFF}"
        }
    } catch (_: Exception) {
        emptyList()
    }

    /** Todos os destinos possíveis: broadcast geral, da rede do celular, da rede do PC e o IP do PC. */
    fun targets(ctx: Context?, pcIp: String): List<String> =
        (broadcastFor(pcIp) + (ctx?.let { phoneBroadcasts(it) } ?: emptyList()) +
            listOfNotNull(pcIp.trim().takeIf { it.count { c -> c == '.' } == 3 })).distinct()

    /** Broadcast geral + broadcast da sub-rede (assume rede /24, padrao em casa). */
    fun broadcastFor(pcIp: String): List<String> {
        val list = mutableListOf("255.255.255.255")
        val parts = pcIp.trim().split('.')
        if (parts.size == 4) list.add("${parts[0]}.${parts[1]}.${parts[2]}.255")
        return list
    }
}
