package com.clipsaver.app.data

import com.clipsaver.app.util.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.charset.StandardCharsets

data class DiscoveredServer(
    val url: String,
    val authRequired: Boolean,
    val version: String
)

object LanDiscovery {
    private const val DISCOVERY_PORT = 41234
    private const val DISCOVERY_MESSAGE = "CLIPSAVER_DISCOVER"
    private const val TIMEOUT_MS = 2500

    suspend fun discoverServer(): Result<DiscoveredServer> = withContext(Dispatchers.IO) {
        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = TIMEOUT_MS

                val payload = DISCOVERY_MESSAGE.toByteArray(StandardCharsets.UTF_8)
                val broadcastAddr = InetAddress.getByName("255.255.255.255")
                val requestPacket = DatagramPacket(payload, payload.size, broadcastAddr, DISCOVERY_PORT)
                socket.send(requestPacket)

                val buffer = ByteArray(1024)
                val responsePacket = DatagramPacket(buffer, buffer.size)
                socket.receive(responsePacket)

                val text = String(responsePacket.data, 0, responsePacket.length, StandardCharsets.UTF_8).trim()
                val json = JSONObject(text)
                val rawUrl = json.optString("url")
                val normalized = UrlUtils.normalizeBaseUrl(rawUrl)
                if (!UrlUtils.isValidHttpUrl(normalized)) {
                    throw IllegalStateException("El servidor respondió con una URL inválida.")
                }

                DiscoveredServer(
                    url = normalized,
                    authRequired = json.optBoolean("auth_required", false),
                    version = json.optString("version", "1.0")
                )
            }
        }
    }
}
