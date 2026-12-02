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
data class VoiceTurnResult(val ok: Boolean, val transcript: String = "", val replyText: String = "", val audioBytes: ByteArray? = null, val error: String = "")

object ApiClient {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    val sseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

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
            PairResult(ok = false, error = e.message ?: "خطأ في الاتصال بالسيرفر")
        }
    }

    suspend fun syncStatus(serverUrl: String, token: String): List<ReminderItem>? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("${serverUrl.trimEnd('/')}/companion/status")
                .addHeader("Authorization", "Bearer $token")
                .get()
                .build()
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val json = JSONObject(res.body?.string().orEmpty())
                val arr = json.optJSONArray("events") ?: return@withContext emptyList()
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    ReminderItem(
                        id = o.optString("id"),
                        kind = o.optString("kind", "reminder"),
                        title = o.optString("title"),
                        body = o.optString("body"),
                        openingLine = o.optString("openingLine"),
                        snoozeMinutes = o.optInt("snoozeMinutes", 10),
                        createdAt = o.optString("createdAt"),
                        status = o.optString("status", "pending")
                    )
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun ack(serverUrl: String, token: String, eventId: String, action: String, snoozeMinutes: Int? = null): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject().put("eventId", eventId).put("action", action)
                if (snoozeMinutes != null) payload.put("snoozeMinutes", snoozeMinutes)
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

    suspend fun synthesizeTts(serverUrl: String, token: String, text: String, voice: String = "male"): ByteArray? =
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

    suspend fun sendVoiceFile(serverUrl: String, token: String, audioFile: File, voice: String = "male"): VoiceTurnResult =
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
                            audioBytes = if (audioB64.isNotBlank()) Base64.decode(audioB64, Base64.DEFAULT) else null
                        )
                    } else {
                        VoiceTurnResult(ok = false, error = json?.optString("error")?.ifBlank { null } ?: "HTTP ${res.code}")
                    }
                }
            } catch (e: Exception) {
                VoiceTurnResult(ok = false, error = e.message ?: "فشل إرسال الصوت")
            }
        }

    suspend fun sendTextCommand(serverUrl: String, token: String, text: String, voice: String = "male"): VoiceTurnResult =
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
                            audioBytes = if (audioB64.isNotBlank()) Base64.decode(audioB64, Base64.DEFAULT) else null
                        )
                    } else {
                        VoiceTurnResult(ok = false, error = json?.optString("error")?.ifBlank { null } ?: "HTTP ${res.code}")
                    }
                }
            } catch (e: Exception) {
                VoiceTurnResult(ok = false, error = e.message ?: "خطأ في الاتصال")
            }
        }
}
