package com.edjo.reminder

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ActionChoice(val id: String, val label: String)

data class ReminderItem(
    val id: String,
    val kind: String,
    val title: String,
    val body: String,
    val openingLine: String = "",
    val snoozeMinutes: Int = 5,
    val mandatory: Boolean = false,
    val amount: String = "",
    val currency: String = "",
    val merchant: String = "",
    val reason: String = "",
    val expiresAtMs: Long = 0L,
    val triggerAtMs: Long = 0L,
    val repeatDaily: Boolean = false,
    val actions: List<ActionChoice> = emptyList(),
    /** For a download request: where the file lives and what to call it. */
    val url: String = "",
    val fileName: String = "",
    /** For downloads: "phone" (default) or "computer". */
    val target: String = "phone",
    val createdAt: String = "",
    val status: String = "pending"
)

data class OfflineAlarmItem(
    val id: String,
    val title: String,
    val body: String,
    val triggerAtMs: Long,
    val repeatDaily: Boolean,
    val mandatory: Boolean,
    val snoozeMinutes: Int
)

object Prefs {
    private const val FILE = "edjo_reminder_prefs"

    internal fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun serverUrl(ctx: Context): String = sp(ctx).getString("server_url", "") ?: ""
    fun localUrl(ctx: Context): String = sp(ctx).getString("local_url", "") ?: ""
    fun deviceToken(ctx: Context): String = sp(ctx).getString("device_token", "") ?: ""
    fun agentName(ctx: Context): String = sp(ctx).getString("agent_name", "إدجو") ?: "إدجو"
    fun themeId(ctx: Context): String = sp(ctx).getString("theme_id", "midnight") ?: "midnight"
    fun overlayAlpha(ctx: Context): Float = sp(ctx).getFloat("overlay_alpha", 0.90f)
    fun gentleToneEnabled(ctx: Context): Boolean = sp(ctx).getBoolean("gentle_tone", true)
    fun activeVoice(ctx: Context): String = sp(ctx).getString("active_voice", "abdullah") ?: "abdullah"
    fun permissionsGatePassed(ctx: Context): Boolean = sp(ctx).getBoolean("perms_gate_passed", false)
    fun liveCallAutoVad(ctx: Context): Boolean = sp(ctx).getBoolean("live_call_vad", true)

    // ---- payment approval security ----
    fun hasPin(ctx: Context): Boolean =
        sp(ctx).getString("pin_salt", "").orEmpty().isNotBlank() && sp(ctx).getString("pin_hash", "").orEmpty().isNotBlank()

    /** Stores a hashed PIN, or removes it when pin is null/blank. The PIN itself is never saved. */
    fun setPin(ctx: Context, pin: String?) {
        val e = sp(ctx).edit()
        if (pin.isNullOrBlank()) {
            e.remove("pin_salt").remove("pin_hash")
        } else {
            val salt = PinHash.newSalt()
            e.putString("pin_salt", salt).putString("pin_hash", PinHash.hash(pin, salt))
        }
        e.apply()
    }

    fun verifyPin(ctx: Context, pin: String): Boolean {
        val salt = sp(ctx).getString("pin_salt", "").orEmpty()
        val hash = sp(ctx).getString("pin_hash", "").orEmpty()
        return PinHash.verify(pin, salt, hash)
    }

    fun paymentSoundEnabled(ctx: Context): Boolean = sp(ctx).getBoolean("payment_sound", true)

    /** The alarm sound he picked; the phone's own default alarm until he changes it. */
    fun alarmSoundUri(ctx: Context): String {
        val saved = sp(ctx).getString("alarm_sound_uri", "").orEmpty()
        if (saved.isNotBlank()) return saved
        val def = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
            ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
        return def?.toString().orEmpty()
    }

    fun setAlarmSoundUri(ctx: Context, uri: String) =
        sp(ctx).edit().putString("alarm_sound_uri", uri).apply()
    fun setPaymentSoundEnabled(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("payment_sound", on).apply()

    /** True after a payment was confirmed without a PIN, until he sets one or says later. */
    fun pinSuggestionPending(ctx: Context): Boolean = sp(ctx).getBoolean("pin_suggestion_pending", false)
    fun setPinSuggestionPending(ctx: Context, on: Boolean) =
        sp(ctx).edit().putBoolean("pin_suggestion_pending", on).apply()

    /** Last answer the app recorded, used by tests and by the settings screen. */
    fun lastAck(ctx: Context): String = sp(ctx).getString("last_ack", "").orEmpty()

    fun overlayBlockedReason(ctx: Context): String = sp(ctx).getString("overlay_blocked", "").orEmpty()

    fun setOverlayBlockedReason(ctx: Context, reason: String) =
        sp(ctx).edit().putString("overlay_blocked", reason).apply()
    fun setLastAck(ctx: Context, value: String) = sp(ctx).edit().putString("last_ack", value).apply()

    /** Last free-text direction he typed into a notification, kept so the card and the list can show it. */
    fun setLastNote(ctx: Context, eventId: String, note: String) =
        sp(ctx).edit().putString("last_note_" + eventId, note).apply()

    fun lastNote(ctx: Context, eventId: String): String =
        sp(ctx).getString("last_note_" + eventId, "").orEmpty()

    fun isPaired(ctx: Context): Boolean = (serverUrl(ctx).isNotBlank() || localUrl(ctx).isNotBlank()) && deviceToken(ctx).isNotBlank()

    fun savePairing(ctx: Context, url: String, token: String, agent: String, local: String = "") {
        sp(ctx).edit()
            .putString("server_url", url.trim().trimEnd('/'))
            .putString("local_url", local.trim().trimEnd('/'))
            .putString("device_token", token.trim())
            .putString("agent_name", agent.ifBlank { "إدجو" })
            .apply()
    }

    fun updateUrls(ctx: Context, publicUrl: String?, local: String?) {
        val e = sp(ctx).edit()
        if (!publicUrl.isNullOrBlank()) e.putString("server_url", publicUrl.trim().trimEnd('/'))
        if (!local.isNullOrBlank()) e.putString("local_url", local.trim().trimEnd('/'))
        e.apply()
    }

    fun clearPairing(ctx: Context) {
        sp(ctx).edit().remove("device_token").apply()
    }

    fun setThemeId(ctx: Context, id: String) = sp(ctx).edit().putString("theme_id", id).apply()
    fun setOverlayAlpha(ctx: Context, alpha: Float) = sp(ctx).edit().putFloat("overlay_alpha", alpha.coerceIn(0.55f, 0.98f)).apply()
    fun setGentleToneEnabled(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("gentle_tone", on).apply()
    fun setActiveVoice(ctx: Context, v: String) = sp(ctx).edit().putString("active_voice", v.ifBlank { "abdullah" }).apply()
    fun setPermissionsGatePassed(ctx: Context, ok: Boolean) = sp(ctx).edit().putBoolean("perms_gate_passed", ok).apply()
    fun setLiveCallAutoVad(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("live_call_vad", on).apply()

    fun parseItem(o: JSONObject): ReminderItem {
        val actionsArr = o.optJSONArray("actions")
        val actions = if (actionsArr != null) {
            (0 until actionsArr.length()).mapNotNull { idx ->
                val a = actionsArr.optJSONObject(idx) ?: return@mapNotNull null
                ActionChoice(a.optString("id"), a.optString("label"))
            }
        } else emptyList()
        return ReminderItem(
            id = o.optString("id"),
            kind = o.optString("kind", "reminder"),
            title = o.optString("title", "إدجو"),
            body = o.optString("body", ""),
            openingLine = o.optString("openingLine", ""),
            snoozeMinutes = o.optInt("snoozeMinutes", 5),
            mandatory = o.optBoolean("mandatory", false),
            amount = o.optString("amount", ""),
            currency = o.optString("currency", ""),
            merchant = o.optString("merchant", ""),
            reason = o.optString("reason", ""),
            expiresAtMs = o.optLong("expiresAtMs", 0L),
            triggerAtMs = o.optLong("triggerAtMs", 0L),
            repeatDaily = o.optBoolean("repeatDaily", false),
            actions = actions,
            url = o.optString("url", ""),
            fileName = o.optString("fileName", ""),
            target = o.optString("target", "phone"),
            createdAt = o.optString("createdAt", ""),
            status = o.optString("status", "pending")
        )
    }

    fun toJson(it: ReminderItem): JSONObject = JSONObject().apply {
        put("id", it.id)
        put("kind", it.kind)
        put("title", it.title)
        put("body", it.body)
        put("openingLine", it.openingLine)
        put("snoozeMinutes", it.snoozeMinutes)
        put("mandatory", it.mandatory)
        put("amount", it.amount)
        put("currency", it.currency)
        put("merchant", it.merchant)
        put("reason", it.reason)
        put("expiresAtMs", it.expiresAtMs)
        put("triggerAtMs", it.triggerAtMs)
        put("repeatDaily", it.repeatDaily)
        put("createdAt", it.createdAt)
        put("status", it.status)
        put("actions", JSONArray().apply {
            it.actions.forEach { a -> put(JSONObject().put("id", a.id).put("label", a.label)) }
        })
    }

    fun saveEvents(ctx: Context, items: List<ReminderItem>) {
        val arr = JSONArray()
        items.take(40).forEach { arr.put(toJson(it)) }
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
            (0 until arr.length()).map { parseItem(arr.getJSONObject(it)) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveOfflineAlarm(ctx: Context, alarm: OfflineAlarmItem) {
        val cur = loadOfflineAlarms(ctx).filterNot { it.id == alarm.id }.toMutableList()
        cur.add(0, alarm)
        val arr = JSONArray()
        cur.take(25).forEach { a ->
            arr.put(JSONObject().apply {
                put("id", a.id)
                put("title", a.title)
                put("body", a.body)
                put("triggerAtMs", a.triggerAtMs)
                put("repeatDaily", a.repeatDaily)
                put("mandatory", a.mandatory)
                put("snoozeMinutes", a.snoozeMinutes)
            })
        }
        sp(ctx).edit().putString("offline_alarms_json", arr.toString()).apply()
    }

    fun removeOfflineAlarm(ctx: Context, id: String) {
        val cur = loadOfflineAlarms(ctx).filterNot { it.id == id }
        val arr = JSONArray()
        cur.forEach { a ->
            arr.put(JSONObject().apply {
                put("id", a.id)
                put("title", a.title)
                put("body", a.body)
                put("triggerAtMs", a.triggerAtMs)
                put("repeatDaily", a.repeatDaily)
                put("mandatory", a.mandatory)
                put("snoozeMinutes", a.snoozeMinutes)
            })
        }
        sp(ctx).edit().putString("offline_alarms_json", arr.toString()).apply()
    }

    fun loadOfflineAlarms(ctx: Context): List<OfflineAlarmItem> {
        val raw = sp(ctx).getString("offline_alarms_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                OfflineAlarmItem(
                    id = o.optString("id"),
                    title = o.optString("title"),
                    body = o.optString("body"),
                    triggerAtMs = o.optLong("triggerAtMs"),
                    repeatDaily = o.optBoolean("repeatDaily", false),
                    mandatory = o.optBoolean("mandatory", true),
                    snoozeMinutes = o.optInt("snoozeMinutes", 5)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
