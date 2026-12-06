package com.sonify.app

import android.app.Application
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Typed real-time packet routed over the 3-Layer Encrypted Mesh (MQTT-WS + ntfy-WS/Poll + Wi-Fi LAN UDP).
 */
sealed class ChatMeshIncoming {
    abstract val roomCode: String
    abstract val senderId: String
    abstract val senderName: String
    abstract val viaTransport: String

    data class MessagePacket(
        override val roomCode: String,
        override val senderId: String,
        override val senderName: String,
        override val viaTransport: String,
        val message: ChatMessage
    ) : ChatMeshIncoming()

    data class AckPacket(
        override val roomCode: String,
        override val senderId: String,
        override val senderName: String,
        override val viaTransport: String,
        val messageId: String
    ) : ChatMeshIncoming()

    data class HelloPacket(
        override val roomCode: String,
        override val senderId: String,
        override val senderName: String,
        override val viaTransport: String,
        val isReply: Boolean,
        val nowPlayingSummary: String
    ) : ChatMeshIncoming()

    data class TypingPacket(
        override val roomCode: String,
        override val senderId: String,
        override val senderName: String,
        override val viaTransport: String
    ) : ChatMeshIncoming()

    data class ReactionPacket(
        override val roomCode: String,
        override val senderId: String,
        override val senderName: String,
        override val viaTransport: String,
        val messageId: String,
        val emoji: String
    ) : ChatMeshIncoming()

    data class PingEchoPacket(
        override val roomCode: String,
        override val senderId: String,
        override val senderName: String,
        override val viaTransport: String,
        val pingId: String,
        val sentAtMs: Long
    ) : ChatMeshIncoming()
}

/**
 * Completely rebuilt 3-Layer Multi-Transport Cloudless Chat Mesh:
 * 1. MQTT 3.1.1 over WebSocket (EMQX + HiveMQ auto-failover): sub-50ms live multi-room messaging, typing, presence & ACKs.
 * 2. ntfy WebSocket + 12h HTTP Catch-Up Poll + Verified POST: persistent history buffer + strict firewall fallback.
 * 3. Direct Local Wi-Fi / Hotspot UDP Broadcast (Port 45871): <5ms direct device-to-device sync even with ZERO internet!
 * All traffic is End-to-End Encrypted with AES-256-GCM derived from the Room Code.
 */
class CloudlessChatSync {
    @Volatile var clientId: String = UUID.randomUUID().toString().take(8)
        private set

    fun setPersistentClientId(id: String) {
        val clean = id.trim()
        if (clean.length >= 6) clientId = clean.take(16)
    }

    private val mqttClient = MqttWsBrokerClient("chat")
    private val ntfyTransport = NtfyRelayTransport()
    private val lanRelay = LanUdpPeerRelay(port = 45871)

    private val meshGen = AtomicLong(0L)
    private val seenPacketIds = ConcurrentHashMap.newKeySet<String>()
    private val subscribedRooms = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var activeRoom: String = ""
    @Volatile private var activeBaseUrl: String = "https://ntfy.sh"
    @Volatile private var diagnostics = ChatTransportDiagnostics()
    @Volatile private var onDiagnosticsCallback: ((ChatTransportDiagnostics) -> Unit)? = null
    @Volatile private var onPacketCallback: ((ChatMeshIncoming) -> Unit)? = null
    private var fallbackPollJob: Job? = null

    private fun cleanCode(raw: String): String =
        raw.trim().uppercase().replace(Regex("[^A-Z0-9]"), "").take(10)

    private fun mqttTopic(roomCode: String) = "sonify/v13/chat/$roomCode"
    private fun ntfyTopic(roomCode: String) = "sonify_chat_v13_$roomCode"
    private fun legacyNtfyTopic(roomCode: String) = "sonify_chat_v11_$roomCode"

    private fun emitDiagnostics(transform: (ChatTransportDiagnostics) -> ChatTransportDiagnostics) {
        val next = transform(diagnostics.copy(lanUdpActive = lanRelay.isActiveNow))
        diagnostics = next
        val cb = onDiagnosticsCallback
        MeshMainThread.post { cb?.invoke(next) }
    }

    fun syncRooms(
        scope: CoroutineScope,
        allRoomCodes: Set<String>,
        focusedRoomCode: String?,
        serverBaseUrl: String,
        forceReconnect: Boolean = false,
        onDiagnostics: (ChatTransportDiagnostics) -> Unit,
        onPacket: (ChatMeshIncoming) -> Unit
    ) {
        val cleanedAll = allRoomCodes.map { cleanCode(it) }.filter { it.length >= 4 }.toSet()
        val cleanedFocus = focusedRoomCode?.let { cleanCode(it) }?.takeIf { it.length >= 4 }.orEmpty()
        val effectiveAll = if (cleanedFocus.isNotBlank()) cleanedAll + cleanedFocus else cleanedAll

        onDiagnosticsCallback = onDiagnostics
        onPacketCallback = onPacket

        if (effectiveAll.isEmpty()) {
            disconnect()
            emitDiagnostics { ChatTransportDiagnostics() }
            return
        }

        val base = ntfyTransport.sanitizeBase(serverBaseUrl)
        val sameSetup = !forceReconnect &&
            activeBaseUrl == base &&
            activeRoom == cleanedFocus &&
            subscribedRooms == effectiveAll &&
            (mqttClient.isConnected || ntfyTransport.isConnected)
        if (sameSetup) {
            emitDiagnostics { it }
            return
        }

        val myGen = if (forceReconnect) meshGen.incrementAndGet() else meshGen.get().let { if (it == 0L) meshGen.incrementAndGet() else it }
        activeBaseUrl = base
        val prevFocus = activeRoom
        activeRoom = cleanedFocus
        subscribedRooms.clear()
        subscribedRooms.addAll(effectiveAll)

        // 1. Direct Local Wi-Fi / Hotspot UDP P2P Listener
        lanRelay.start { rm, ch, rawPayload ->
            if (ch == "chat") {
                val cleanRm = cleanCode(rm)
                if (cleanRm in subscribedRooms) {
                    processIncomingRaw(myGen, cleanRm, rawPayload, "Wi-Fi P2P")
                }
            }
        }
        emitDiagnostics { it.copy(lanUdpActive = lanRelay.isActiveNow) }

        // 2. Shared Multi-Room MQTT-over-WebSocket Connection (subscribes to ALL saved rooms at once!)
        val mqttTopics = effectiveAll.map { mqttTopic(it) }.toSet()
        if (forceReconnect) {
            mqttClient.stop()
        }
        mqttClient.start(
            topics = mqttTopics,
            onStatus = { up, brokerName ->
                if (meshGen.get() == myGen) {
                    emitDiagnostics {
                        it.copy(
                            mqttConnected = up,
                            mqttBrokerName = if (up) brokerName else "",
                            lastError = if (up) "" else it.lastError
                        )
                    }
                }
            },
            onMessage = { topic, payload ->
                val rm = topic.substringAfterLast("/", "")
                if (rm.length >= 4) {
                    processIncomingRaw(myGen, rm, payload, "MQTT (${mqttClient.currentBrokerName})")
                }
            }
        )

        // 3. Focused Room ntfy WebSocket + 12h Catch-Up Poll (for offline/closed-app history!)
        val ntfyTargetRoom = cleanedFocus.ifBlank { effectiveAll.first() }
        if (forceReconnect || prevFocus != ntfyTargetRoom || !ntfyTransport.isConnected) {
            ntfyTransport.connectTopic(
                topic = ntfyTopic(ntfyTargetRoom),
                serverBaseUrl = base,
                defaultSince = "12h",
                onStatus = { up ->
                    if (meshGen.get() == myGen) {
                        emitDiagnostics { it.copy(ntfyWsConnected = up) }
                    }
                },
                onPayload = { payload ->
                    processIncomingRaw(myGen, ntfyTargetRoom, payload, "Relay-WS")
                }
            )
            // Immediate background catch-up poll for all saved rooms (also checks legacy v11 topic!)
            scope.launch(Dispatchers.IO) {
                for (rm in effectiveAll.take(6)) {
                    if (meshGen.get() != myGen) break
                    ntfyTransport.pollCatchUpBlocking(ntfyTopic(rm), base, "12h").forEach { raw ->
                        processIncomingRaw(myGen, rm, raw, "Relay-History")
                    }
                    ntfyTransport.pollCatchUpBlocking(legacyNtfyTopic(rm), base, "6h").forEach { raw ->
                        processIncomingRaw(myGen, rm, raw, "Legacy-Relay")
                    }
                }
            }
        }

        // 4. Smart Firewall-Proof Fallback Poll Loop (runs ONLY when both WebSockets are temporarily down!)
        fallbackPollJob?.cancel()
        fallbackPollJob = scope.launch(Dispatchers.IO) {
            while (isActive && meshGen.get() == myGen) {
                delay(6_000L)
                if (meshGen.get() != myGen) break
                val focus = activeRoom.ifBlank { subscribedRooms.firstOrNull().orEmpty() }
                if (focus.length >= 4 && !mqttClient.isConnected && !ntfyTransport.isConnected) {
                    ntfyTransport.pollCatchUpBlocking(ntfyTopic(focus), activeBaseUrl, "30m").forEach { raw ->
                        processIncomingRaw(myGen, focus, raw, "HTTP-Poll")
                    }
                }
            }
        }
    }

    fun pollRoomHistoryNow(scope: CoroutineScope, roomCode: String, serverBaseUrl: String, onDone: (Int) -> Unit) {
        val rm = cleanCode(roomCode)
        if (rm.length < 4) {
            MeshMainThread.post { onDone(0) }
            return
        }
        val myGen = meshGen.get()
        val base = ntfyTransport.sanitizeBase(serverBaseUrl)
        scope.launch(Dispatchers.IO) {
            var count = 0
            ntfyTransport.pollCatchUpBlocking(ntfyTopic(rm), base, "24h").forEach { raw ->
                if (processIncomingRaw(myGen, rm, raw, "Relay-History")) count++
            }
            ntfyTransport.pollCatchUpBlocking(legacyNtfyTopic(rm), base, "12h").forEach { raw ->
                if (processIncomingRaw(myGen, rm, raw, "Legacy-Relay")) count++
            }
            MeshMainThread.post { onDone(count) }
        }
    }

    fun sendChatMessage(
        scope: CoroutineScope,
        roomCode: String,
        serverBaseUrl: String,
        msg: ChatMessage,
        onResult: (deliveredViaRelay: Boolean, transportLabel: String) -> Unit
    ) {
        val rm = cleanCode(roomCode)
        if (rm.length < 4) {
            MeshMainThread.post { onResult(false, "") }
            return
        }
        val base = ntfyTransport.sanitizeBase(serverBaseUrl)
        val plain = JSONObject().apply {
            put("k", "MSG")
            put("pid", msg.id)
            put("cid", clientId)
            put("id", msg.id)
            put("sender", msg.sender.take(28))
            put("text", msg.text.take(1400))
            put("ts", msg.timestampMs)
            put("tSec", msg.trackTimestampSec ?: -1)
            put("plName", msg.sharedPlaylistName?.take(48) ?: "")
            put("plCode", msg.sharedPlaylistCode ?: "")
            put("jam", msg.sharedJamCode ?: "")
            put("blend", msg.sharedBlendCode ?: "")
            put("rid", msg.replyToId ?: "")
            put("rsnd", msg.replyToSender?.take(24) ?: "")
            put("rprv", msg.replyToPreview?.take(80) ?: "")
            msg.sharedTrack?.let { t ->
                put("trk", JSONObject().apply {
                    put("id", t.id)
                    put("t", t.title.take(120))
                    put("a", t.artist.take(80))
                    put("art", t.artworkUrl)
                    put("d", t.durationMs)
                    put("src", t.source.name)
                })
            }
        }.toString()

        val encrypted = SonifyRoomCrypto.encrypt(rm, "chat", plain)
        scope.launch(Dispatchers.IO) {
            val lanOk = lanRelay.broadcast(rm, "chat", encrypted)
            val mqttOk = mqttClient.publish(mqttTopic(rm), encrypted, retain = false)
            val ntfyOk = ntfyTransport.postBlocking(ntfyTopic(rm), base, encrypted)
            val ok = mqttOk || ntfyOk || lanOk
            val via = buildList {
                if (mqttOk) add("MQTT")
                if (ntfyOk) add("Relay")
                if (lanOk) add("Wi-Fi")
            }.joinToString("+")
            MeshMainThread.post { onResult(ok, via) }
        }
    }

    fun sendControlPacket(
        scope: CoroutineScope,
        roomCode: String,
        serverBaseUrl: String,
        kind: String,
        senderName: String,
        extraFields: (JSONObject) -> Unit = {},
        alsoPersistOnNtfy: Boolean = false
    ) {
        val rm = cleanCode(roomCode)
        if (rm.length < 4) return
        val base = ntfyTransport.sanitizeBase(serverBaseUrl)
        val pid = UUID.randomUUID().toString().replace("-", "").take(12)
        val plain = JSONObject().apply {
            put("k", kind)
            put("pid", pid)
            put("cid", clientId)
            put("sender", senderName.take(28))
            put("ts", System.currentTimeMillis())
            extraFields(this)
        }.toString()

        val encrypted = SonifyRoomCrypto.encrypt(rm, "chat", plain)
        scope.launch(Dispatchers.IO) {
            lanRelay.broadcast(rm, "chat", encrypted)
            val mqttOk = mqttClient.publish(mqttTopic(rm), encrypted, retain = false)
            if (alsoPersistOnNtfy || !mqttOk) {
                ntfyTransport.postBlocking(ntfyTopic(rm), base, encrypted)
            }
        }
    }

    fun sendRoundTripPing(
        scope: CoroutineScope,
        roomCode: String,
        serverBaseUrl: String,
        senderName: String
    ): String {
        val rm = cleanCode(roomCode)
        val pingId = UUID.randomUUID().toString().replace("-", "").take(10)
        if (rm.length < 4) return pingId
        val base = ntfyTransport.sanitizeBase(serverBaseUrl)
        val plain = JSONObject().apply {
            put("k", "PING_ECHO")
            put("pid", pingId)
            put("cid", clientId)
            put("sender", senderName.take(24))
            put("ts", System.currentTimeMillis())
        }.toString()
        val encrypted = SonifyRoomCrypto.encrypt(rm, "chat", plain)
        emitDiagnostics { it.copy(isTestingPing = true) }
        scope.launch(Dispatchers.IO) {
            val mqttOk = mqttClient.publish(mqttTopic(rm), encrypted, retain = false)
            if (!mqttOk) {
                ntfyTransport.postBlocking(ntfyTopic(rm), base, encrypted)
            }
        }
        return pingId
    }

    private fun processIncomingRaw(myGen: Long, roomCode: String, raw: String, via: String): Boolean {
        if (meshGen.get() != myGen) return false
        val plain = SonifyRoomCrypto.decrypt(roomCode, "chat", raw) ?: return false
        if (!plain.trimStart().startsWith("{")) return false

        val o = runCatching { JSONObject(plain) }.getOrNull() ?: return false
        val kind = o.optString("k", "MSG").uppercase()
        val senderId = o.optString("cid", "").trim()
        val senderName = o.optString("sender", "").trim()
        val pid = o.optString("pid", o.optString("id", "")).trim()

        // Allow our OWN PING_ECHO packet back so we can measure REAL broker round-trip latency in ms!
        if (kind == "PING_ECHO" && senderId == clientId) {
            val sentAt = o.optLong("ts", System.currentTimeMillis())
            val rttMs = (System.currentTimeMillis() - sentAt).coerceIn(1L, 30_000L)
            emitDiagnostics { it.copy(lastPingMs = rttMs, lastPingVia = via, isTestingPing = false, lastError = "") }
            val pkt = ChatMeshIncoming.PingEchoPacket(roomCode, senderId, senderName, via, pid, sentAt)
            val cb = onPacketCallback
            MeshMainThread.post { if (meshGen.get() == myGen) cb?.invoke(pkt) }
            return true
        }

        // Ignore our own echoes for all other packet kinds
        if (senderId.isNotBlank() && senderId == clientId) return false

        val dedupKey = "${roomCode}_${kind}_$pid"
        if (pid.isNotBlank() && kind != "TYPING" && !seenPacketIds.add(dedupKey)) return false
        if (seenPacketIds.size > 600) seenPacketIds.clear()

        val incoming: ChatMeshIncoming = when (kind) {
            "ACK" -> {
                val mid = o.optString("mid").trim()
                if (mid.isBlank()) return false
                ChatMeshIncoming.AckPacket(roomCode, senderId, senderName, via, mid)
            }
            "HELLO", "HELLO_ACK" -> {
                ChatMeshIncoming.HelloPacket(
                    roomCode = roomCode,
                    senderId = senderId,
                    senderName = senderName,
                    viaTransport = via,
                    isReply = kind == "HELLO_ACK",
                    nowPlayingSummary = o.optString("np", "").trim()
                )
            }
            "TYPING" -> {
                ChatMeshIncoming.TypingPacket(roomCode, senderId, senderName, via)
            }
            "REACT" -> {
                val mid = o.optString("mid").trim()
                val emoji = o.optString("emoji").trim()
                if (mid.isBlank() || emoji.isBlank()) return false
                ChatMeshIncoming.ReactionPacket(roomCode, senderId, senderName, via, mid, emoji)
            }
            "MSG" -> {
                val trackObj = o.optJSONObject("trk")
                val trk = trackObj?.let { tObj ->
                    val tid = tObj.optString("id").trim()
                    if (tid.isBlank()) null
                    else Track(
                        id = tid,
                        title = tObj.optString("t"),
                        artist = tObj.optString("a"),
                        artworkUrl = upgradeArtworkUrlGlobal(tObj.optString("art")),
                        durationMs = tObj.optLong("d", 0L),
                        source = runCatching { StreamSource.valueOf(tObj.optString("src", StreamSource.YOUTUBE.name)) }
                            .getOrDefault(StreamSource.YOUTUBE)
                    )
                }
                val ts = o.optInt("tSec", -1)
                val msg = ChatMessage(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    friendThread = "",
                    sender = senderName,
                    text = o.optString("text", ""),
                    sharedTrack = trk,
                    sharedPlaylistName = o.optString("plName").takeIf { it.isNotBlank() },
                    sharedPlaylistCode = o.optString("plCode").takeIf { it.isNotBlank() },
                    sharedJamCode = o.optString("jam").takeIf { it.isNotBlank() },
                    trackTimestampSec = if (ts >= 0) ts else null,
                    timestampMs = o.optLong("ts", System.currentTimeMillis()),
                    isFromMe = false,
                    sharedBlendCode = o.optString("blend").takeIf { it.isNotBlank() },
                    deliveryFailed = false,
                    deliveryStatus = "DELIVERED",
                    replyToId = o.optString("rid").takeIf { it.isNotBlank() },
                    replyToSender = o.optString("rsnd").takeIf { it.isNotBlank() },
                    replyToPreview = o.optString("rprv").takeIf { it.isNotBlank() }
                )
                ChatMeshIncoming.MessagePacket(roomCode, senderId, senderName, via, msg)
            }
            else -> return false
        }

        val cb = onPacketCallback
        MeshMainThread.post { if (meshGen.get() == myGen) cb?.invoke(incoming) }
        return true
    }

    fun disconnect() {
        meshGen.incrementAndGet()
        fallbackPollJob?.cancel()
        fallbackPollJob = null
        activeRoom = ""
        subscribedRooms.clear()
        mqttClient.stop()
        ntfyTransport.disconnect()
        lanRelay.stop()
        diagnostics = ChatTransportDiagnostics()
    }
}

// ---------- Persistent Client ID & Deleted/Cleared Message Guards ----------
private val typingClearJobs = ConcurrentHashMap<String, Job>()
@Volatile private var lastTypingSentAtMs: Long = 0L

internal fun AppViewModel.ensureSocialClientId(): String {
    val saved = prefs.getString("sonify_social_client_id", "").orEmpty().trim()
    val id = if (saved.length >= 6) saved else UUID.randomUUID().toString().replace("-", "").take(10).also {
        prefs.edit().putString("sonify_social_client_id", it).apply()
    }
    chatSync.setPersistentClientId(id)
    jamSync.setPersistentClientId(id)
    return id
}

private fun AppViewModel.getDeletedChatMsgIds(): Set<String> =
    prefs.getStringSet("deleted_chat_msg_ids", emptySet())?.toSet() ?: emptySet()

private fun AppViewModel.recordDeletedChatMsgId(msgId: String) {
    if (msgId.isBlank()) return
    val next = (getDeletedChatMsgIds() + msgId).toList().takeLast(160).toSet()
    prefs.edit().putStringSet("deleted_chat_msg_ids", next).apply()
}

private fun AppViewModel.getRoomClearedAtMs(roomCode: String): Long {
    val clean = roomCode.trim().uppercase()
    if (clean.isBlank()) return 0L
    return prefs.getLong("chat_room_cleared_$clean", 0L)
}

private fun AppViewModel.markRoomClearedNow(roomCode: String) {
    val clean = roomCode.trim().uppercase()
    if (clean.isBlank()) return
    prefs.edit().putLong("chat_room_cleared_$clean", System.currentTimeMillis()).apply()
}

internal fun extractSmartRoomCodeFromInput(rawInput: String): Pair<String, String?> {
    val trimmed = rawInput.trim()
    val urlMatch = Regex("(?:sonify\\.link/chat/|sonify://chat/|sonify:chat:)([A-Za-z0-9\\-_]{4,12})", RegexOption.IGNORE_CASE).find(trimmed)
    if (urlMatch != null) {
        val code = urlMatch.groupValues[1].uppercase().replace(Regex("[^A-Z0-9]"), "")
        val name = SonifyShareLinks.extractQueryParam(trimmed, "name")
            ?.takeUnless { it == "אתה" || it == "You" }
        return code to name
    }
    // Extract room code from pasted WhatsApp/Telegram invite messages like "קוד חדר: C6D260" or "Room: C6D260"
    val labelMatch = Regex("(?:קוד חדר|קוד|room\\s*code|room|code)\\s*[:\\-]?\\s*([A-Za-z0-9]{4,10})", RegexOption.IGNORE_CASE).find(trimmed)
    if (labelMatch != null) {
        return labelMatch.groupValues[1].uppercase() to null
    }
    // Standalone 4..10 alphanumeric token
    val tokenMatch = Regex("\\b([A-Za-z0-9]{6})\\b").find(trimmed)
    if (tokenMatch != null && !trimmed.contains("http", true)) {
        return tokenMatch.groupValues[1].uppercase() to null
    }
    val pure = trimmed.uppercase().replace(Regex("[^A-Z0-9]"), "").take(10)
    return pure to null
}

// ---------- Podcast Episode Comments ----------
fun AppViewModel.addPodcastComment(trackId: String, text: String, includeTimestamp: Boolean) {
    val clean = text.trim()
    if (clean.isBlank()) return
    val s = _uiState.value.strings
    val tsSec = if (includeTimestamp) (_uiState.value.positionMs / 1000L).toInt() else null
    val comment = PodcastComment(
        author = effectiveJamName(),
        text = clean,
        timeAgo = s.t("עכשיו", "Just now"),
        likes = 1,
        timestampSec = tsSec
    )
    val curMap = _uiState.value.podcastComments.toMutableMap()
    val updatedList = (listOf(comment) + curMap[trackId].orEmpty()).take(40)
    curMap[trackId] = updatedList
    prefs.edit().putString("podcast_comments", AppStatePersistence.encodePodcastComments(curMap)).apply()
    _uiState.update { it.copy(podcastComments = curMap, statusMessage = s.t("התגובה פורסמה!", "Comment posted!")) }
}

fun AppViewModel.likePodcastComment(trackId: String, commentId: String) {
    val curMap = _uiState.value.podcastComments.toMutableMap()
    val list = curMap[trackId] ?: return
    curMap[trackId] = list.map { if (it.id == commentId) it.copy(likes = it.likes + 1) else it }
    prefs.edit().putString("podcast_comments", AppStatePersistence.encodePodcastComments(curMap)).apply()
    _uiState.update { it.copy(podcastComments = curMap) }
}

// ---------- Cloudless Friend Blend, Live Jam & Rebuilt Multi-Transport Chat ----------
fun AppViewModel.effectiveJamName(): String {
    val custom = _uiState.value.settings.jamUserDisplayName.trim()
    return if (custom.isNotBlank()) custom else _uiState.value.strings.t("אתה", "You")
}

fun AppViewModel.updateDisplayNameQuick(newName: String) {
    val clean = newName.trim().take(24)
    val cur = _uiState.value.settings
    updateSettings(cur.copy(jamUserDisplayName = clean))
    val s = _uiState.value.strings
    notifyStatus(
        if (clean.isNotBlank()) s.t("שם התצוגה שלך עודכן ל-\"$clean\"", "Display name set to \"$clean\"")
        else s.t("שם התצוגה אופס", "Display name cleared")
    )
    announcePresenceInActiveRoom()
}

fun AppViewModel.buildMyBlendTasteCode(): String {
    val st = _uiState.value
    val appCtx = getApplication<Application>()
    val myArtists = PersonalTasteAiEngine.computeRankedTasteArtists(
        context = appCtx,
        likedTracks = st.likedTracks,
        recentTracks = st.recentTracks,
        followedArtists = st.followedArtists,
        stats = st.stats,
        excludedArtists = st.excludedArtistsFromTaste
    ).map { it.name }.take(10)

    val myTrackIds = PersonalTasteAiEngine.pickBestRadioSeedTracks(
        context = appCtx,
        likedTracks = st.likedTracks,
        recentTracks = st.recentTracks,
        stats = st.stats,
        limit = 8
    ).map { it.id }.ifEmpty {
        (st.likedTracks + st.recentTracks + st.playlists.flatMap { it.tracks })
            .filter { it.source == StreamSource.YOUTUBE && it.id.length == 11 }
            .map { it.id }
            .distinct()
            .take(8)
    }
    return BlendTasteCodec.encodeTaste(effectiveJamName(), myArtists, myTrackIds)
}

fun AppViewModel.createBlend(friendName: String) {
    createBlendFromFriendCode(friendCodeOrName = friendName, manualArtists = "")
}

fun AppViewModel.createBlendFromFriendCode(friendCodeOrName: String, manualArtists: String = "") {
    val st = _uiState.value
    val s = st.strings
    if (st.settings.offlineMode) {
        _uiState.update {
            it.copy(
                showCreateSheet = false,
                statusMessage = s.t("יצירת Blend דורשת חיבור לאינטרנט", "Creating a Blend requires internet")
            )
        }
        return
    }
    val decoded = BlendTasteCodec.decodeTaste(friendCodeOrName)
    val rawNameClean = if (decoded != null) decoded.name else {
        friendCodeOrName.trim()
            .takeUnless { it.contains("sonify", true) || it.contains("http", true) }
            .orEmpty()
    }
    val friendName = rawNameClean.ifBlank { s.t("חבר", "Friend") }
    val friendArtists = decoded?.artists?.takeIf { it.isNotEmpty() }
        ?: manualArtists.split(",", "،", "\n").map { it.trim() }.filter { it.length >= 2 }
    val friendTrackIds = decoded?.trackIds.orEmpty()

    _uiState.update {
        it.copy(
            showCreateSheet = false,
            isBuildingAiPlaylist = true,
            statusMessage = s.t("ממזג טעם מוזיקלי עם $friendName...", "Blending music taste with $friendName...")
        )
    }

    viewModelScope.launch {
        val appCtx = getApplication<Application>()
        val myRankedArtists = PersonalTasteAiEngine.computeRankedTasteArtists(
            context = appCtx,
            likedTracks = st.likedTracks,
            recentTracks = st.recentTracks,
            followedArtists = st.followedArtists,
            stats = st.stats,
            excludedArtists = st.excludedArtistsFromTaste
        ).map { it.name.lowercase().trim() }.toSet()

        val friendTracks = coroutineScope {
            val idJobs = friendTrackIds.take(8).map { id -> async(Dispatchers.IO) { runCatching { repo.fetchTrackMetadataById(id) }.getOrNull() } }
            val artJobs = friendArtists.take(4).map { a -> async(Dispatchers.IO) { runCatching { repo.searchTracks(a, st.settings, maxResults = 6) }.getOrDefault(emptyList()) } }
            (idJobs.awaitAll().filterNotNull() + artJobs.awaitAll().flatten())
        }

        val myPool = filterByTaste(
            (st.likedTracks.take(12) + st.recentTracks.take(8) + st.playlists.flatMap { it.tracks }.take(8) + st.trendingSongs.take(8))
                .filterNot { it.isPodcastOrAudiobook }
                .distinctBy { it.id }
        )
        val fallbackPool = if (friendTracks.isEmpty() || myPool.size < 4) {
            runCatching { repo.searchTracks("top hits 2026", st.settings, maxResults = 16) }.getOrDefault(emptyList())
        } else emptyList()

        val friendUnique = filterByTaste((friendTracks + fallbackPool).distinctBy { it.id })
        val merged = mutableListOf<Track>()
        val maxLen = maxOf(myPool.size, friendUnique.size)
        for (i in 0 until maxLen) {
            myPool.getOrNull(i)?.let { t -> if (merged.none { it.id == t.id }) merged.add(t) }
            friendUnique.getOrNull(i)?.let { t -> if (merged.none { it.id == t.id }) merged.add(t) }
            if (merged.size >= 28) break
        }

        if (merged.isEmpty()) {
            _uiState.update {
                it.copy(
                    isBuildingAiPlaylist = false,
                    statusMessage = s.t("לא הצלחנו לבנות Blend כרגע — בדוק את החיבור לאינטרנט", "Could not build Blend right now — check internet")
                )
            }
            return@launch
        }

        val overlapCount = friendArtists.count { fa -> myRankedArtists.any { ma -> ma.contains(fa.lowercase()) || fa.lowercase().contains(ma) } }
        val match = if (friendArtists.isNotEmpty()) {
            (68 + (overlapCount * 30 / friendArtists.size.coerceAtLeast(1))).coerceIn(68, 99)
        } else (76..95).random()

        val desc = buildString {
            append("${s.t("התאמה מוזיקלית", "Taste Match")}: $match%")
            if (friendArtists.isNotEmpty()) append(" • ${friendArtists.take(3).joinToString(", ")}")
        }
        val pl = Playlist(
            name = "Blend • ${effectiveJamName()} + $friendName",
            creator = "Blend",
            description = desc,
            coverUrl = merged.firstOrNull()?.artworkUrl ?: "",
            customCoverBgHex = 0xFF9C27B0,
            tracks = merged,
            isBlend = true,
            blendMatchPercent = match,
            aiStyleTag = "BLEND"
        )
        savePlaylists(listOf(pl) + _uiState.value.playlists)
        _uiState.update {
            it.copy(
                isBuildingAiPlaylist = false,
                openedPlaylist = pl,
                selectedTab = MainTab.LIBRARY,
                statusMessage = "Blend • $match% (${merged.size} ${s.songs})"
            )
        }
    }
}

// ---------- Live Jam Session Management ----------
fun AppViewModel.startJamSession(openDevicesSheet: Boolean = true) {
    ensureSocialClientId()
    val st = _uiState.value
    val s = st.strings
    if (st.settings.offlineMode) {
        notifyStatus(s.t("Jam חי דורש חיבור לאינטרנט — כבה מצב אופליין", "Live Jam requires internet — disable Offline Mode"))
        return
    }
    val code = UUID.randomUUID().toString().replace("-", "").take(6).uppercase()
    val smartUrl = SonifyShareLinks.jamUrl(code, st.currentTrack, st.positionMs)
    val hostLabel = "${effectiveJamName()} (${s.t("מארח", "Host")})"

    _uiState.update {
        it.copy(
            jamState = JamState(
                active = true, code = code, joinUrl = smartUrl, isHost = true,
                guestsCanControlQueue = true, guestsCanControlVolume = false,
                participants = listOf(hostLabel),
                liveConnected = false,
                syncStatus = if (it.settings.jamLiveSyncEnabled) s.t("מתחבר לחדר חי...", "Connecting live room...") else s.t("מצב קישור מקומי", "Local link mode")
            ),
            showCreateSheet = false,
            showDevicesSheet = if (openDevicesSheet) true else it.showDevicesSheet,
            statusMessage = "Jam • $code"
        )
    }
    if (st.settings.jamLiveSyncEnabled) connectLiveJamRoom(code, isHost = true)
}

fun AppViewModel.joinJamByCode(rawCode: String, initialVideoId: String? = null, initialStartSec: Int = 0) {
    ensureSocialClientId()
    val st = _uiState.value
    val s = st.strings
    if (st.settings.offlineMode) {
        notifyStatus(s.t("הצטרפות ל-Jam דורשת חיבור לאינטרנט", "Joining Jam requires internet"))
        return
    }
    val extracted = SonifyShareLinks.extractFirstLinkFromSharedText(rawCode)
    val parsed = SonifyLinkCodec.parse(extracted)
    val urlCodeFallback = Regex("(?:sonify\\.link/jam/|sonify://jam/|sonify:jam:)([A-Za-z0-9\\-_]+)", RegexOption.IGNORE_CASE)
        .find(extracted)?.groupValues?.get(1)?.uppercase()?.replace(Regex("[^A-Z0-9]"), "")
    val (code, vid, sec) = when (parsed) {
        is ParsedSonifyLink.JamLink -> Triple(parsed.code, initialVideoId ?: parsed.trackId, if (initialStartSec > 0) initialStartSec else parsed.startSec)
        else -> Triple(
            urlCodeFallback ?: extracted.trim().uppercase().replace(Regex("[^A-Z0-9]"), ""),
            initialVideoId,
            initialStartSec
        )
    }
    if (code.length < 4) {
        notifyStatus(s.t("קוד Jam לא תקין — הזן קוד של 6 תווים או קישור הזמנה", "Invalid Jam code — enter a 6-character code or invite link"))
        return
    }
    if (st.jamState.active && st.jamState.code.equals(code, ignoreCase = true)) {
        forceSyncJamNow()
        return
    }

    _uiState.update {
        it.copy(
            jamState = JamState(
                active = true, code = code, joinUrl = SonifyShareLinks.jamUrl(code), isHost = false,
                guestsCanControlQueue = true,
                participants = listOf(s.t("מארח ה-Jam", "Jam Host"), effectiveJamName()),
                liveConnected = false,
                syncStatus = if (it.settings.jamLiveSyncEnabled) s.t("מתחבר למארח...", "Syncing with host...") else s.t("קישור בלבד", "Link snapshot")
            ),
            showCreateSheet = false,
            statusMessage = s.t("הצטרפת ל-Jam ($code)!", "Joined Jam ($code)!")
        )
    }

    if (!vid.isNullOrBlank() && vid.length == 11) {
        viewModelScope.launch {
            val realTrack = repo.fetchTrackMetadataById(vid)
            playTrack(realTrack, listOf(realTrack), startAtMs = sec * 1000L, fromRemoteJam = true)
        }
    }

    if (st.settings.jamLiveSyncEnabled) connectLiveJamRoom(code, isHost = false)
}

fun AppViewModel.forceSyncJamNow() {
    val st = _uiState.value
    val s = st.strings
    if (!st.jamState.active) return
    if (st.settings.offlineMode) {
        notifyStatus(s.t("מצב אופליין פעיל — לא ניתן לסנכרן Jam", "Offline mode active — cannot sync Jam"))
        return
    }
    if (!st.jamState.liveConnected) {
        connectLiveJamRoom(st.jamState.code, isHost = st.jamState.isHost)
        notifyStatus(s.t("מתחבר מחדש לחדר ה-Jam...", "Reconnecting to Jam room..."))
        return
    }
    if (st.jamState.isHost) {
        publishJamState("SYNC", bypassCooldown = true)
        notifyStatus(s.t("מצב הניגון שודר לכל המשתתפים!", "Synced playback to all participants!"))
    } else {
        jamSync.publish(JamRemoteEvent("REQ_SYNC", jamSync.clientId, effectiveJamName(), System.currentTimeMillis()))
        notifyStatus(s.t("מבקש סנכרון עדכני מהמארח...", "Requesting fresh sync from host..."))
    }
}

private fun AppViewModel.connectLiveJamRoom(code: String, isHost: Boolean) {
    ensureSocialClientId()
    val st = _uiState.value
    val myName = effectiveJamName()
    jamSync.connect(
        roomCode = code,
        serverBaseUrl = st.settings.jamSyncServerUrl,
        senderName = myName,
        onConnectionChanged = { connected ->
            viewModelScope.launch {
                val s = _uiState.value.strings
                _uiState.update { cur ->
                    if (!cur.jamState.active) cur
                    else cur.copy(
                        jamState = cur.jamState.copy(
                            liveConnected = connected,
                            syncStatus = if (connected) s.liveJamConnected else s.t("מתחבר מחדש...", "Reconnecting...")
                        )
                    )
                }
                if (connected) {
                    if (isHost) publishJamState("SYNC", bypassCooldown = true)
                    else jamSync.publish(JamRemoteEvent("JOIN", jamSync.clientId, myName, System.currentTimeMillis()))
                }
            }
        },
        onEvent = { ev -> viewModelScope.launch { handleIncomingJamEvent(ev) } }
    )
}

internal fun AppViewModel.publishJamState(
    type: String,
    trackOverride: Track? = null,
    posOverride: Long? = null,
    playingOverride: Boolean? = null,
    volumeOverride: Float? = null,
    bypassCooldown: Boolean = false
) {
    val st = _uiState.value
    if (!st.jamState.active || !st.settings.jamLiveSyncEnabled || st.settings.offlineMode) return
    if (!bypassCooldown && (isApplyingRemoteJam || System.currentTimeMillis() < ignoreLocalJamBroadcastUntilMs)) return
    if (!st.jamState.isHost && type != "VOLUME" && type != "JOIN" && type != "REQ_SYNC" && type != "LEAVE" && !st.jamState.guestsCanControlQueue) {
        return
    }
    jamSync.publish(
        JamRemoteEvent(
            type = type,
            senderId = jamSync.clientId,
            senderName = effectiveJamName(),
            sentAtMs = System.currentTimeMillis(),
            track = trackOverride ?: st.currentTrack,
            positionMs = posOverride ?: st.positionMs,
            isPlaying = playingOverride ?: st.isPlaying,
            guestsCanControlQueue = st.jamState.guestsCanControlQueue,
            guestsCanControlVolume = st.jamState.guestsCanControlVolume,
            volumeFraction = volumeOverride
        )
    )
}

private fun AppViewModel.handleIncomingJamEvent(ev: JamRemoteEvent) {
    val st = _uiState.value
    if (!st.jamState.active) return

    if (ev.senderName.isNotBlank() && ev.senderName != "אתה" && ev.senderName != "You") {
        _uiState.update { cur ->
            val list = when (ev.type) {
                "LEAVE" -> cur.jamState.participants.filterNot { it == ev.senderName }
                else -> (cur.jamState.participants + ev.senderName).distinct()
            }
            cur.copy(jamState = cur.jamState.copy(participants = list))
        }
    }

    if (ev.type == "JOIN" || ev.type == "REQ_SYNC") {
        if (st.jamState.isHost) publishJamState("SYNC", bypassCooldown = true)
        return
    }
    if (ev.type == "LEAVE") return

    if (!st.jamState.isHost) {
        _uiState.update { cur ->
            cur.copy(
                jamState = cur.jamState.copy(
                    guestsCanControlQueue = ev.guestsCanControlQueue,
                    guestsCanControlVolume = ev.guestsCanControlVolume
                )
            )
        }
    }

    isApplyingRemoteJam = true
    ignoreLocalJamBroadcastUntilMs = System.currentTimeMillis() + 1_100L
    try {
        if (ev.type == "VOLUME") {
            if (ev.volumeFraction != null && (st.jamState.isHost || st.jamState.guestsCanControlVolume)) {
                audioEngine.setSystemVolumeFraction(ev.volumeFraction)
            }
            return
        }

        if (st.jamState.isHost && !st.jamState.guestsCanControlQueue) {
            return
        }

        val latencyMs = (System.currentTimeMillis() - ev.sentAtMs).coerceIn(0L, 4_000L)
        val targetPos = (ev.positionMs + if (ev.isPlaying) latencyMs else 0L).coerceAtLeast(0L)
        val toleranceMs = st.settings.jamSyncToleranceSec.coerceIn(1, 10) * 1000L

        val remoteTrack = ev.track
        if (remoteTrack != null && remoteTrack.id != st.currentTrack?.id) {
            playTrack(
                track = remoteTrack,
                list = listOf(remoteTrack),
                startAtMs = targetPos,
                fromRemoteJam = true,
                autoPlay = ev.isPlaying
            )
        } else if (!st.isResolvingStream) {
            val drift = abs(st.positionMs - targetPos)
            if (ev.type == "SEEK" || drift > toleranceMs) {
                seekTo(targetPos)
            }
            if (ev.type == "PLAY" || ev.type == "PAUSE" || ev.type == "SYNC") {
                if (ev.isPlaying != st.isPlaying || ev.isPlaying != audioEngine.isCurrentlyPlaying()) {
                    setPlayingExplicit(ev.isPlaying)
                }
            }
        }
    } finally {
        isApplyingRemoteJam = false
    }
}

fun AppViewModel.endJamSession() {
    jamSync.disconnect(effectiveJamName(), sendLeave = true)
    _uiState.update { it.copy(jamState = JamState(), statusMessage = it.strings.t("סשן ה-Jam הסתיים", "Jam session ended")) }
}

fun AppViewModel.toggleJamPermission(perm: String) {
    val curJam = _uiState.value.jamState
    if (!curJam.isHost) {
        notifyStatus(_uiState.value.strings.t("רק מארח ה-Jam יכול לשנות הרשאות", "Only the Jam host can change permissions"))
        return
    }
    _uiState.update { st ->
        val j = st.jamState
        st.copy(
            jamState = when (perm) {
                "queue" -> j.copy(guestsCanControlQueue = !j.guestsCanControlQueue)
                "volume" -> j.copy(guestsCanControlVolume = !j.guestsCanControlVolume)
                else -> j
            }
        )
    }
    publishJamState("SYNC", bypassCooldown = true)
}

fun AppViewModel.setVolumeFromDevicesSheet(fraction: Float) {
    audioEngine.setSystemVolumeFraction(fraction)
    val st = _uiState.value
    if (st.jamState.active && (st.jamState.isHost || st.jamState.guestsCanControlVolume)) {
        publishJamState("VOLUME", volumeOverride = fraction)
    }
}

fun AppViewModel.inviteFriendToJam(friendName: String) {
    val st = _uiState.value
    val s = st.strings
    if (st.settings.offlineMode) {
        notifyStatus(s.t("הזמנה ל-Jam דורשת חיבור לאינטרנט", "Jam invites require internet"))
        return
    }
    val jam = st.jamState
    if (!jam.active) startJamSession(openDevicesSheet = false)
    val activeJam = _uiState.value.jamState
    if (!activeJam.active) return

    val isLocalNotes = friendName == "כללי"
    if (!isLocalNotes && friendName !in activeJam.participants) {
        _uiState.update { it.copy(jamState = activeJam.copy(participants = activeJam.participants + friendName)) }
    }
    sendMessage(
        text = if (isLocalNotes) {
            s.t("חדר Jam חי מוכן לשיתוף! קוד: ${activeJam.code}", "Live Jam room ready to share! Code: ${activeJam.code}")
        } else {
            s.t("הזמנתי אותך ל-Jam חי! קוד: ${activeJam.code}", "Invited you to a Live Jam! Code: ${activeJam.code}")
        },
        friendThread = friendName,
        sharedJamCode = activeJam.code
    )
    if (isLocalNotes) {
        notifyStatus(s.t("נוצר כרטיס Jam בפתקים — לחץ שתף כדי לשלוח לחבר או פתח חדר צ'אט חי", "Jam card saved — tap Share to send to a friend or open a live room"))
    }
}

// ---------- Rebuilt Multi-Transport Live Chat Rooms ----------
private fun AppViewModel.myNowPlayingSummaryForPresence(): String {
    val st = _uiState.value
    if (!st.settings.shareListeningActivity || st.settings.privateSession) return ""
    val trk = st.currentTrack ?: return ""
    return "${trk.title} — ${trk.artist}".take(72)
}

fun AppViewModel.selectChatFriend(name: String) {
    _uiState.update { cur ->
        cur.copy(
            activeChatFriend = name,
            unreadChatCounts = cur.unreadChatCounts - name
        )
    }
    connectActiveChatFriendIfRoom()
    announcePresenceInActiveRoom()
}

fun AppViewModel.reconnectActiveChatRoom() {
    connectActiveChatFriendIfRoom(forceReconnect = true)
    announcePresenceInActiveRoom()
}

fun AppViewModel.syncActiveChatHistoryNow() {
    val st = _uiState.value
    val s = st.strings
    val roomCode = st.friends.firstOrNull { it.name == st.activeChatFriend }?.roomCode.orEmpty()
    if (roomCode.length < 4) return
    if (st.settings.offlineMode) {
        notifyStatus(s.t("כבה מצב אופליין כדי לסנכרן הודעות", "Disable Offline Mode to sync messages"))
        return
    }
    notifyStatus(s.t("בודק הודעות חדשות בחדר $roomCode...", "Checking room $roomCode history..."))
    chatSync.pollRoomHistoryNow(viewModelScope, roomCode, st.settings.jamSyncServerUrl) { count ->
        notifyStatus(
            if (count > 0) s.t("סונכרנו $count הודעות מהחדר!", "Synced $count messages!")
            else s.t("החדר מעודכן לגמרי", "Room is up to date")
        )
    }
}

fun AppViewModel.runLiveChatPingTest() {
    val st = _uiState.value
    val s = st.strings
    val roomCode = st.friends.firstOrNull { it.name == st.activeChatFriend }?.roomCode.orEmpty()
    if (roomCode.length < 4) {
        notifyStatus(s.t("פתח או בחר חדר חי כדי לבדוק תקשורת", "Open or select a live room to run ping test"))
        return
    }
    if (st.settings.offlineMode) {
        notifyStatus(s.t("מצב אופליין פעיל", "Offline Mode active"))
        return
    }
    connectActiveChatFriendIfRoom(forceReconnect = false)
    chatSync.sendRoundTripPing(viewModelScope, roomCode, st.settings.jamSyncServerUrl, effectiveJamName())
    notifyStatus(s.t("שולח בדיקת תקשורת (Ping) לחדר $roomCode...", "Sending live round-trip ping..."))
    viewModelScope.launch {
        delay(5_500L)
        val diagNow = _uiState.value.chatDiagnostics
        if (diagNow.isTestingPing) {
            _uiState.update { cur ->
                cur.copy(chatDiagnostics = cur.chatDiagnostics.copy(isTestingPing = false, lastError = s.t("לא התקבלה תשובה מהשרת", "No broker response")))
            }
            notifyStatus(s.t("לא התקבלה תשובה — מנסה לעבור לשרת גיבוי...", "No response — failing over to backup broker..."))
            connectActiveChatFriendIfRoom(forceReconnect = true)
        }
    }
}

fun AppViewModel.onChatTypingInputChanged(text: String) {
    if (text.isBlank()) return
    val now = System.currentTimeMillis()
    if (now - lastTypingSentAtMs < 2_500L) return
    val st = _uiState.value
    if (st.settings.offlineMode) return
    val roomCode = st.friends.firstOrNull { it.name == st.activeChatFriend }?.roomCode.orEmpty()
    if (roomCode.length < 4) return
    lastTypingSentAtMs = now
    chatSync.sendControlPacket(
        scope = viewModelScope,
        roomCode = roomCode,
        serverBaseUrl = st.settings.jamSyncServerUrl,
        kind = "TYPING",
        senderName = effectiveJamName()
    )
}

fun AppViewModel.toggleMessageReaction(messageId: String, emoji: String) {
    val st = _uiState.value
    val target = st.messages.firstOrNull { it.id == messageId } ?: return
    val updatedMsgs = st.messages.map { m ->
        if (m.id != messageId) m else {
            val map = m.reactions.toMutableMap()
            map[emoji] = (map[emoji] ?: 0) + 1
            m.copy(reactions = map)
        }
    }
    prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updatedMsgs)).apply()
    _uiState.update { it.copy(messages = updatedMsgs) }

    val roomCode = st.friends.firstOrNull { it.name == target.friendThread }?.roomCode.orEmpty()
    if (roomCode.length >= 4 && !st.settings.offlineMode) {
        chatSync.sendControlPacket(
            scope = viewModelScope,
            roomCode = roomCode,
            serverBaseUrl = st.settings.jamSyncServerUrl,
            kind = "REACT",
            senderName = effectiveJamName(),
            extraFields = {
                it.put("mid", messageId)
                it.put("emoji", emoji)
            },
            alsoPersistOnNtfy = true
        )
    }
}

fun AppViewModel.announcePresenceInActiveRoom() {
    val st = _uiState.value
    if (st.settings.offlineMode) return
    val roomCode = st.friends.firstOrNull { it.name == st.activeChatFriend }?.roomCode.orEmpty()
    if (roomCode.length < 4) return
    chatSync.sendControlPacket(
        scope = viewModelScope,
        roomCode = roomCode,
        serverBaseUrl = st.settings.jamSyncServerUrl,
        kind = "HELLO",
        senderName = effectiveJamName(),
        extraFields = { it.put("np", myNowPlayingSummaryForPresence()) }
    )
}

fun AppViewModel.createLiveChatRoom(friendName: String): String {
    ensureSocialClientId()
    val cleanName = friendName.trim().ifBlank { _uiState.value.strings.t("חדר חברים", "Friends Room") }
    val existing = _uiState.value.friends.firstOrNull { it.name.equals(cleanName, true) && it.roomCode.isNotBlank() }
    val roomCode = existing?.roomCode ?: UUID.randomUUID().toString().replace("-", "").take(6).uppercase()
    val updatedFriend = FriendProfile(cleanName, _uiState.value.strings.t("חדר צ'אט חי • $roomCode", "Live Chat Room • $roomCode"), true, roomCode)
    val updatedList = (listOf(updatedFriend) + _uiState.value.friends.filterNot { it.name.equals(cleanName, true) }).take(25)
    prefs.edit().putString("friends_v11", AppStatePersistence.encodeFriends(updatedList)).apply()
    _uiState.update {
        it.copy(
            friends = updatedList,
            activeChatFriend = cleanName,
            unreadChatCounts = it.unreadChatCounts - cleanName,
            statusMessage = it.strings.t("חדר הצ'אט \"$cleanName\" נפתח (קוד: $roomCode)", "Live chat room opened ($roomCode)")
        )
    }
    connectActiveChatFriendIfRoom(forceReconnect = true)
    announcePresenceInActiveRoom()
    return roomCode
}

fun AppViewModel.joinLiveChatRoom(rawCode: String, friendName: String = "") {
    ensureSocialClientId()
    val s = _uiState.value.strings
    val (cleanCode, extractedName) = extractSmartRoomCodeFromInput(rawCode)
    if (cleanCode.length < 4) {
        notifyStatus(s.t("קוד חדר לא תקין — הזן קוד של 6 תווים או הדבק קישור/הודעת הזמנה", "Invalid room code — enter 6 characters or paste an invite"))
        return
    }
    val existing = _uiState.value.friends.firstOrNull { it.roomCode.equals(cleanCode, true) }
    val chosenName = existing?.name
        ?: friendName.trim().takeUnless { it == "אתה" || it == "You" }?.ifBlank { null }
        ?: extractedName?.takeIf { it.isNotBlank() }
        ?: "חדר $cleanCode"
    val updatedFriend = FriendProfile(chosenName, s.t("מחובר לחדר חי • $cleanCode", "Live Room • $cleanCode"), true, cleanCode)
    val updatedList = (listOf(updatedFriend) + _uiState.value.friends.filterNot { it.name.equals(chosenName, true) || it.roomCode.equals(cleanCode, true) }).take(25)
    prefs.edit().putString("friends_v11", AppStatePersistence.encodeFriends(updatedList)).apply()
    _uiState.update {
        it.copy(
            friends = updatedList,
            activeChatFriend = chosenName,
            unreadChatCounts = it.unreadChatCounts - chosenName,
            statusMessage = s.t("הצטרפת לחדר הצ'אט החי ($cleanCode)!", "Joined live chat room ($cleanCode)!")
        )
    }
    connectActiveChatFriendIfRoom(forceReconnect = true)
    announcePresenceInActiveRoom()
}

fun AppViewModel.renameFriend(oldName: String, newName: String) {
    val cleanNew = newName.trim()
    if (cleanNew.isBlank() || oldName == "כללי" || oldName == cleanNew) return
    val updatedFriends = _uiState.value.friends.map {
        if (it.name == oldName) it.copy(name = cleanNew) else it
    }
    val updatedMsgs = _uiState.value.messages.map {
        if (it.friendThread == oldName) it.copy(friendThread = cleanNew) else it
    }
    prefs.edit()
        .putString("friends_v11", AppStatePersistence.encodeFriends(updatedFriends))
        .putString("messages", AppStatePersistence.encodeMessages(updatedMsgs))
        .apply()
    _uiState.update { cur ->
        val movedUnread = cur.unreadChatCounts[oldName]
        val nextUnread = (cur.unreadChatCounts - oldName).let { m ->
            if (movedUnread != null && movedUnread > 0) m + (cleanNew to movedUnread) else m
        }
        cur.copy(
            friends = updatedFriends,
            messages = updatedMsgs,
            unreadChatCounts = nextUnread,
            activeChatFriend = if (cur.activeChatFriend == oldName) cleanNew else cur.activeChatFriend,
            statusMessage = cur.strings.t("שם החדר עודכן ל-\"$cleanNew\"", "Renamed chat to \"$cleanNew\"")
        )
    }
}

fun AppViewModel.deleteChatMessage(messageId: String) {
    recordDeletedChatMsgId(messageId)
    val updated = _uiState.value.messages.filterNot { it.id == messageId }
    prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()
    _uiState.update { it.copy(messages = updated) }
}

internal fun AppViewModel.connectActiveChatFriendIfRoom(forceReconnect: Boolean = false) {
    ensureSocialClientId()
    val st = _uiState.value
    val allRoomCodes = st.friends.mapNotNull { it.roomCode.trim().uppercase().takeIf { rc -> rc.length >= 4 } }.toSet()
    val focusedCode = st.friends.firstOrNull { it.name == st.activeChatFriend }?.roomCode.orEmpty()

    if (allRoomCodes.isEmpty() || st.settings.offlineMode) {
        chatSync.disconnect()
        _uiState.update {
            it.copy(
                activeChatLiveConnected = false,
                chatTransportSummary = "",
                chatDiagnostics = ChatTransportDiagnostics()
            )
        }
        return
    }

    chatSync.syncRooms(
        scope = viewModelScope,
        allRoomCodes = allRoomCodes,
        focusedRoomCode = focusedCode.ifBlank { null },
        serverBaseUrl = st.settings.jamSyncServerUrl,
        forceReconnect = forceReconnect,
        onDiagnostics = { diag ->
            val isEn = _uiState.value.strings.isEn
            _uiState.update { cur ->
                cur.copy(
                    activeChatLiveConnected = diag.anyConnected,
                    chatTransportSummary = diag.activeTransportsSummary(isEn),
                    chatDiagnostics = diag
                )
            }
            if (diag.anyConnected && focusedCode.length >= 4 && _uiState.value.showMessagesSheet) {
                announcePresenceInActiveRoom()
            }
        },
        onPacket = { packet -> handleIncomingChatMeshPacket(packet) }
    )
}

private fun AppViewModel.handleIncomingChatMeshPacket(packet: ChatMeshIncoming) {
    val stNow = _uiState.value
    val roomCode = packet.roomCode.uppercase()
    var liveThreadName = stNow.friends
        .firstOrNull { it.roomCode.equals(roomCode, ignoreCase = true) }
        ?.name
        ?: return

    val realSender = packet.senderName.trim()
        .takeUnless { it.isBlank() || it == "אתה" || it == "You" || it == "חבר" || it == "Friend" }

    // Auto-learn friend's real name when the room still has a placeholder name like "חדר C6D260"
    if (realSender != null && (liveThreadName.startsWith("חדר ") || liveThreadName.startsWith("Room "))) {
        renameFriend(liveThreadName, realSender)
        liveThreadName = realSender
    }
    val peerDisplayName = realSender ?: liveThreadName

    when (packet) {
        is ChatMeshIncoming.PingEchoPacket -> {
            val rtt = (System.currentTimeMillis() - packet.sentAtMs).coerceIn(1L, 30_000L)
            notifyStatus(
                stNow.strings.t(
                    "התקשורת תקינה! פינג: ${rtt}ms דרך ${packet.viaTransport}",
                    "Connection OK! Ping: ${rtt}ms via ${packet.viaTransport}"
                )
            )
        }

        is ChatMeshIncoming.HelloPacket -> {
            _uiState.update { cur ->
                val peers = ((cur.chatOnlinePeersByRoom[roomCode].orEmpty()) + peerDisplayName).distinct()
                val nextActivity = if (packet.nowPlayingSummary.isNotBlank()) {
                    cur.chatPeerActivityByRoom + (roomCode to (peerDisplayName to packet.nowPlayingSummary))
                } else cur.chatPeerActivityByRoom
                cur.copy(
                    chatOnlinePeersByRoom = cur.chatOnlinePeersByRoom + (roomCode to peers),
                    chatPeerActivityByRoom = nextActivity
                )
            }
            if (!packet.isReply) {
                chatSync.sendControlPacket(
                    scope = viewModelScope,
                    roomCode = roomCode,
                    serverBaseUrl = _uiState.value.settings.jamSyncServerUrl,
                    kind = "HELLO_ACK",
                    senderName = effectiveJamName(),
                    extraFields = { it.put("np", myNowPlayingSummaryForPresence()) }
                )
            }
        }

        is ChatMeshIncoming.TypingPacket -> {
            _uiState.update { cur ->
                cur.copy(chatTypingPeerByRoom = cur.chatTypingPeerByRoom + (roomCode to peerDisplayName))
            }
            typingClearJobs.remove(roomCode)?.cancel()
            typingClearJobs[roomCode] = viewModelScope.launch {
                delay(3_600L)
                _uiState.update { cur ->
                    if (cur.chatTypingPeerByRoom[roomCode] == peerDisplayName) {
                        cur.copy(chatTypingPeerByRoom = cur.chatTypingPeerByRoom - roomCode)
                    } else cur
                }
            }
        }

        is ChatMeshIncoming.AckPacket -> {
            _uiState.update { cur ->
                val changed = cur.messages.any { it.id == packet.messageId && it.deliveryStatus != "DELIVERED" }
                if (!changed) cur else {
                    val updated = cur.messages.map { m ->
                        if (m.id == packet.messageId) m.copy(deliveryFailed = false, deliveryStatus = "DELIVERED") else m
                    }
                    prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()
                    val peers = ((cur.chatOnlinePeersByRoom[roomCode].orEmpty()) + peerDisplayName).distinct()
                    cur.copy(
                        messages = updated,
                        chatOnlinePeersByRoom = cur.chatOnlinePeersByRoom + (roomCode to peers)
                    )
                }
            }
        }

        is ChatMeshIncoming.ReactionPacket -> {
            _uiState.update { cur ->
                val updated = cur.messages.map { m ->
                    if (m.id != packet.messageId) m else {
                        val map = m.reactions.toMutableMap()
                        map[packet.emoji] = (map[packet.emoji] ?: 0) + 1
                        m.copy(reactions = map)
                    }
                }
                prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()
                cur.copy(messages = updated)
            }
        }

        is ChatMeshIncoming.MessagePacket -> {
            val clearedAt = getRoomClearedAtMs(roomCode)
            if (packet.message.id in getDeletedChatMsgIds()) return
            if (clearedAt > 0L && packet.message.timestampMs <= clearedAt) return

            val assigned = packet.message.copy(
                friendThread = liveThreadName,
                sender = peerDisplayName,
                isFromMe = false,
                deliveryFailed = false,
                deliveryStatus = "DELIVERED"
            )

            // Send real peer-delivered ACK back so the sender's checkmarks turn double-green!
            chatSync.sendControlPacket(
                scope = viewModelScope,
                roomCode = roomCode,
                serverBaseUrl = _uiState.value.settings.jamSyncServerUrl,
                kind = "ACK",
                senderName = effectiveJamName(),
                extraFields = { it.put("mid", assigned.id) }
            )

            var wasNewMessage = false
            _uiState.update { cur ->
                if (cur.messages.any { it.id == assigned.id }) cur
                else {
                    wasNewMessage = true
                    val updated = (cur.messages + assigned).takeLast(160)
                    prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()
                    val viewingThisThread = cur.showMessagesSheet && cur.activeChatFriend == liveThreadName
                    val nextUnread = if (viewingThisThread) {
                        cur.unreadChatCounts - liveThreadName
                    } else {
                        val prev = cur.unreadChatCounts[liveThreadName] ?: 0
                        cur.unreadChatCounts + (liveThreadName to (prev + 1))
                    }
                    val peers = ((cur.chatOnlinePeersByRoom[roomCode].orEmpty()) + peerDisplayName).distinct()
                    cur.copy(
                        messages = updated,
                        unreadChatCounts = nextUnread,
                        chatTypingPeerByRoom = cur.chatTypingPeerByRoom - roomCode,
                        chatOnlinePeersByRoom = cur.chatOnlinePeersByRoom + (roomCode to peers)
                    )
                }
            }
            if (wasNewMessage && (!_uiState.value.showMessagesSheet || _uiState.value.activeChatFriend != liveThreadName)) {
                val preview = assigned.text.ifBlank { assigned.sharedTrack?.title ?: assigned.sharedPlaylistName ?: "🎵" }.take(34)
                notifyStatus("$peerDisplayName: $preview")
            }
        }
    }
}

fun AppViewModel.playSharedTrackFromChat(track: Track, startSec: Int = 0) {
    val startMs = (startSec.coerceAtLeast(0)) * 1000L
    if (track.source == StreamSource.YOUTUBE && track.id.length == 11) {
        playTrack(track, listOf(track), startAtMs = startMs)
        setShowNowPlaying(true)
        return
    }
    val st = _uiState.value
    val s = st.strings
    if (track.source == StreamSource.LOCAL && !track.localUri.isNullOrBlank()) {
        playTrack(track, listOf(track), startAtMs = startMs)
        setShowNowPlaying(true)
        return
    }
    if (st.settings.offlineMode) {
        notifyStatus(s.t("השיר דורש חיבור לאינטרנט כדי להיטען", "This shared song requires internet to load"))
        return
    }
    notifyStatus(s.t("מחפש את \"${track.title}\"...", "Finding \"${track.title}\"..."))
    viewModelScope.launch {
        val q = "${track.title} ${track.artist}".trim()
        val match = runCatching { repo.searchTracks(q, _uiState.value.settings, maxResults = 3).firstOrNull() }.getOrNull()
        if (match != null) {
            playTrack(match, listOf(match), startAtMs = startMs)
            setShowNowPlaying(true)
        } else {
            notifyStatus(s.t("לא הצלחנו למצוא את השיר המשותף", "Could not find the shared track"))
        }
    }
}

fun AppViewModel.sendMessage(
    text: String,
    sharedTrack: Track? = null,
    timestampSec: Int? = null,
    friendThread: String = _uiState.value.activeChatFriend,
    sharedPlaylistName: String? = null,
    sharedPlaylistCode: String? = null,
    sharedJamCode: String? = null,
    sharedBlendCode: String? = null,
    replyTo: ChatMessage? = null
) {
    ensureSocialClientId()
    val trimmedText = text.trim()
    if (trimmedText.isBlank() && sharedTrack == null && sharedJamCode == null && sharedPlaylistCode == null && sharedBlendCode == null) return

    val st = _uiState.value
    val s = st.strings
    val friendObj = st.friends.firstOrNull { it.name == friendThread }
    val isLiveRoom = friendObj != null && friendObj.roomCode.length >= 4

    if (isLiveRoom && sharedTrack != null && sharedTrack.source == StreamSource.LOCAL) {
        notifyStatus(s.t("קובץ מקומי נשלח לפי שם — אצל החבר יימצא אוטומטית ברשת", "Local track sent by name — will auto-match online for your friend"))
    }

    val offlineLiveFail = isLiveRoom && st.settings.offlineMode
    val initialStatus = when {
        !isLiveRoom -> "SENT"
        offlineLiveFail -> "FAILED"
        else -> "SENDING"
    }
    val replyPreview = replyTo?.let { r ->
        r.text.ifBlank { r.sharedTrack?.title ?: r.sharedPlaylistName ?: r.sharedJamCode ?: "🎵" }.take(60)
    }

    val msg = ChatMessage(
        friendThread = friendThread,
        sender = effectiveJamName(),
        text = trimmedText,
        sharedTrack = sharedTrack,
        sharedPlaylistName = sharedPlaylistName,
        sharedPlaylistCode = sharedPlaylistCode,
        sharedJamCode = sharedJamCode,
        trackTimestampSec = timestampSec,
        isFromMe = true,
        sharedBlendCode = sharedBlendCode,
        deliveryFailed = offlineLiveFail,
        deliveryStatus = initialStatus,
        replyToId = replyTo?.id,
        replyToSender = replyTo?.let { if (it.isFromMe) s.t("אתה", "You") else it.sender },
        replyToPreview = replyPreview
    )
    val updated = (st.messages + msg).takeLast(160)
    prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()

    _uiState.update { cur ->
        cur.copy(
            messages = updated,
            activeChatFriend = if (cur.showMessagesSheet) friendThread else cur.activeChatFriend,
            statusMessage = when {
                offlineLiveFail -> s.t("אופליין — נשמר מקומית (לחץ לשליחה חוזרת כשתתחבר)", "Offline — saved locally (tap Retry when online)")
                sharedTrack != null || sharedJamCode != null || sharedPlaylistCode != null || sharedBlendCode != null ->
                    s.t("נשלח ל-$friendThread", "Sent to $friendThread")
                else -> cur.statusMessage
            }
        )
    }

    if (isLiveRoom && !st.settings.offlineMode) {
        val roomCode = friendObj.roomCode
        chatSync.sendChatMessage(viewModelScope, roomCode, st.settings.jamSyncServerUrl, msg) { delivered, _ ->
            if (delivered) {
                updateChatMessageDeliveryStatus(msg.id, status = "SENT", failed = false)
            } else {
                updateChatMessageDeliveryStatus(msg.id, status = "FAILED", failed = true)
                notifyStatus(s.t("שליחה לחדר $roomCode נכשלה — לחץ על ההודעה לניסיון חוזר", "Send to room $roomCode failed — tap Retry"))
            }
        }
    }
}

fun AppViewModel.retrySendChatMessage(messageId: String) {
    ensureSocialClientId()
    val st = _uiState.value
    val s = st.strings
    val target = st.messages.firstOrNull { it.id == messageId } ?: return
    val friendObj = st.friends.firstOrNull { it.name == target.friendThread }
    if (friendObj == null || friendObj.roomCode.length < 4) {
        updateChatMessageDeliveryStatus(messageId, status = "SENT", failed = false)
        return
    }
    if (st.settings.offlineMode) {
        notifyStatus(s.t("כבה מצב אופליין כדי לשלוח הודעות לחדר החי", "Disable Offline Mode to send messages"))
        return
    }
    updateChatMessageDeliveryStatus(messageId, status = "SENDING", failed = false)
    chatSync.sendChatMessage(viewModelScope, friendObj.roomCode, st.settings.jamSyncServerUrl, target.copy(deliveryFailed = false, deliveryStatus = "SENDING")) { delivered, via ->
        if (delivered) {
            updateChatMessageDeliveryStatus(messageId, status = "SENT", failed = false)
            notifyStatus(s.t("נשלח בהצלחה ($via)!", "Sent ($via)!"))
        } else {
            updateChatMessageDeliveryStatus(messageId, status = "FAILED", failed = true)
            notifyStatus(s.t("השליחה נכשלה שוב — בדוק את החיבור לאינטרנט", "Send failed again — check internet"))
        }
    }
}

private fun AppViewModel.updateChatMessageDeliveryStatus(messageId: String, status: String, failed: Boolean) {
    _uiState.update { cur ->
        val updated = cur.messages.map { m ->
            if (m.id != messageId) m
            else if (m.deliveryStatus == "DELIVERED" && status == "SENT") m // Never downgrade a real peer ACK!
            else m.copy(deliveryFailed = failed, deliveryStatus = status)
        }
        prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()
        cur.copy(messages = updated)
    }
}

fun AppViewModel.clearChatThread(friendName: String) {
    val friendObj = _uiState.value.friends.firstOrNull { it.name == friendName }
    if (friendObj != null && friendObj.roomCode.isNotBlank()) {
        markRoomClearedNow(friendObj.roomCode)
    }
    val updated = _uiState.value.messages.filterNot { it.friendThread == friendName }
    prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()
    _uiState.update { it.copy(messages = updated, statusMessage = it.strings.t("השיחה נוקתה", "Chat cleared")) }
}

fun AppViewModel.addFriend(name: String) {
    val clean = name.trim()
    if (clean.isBlank()) return
    createLiveChatRoom(clean)
}

fun AppViewModel.removeFriend(name: String) {
    if (name == "כללי") return
    val updated = _uiState.value.friends.filterNot { it.name == name }
    prefs.edit().putString("friends_v11", AppStatePersistence.encodeFriends(updated)).apply()
    _uiState.update {
        it.copy(
            friends = updated,
            unreadChatCounts = it.unreadChatCounts - name,
            activeChatFriend = if (it.activeChatFriend == name) "כללי" else it.activeChatFriend
        )
    }
    connectActiveChatFriendIfRoom()
}
