package com.edjo.reminder

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class PairResult(val ok: Boolean, val deviceToken: String = "", val agentName: String = "Edjo", val error: String = "")
data class VoiceTurnResult(
    val ok: Boolean,
    val transcript: String = "",
    val replyText: String = "",
    val audioBytes: ByteArray? = null,
    val endCall: Boolean = false,
    val error: String = ""
)
data class GroqVoiceOption(val id: String, val nameAr: String, val gender: String, val sampleText: String)
data class StatusSnapshot(val activeVoice: String, val events: List<ReminderItem>)

object ApiClient {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    val sseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    val DEFAULT_VOICES = listOf(
        GroqVoiceOption("abdullah", "عبدالله (الافتراضي)", "male", "أهلاً يا ميدو، أنا إدجو بصوت عبدالله، جاهز لأي مهمة."),
        GroqVoiceOption("fahad", "فهد", "male", "حياك الله يا ميدو، أنا معاك الآن لتنفيذ أوامرك."),
        GroqVoiceOption("sultan", "سلطان", "male", "أبشر يا ميدو، تم ضبط التذكير وكل الأمور تمام."),
        GroqVoiceOption("lulwa", "لولوة", "female", "أهلاً بك يا ميدو، معك إدجو للمساعدة والتذكير."),
        GroqVoiceOption("noura", "نورة", "female", "مرحباً يا ميدو، هل تود أن أذكرك بموعدك القادم؟"),
        GroqVoiceOption("aisha", "عائشة", "female", "أهلاً ميدو، كل المهام والتنبيهات جاهزة الآن.")
    )

    fun decodePairingToken(raw: String): Pair<String, String>? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("EDJO1.")) return null
        return try {
            val bytes = Base64.decode(trimmed.substring(6), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            val json = JSONObject(String(bytes, Charsets.UTF_8))
            val url = json.optString("u").trim().trimEnd('/')
            val code = json.optString("c").trim()
            if (url.startsWith("http") && code.isNotBlank()) url to code else null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun checkHealth(serverUrl: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val client = http.newBuilder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).build()
            val req = Request.Builder().url("${serverUrl.trim().trimEnd('/')}/health").get().build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    private fun friendlyNetworkError(e: Exception): String = when (e) {
        is java.net.ConnectException,
        is java.net.UnknownHostException,
        is java.net.SocketTimeoutException -> "السيرفر مغلق أو غير متاح حالياً — تأكد من تشغيل Edjo على جهازك"
        else -> e.message ?: "خطأ في الاتصال بالسيرفر"
    }

    suspend fun pair(serverUrl: String, code: String, deviceName: String): PairResult = withContext(Dispatchers.IO) {
        try {
            val cleanUrl = serverUrl.trim().trimEnd('/')
            val body = JSONObject().put("code", code.trim()).put("deviceName", deviceName).toString()
            val req = Request.Builder().url("$cleanUrl/companion/pair").post(body.toRequestBody(JSON_MEDIA)).build()
            http.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (res.isSuccessful && json?.optBoolean("ok") == true) {
                    PairResult(
                        ok = true,
                        deviceToken = json.optString("deviceToken"),
                        agentName = json.optString("agentName", "Edjo")
                    )
                } else {
                    PairResult(ok = false, error = json?.optString("error")?.ifBlank { null } ?: "HTTP ${res.code}")
                }
            }
        } catch (e: Exception) {
            PairResult(ok = false, error = friendlyNetworkError(e))
        }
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
                val arr = json.optJSONArray("events")
                val items = if (arr != null) (0 until arr.length()).map { Prefs.parseItem(arr.getJSONObject(it)) } else emptyList()
                StatusSnapshot(activeVoice, items)
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchVoices(serverUrl: String, token: String): Pair<String, List<GroqVoiceOption>> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/companion/voices")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext ("abdullah" to DEFAULT_VOICES)
                val json = JSONObject(res.body?.string().orEmpty())
                val active = json.optString("activeVoice", "abdullah")
                val arr = json.optJSONArray("voices")
                val list = if (arr != null) {
                    (0 until arr.length()).map { i ->
                        val o = arr.getJSONObject(i)
                        GroqVoiceOption(o.optString("id"), o.optString("nameAr"), o.optString("gender"), o.optString("sampleText"))
                    }
                } else DEFAULT_VOICES
                active to list
            }
        } catch (_: Exception) {
            "abdullah" to DEFAULT_VOICES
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
        actionLabel: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().put("eventId", eventId).put("action", action)
            if (snoozeMinutes != null) payload.put("snoozeMinutes", snoozeMinutes)
            if (!actionId.isNullOrBlank()) payload.put("actionId", actionId)
            if (!actionLabel.isNullOrBlank()) payload.put("actionLabel", actionLabel)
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

    suspend fun sendVoiceFile(serverUrl: String, token: String, audioFile: File, voice: String = "abdullah"): VoiceTurnResult =
        withContext(Dispatchers.IO) {
            try {
                val b64 = Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
                val payload = JSONObject()
                    .put("audioBase64", b64)
                    .put("mimeType", "audio/mp4")
                    .put("voice", voice)
                    .toString()
                val req = Request.Builder()
                    .url("${serverUrl.trimEnd('/')}/companion/voice")
                    .addHeader("Authorization", "Bearer $token")
                    .post(payload.toRequestBody(JSON_MEDIA))
                    .build()
                http.newCall(req).execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    val json = runCatching { JSONObject(raw) }.getOrNull()
                    if (res.isSuccessful && json?.optBoolean("ok") == true) {
                        val audioB64 = json.optString("audioBase64")
                        VoiceTurnResult(
                            ok = true,
                            transcript = json.optString("transcript"),
                            replyText = json.optString("replyText"),
                            endCall = json.optBoolean("endCall", false),
                            audioBytes = if (audioB64.isNotBlank()) Base64.decode(audioB64, Base64.DEFAULT) else null
                        )
                    } else {
                        VoiceTurnResult(ok = false, error = json?.optString("error")?.ifBlank { null } ?: "HTTP ${res.code}")
                    }
                }
            } catch (e: Exception) {
                VoiceTurnResult(ok = false, error = friendlyNetworkError(e))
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
                http.newCall(req).execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    val json = runCatching { JSONObject(raw) }.getOrNull()
                    if (res.isSuccessful && json?.optBoolean("ok") == true) {
                        val audioB64 = json.optString("audioBase64")
                        VoiceTurnResult(
                            ok = true,
                            transcript = text,
                            replyText = json.optString("replyText"),
                            endCall = json.optBoolean("endCall", false),
                            audioBytes = if (audioB64.isNotBlank()) Base64.decode(audioB64, Base64.DEFAULT) else null
                        )
                    } else {
                        VoiceTurnResult(ok = false, error = json?.optString("error")?.ifBlank { null } ?: "HTTP ${res.code}")
                    }
                }
            } catch (e: Exception) {
                VoiceTurnResult(ok = false, error = friendlyNetworkError(e))
            }
        }
}
