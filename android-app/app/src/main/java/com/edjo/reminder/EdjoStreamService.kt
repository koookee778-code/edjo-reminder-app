package com.edjo.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import org.json.JSONObject

object StreamStatus {
    val connected = MutableStateFlow(false)
    val lastSyncMessage = MutableStateFlow("غير متصل")
    val eventsVersion = MutableStateFlow(0)
}

class EdjoStreamService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var eventSource: EventSource? = null
    private var running = false

    companion object {
        const val CH_SERVICE = "edjo_bg_service"
        const val CH_REMINDER = "edjo_reminders"
        const val CH_CALL = "edjo_calls"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CH_SERVICE)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("تذكير Edjo متصل")
            .setContentText("جاهز لاستقبال التذكيرات والمكالمات من إدجو")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
        startForeground(101, notif)

        if (!running) {
            running = true
            connectLoop()
        }
        return START_STICKY
    }

    private fun connectLoop() {
        scope.launch {
            var retryDelayMs = 4000L
            while (running) {
                val url = Prefs.serverUrl(this@EdjoStreamService)
                val token = Prefs.deviceToken(this@EdjoStreamService)
                if (url.isBlank() || token.isBlank()) {
                    StreamStatus.connected.value = false
                    StreamStatus.lastSyncMessage.value = "في انتظار الربط بتوكن التفعيل"
                    delay(4000)
                    continue
                }

                val synced = ApiClient.syncStatus(url, token)
                if (synced != null) {
                    Prefs.saveEvents(this@EdjoStreamService, synced)
                    StreamStatus.eventsVersion.value++
                    retryDelayMs = 4000L
                }

                val latch = kotlinx.coroutines.CompletableDeferred<Unit>()
                val req = Request.Builder()
                    .url("${url.trimEnd('/')}/companion/events")
                    .addHeader("Authorization", "Bearer $token")
                    .build()

                eventSource = EventSources.createFactory(ApiClient.sseClient).newEventSource(
                    req,
                    object : EventSourceListener() {
                        override fun onOpen(eventSource: EventSource, response: Response) {
                            retryDelayMs = 4000L
                            StreamStatus.connected.value = true
                            StreamStatus.lastSyncMessage.value = "متصل لحظياً بسيرفر Edjo"
                        }

                        override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                            handleServerEvent(type ?: "message", data)
                        }

                        override fun onClosed(eventSource: EventSource) {
                            StreamStatus.connected.value = false
                            StreamStatus.lastSyncMessage.value = "السيرفر مغلق أو غير متاح — جاري المحاولة..."
                            latch.complete(Unit)
                        }

                        override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                            StreamStatus.connected.value = false
                            StreamStatus.lastSyncMessage.value = "السيرفر مغلق أو غير متاح حالياً"
                            latch.complete(Unit)
                        }
                    }
                )
                latch.await()
                delay(retryDelayMs)
                retryDelayMs = (retryDelayMs * 2).coerceAtMost(20_000L)
            }
        }
    }

    private fun handleServerEvent(type: String, data: String) {
        if (type == "connected") return
        val json = runCatching { JSONObject(data) }.getOrNull() ?: return
        val item = ReminderItem(
            id = json.optString("id"),
            kind = json.optString("kind", "reminder"),
            title = json.optString("title", "تذكير Edjo"),
            body = json.optString("body", ""),
            openingLine = json.optString("openingLine", ""),
            snoozeMinutes = json.optInt("snoozeMinutes", 10),
            createdAt = json.optString("createdAt", ""),
            status = json.optString("status", "pending")
        )
        Prefs.addOrUpdateEvent(this, item)
        StreamStatus.eventsVersion.value++

        if (type == "incoming_call" || item.kind == "call") {
            launchIncomingCall(item)
        } else {
            showReminderNotification(item)
            if (Settings.canDrawOverlays(this)) {
                startService(
                    Intent(this, OverlayReminderService::class.java).apply {
                        putExtra("event_id", item.id)
                        putExtra("kind", item.kind)
                        putExtra("title", item.title)
                        putExtra("body", item.body)
                        putExtra("snooze_minutes", item.snoozeMinutes)
                    }
                )
            }
        }
    }

    private fun launchIncomingCall(item: ReminderItem) {
        val callIntent = Intent(this, CallActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("event_id", item.id)
            putExtra("incoming", true)
            putExtra("reason", item.body.ifBlank { "مكالمة واردة من Edjo" })
            putExtra("opening_line", item.openingLine.ifBlank { "أهلاً يا ميدو، بفكرك بـ ${item.body}" })
        }
        val fullPending = PendingIntent.getActivity(
            this, item.id.hashCode(), callIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notif = NotificationCompat.Builder(this, CH_CALL)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("مكالمة من Edjo")
            .setContentText(item.body.ifBlank { "مكالمة صوتية" })
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(fullPending, true)
            .setAutoCancel(true)
            .build()
        nm.notify(item.id.hashCode(), notif)
        runCatching { startActivity(callIntent) }
    }

    private fun showReminderNotification(item: ReminderItem) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openPending = PendingIntent.getActivity(
            this, item.id.hashCode(), Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CH_REMINDER)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(item.title)
            .setContentText(item.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(item.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPending)
            .setAutoCancel(true)
            .build()
        nm.notify(item.id.hashCode(), notif)
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH_SERVICE, "اتصال Edjo بالخلفية", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_REMINDER, "تذكيرات Edjo", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_CALL, "مكالمات Edjo", NotificationManager.IMPORTANCE_HIGH))
    }

    override fun onDestroy() {
        running = false
        eventSource?.cancel()
        scope.cancel()
        super.onDestroy()
    }
}
