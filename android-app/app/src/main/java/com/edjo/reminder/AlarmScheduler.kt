package com.edjo.reminder

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import androidx.core.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object AlarmScheduler {
    fun schedule(ctx: Context, item: OfflineAlarmItem) {
        Prefs.saveOfflineAlarm(ctx, alarm = item)
        var targetMs = item.triggerAtMs
        val now = System.currentTimeMillis()
        if (targetMs <= now && item.repeatDaily) {
            while (targetMs <= now) targetMs += 24L * 60L * 60L * 1000L
        }
        if (targetMs <= now) return

        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(ctx, AlarmReceiver::class.java).apply {
            putExtra("alarm_id", item.id)
            putExtra("title", item.title)
            putExtra("body", item.body)
            putExtra("mandatory", item.mandatory)
            putExtra("repeat_daily", item.repeatDaily)
            putExtra("snooze_minutes", item.snoozeMinutes)
        }
        val pi = PendingIntent.getBroadcast(
            ctx,
            item.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (canExact) {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(targetMs, pi), pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, targetMs, pi)
        }
    }

    fun snoozeNow(ctx: Context, id: String, title: String, body: String, snoozeMinutes: Int, mandatory: Boolean) {
        val nextMs = System.currentTimeMillis() + snoozeMinutes.coerceAtLeast(1) * 60_000L
        schedule(
            ctx,
            OfflineAlarmItem(
                id = id,
                title = title,
                body = body,
                triggerAtMs = nextMs,
                repeatDaily = false,
                mandatory = mandatory,
                snoozeMinutes = snoozeMinutes
            )
        )
    }

    fun restoreAll(ctx: Context) {
        Prefs.loadOfflineAlarms(ctx).forEach { schedule(ctx, it) }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("alarm_id") ?: "alarm_${System.currentTimeMillis()}"
        val title = intent.getStringExtra("title") ?: "إدجو"
        val body = intent.getStringExtra("body") ?: "حان الموعد المحدد الآن"
        val mandatory = intent.getBooleanExtra("mandatory", true)
        val repeatDaily = intent.getBooleanExtra("repeat_daily", false)
        val snoozeMins = intent.getIntExtra("snooze_minutes", 5)

        if (repeatDaily) {
            AlarmScheduler.schedule(
                context,
                OfflineAlarmItem(
                    id = id,
                    title = title,
                    body = body,
                    triggerAtMs = System.currentTimeMillis() + 24L * 60L * 60L * 1000L,
                    repeatDaily = true,
                    mandatory = mandatory,
                    snoozeMinutes = snoozeMins
                )
            )
        }

        // The sound starts here, on its own, so it rings even if the screen never opens.
        val ring = Intent(context, RingingService::class.java).apply {
            putExtra("alarm_id", id)
            putExtra("title", title)
            putExtra("body", body)
            putExtra("snooze_minutes", snoozeMins)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(ring)
            else context.startService(ring)
        }

        val callIntent = Intent(context, CallActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("event_id", id)
            putExtra("incoming", true)
            putExtra("mandatory", mandatory)
            putExtra("snooze_minutes", snoozeMins)
            putExtra("reason", "$title — $body")
            putExtra("opening_line", "أهلاً يا ميدو، حان الآن موعد $title. $body")
        }
        runCatching { context.startActivity(callIntent) }
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val eventId = intent.getStringExtra("event_id") ?: return
        val actionType = intent.getStringExtra("action_type") ?: "action"
        val actionId = intent.getStringExtra("action_id") ?: ""
        val actionLabel = intent.getStringExtra("action_label") ?: ""
        val snoozeMins = intent.getIntExtra("snooze_minutes", 5)
        val title = intent.getStringExtra("title") ?: "إدجو"
        val body = intent.getStringExtra("body") ?: ""
        val mandatory = intent.getBooleanExtra("mandatory", false)

        // Free-text direction typed into the notification: send it, then show it on the card.
        if (actionType == "note") {
            val text = RemoteInput.getResultsFromIntent(intent)
                ?.getCharSequence(ApprovalNotifier.REPLY_KEY)?.toString()?.trim().orEmpty()
            if (text.isNotBlank()) {
                EventAck.send(context, eventId, "note", note = text)
                Prefs.loadEvents(context).firstOrNull { it.id == eventId }?.let { item ->
                    runCatching { ApprovalNotifier.show(context, item, text) }
                }
            }
            return
        }

        // Confirming a payment goes through the fingerprint / PIN screen first when either is set up.
        if (actionId == "approve" && (Prefs.hasPin(context) || Biometrics.available(context))) {
            val gate = Intent(context, PinGateActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("event_id", eventId)
                putExtra("action_id", actionId)
                putExtra("action_label", actionLabel)
                putExtra("title", title)
                putExtra("body", body)
            }
            runCatching { context.startActivity(gate) }
            return
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(eventId.hashCode())

        if (actionType == "snoozed") {
            AlarmScheduler.snoozeNow(context, eventId, title, body, snoozeMins, mandatory)
        }

        val pending = goAsync()
        val token = Prefs.deviceToken(context)
        CoroutineScope(Dispatchers.IO).launch {
            val url = ApiClient.activeUrl(context)
            if (url.isNotBlank() && token.isNotBlank()) {
                ApiClient.ack(
                    url,
                    token,
                    eventId,
                    actionType,
                    if (actionType == "snoozed") snoozeMins else null,
                    actionId.ifBlank { null },
                    actionLabel.ifBlank { null }
                )
            }
            val list = Prefs.loadEvents(context).map {
                if (it.id == eventId) it.copy(status = if (actionType == "action") actionLabel.ifBlank { actionId } else actionType) else it
            }
            Prefs.saveEvents(context, list)
            StreamStatus.eventsVersion.value++
            pending.finish()
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            AlarmScheduler.restoreAll(context)
            if (Prefs.isPaired(context)) {
                val svc = Intent(context, EdjoStreamService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(svc)
                else context.startService(svc)
            }
        }
    }
}
