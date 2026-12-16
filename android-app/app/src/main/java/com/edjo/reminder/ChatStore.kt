package com.edjo.reminder

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One line of the one conversation he has with Edjo, whichever channel carried it. */
data class ChatMessage(
    val id: String,
    val ts: Long,
    val role: String,      // "user" or "edjo"
    val channel: String,   // "app" or "whatsapp"
    val text: String,
    val pending: Boolean = false,
    val attachments: List<ChatAttachment> = emptyList()
)

data class ChatSyncResult(val ok: Boolean, val message: String = "", val added: Int = 0)

/**
 * The conversation lives on the agent's server; this keeps a cache so the chat opens
 * instantly and still shows history when the phone is offline. Nothing here is the
 * source of truth: a sync replaces the cache with what the server says.
 */
object ChatStore {
    private const val KEY = "chat_cache_json"

    fun cached(ctx: Context): List<ChatMessage> {
        val raw = Prefs.sp(ctx).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                ChatMessage(
                    id = o.optString("id"),
                    ts = o.optLong("ts"),
                    role = o.optString("role", "edjo"),
                    channel = o.optString("channel", "app"),
                    text = o.optString("text"),
                    pending = o.optBoolean("pending", false),
                    attachments = ChatAttachment.list(o.optJSONArray("attachments"))
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveCache(ctx: Context, messages: List<ChatMessage>) {
        val arr = JSONArray()
        messages.forEach { m ->
            arr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("ts", m.ts)
                    .put("role", m.role)
                    .put("channel", m.channel)
                    .put("text", m.text)
                    .put("pending", m.pending)
                    .put("attachments", ChatAttachment.array(m.attachments))
            )
        }
        Prefs.sp(ctx).edit().putString(KEY, arr.toString()).apply()
    }

    /** Newest last, one copy per id, server copy wins over the local pending one. */
    fun merge(existing: List<ChatMessage>, incoming: List<ChatMessage>): List<ChatMessage> {
        val byId = LinkedHashMap<String, ChatMessage>()
        existing.forEach { byId[it.id] = it }
        incoming.forEach { byId[it.id] = it }
        return byId.values.sortedBy { it.ts }
    }

    fun addLocal(ctx: Context, message: ChatMessage): List<ChatMessage> {
        val merged = merge(cached(ctx), listOf(message))
        saveCache(ctx, merged)
        return merged
    }

    suspend fun sync(ctx: Context): ChatSyncResult {
        val url = ApiClient.activeUrl(ctx)
        val token = Prefs.deviceToken(ctx)
        if (url.isBlank() || token.isBlank()) {
            return ChatSyncResult(false, "التطبيق مش مربوط بإدجو، الشات بيوريك المحفوظ بس")
        }
        val page = ApiClient.fetchChat(url, token)
        if (!page.ok) {
            return ChatSyncResult(false, "مش قادر أجيب المحادثة من إدجو دلوقتي — دي آخر نسخة محفوظة")
        }
        val before = cached(ctx).size
        val merged = merge(cached(ctx), page.messages)
        saveCache(ctx, merged)
        return ChatSyncResult(true, "", merged.size - before)
    }

    /** Shows the message immediately, then hands it to the server. */
    suspend fun send(ctx: Context, text: String): ChatSyncResult {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return ChatSyncResult(false, "")
        val localId = "local_" + System.currentTimeMillis()
        addLocal(
            ctx,
            ChatMessage(localId, System.currentTimeMillis(), "user", "app", trimmed, pending = true)
        )
        val url = ApiClient.activeUrl(ctx)
        val token = Prefs.deviceToken(ctx)
        if (url.isBlank() || token.isBlank()) {
            return ChatSyncResult(false, "مش مربوط بإدجو — الرسالة محفوظة على التليفون ولسه ما اتبعتتش")
        }
        val sent = ApiClient.sendChat(url, token, trimmed, localId)
            ?: return ChatSyncResult(false, "الرسالة ما وصلتش إدجو — جرّب تاني")
        val withoutLocal = cached(ctx).filterNot { it.id == localId }
        saveCache(ctx, merge(withoutLocal, listOf(sent)))
        return ChatSyncResult(true, "")
    }
}
