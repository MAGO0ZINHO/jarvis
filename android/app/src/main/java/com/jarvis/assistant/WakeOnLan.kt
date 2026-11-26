package com.jarvis.assistant

import java.net.DatagramPacket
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

    /** Broadcast geral + broadcast da sub-rede (assume rede /24, padrao em casa). */
    fun broadcastFor(pcIp: String): List<String> {
        val list = mutableListOf("255.255.255.255")
        val parts = pcIp.trim().split('.')
        if (parts.size == 4) list.add("${parts[0]}.${parts[1]}.${parts[2]}.255")
        return list
    }
}
