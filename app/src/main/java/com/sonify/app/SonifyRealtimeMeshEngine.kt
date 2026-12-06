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
import kotlinx.coroutines.launch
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
            .header("User-Agent", "Sonify-Mesh/13.0")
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
            .header("User-Agent", "Sonify-Relay/13.0")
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
                .header("User-Agent", "Sonify-Relay/13.0")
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
                    .header("User-Agent", "Sonify-Relay/13.0")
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
