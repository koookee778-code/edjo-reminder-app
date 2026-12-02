package com.edjo.reminder

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ReminderItem(
    val id: String,
    val kind: String,
    val title: String,
    val body: String,
    val openingLine: String = "",
    val snoozeMinutes: Int = 10,
    val createdAt: String = "",
    val status: String = "pending"
)

object Prefs {
    private const val FILE = "edjo_reminder_prefs"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun serverUrl(ctx: Context): String = sp(ctx).getString("server_url", "") ?: ""
    fun deviceToken(ctx: Context): String = sp(ctx).getString("device_token", "") ?: ""
    fun agentName(ctx: Context): String = sp(ctx).getString("agent_name", "Edjo") ?: "Edjo"
    fun themeId(ctx: Context): String = sp(ctx).getString("theme_id", "obsidian") ?: "obsidian"
    fun overlayAlpha(ctx: Context): Float = sp(ctx).getFloat("overlay_alpha", 0.86f)
    fun gentleToneEnabled(ctx: Context): Boolean = sp(ctx).getBoolean("gentle_tone", true)
    fun voiceGender(ctx: Context): String = sp(ctx).getString("voice_gender", "male") ?: "male"

    fun isPaired(ctx: Context): Boolean = serverUrl(ctx).isNotBlank() && deviceToken(ctx).isNotBlank()

    fun savePairing(ctx: Context, url: String, token: String, agent: String) {
        sp(ctx).edit()
            .putString("server_url", url.trim().trimEnd('/'))
            .putString("device_token", token.trim())
            .putString("agent_name", agent.ifBlank { "Edjo" })
            .apply()
    }

    fun clearPairing(ctx: Context) {
        sp(ctx).edit().remove("device_token").apply()
    }

    fun setThemeId(ctx: Context, id: String) = sp(ctx).edit().putString("theme_id", id).apply()
    fun setOverlayAlpha(ctx: Context, alpha: Float) = sp(ctx).edit().putFloat("overlay_alpha", alpha.coerceIn(0.45f, 0.98f)).apply()
    fun setGentleToneEnabled(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("gentle_tone", on).apply()
    fun setVoiceGender(ctx: Context, v: String) = sp(ctx).edit().putString("voice_gender", v).apply()

    fun saveEvents(ctx: Context, items: List<ReminderItem>) {
        val arr = JSONArray()
        items.take(40).forEach {
            arr.put(JSONObject().apply {
                put("id", it.id)
                put("kind", it.kind)
                put("title", it.title)
                put("body", it.body)
                put("openingLine", it.openingLine)
                put("snoozeMinutes", it.snoozeMinutes)
                put("createdAt", it.createdAt)
                put("status", it.status)
            })
        }
        sp(ctx).edit().putString("events_json", arr.toString()).apply()
    }

    fun addOrUpdateEvent(ctx: Context, item: ReminderItem) {
        val cur = loadEvents(ctx).toMutableList()
        val idx = cur.indexOfFirst { it.id == item.id }
        if (idx >= 0) cur[idx] = item else cur.add(0, item)
        saveEvents(ctx, cur)
    }

    fun loadEvents(ctx: Context): List<ReminderItem> {
        val raw = sp(ctx).getString("events_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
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
        } catch (_: Exception) {
            emptyList()
        }
    }
}
