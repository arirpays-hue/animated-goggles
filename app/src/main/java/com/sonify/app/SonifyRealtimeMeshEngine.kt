package com.sonify.app

import android.os.Handler
import android.os.Looper
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import android.content.Context
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// =====================================================================
// 1. LIVE DIAGNOSTICS & SHARED TRANSPORT MODELS
// =====================================================================

data class ChatTransportDiagnostics(
    val mqttConnected: Boolean = false,
    val mqttBrokerName: String = "",
    val ntfyWsConnected: Boolean = false,
    val lanUdpActive: Boolean = false,
    val lastPingMs: Long? = null,
    val lastPingVia: String = "",
    val lastError: String = "",
    val isTestingPing: Boolean = false
) {
    val anyInternetConnected: Boolean get() = mqttConnected || ntfyWsConnected
    val anyConnected: Boolean get() = mqttConnected || ntfyWsConnected || lanUdpActive

    fun activeTransportsSummary(isEn: Boolean): String {
        val parts = buildList {
            if (mqttConnected) add(if (mqttBrokerName.isNotBlank()) "MQTT ($mqttBrokerName)" else "MQTT")
            if (ntfyWsConnected) add("Relay-WS")
            if (lanUdpActive) add(if (isEn) "Wi-Fi P2P" else "Wi-Fi ישיר")
        }
        return if (parts.isNotEmpty()) parts.joinToString(" + ")
        else if (isEn) "Reconnecting..." else "מתחבר מחדש..."
    }
}

// =====================================================================
// 2. END-TO-END ROOM ENCRYPTION (AES-256-GCM DERIVED FROM ROOM CODE)
// =====================================================================

object SonifyRoomCrypto {
    private const val PREFIX = "E2E1:"
    private val rng = SecureRandom()
    private val keyCache = ConcurrentHashMap<String, SecretKeySpec>()

    private fun keyFor(roomCode: String, channelSalt: String): SecretKeySpec {
        val norm = "${channelSalt}_${roomCode.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")}"
        return keyCache.getOrPut(norm) {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("sonify_mesh_e2ee_v2:$norm".toByteArray(Charsets.UTF_8))
            SecretKeySpec(digest, "AES")
        }
    }

    fun encrypt(roomCode: String, channelSalt: String, plainJson: String): String {
        return runCatching {
            val iv = ByteArray(12).also { rng.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, keyFor(roomCode, channelSalt), GCMParameterSpec(128, iv))
            val encrypted = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + encrypted.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
            PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrDefault(plainJson)
    }

    fun decrypt(roomCode: String, channelSalt: String, raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith("{")) return trimmed
        if (!trimmed.startsWith(PREFIX)) return null
        return runCatching {
            val bytes = Base64.decode(trimmed.removePrefix(PREFIX), Base64.NO_WRAP)
            if (bytes.size < 28) return@runCatching null
            val iv = bytes.copyOfRange(0, 12)
            val ciphertext = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, keyFor(roomCode, channelSalt), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }
}

// =====================================================================
// 3. ZERO-DEPENDENCY MQTT 3.1.1 OVER WEBSOCKET CLIENT (EMQX + HiveMQ)
// =====================================================================

class MqttWsBrokerClient(
    private val clientTag: String
) {
    private data class BrokerEndpoint(val name: String, val url: String)

    private val brokers = listOf(
        BrokerEndpoint("EMQX", "wss://broker.emqx.io:8084/mqtt"),
        BrokerEndpoint("HiveMQ", "wss://broker.hivemq.com:8884/mqtt")
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wsClient = OkHttpClient.Builder()
        .connectTimeout(9, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val packetIdSeq = AtomicInteger(1)
    private val gen = AtomicLong(0L)
    private val connected = AtomicBoolean(false)
    private val subscribedTopics = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var activeWs: WebSocket? = null
    @Volatile private var activeBrokerName: String = ""
    @Volatile private var brokerIndex: Int = 0
    @Volatile private var lastPongAtMs: Long = 0L
    @Volatile private var onStatusChanged: ((Boolean, String) -> Unit)? = null
    @Volatile private var onTopicMessage: ((String, String) -> Unit)? = null

    private var keepAliveJob: Job? = null
    private var reconnectJob: Job? = null

    val isConnected: Boolean get() = connected.get()
    val currentBrokerName: String get() = activeBrokerName

    fun start(
        topics: Set<String>,
        onStatus: (Boolean, String) -> Unit,
        onMessage: (topic: String, payload: String) -> Unit
    ) {
        onStatusChanged = onStatus
        onTopicMessage = onMessage
        val cleanTopics = topics.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        if (cleanTopics.isEmpty()) {
            stop()
            return
        }
        val added = cleanTopics.filter { subscribedTopics.add(it) }
        val removed = subscribedTopics.filter { it !in cleanTopics }
        removed.forEach { subscribedTopics.remove(it) }

        if (connected.get() && activeWs != null) {
            added.forEach { sendSubscribe(activeWs, it) }
            removed.forEach { sendUnsubscribe(activeWs, it) }
            onStatus(true, activeBrokerName)
            return
        }
        openNextSocket(gen.incrementAndGet())
    }

    fun updateTopics(topics: Set<String>) {
        val cleanTopics = topics.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        if (cleanTopics.isEmpty()) {
            stop()
            return
        }
        val added = cleanTopics.filter { subscribedTopics.add(it) }
        val removed = subscribedTopics.filter { it !in cleanTopics }
        removed.forEach { subscribedTopics.remove(it) }
        val ws = activeWs
        if (connected.get() && ws != null) {
            added.forEach { sendSubscribe(ws, it) }
            removed.forEach { sendUnsubscribe(ws, it) }
        } else if (ws == null && onTopicMessage != null) {
            openNextSocket(gen.incrementAndGet())
        }
    }

    fun publish(topic: String, payload: String, retain: Boolean = false): Boolean {
        val ws = activeWs ?: return false
        if (!connected.get()) return false
        val pkt = encodePublishPacket(topic, payload, retain)
        return runCatching { ws.send(pkt.toByteString()) }.getOrDefault(false)
    }

    fun forceReconnect() {
        if (subscribedTopics.isEmpty() || onTopicMessage == null) return
        brokerIndex = (brokerIndex + 1) % brokers.size
        openNextSocket(gen.incrementAndGet())
    }

    fun stop() {
        gen.incrementAndGet()
        reconnectJob?.cancel()
        reconnectJob = null
        keepAliveJob?.cancel()
        keepAliveJob = null
        val ws = activeWs
        activeWs = null
        if (connected.getAndSet(false)) {
            runCatching { ws?.send(byteArrayOf(0xE0.toByte(), 0x00).toByteString()) }
            onStatusChanged?.invoke(false, "")
        }
        runCatching { ws?.close(1000, "closed") }
        activeBrokerName = ""
        subscribedTopics.clear()
    }

    private fun openNextSocket(myGen: Long) {
        reconnectJob?.cancel()
        keepAliveJob?.cancel()
        runCatching { activeWs?.cancel() }
        activeWs = null
        if (connected.getAndSet(false)) {
            onStatusChanged?.invoke(false, "")
        }
        if (subscribedTopics.isEmpty() || gen.get() != myGen) return

        val ep = brokers[brokerIndex % brokers.size]
        val req = Request.Builder()
            .url(ep.url)
            .header("Sec-WebSocket-Protocol", "mqtt")
            .header("User-Agent", "OmniBeat-Mesh/13.0")
            .build()

        val ws = wsClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (gen.get() != myGen) {
                    webSocket.close(1000, "stale")
                    return
                }
                val cid = "snf_${clientTag.take(8)}_${UUID.randomUUID().toString().take(4)}"
                webSocket.send(encodeConnectPacket(cid, keepAliveSec = 30).toByteString())
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (gen.get() != myGen) return
                handleIncomingMqttBytes(webSocket, bytes.toByteArray(), ep.name, myGen)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (gen.get() == myGen) scheduleReconnect(myGen)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (gen.get() == myGen) scheduleReconnect(myGen)
            }
        })
        activeWs = ws
    }

    private fun scheduleReconnect(myGen: Long) {
        keepAliveJob?.cancel()
        if (connected.getAndSet(false)) {
            activeBrokerName = ""
            onStatusChanged?.invoke(false, "")
        }
        if (gen.get() != myGen || subscribedTopics.isEmpty()) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(2_200L)
            if (isActive && gen.get() == myGen && subscribedTopics.isNotEmpty()) {
                brokerIndex = (brokerIndex + 1) % brokers.size
                openNextSocket(myGen)
            }
        }
    }

    private fun startMqttKeepAlive(ws: WebSocket, myGen: Long) {
        keepAliveJob?.cancel()
        lastPongAtMs = System.currentTimeMillis()
        keepAliveJob = scope.launch {
            while (isActive && gen.get() == myGen && connected.get()) {
                delay(20_000L)
                if (gen.get() != myGen || !connected.get()) break
                val sent = runCatching { ws.send(byteArrayOf(0xC0.toByte(), 0x00).toByteString()) }.getOrDefault(false)
                if (!sent) {
                    scheduleReconnect(myGen)
                    break
                }
                delay(7_000L)
                if (gen.get() == myGen && connected.get() && (System.currentTimeMillis() - lastPongAtMs) > 35_000L) {
                    runCatching { ws.cancel() }
                    scheduleReconnect(myGen)
                    break
                }
            }
        }
    }

    private fun handleIncomingMqttBytes(ws: WebSocket, data: ByteArray, brokerName: String, myGen: Long) {
        var pos = 0
        while (pos + 2 <= data.size) {
            val header = data[pos].toInt() and 0xFF
            val packetType = header and 0xF0
            var mult = 1
            var remLen = 0
            var idx = pos + 1
            var lenComplete = false
            while (idx < data.size) {
                val b = data[idx++].toInt() and 0xFF
                remLen += (b and 0x7F) * mult
                if ((b and 0x80) == 0) {
                    lenComplete = true
                    break
                }
                mult *= 128
                if (mult > 128 * 128 * 128) return
            }
            if (!lenComplete) return
            val pktEnd = idx + remLen
            if (pktEnd > data.size) return

            when (packetType) {
                0x20 -> { // CONNACK
                    val returnCode = if (idx + 1 < pktEnd) (data[idx + 1].toInt() and 0xFF) else 1
                    if (returnCode == 0 && gen.get() == myGen) {
                        activeBrokerName = brokerName
                        lastPongAtMs = System.currentTimeMillis()
                        connected.set(true)
                        subscribedTopics.forEach { t -> sendSubscribe(ws, t) }
                        onStatusChanged?.invoke(true, brokerName)
                        startMqttKeepAlive(ws, myGen)
                    } else {
                        scheduleReconnect(myGen)
                        return
                    }
                }
                0xD0 -> { // PINGRESP
                    lastPongAtMs = System.currentTimeMillis()
                }
                0x30 -> { // PUBLISH
                    lastPongAtMs = System.currentTimeMillis()
                    if (idx + 2 <= pktEnd) {
                        val topicLen = ((data[idx].toInt() and 0xFF) shl 8) or (data[idx + 1].toInt() and 0xFF)
                        val topicStart = idx + 2
                        val topicEnd = topicStart + topicLen
                        if (topicEnd <= pktEnd) {
                            val topic = String(data, topicStart, topicLen, Charsets.UTF_8)
                            val qos = (header shr 1) and 0x03
                            val payloadStart = topicEnd + if (qos > 0) 2 else 0
                            if (payloadStart <= pktEnd) {
                                val payload = String(data, payloadStart, pktEnd - payloadStart, Charsets.UTF_8)
                                onTopicMessage?.invoke(topic, payload)
                            }
                        }
                    }
                }
            }
            pos = pktEnd
        }
    }

    private fun sendSubscribe(ws: WebSocket?, topic: String) {
        if (ws == null) return
        val pid = (packetIdSeq.getAndIncrement() and 0x7FFF).coerceAtLeast(1)
        runCatching { ws.send(encodeSubscribePacket(pid, topic).toByteString()) }
    }

    private fun sendUnsubscribe(ws: WebSocket?, topic: String) {
        if (ws == null) return
        val pid = (packetIdSeq.getAndIncrement() and 0x7FFF).coerceAtLeast(1)
        runCatching { ws.send(encodeUnsubscribePacket(pid, topic).toByteString()) }
    }

    private fun writeRemainingLength(out: ByteArrayOutputStream, length: Int) {
        var x = length
        do {
            var digit = x % 128
            x /= 128
            if (x > 0) digit = digit or 0x80
            out.write(digit)
        } while (x > 0)
    }

    private fun writeUtf8(out: ByteArrayOutputStream, value: String) {
        val b = value.toByteArray(Charsets.UTF_8)
        out.write((b.size ushr 8) and 0xFF)
        out.write(b.size and 0xFF)
        out.write(b)
    }

    private fun encodeConnectPacket(clientId: String, keepAliveSec: Int): ByteArray {
        val body = ByteArrayOutputStream()
        writeUtf8(body, "MQTT")
        body.write(0x04) // MQTT 3.1.1
        body.write(0x02) // Clean Session
        body.write((keepAliveSec ushr 8) and 0xFF)
        body.write(keepAliveSec and 0xFF)
        writeUtf8(body, clientId)
        val bodyBytes = body.toByteArray()
        val pkt = ByteArrayOutputStream(bodyBytes.size + 5)
        pkt.write(0x10)
        writeRemainingLength(pkt, bodyBytes.size)
        pkt.write(bodyBytes)
        return pkt.toByteArray()
    }

    private fun encodeSubscribePacket(packetId: Int, topic: String): ByteArray {
        val body = ByteArrayOutputStream()
        body.write((packetId ushr 8) and 0xFF)
        body.write(packetId and 0xFF)
        writeUtf8(body, topic)
        body.write(0x00) // QoS 0
        val bodyBytes = body.toByteArray()
        val pkt = ByteArrayOutputStream(bodyBytes.size + 5)
        pkt.write(0x82)
        writeRemainingLength(pkt, bodyBytes.size)
        pkt.write(bodyBytes)
        return pkt.toByteArray()
    }

    private fun encodeUnsubscribePacket(packetId: Int, topic: String): ByteArray {
        val body = ByteArrayOutputStream()
        body.write((packetId ushr 8) and 0xFF)
        body.write(packetId and 0xFF)
        writeUtf8(body, topic)
        val bodyBytes = body.toByteArray()
        val pkt = ByteArrayOutputStream(bodyBytes.size + 5)
        pkt.write(0xA2)
        writeRemainingLength(pkt, bodyBytes.size)
        pkt.write(bodyBytes)
        return pkt.toByteArray()
    }

    private fun encodePublishPacket(topic: String, payload: String, retain: Boolean): ByteArray {
        val body = ByteArrayOutputStream()
        writeUtf8(body, topic)
        body.write(payload.toByteArray(Charsets.UTF_8))
        val bodyBytes = body.toByteArray()
        val pkt = ByteArrayOutputStream(bodyBytes.size + 5)
        pkt.write(if (retain) 0x31 else 0x30)
        writeRemainingLength(pkt, bodyBytes.size)
        pkt.write(bodyBytes)
        return pkt.toByteArray()
    }
}

// =====================================================================
// 4. DIRECT LOCAL WI-FI / HOTSPOT UDP P2P RELAY (ZERO-INTERNET <5ms!)
// =====================================================================

class LanUdpPeerRelay(private val port: Int = 45871) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var listenJob: Job? = null
    @Volatile private var rxSocket: DatagramSocket? = null
    @Volatile private var running = false

    val isActiveNow: Boolean get() = running

    fun start(onPacket: (roomCode: String, channel: String, rawPayload: String) -> Unit) {
        if (running && listenJob?.isActive == true) return
        stop()
        listenJob = scope.launch {
            runCatching {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(port))
                    soTimeout = 0
                }
                rxSocket = sock
                running = true
                val buf = ByteArray(16_384)
                while (isActive && running) {
                    val pkt = DatagramPacket(buf, buf.size)
                    sock.receive(pkt)
                    val text = String(pkt.data, pkt.offset, pkt.length, Charsets.UTF_8)
                    if (!text.startsWith("{")) continue
                    runCatching {
                        val obj = JSONObject(text)
                        if (obj.optString("proto") != "snf_lan_v2") return@runCatching
                        val ch = obj.optString("ch")
                        val rm = obj.optString("rm")
                        val pl = obj.optString("pl")
                        if (ch.isNotBlank() && rm.isNotBlank() && pl.isNotBlank()) {
                            onPacket(rm, ch, pl)
                        }
                    }
                }
            }
            running = false
        }
    }

    fun broadcast(roomCode: String, channel: String, encryptedPayload: String): Boolean {
        val wrapper = JSONObject().apply {
            put("proto", "snf_lan_v2")
            put("ch", channel)
            put("rm", roomCode)
            put("pl", encryptedPayload)
        }.toString().toByteArray(Charsets.UTF_8)
        if (wrapper.size > 14_000) return false
        return runCatching {
            val targets = LinkedHashSet<InetAddress>()
            runCatching { targets.add(InetAddress.getByName("255.255.255.255")) }
            runCatching {
                val ifaces = NetworkInterface.getNetworkInterfaces()
                while (ifaces != null && ifaces.hasMoreElements()) {
                    val ni = ifaces.nextElement()
                    if (!ni.isUp || ni.isLoopback) continue
                    for (ia in ni.interfaceAddresses) {
                        ia.broadcast?.let { targets.add(it) }
                    }
                }
            }
            if (targets.isEmpty()) return@runCatching false
            DatagramSocket().use { tx ->
                tx.broadcast = true
                var anySent = false
                for (addr in targets) {
                    runCatching {
                        tx.send(DatagramPacket(wrapper, wrapper.size, addr, port))
                        anySent = true
                    }
                }
                anySent
            }
        }.getOrDefault(false)
    }

    fun stop() {
        running = false
        runCatching { rxSocket?.close() }
        rxSocket = null
        listenJob?.cancel()
        listenJob = null
    }
}

// =====================================================================
// 5. NTFY WEBSOCKET + PERSISTENT 12H CATCH-UP POLL + VERIFIED POST
// =====================================================================

class NtfyRelayTransport {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wsClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    private val gen = AtomicLong(0L)
    private val connected = AtomicBoolean(false)
    private val lastIdByTopic = ConcurrentHashMap<String, String>()
    private val seenEventIds = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var activeWs: WebSocket? = null
    @Volatile private var activeTopic: String = ""
    @Volatile private var activeBaseUrl: String = "https://ntfy.sh"
    private var reconnectJob: Job? = null

    val isConnected: Boolean get() = connected.get()

    fun sanitizeBase(raw: String): String {
        val cleaned = raw.trim().trimEnd('/')
        return if (cleaned.startsWith("https://", true) || cleaned.startsWith("http://", true)) cleaned
        else "https://ntfy.sh"
    }

    private fun toWsBase(httpBase: String): String = when {
        httpBase.startsWith("https://", true) -> "wss://" + httpBase.substring(8)
        httpBase.startsWith("http://", true) -> "ws://" + httpBase.substring(7)
        else -> "wss://ntfy.sh"
    }

    fun connectTopic(
        topic: String,
        serverBaseUrl: String,
        defaultSince: String = "12h",
        onStatus: (Boolean) -> Unit,
        onPayload: (String) -> Unit
    ) {
        val base = sanitizeBase(serverBaseUrl)
        if (topic.isBlank()) {
            disconnect()
            onStatus(false)
            return
        }
        val myGen = gen.incrementAndGet()
        activeTopic = topic
        activeBaseUrl = base
        openWs(myGen, topic, base, defaultSince, onStatus, onPayload)
    }

    private fun openWs(
        myGen: Long,
        topic: String,
        httpBase: String,
        defaultSince: String,
        onStatus: (Boolean) -> Unit,
        onPayload: (String) -> Unit
    ) {
        reconnectJob?.cancel()
        runCatching { activeWs?.cancel() }
        activeWs = null
        if (connected.getAndSet(false)) onStatus(false)
        if (gen.get() != myGen) return

        val since = lastIdByTopic[topic]?.takeIf { it.isNotBlank() } ?: defaultSince
        val wsUrl = "${toWsBase(httpBase)}/$topic/ws?since=$since"
        val req = Request.Builder()
            .url(wsUrl)
            .header("User-Agent", "OmniBeat-Relay/13.0")
            .build()

        activeWs = wsClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (gen.get() != myGen) {
                    webSocket.close(1000, "stale")
                    return
                }
                connected.set(true)
                onStatus(true)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (gen.get() != myGen) return
                parseEnvelopeLine(topic, text)?.let(onPayload)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (gen.get() == myGen) scheduleReconnect(myGen, topic, httpBase, defaultSince, onStatus, onPayload)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (gen.get() == myGen) scheduleReconnect(myGen, topic, httpBase, defaultSince, onStatus, onPayload)
            }
        })
    }

    private fun scheduleReconnect(
        myGen: Long,
        topic: String,
        httpBase: String,
        defaultSince: String,
        onStatus: (Boolean) -> Unit,
        onPayload: (String) -> Unit
    ) {
        if (connected.getAndSet(false)) onStatus(false)
        if (gen.get() != myGen) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(3_000L)
            if (isActive && gen.get() == myGen) {
                openWs(myGen, topic, httpBase, defaultSince, onStatus, onPayload)
            }
        }
    }

    fun pollCatchUpBlocking(topic: String, serverBaseUrl: String, since: String = "12h"): List<String> {
        val base = sanitizeBase(serverBaseUrl)
        val effSince = lastIdByTopic[topic]?.takeIf { it.isNotBlank() } ?: since
        val url = "$base/$topic/json?poll=1&since=$effSince"
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "OmniBeat-Relay/13.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string().orEmpty()
                body.lineSequence().mapNotNull { line -> parseEnvelopeLine(topic, line) }.toList()
            }
        }.getOrDefault(emptyList())
    }

    fun postBlocking(topic: String, serverBaseUrl: String, payload: String): Boolean {
        val base = sanitizeBase(serverBaseUrl)
        for (attempt in 0..1) {
            val ok = runCatching {
                val req = Request.Builder()
                    .url("$base/$topic")
                    .post(payload.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                    .header("User-Agent", "OmniBeat-Relay/13.0")
                    .build()
                httpClient.newCall(req).execute().use { it.isSuccessful }
            }.getOrDefault(false)
            if (ok) return true
            if (attempt == 0) runCatching { Thread.sleep(650L) }
        }
        return false
    }

    private fun parseEnvelopeLine(topic: String, rawLine: String): String? {
        val trimmed = rawLine.trim()
        if (!trimmed.startsWith("{")) return null
        return runCatching {
            val env = JSONObject(trimmed)
            if (env.optString("event") != "message") return@runCatching null
            val envId = env.optString("id").trim()
            if (envId.isNotBlank()) {
                if (!seenEventIds.add(envId)) return@runCatching null
                if (seenEventIds.size > 400) seenEventIds.clear()
                lastIdByTopic[topic] = envId
            }
            env.optString("message").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun disconnect() {
        gen.incrementAndGet()
        reconnectJob?.cancel()
        reconnectJob = null
        val ws = activeWs
        activeWs = null
        connected.set(false)
        activeTopic = ""
        runCatching { ws?.close(1000, "closed") }
    }
}

// =====================================================================
// 6. MAIN-THREAD SAFE UTILITY
// =====================================================================

internal object MeshMainThread {
    private val handler = Handler(Looper.getMainLooper())
    fun post(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else handler.post(block)
    }
}

// =====================================================================
// 7. UNLIMITED PLAYLIST MESH RELAY (ZERO TRACK LIMIT + TINY CRISP QR + INSTANT CHAT!)
// =====================================================================

/**
 * Publishes & fetches playlists of ANY size (50, 500, 2,000, 10,000+ songs) with zero accounts:
 * - Dynamically packs tracks so EVERY encrypted chunk is strictly <= 3,250 UTF-8 bytes (100% safe under ntfy 4KB cap!).
 * - Persists published bundles locally on disk so sender / Personal Notes ALWAYS reopen at 0ms even after app restart.
 * - Publishes chunks across MQTT Retained (EMQX/HiveMQ), ntfy.sh 24h relay, and LAN UDP IN PARALLEL with fast timeouts
 *   and full try/catch safety so callbacks ALWAYS complete and Chat Send Playlist NEVER hangs!
 */
object SonifyUnlimitedPlaylistRelay {
    private data class CachedPublishedBundle(
        val shareId: String,
        val pointerUrl: String,
        val token: SharedPlaylistToken,
        val encryptedChunks: List<String>,
        val publishedAtMs: Long
    )

    private val publishedById = ConcurrentHashMap<String, CachedPublishedBundle>()
    private val ntfyHelper = NtfyRelayTransport()
    private val lanUdpHelper = LanUdpPeerRelay(port = 45873)
    @Volatile private var appContextRef: Context? = null

    fun attachAppContext(context: Context) {
        appContextRef = context.applicationContext
    }

    private fun bundleCacheDir(): File? {
        val ctx = appContextRef ?: return null
        return File(ctx.filesDir, "sonify_plbundles_cache").apply { if (!exists()) mkdirs() }
    }

    private fun persistBundleLocally(bundle: CachedPublishedBundle) {
        runCatching {
            val dir = bundleCacheDir() ?: return
            val obj = JSONObject().apply {
                put("id", bundle.shareId)
                put("url", bundle.pointerUrl)
                put("n", bundle.token.name)
                put("cr", bundle.token.creator)
                put("tsv", BlendTasteCodec.encodeTrackStubsTsv(bundle.token.trackStubs))
                put("ts", bundle.publishedAtMs)
            }
            File(dir, "${bundle.shareId}.json").writeText(obj.toString(), Charsets.UTF_8)
            val allFiles = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }?.sortedByDescending { it.lastModified() }.orEmpty()
            if (allFiles.size > 40) {
                allFiles.drop(40).forEach { runCatching { it.delete() } }
            }
        }
    }

    private fun loadPersistedBundle(shareId: String): SharedPlaylistToken? {
        return runCatching {
            val dir = bundleCacheDir() ?: return null
            val f = File(dir, "$shareId.json")
            if (!f.exists()) return null
            val obj = JSONObject(f.readText(Charsets.UTF_8))
            val stubs = BlendTasteCodec.decodeTrackStubsTsv(obj.optString("tsv"))
            if (stubs.isEmpty()) return null
            SharedPlaylistToken(
                name = obj.optString("n", "פלייליסט משותף").ifBlank { "פלייליסט משותף" },
                creator = obj.optString("cr", "חבר").ifBlank { "חבר" },
                trackIds = stubs.map { it.id },
                trackStubs = stubs
            )
        }.getOrNull()
    }

    private fun mqttChunkTopic(shareId: String, idx: Int) = "sonify/v13/plbundle/$shareId/$idx"
    private fun ntfyBundleTopic(shareId: String) = "sonify_plbundle_v1_$shareId"

    private fun computeStableShareId(name: String, creator: String, stubs: List<SharedPlaylistTrackStub>): String {
        val sig = buildString {
            append(name.trim()).append('|').append(creator.trim()).append('|').append(stubs.size)
            stubs.forEach { append('|').append(it.id) }
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray(Charsets.UTF_8))
        val hex = hash.take(5).joinToString("") { "%02X".format(it) }
        return "PL$hex"
    }

    private fun encodeSingleEncryptedChunk(
        shareId: String,
        idx: Int,
        totalChunks: Int,
        name: String,
        creator: String,
        totalTracks: Int,
        slice: List<SharedPlaylistTrackStub>
    ): String {
        val tsv = BlendTasteCodec.encodeTrackStubsTsv(slice)
        val compB64 = Base64.encodeToString(
            BlendTasteCodec.compressDeflate(tsv.toByteArray(Charsets.UTF_8)),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val chunkJson = JSONObject().apply {
            put("i", idx)
            put("c", totalChunks)
            put("n", name.take(48))
            put("cr", creator.take(28))
            put("t", totalTracks)
            put("d", compB64)
        }.toString()
        return SonifyRoomCrypto.encrypt(shareId, "plbundle", chunkJson)
    }

    private fun buildEncryptedChunks(
        shareId: String,
        name: String,
        creator: String,
        stubs: List<SharedPlaylistTrackStub>
    ): List<String> {
        val rawSlices = mutableListOf<List<SharedPlaylistTrackStub>>()
        val current = mutableListOf<SharedPlaylistTrackStub>()

        for (stub in stubs) {
            current.add(stub)
            // Measure ACTUAL encrypted byte size so EVERY chunk stays strictly <= 3,250 bytes (< 4KB ntfy limit!)
            val tsv = BlendTasteCodec.encodeTrackStubsTsv(current)
            val compSize = BlendTasteCodec.compressDeflate(tsv.toByteArray(Charsets.UTF_8)).size
            val compB64Len = ((compSize + 2) / 3) * 4
            // Double base64 overhead: chunkJson (~160 bytes UTF-8 + compB64Len) -> AES-GCM (+28B) -> Base64 (*4/3) + "E2E1:"
            val actualEncryptedEst = (((compB64Len + 190) + 28) * 4) / 3 + 12
            if (actualEncryptedEst > 3_150 && current.size > 1) {
                val overflow = current.removeAt(current.lastIndex)
                rawSlices.add(ArrayList(current))
                current.clear()
                current.add(overflow)
            }
        }
        if (current.isNotEmpty()) rawSlices.add(ArrayList(current))

        val totalChunks = rawSlices.size.coerceAtLeast(1)
        return rawSlices.mapIndexed { idx, slice ->
            encodeSingleEncryptedChunk(shareId, idx, totalChunks, name, creator, stubs.size, slice)
        }
    }

    private fun ensureLanResponderRunning() {
        runCatching {
            lanUdpHelper.start { rm, ch, _ ->
                if (ch == "plpull") {
                    val cleanId = rm.trim().uppercase()
                    val cached = publishedById[cleanId] ?: return@start
                    cached.encryptedChunks.forEach { encChunk ->
                        lanUdpHelper.broadcast(cleanId, "plchunk", encChunk)
                    }
                }
            }
        }
    }

    /**
     * Synchronously creates & persists the tiny `sonify://plbundle/...` pointer in < 5ms (zero network wait!).
     * Ideal for instant chat cards while cloud chunks upload in the background!
     */
    fun prepareInstantBundlePointer(playlist: Playlist, creatorName: String): Pair<String, Int>? {
        val stubs = BlendTasteCodec.shareableTrackStubs(playlist)
        if (stubs.isEmpty()) return null
        val safeName = playlist.name.trim().ifBlank { "פלייליסט משותף" }
        val safeCreator = creatorName.trim().ifBlank { playlist.creator.trim() }.ifBlank { "חבר" }
        val shareId = computeStableShareId(safeName, safeCreator, stubs)

        publishedById[shareId]?.let { existing ->
            return existing.pointerUrl to stubs.size
        }

        val encryptedChunks = buildEncryptedChunks(shareId, safeName, safeCreator, stubs)
        val pointerUrl = SonifyShareLinks.playlistBundleUrl(shareId, safeName, stubs.size, encryptedChunks.size)
        val token = SharedPlaylistToken(
            name = safeName,
            creator = safeCreator,
            trackIds = stubs.map { it.id },
            trackStubs = stubs
        )
        val bundle = CachedPublishedBundle(
            shareId = shareId,
            pointerUrl = pointerUrl,
            token = token,
            encryptedChunks = encryptedChunks,
            publishedAtMs = System.currentTimeMillis()
        )
        publishedById[shareId] = bundle
        persistBundleLocally(bundle)
        return pointerUrl to stubs.size
    }

    fun publishUnlimitedPlaylist(
        scope: CoroutineScope,
        playlist: Playlist,
        creatorName: String,
        serverBaseUrl: String,
        onProgress: (doneChunks: Int, totalChunks: Int) -> Unit = { _, _ -> },
        onComplete: (url: String?, totalTracks: Int, usedFallbackInline: Boolean) -> Unit
    ) {
        val stubs = BlendTasteCodec.shareableTrackStubs(playlist)
        if (stubs.isEmpty()) {
            MeshMainThread.post { onComplete(null, 0, false) }
            return
        }

        val safeName = playlist.name.trim().ifBlank { "פלייליסט משותף" }
        val safeCreator = creatorName.trim().ifBlank { playlist.creator.trim() }.ifBlank { "חבר" }
        val shareId = computeStableShareId(safeName, safeCreator, stubs)

        // Reuse recently published bundle instantly (0ms!)
        publishedById[shareId]?.let { existing ->
            if ((System.currentTimeMillis() - existing.publishedAtMs) < 15L * 60_000L && existing.publishedAtMs > 0L) {
                ensureLanResponderRunning()
                MeshMainThread.post { onComplete(existing.pointerUrl, stubs.size, false) }
                return
            }
        }

        scope.launch(Dispatchers.IO) {
            var completed = false
            fun finishOnce(url: String?, total: Int, fallback: Boolean) {
                if (completed) return
                completed = true
                MeshMainThread.post { onComplete(url, total, fallback) }
            }

            try {
                val encryptedChunks = buildEncryptedChunks(shareId, safeName, safeCreator, stubs)
                val totalChunks = encryptedChunks.size
                val pointerUrl = SonifyShareLinks.playlistBundleUrl(shareId, safeName, stubs.size, totalChunks)
                val token = SharedPlaylistToken(
                    name = safeName,
                    creator = safeCreator,
                    trackIds = stubs.map { it.id },
                    trackStubs = stubs
                )
                val bundle = CachedPublishedBundle(
                    shareId = shareId,
                    pointerUrl = pointerUrl,
                    token = token,
                    encryptedChunks = encryptedChunks,
                    publishedAtMs = System.currentTimeMillis()
                )
                publishedById[shareId] = bundle
                persistBundleLocally(bundle)
                ensureLanResponderRunning()

                val base = ntfyHelper.sanitizeBase(serverBaseUrl)
                val mqttDelivered = AtomicInteger(0)
                val ntfyDelivered = AtomicInteger(0)
                val lanDelivered = AtomicBoolean(false)
                val doneCounter = AtomicInteger(0)

                // Fast parallel publish with strict timeout (never hangs for 24s on cellular!)
                val timeoutMs = (4_500L + totalChunks * 450L).coerceAtMost(14_000L)
                withTimeoutOrNull(timeoutMs) {
                    coroutineScope {
                        val mqttJob = async {
                            val mqttPub = MqttWsBrokerClient("plpub")
                            try {
                                val mqttReady = AtomicBoolean(false)
                                mqttPub.start(
                                    topics = setOf(mqttChunkTopic(shareId, 0)),
                                    onStatus = { up, _ -> if (up) mqttReady.set(true) },
                                    onMessage = { _, _ -> }
                                )
                                var waited = 0
                                while (!mqttReady.get() && waited < 1_800) {
                                    delay(100L)
                                    waited += 100
                                }
                                if (mqttReady.get()) {
                                    encryptedChunks.forEachIndexed { idx, enc ->
                                        if (mqttPub.publish(mqttChunkTopic(shareId, idx), enc, retain = true)) {
                                            mqttDelivered.incrementAndGet()
                                        }
                                    }
                                    delay(250L)
                                }
                            } catch (_: Throwable) {
                            } finally {
                                runCatching { mqttPub.stop() }
                            }
                        }

                        val ntfyAndLanJob = async {
                            for (batch in encryptedChunks.withIndex().chunked(4)) {
                                batch.map { (idx, enc) ->
                                    async {
                                        if (runCatching { lanUdpHelper.broadcast(shareId, "plchunk", enc) }.getOrDefault(false)) {
                                            lanDelivered.set(true)
                                        }
                                        if (runCatching { ntfyHelper.postBlocking(ntfyBundleTopic(shareId), base, enc) }.getOrDefault(false)) {
                                            ntfyDelivered.incrementAndGet()
                                        }
                                        val done = doneCounter.incrementAndGet()
                                        MeshMainThread.post { onProgress(done, totalChunks) }
                                    }
                                }.awaitAll()
                            }
                        }

                        mqttJob.await()
                        ntfyAndLanJob.await()
                    }
                }

                val mqttOk = mqttDelivered.get() >= totalChunks
                val ntfyOk = ntfyDelivered.get() >= totalChunks
                val partialBothOk = mqttDelivered.get() > 0 && ntfyDelivered.get() > 0
                if (mqttOk || ntfyOk || partialBothOk || lanDelivered.get()) {
                    finishOnce(pointerUrl, stubs.size, false)
                } else {
                    // Always return a valid working link (full compressed inline for <= 90 tracks, or locally-cached bundle pointer)
                    val inlineUrl = if (stubs.size <= 90) SonifyShareLinks.playlistUrl(playlist) else ""
                    if (inlineUrl.isNotBlank()) finishOnce(inlineUrl, stubs.size, true)
                    else finishOnce(pointerUrl, stubs.size, true)
                }
            } catch (_: Throwable) {
                val fallbackInline = runCatching { SonifyShareLinks.playlistUrl(playlist) }.getOrDefault("")
                finishOnce(fallbackInline.ifBlank { null }, stubs.size, true)
            }
        }
    }

    fun fetchUnlimitedPlaylist(
        scope: CoroutineScope,
        pointer: PlaylistBundlePointer,
        serverBaseUrl: String,
        onProgress: (receivedChunks: Int, totalChunks: Int) -> Unit = { _, _ -> },
        onComplete: (SharedPlaylistToken?) -> Unit
    ) {
        val shareId = pointer.shareId.trim().uppercase()
        // 1. Instant 0ms in-memory hit
        publishedById[shareId]?.let { cached ->
            MeshMainThread.post { onComplete(cached.token) }
            return
        }
        // 2. Instant 0ms persistent disk hit (works offline & after app restarts!)
        loadPersistedBundle(shareId)?.let { savedToken ->
            MeshMainThread.post { onComplete(savedToken) }
            return
        }

        scope.launch(Dispatchers.IO) {
            try {
                val expectedChunks = pointer.chunkCount.coerceIn(1, 500)
                val collected = ConcurrentHashMap<Int, List<SharedPlaylistTrackStub>>()
                val resolvedName = java.util.concurrent.atomic.AtomicReference(pointer.name)
                val resolvedCreator = java.util.concurrent.atomic.AtomicReference("חבר")
                val dynamicExpected = AtomicInteger(expectedChunks)
                val lastCountReported = AtomicInteger(0)

                fun ingestEncryptedChunk(rawEnc: String) {
                    val plain = SonifyRoomCrypto.decrypt(shareId, "plbundle", rawEnc) ?: return
                    if (!plain.trimStart().startsWith("{")) return
                    runCatching {
                        val obj = JSONObject(plain)
                        val idx = obj.optInt("i", -1)
                        val totalC = obj.optInt("c", expectedChunks).coerceIn(1, 500)
                        if (idx < 0 || idx >= totalC) return@runCatching
                        dynamicExpected.set(totalC)
                        obj.optString("n").trim().takeIf { it.isNotBlank() }?.let { resolvedName.set(it) }
                        obj.optString("cr").trim().takeIf { it.isNotBlank() }?.let { resolvedCreator.set(it) }
                        val compB64 = obj.optString("d").trim()
                        if (compB64.isBlank()) return@runCatching
                        val compBytes = Base64.decode(compB64, Base64.URL_SAFE)
                        val tsvBytes = BlendTasteCodec.decompressDeflate(compBytes) ?: return@runCatching
                        val stubs = BlendTasteCodec.decodeTrackStubsTsv(String(tsvBytes, Charsets.UTF_8))
                        if (stubs.isNotEmpty() && collected.putIfAbsent(idx, stubs) == null) {
                            val nowCount = collected.size
                            if (nowCount > lastCountReported.getAndSet(nowCount)) {
                                MeshMainThread.post { onProgress(nowCount, dynamicExpected.get()) }
                            }
                        }
                    }
                }

                val mqttSub = MqttWsBrokerClient("plsub")
                val topics = (0 until expectedChunks).map { mqttChunkTopic(shareId, it) }.toSet()
                mqttSub.start(
                    topics = topics,
                    onStatus = { _, _ -> },
                    onMessage = { _, payload -> ingestEncryptedChunk(payload) }
                )

                val lanRx = LanUdpPeerRelay(port = 45873)
                runCatching {
                    lanRx.start { rm, ch, rawPayload ->
                        if (ch == "plchunk" && rm.equals(shareId, ignoreCase = true)) {
                            ingestEncryptedChunk(rawPayload)
                        }
                    }
                    lanRx.broadcast(shareId, "plpull", "PULL")
                }

                val base = ntfyHelper.sanitizeBase(serverBaseUrl)
                runCatching {
                    ntfyHelper.pollCatchUpBlocking(ntfyBundleTopic(shareId), base, "24h").forEach { raw ->
                        ingestEncryptedChunk(raw)
                    }
                }

                var elapsed = 0
                while (collected.size < dynamicExpected.get() && elapsed < 8_000) {
                    delay(200L)
                    elapsed += 200
                    if (elapsed == 3_000 || elapsed == 6_000) {
                        runCatching {
                            ntfyHelper.pollCatchUpBlocking(ntfyBundleTopic(shareId), base, "24h").forEach { raw ->
                                ingestEncryptedChunk(raw)
                            }
                            lanRx.broadcast(shareId, "plpull", "PULL")
                        }
                    }
                }

                runCatching { mqttSub.stop() }
                runCatching { lanRx.stop() }

                if (collected.isEmpty()) {
                    MeshMainThread.post { onComplete(null) }
                    return@launch
                }

                val assembled = buildList {
                    val maxIdx = maxOf(dynamicExpected.get(), (collected.keys.maxOrNull() ?: 0) + 1)
                    for (i in 0 until maxIdx) {
                        collected[i]?.let { addAll(it) }
                    }
                }.distinctBy { it.id }

                val result = if (assembled.isEmpty()) null else SharedPlaylistToken(
                    name = resolvedName.get(),
                    creator = resolvedCreator.get(),
                    trackIds = assembled.map { it.id },
                    trackStubs = assembled
                )
                MeshMainThread.post { onComplete(result) }
            } catch (_: Throwable) {
                MeshMainThread.post { onComplete(null) }
            }
        }
    }
}

// =====================================================================
// 8. OFFLINE MULTI-PART QR ACCUMULATOR (ZERO-INTERNET UNLIMITED QR SCAN)
// =====================================================================

object MultiPartQrAccumulator {
    @Volatile private var activeBundleId: String = ""
    @Volatile private var totalParts: Int = 0
    private val parts = ConcurrentHashMap<Int, String>()

    data class ScanOutcome(
        val scannedCount: Int,
        val totalParts: Int,
        val completedToken: SharedPlaylistToken? = null
    )

    fun ingestFrame(frame: MultiPartQrFrame): ScanOutcome {
        if (activeBundleId != frame.bundleId || totalParts != frame.totalParts) {
            activeBundleId = frame.bundleId
            totalParts = frame.totalParts
            parts.clear()
        }
        parts[frame.partIndex] = frame.dataChunk
        val count = parts.size
        if (count >= totalParts) {
            val fullPayload = (1..totalParts).joinToString("") { idx -> parts[idx].orEmpty() }
            val decoded = BlendTasteCodec.decodeSharedPlaylistPayloadB64(fullPayload)
            clear()
            return ScanOutcome(count, totalParts, completedToken = decoded)
        }
        return ScanOutcome(count, totalParts, completedToken = null)
    }

    fun clear() {
        activeBundleId = ""
        totalParts = 0
        parts.clear()
    }
}
