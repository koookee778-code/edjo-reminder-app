package com.edjo.reminder

import android.app.NotificationManager
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * One place that records an answer to an Edjo event and sends it to the agent,
 * so the notification, the floating card and the PIN screen all behave the same.
 */
object EventAck {
    fun send(
        ctx: Context,
        eventId: String,
        action: String,
        actionId: String? = null,
        actionLabel: String? = null,
        snoozeMinutes: Int? = null,
        note: String? = null
    ) {
        if (eventId.isBlank()) return
        val label = actionLabel ?: actionId ?: action
        val updated = Prefs.loadEvents(ctx).map { if (it.id == eventId) it.copy(status = label) else it }
        Prefs.saveEvents(ctx, updated)
        Prefs.setLastAck(ctx, "$eventId|$action|${actionId.orEmpty()}|$label")
        if (!note.isNullOrBlank()) Prefs.setLastNote(ctx, eventId, note)
        if (actionId == "approve" && !Prefs.hasPin(ctx)) {
            // He confirmed a payment with no PIN: suggest one next time he opens the app.
            Prefs.setPinSuggestionPending(ctx, true)
        }
        StreamStatus.eventsVersion.value++

        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(eventId.hashCode())
        }

        val token = Prefs.deviceToken(ctx)
        if (token.isBlank() || eventId == "local_test" || eventId.startsWith("test_")) return
        CoroutineScope(Dispatchers.IO).launch {
            val url = ApiClient.activeUrl(ctx)
            if (url.isNotBlank()) ApiClient.ack(url, token, eventId, action, snoozeMinutes, actionId, actionLabel, note)
        }
    }
}
