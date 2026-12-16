package com.edjo.reminder

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class DecodedPairing(val serverUrl: String, val code: String, val localUrl: String = "")
data class PairResult(val ok: Boolean, val deviceToken: String = "", val agentName: String = "إدجو", val matchedUrl: String = "", val error: String = "")
data class VoiceTurnResult(
    val ok: Boolean,
    val silent: Boolean = false,
    val transcript: String = "",
    val replyText: String = "",
    val audioBytes: ByteArray? = null,
    val endCall: Boolean = false,
    val pendingTaskId: String = "",
    val error: String = ""
)
/** One line of the streaming voice reply, in the order the server flushed it. */
sealed class VoiceStreamEvent {
    data class Filler(val audio: ByteArray?, val ms: Long) : VoiceStreamEvent()
    data class Transcript(val text: String, val ms: Long) : VoiceStreamEvent()
    data class Sentence(val audio: ByteArray?, val text: String, val ms: Long) : VoiceStreamEvent()
    data class Done(val replyText: String, val endCall: Boolean, val ms: Long) : VoiceStreamEvent()
    data class Failure(val message: String, val ms: Long) : VoiceStreamEvent()
}

/** streamed=false means the agent has no streaming endpoint, so the caller should use the old one. */
data class VoiceStreamResult(val streamed: Boolean, val ok: Boolean, val error: String = "")

data class GroqVoiceOption(val id: String, val nameAr: String, val gender: String, val sampleText: String)
data class StatusSnapshot(
    val activeVoice: String,
    val events: List<ReminderItem>,
    val publicUrl: String = "",
    val localUrl: String = ""
)

object ApiClient {
    @Volatile private var activeVoiceCall: Call? = null

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    val sseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun cancelActiveVoiceCall() {
        runCatching { activeVoiceCall?.cancel() }
        activeVoiceCall = null
    }

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    fun decodePairingToken(raw: String): DecodedPairing? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("EDJO1.")) return null
        return try {
            val bytes = Base64.decode(trimmed.substring(6), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            val json = JSONObject(String(bytes, Charsets.UTF_8))
            val url = json.optString("u").trim().trimEnd('/')
            val local = json.optString("l").trim().trimEnd('/')
            val code = json.optString("c").trim()
            if (url.startsWith("http") && code.isNotBlank()) DecodedPairing(url, code, local) else null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun checkHealth(serverUrl: String, timeoutSec: Long = 4): Boolean = withContext(Dispatchers.IO) {
        if (serverUrl.isBlank()) return@withContext false
        try {
            val client = http.newBuilder().connectTimeout(timeoutSec, TimeUnit.SECONDS).readTimeout(timeoutSec, TimeUnit.SECONDS).build()
            val req = Request.Builder().url("${serverUrl.trim().trimEnd('/')}/health").get().build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    /** Prefers ultra-fast local Wi-Fi URL if reachable (<1.5s), then public Cloudflare URL. */
    suspend fun resolveBestUrl(ctx: Context): String? {
        val local = Prefs.localUrl(ctx)
        val pub = Prefs.serverUrl(ctx)
        if (local.isNotBlank() && checkHealth(local, 1)) return local
        if (pub.isNotBlank() && checkHealth(pub, 4)) return pub
        return null
    }

    suspend fun activeUrl(ctx: Context): String = resolveBestUrl(ctx) ?: Prefs.serverUrl(ctx).ifBlank { Prefs.localUrl(ctx) }

    private fun friendlyNetworkError(e: Exception): String = when (e) {
        is java.net.ConnectException,
        is java.net.UnknownHostException,
        is java.net.SocketTimeoutException -> "السيرفر مغلق أو غير متاح حالياً — تأكد من تشغيل إدجو على جهازك"
        else -> e.message ?: "خطأ في الاتصال بالسيرفر"
    }

    suspend fun pair(serverUrl: String, code: String, deviceName: String, localUrl: String = ""): PairResult = withContext(Dispatchers.IO) {
        val candidates = listOf(serverUrl, localUrl).map { it.trim().trimEnd('/') }.filter { it.isNotBlank() }.distinct()
        var lastErr = "السيرفر مغلق أو غير متاح حالياً"
        for (cleanUrl in candidates) {
            try {
                val body = JSONObject().put("code", code.trim()).put("deviceName", deviceName).toString()
                val req = Request.Builder().url("$cleanUrl/companion/pair").post(body.toRequestBody(JSON_MEDIA)).build()
                http.newCall(req).execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    val json = runCatching { JSONObject(raw) }.getOrNull()
                    if (res.isSuccessful && json?.optBoolean("ok") == true) {
                        return@withContext PairResult(
                            ok = true,
                            deviceToken = json.optString("deviceToken"),
                            agentName = json.optString("agentName", "إدجو"),
                            matchedUrl = cleanUrl
                        )
                    } else {
                        lastErr = json?.optString("error")?.ifBlank { null } ?: "HTTP ${res.code}"
                    }
                }
            } catch (e: Exception) {
                lastErr = friendlyNetworkError(e)
            }
        }
        PairResult(ok = false, error = lastErr)
    }

    suspend fun syncStatus(serverUrl: String, token: String): StatusSnapshot? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/companion/status")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val json = JSONObject(res.body?.string().orEmpty())
                val activeVoice = json.optString("activeVoice", "abdullah")
                val pub = json.optString("publicUrl", "")
                val loc = json.optString("localUrl", "")
                val arr = json.optJSONArray("events")
                val items = if (arr != null) (0 until arr.length()).map { Prefs.parseItem(arr.getJSONObject(it)) } else emptyList()
                StatusSnapshot(activeVoice, items, pub, loc)
            }
        } catch (_: Exception) {
            null
        }
    }

    /** What the provider actually gave us — never a list we made up. */
    enum class VoicesStatus { OK, NOT_PAIRED, UNREACHABLE, EMPTY }

    data class VoicesResult(
        val status: VoicesStatus,
        val activeVoice: String = "",
        val provider: String = "",
        val voices: List<GroqVoiceOption> = emptyList(),
        val note: String = ""
    )

    /**
     * Asks the paired server which voices its configured provider offers right now.
     *
     * There is no built-in catalogue on purpose: if the provider is not reachable, or returns no
     * voices, the screen says so instead of showing names that may not exist.
     */
    suspend fun fetchVoices(serverUrl: String, token: String): VoicesResult = withContext(Dispatchers.IO) {
        if (serverUrl.isBlank() || token.isBlank()) {
            return@withContext VoicesResult(VoicesStatus.NOT_PAIRED, note = "مفيش اقتران بالسيرفر")
        }
        try {
            val req = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/companion/voices")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    return@withContext VoicesResult(VoicesStatus.UNREACHABLE, note = "السيرفر رد بـ" + res.code)
                }
                val json = JSONObject(res.body?.string().orEmpty())
                val active = json.optString("activeVoice", "")
                val provider = json.optString("provider", "")
                val arr = json.optJSONArray("voices")
                val list = if (arr != null) {
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        val id = o.optString("id")
                        if (id.isBlank()) return@mapNotNull null
                        GroqVoiceOption(
                            id = id,
                            nameAr = o.optString("nameAr").ifBlank { id },
                            gender = o.optString("gender"),
                            sampleText = o.optString("sampleText")
                        )
                    }
                } else emptyList()
                VoicesResult(
                    status = if (list.isEmpty()) VoicesStatus.EMPTY else VoicesStatus.OK,
                    activeVoice = active,
                    provider = provider,
                    voices = list,
                    note = if (list.isEmpty()) "المزوّد رجع قائمة فاضية" else ""
                )
            }
        } catch (e: Exception) {
            VoicesResult(VoicesStatus.UNREACHABLE, note = e.message.orEmpty().take(80))
        }
    }

    suspend fun setVoice(serverUrl: String, token: String, voiceId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().put("voiceId", voiceId).toString()
            val req = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/companion/voice-setting")
                .addHeader("Authorization", "Bearer $token")
                .post(body.toRequestBody(JSON_MEDIA))
                .build()
            http.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun ack(
        serverUrl: String,
        token: String,
        eventId: String,
        action: String,
        snoozeMinutes: Int? = null,
        actionId: String? = null,
        actionLabel: String? = null,
        note: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().put("eventId", eventId).put("action", action)
            if (snoozeMinutes != null) payload.put("snoozeMinutes", snoozeMinutes)
            if (!actionId.isNullOrBlank()) payload.put("actionId", actionId)
            if (!actionLabel.isNullOrBlank()) payload.put("actionLabel", actionLabel)
            if (!note.isNullOrBlank()) payload.put("note", note)
            val req = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/companion/ack")
                .addHeader("Authorization", "Bearer $token")
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            http.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    data class ChatPage(val ok: Boolean, val messages: List<ChatMessage>, val nextCursor: String = "")

    suspend fun fetchChat(serverUrl: String, token: String, since: String = ""): ChatPage = withContext(Dispatchers.IO) {
        try {
            val url = "${serverUrl.trimEnd('/')}/companion/chat?limit=50" + if (since.isNotBlank()) "&since=$since" else ""
            val req = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext ChatPage(false, emptyList())
                val json = JSONObject(res.body?.string().orEmpty())
                val arr = json.optJSONArray("messages") ?: return@withContext ChatPage(true, emptyList())
                val msgs = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    ChatMessage(
                        id = o.optString("id"),
                        ts = o.optLong("ts"),
                        role = o.optString("role", "edjo"),
                        channel = o.optString("channel", "app"),
                        text = o.optString("text"),
                        attachments = ChatAttachment.list(o.optJSONArray("attachments"))
                    )
                }
                ChatPage(true, msgs, json.optString("nextCursor", ""))
            }
        } catch (_: Exception) {
            ChatPage(false, emptyList())
        }
    }

    suspend fun sendChat(serverUrl: String, token: String, text: String, clientMsgId: String): ChatMessage? =
        withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject().put("text", text).put("clientMsgId", clientMsgId)
                val req = Request.Builder()
                    .url("${serverUrl.trimEnd('/')}/companion/chat")
                    .addHeader("Authorization", "Bearer $token")
                    .post(payload.toString().toRequestBody(JSON_MEDIA))
                    .build()
                http.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) return@withContext null
                    val o = JSONObject(res.body?.string().orEmpty()).optJSONObject("message")
                        ?: return@withContext null
                    ChatMessage(
                        id = o.optString("id", clientMsgId),
                        ts = o.optLong("ts", System.currentTimeMillis()),
                        role = o.optString("role", "user"),
                        channel = o.optString("channel", "app"),
                        text = o.optString("text", text)
                    )
                }
            } catch (_: Exception) {
                null
            }
        }

    suspend fun fetchPendingEvents(serverUrl: String, token: String): List<ReminderItem> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/companion/pending")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext emptyList()
                val json = JSONObject(res.body?.string().orEmpty())
                val arr = json.optJSONArray("events") ?: return@withContext emptyList()
                (0 until arr.length()).map { Prefs.parseItem(arr.getJSONObject(it)) }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun pollVoiceTask(serverUrl: String, token: String, taskId: String): LiveVoiceReply? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/companion/voice-task/$taskId")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val json = JSONObject(res.body?.string().orEmpty())
                if (json.optString("status") != "done") return@withContext null
                val replyText = json.optString("replyText")
                val clipId = json.optString("clipId")
                val endCall = json.optBoolean("endCall", false)
                val bytes = if (clipId.isNotBlank()) fetchClipBytes(serverUrl, token, clipId) else null
                LiveVoiceReply(taskId = taskId, replyText = replyText, audioBytes = bytes, endCall = endCall)
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchClipBytes(serverUrl: String, token: String, clipId: String): ByteArray? =
        withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url("${serverUrl.trimEnd('/')}/companion/clip/$clipId")
                    .addHeader("Authorization", "Bearer $token")
                    .get()
                    .build()
                http.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) null else res.body?.bytes()
                }
            } catch (_: Exception) {
                null
            }
        }

    suspend fun synthesizeTts(serverUrl: String, token: String, text: String, voice: String = "abdullah"): ByteArray? =
        withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject().put("text", text).put("voice", voice).toString()
                val req = Request.Builder()
                    .url("${serverUrl.trimEnd('/')}/companion/tts")
                    .addHeader("Authorization", "Bearer $token")
                    .post(payload.toRequestBody(JSON_MEDIA))
                    .build()
                http.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) return@withContext null
                    val b64 = JSONObject(res.body?.string().orEmpty()).optString("audioBase64")
                    if (b64.isBlank()) null else Base64.decode(b64, Base64.DEFAULT)
                }
            } catch (_: Exception) {
                null
            }
        }

    /**
     * Posts the recorded turn to the streaming endpoint and hands every NDJSON line to [onEvent]
     * as it arrives, so the call can start speaking before the reply is finished.
     */
    suspend fun sendVoiceFileStreaming(
        serverUrl: String,
        token: String,
        audioFile: File,
        voice: String = "abdullah",
        mimeType: String = if (audioFile.name.endsWith(".wav", true)) "audio/wav" else "audio/mp4",
        onEvent: (VoiceStreamEvent) -> Unit
    ): VoiceStreamResult = withContext(Dispatchers.IO) {
        var received = false
        try {
            val b64 = Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
            val payload = JSONObject()
                .put("audioBase64", b64)
                .put("mimeType", mimeType)
                .put("voice", voice)
                .toString()
            val req = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/companion/voice-stream")
                .addHeader("Authorization", "Bearer $token")
                .addHeader("Accept", "application/x-ndjson")
                .post(payload.toRequestBody(JSON_MEDIA))
                .build()
            val call = sseClient.newCall(req)
            activeVoiceCall = call
            call.execute().use { res ->
                if (res.code == 404 || res.code == 405 || res.code == 501) {
                    return@withContext VoiceStreamResult(streamed = false, ok = false)
                }
                if (!res.isSuccessful) {
                    return@withContext VoiceStreamResult(streamed = true, ok = false, error = "HTTP ${res.code}")
                }
                val source = res.body?.source()
                    ?: return@withContext VoiceStreamResult(streamed = true, ok = false, error = "استجابة فارغة من السيرفر")
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    if (line.isBlank()) continue
                    val json = runCatching { JSONObject(line) }.getOrNull() ?: continue
                    val ms = json.optLong("ms", 0L)
                    val audio = decodeStreamAudio(json)
                    when (json.optString("type")) {
                        "filler" -> { received = true; onEvent(VoiceStreamEvent.Filler(audio, ms)) }
                        "transcript" -> { received = true; onEvent(VoiceStreamEvent.Transcript(json.optString("text"), ms)) }
                        "sentence" -> { received = true; onEvent(VoiceStreamEvent.Sentence(audio, json.optString("text"), ms)) }
                        "done" -> {
                            received = true
                            onEvent(VoiceStreamEvent.Done(json.optString("replyText"), json.optBoolean("endCall", false), ms))
                        }
                        "error" -> {
                            received = true
                            val msg = json.optString("message").ifBlank { json.optString("error") }.ifBlank { "خطأ من السيرفر" }
                            onEvent(VoiceStreamEvent.Failure(msg, ms))
                        }
                    }
                }
                return@withContext VoiceStreamResult(streamed = true, ok = received)
            }
        } catch (e: Exception) {
            if (e is java.io.IOException && e.message?.contains("Canceled", true) == true) {
                return@withContext VoiceStreamResult(streamed = received, ok = received)
            }
            // Nothing arrived: the agent predates streaming, so the caller can use the old endpoint.
            return@withContext VoiceStreamResult(streamed = received, ok = false, error = friendlyNetworkError(e))
        } finally {
            activeVoiceCall = null
        }
    }

    private fun decodeStreamAudio(json: JSONObject): ByteArray? {
        val b64 = json.optString("audioBase64")
        if (b64.isBlank()) return null
        return runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
    }

    suspend fun sendVoiceFile(
        serverUrl: String,
        token: String,
        audioFile: File,
        voice: String = "abdullah",
        mimeType: String = if (audioFile.name.endsWith(".wav", true)) "audio/wav" else "audio/mp4"
    ): VoiceTurnResult = withContext(Dispatchers.IO) {
        try {
            val b64 = Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
            val payload = JSONObject()
                .put("audioBase64", b64)
                .put("mimeType", mimeType)
                .put("voice", voice)
                .toString()
            val req = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/companion/voice")
                .addHeader("Authorization", "Bearer $token")
                .post(payload.toRequestBody(JSON_MEDIA))
                .build()
            val call = http.newCall(req)
            activeVoiceCall = call
            call.execute().use { res ->
                val raw = res.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (res.isSuccessful && json?.optBoolean("ok") == true) {
                    val audioB64 = json.optString("audioBase64")
                    VoiceTurnResult(
                        ok = true,
                        silent = json.optBoolean("silent", false),
                        transcript = json.optString("transcript"),
                        replyText = json.optString("replyText"),
                        endCall = json.optBoolean("endCall", false),
                        pendingTaskId = json.optString("pendingTaskId"),
                        audioBytes = if (audioB64.isNotBlank()) Base64.decode(audioB64, Base64.DEFAULT) else null
                    )
                } else {
                    VoiceTurnResult(ok = false, error = json?.optString("error")?.ifBlank { null } ?: "HTTP ${res.code}")
                }
            }
        } catch (e: Exception) {
            if (e is java.io.IOException && e.message?.contains("Canceled", true) == true) {
                VoiceTurnResult(ok = true, silent = true)
            } else {
                VoiceTurnResult(ok = false, error = friendlyNetworkError(e))
            }
        } finally {
            activeVoiceCall = null
        }
    }

    suspend fun sendTextCommand(serverUrl: String, token: String, text: String, voice: String = "abdullah"): VoiceTurnResult =
        withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject().put("text", text).put("voice", voice).toString()
                val req = Request.Builder()
                    .url("${serverUrl.trimEnd('/')}/companion/voice")
                    .addHeader("Authorization", "Bearer $token")
                    .post(payload.toRequestBody(JSON_MEDIA))
                    .build()
                val call = http.newCall(req)
                activeVoiceCall = call
                call.execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    val json = runCatching { JSONObject(raw) }.getOrNull()
                    if (res.isSuccessful && json?.optBoolean("ok") == true) {
                        val audioB64 = json.optString("audioBase64")
                        VoiceTurnResult(
                            ok = true,
                            silent = json.optBoolean("silent", false),
                            transcript = text,
                            replyText = json.optString("replyText"),
                            endCall = json.optBoolean("endCall", false),
                            pendingTaskId = json.optString("pendingTaskId"),
                            audioBytes = if (audioB64.isNotBlank()) Base64.decode(audioB64, Base64.DEFAULT) else null
                        )
                    } else {
                        VoiceTurnResult(ok = false, error = json?.optString("error")?.ifBlank { null } ?: "HTTP ${res.code}")
                    }
                }
            } catch (e: Exception) {
                VoiceTurnResult(ok = false, error = friendlyNetworkError(e))
            } finally {
                activeVoiceCall = null
            }
        }
}
