package com.edjo.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Base64
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import org.json.JSONObject

data class LiveVoiceReply(
    val taskId: String,
    val replyText: String,
    val audioBytes: ByteArray?,
    val endCall: Boolean = false
)

object StreamStatus {
    val connected = MutableStateFlow(false)
    val lastSyncMessage = MutableStateFlow("غير متصل")
    val eventsVersion = MutableStateFlow(0)
    val voiceVersion = MutableStateFlow(0)
    val voiceReplies = MutableSharedFlow<LiveVoiceReply>(extraBufferCapacity = 8)
    @Volatile var callActive: Boolean = false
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
            .setSmallIcon(R.drawable.ic_stat_edjo)
            .setColor(0xFF20FAFD.toInt())
            .setColorized(false)
            .setLargeIcon(android.graphics.BitmapFactory.decodeResource(resources, R.drawable.edjo_face))
            .setContentTitle("إدجو نشط")
            .setContentText("متصل لاستقبال التنبيهات والمكالمات والمنبهات")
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
                val url = ApiClient.resolveBestUrl(this@EdjoStreamService) ?: Prefs.serverUrl(this@EdjoStreamService)
                val token = Prefs.deviceToken(this@EdjoStreamService)
                if (url.isBlank() || token.isBlank()) {
                    StreamStatus.connected.value = false
                    StreamStatus.lastSyncMessage.value = "في انتظار الربط بتوكن التفعيل"
                    delay(4000)
                    continue
                }

                val snap = ApiClient.syncStatus(url, token)
                if (snap != null) {
                    Prefs.updateUrls(this@EdjoStreamService, snap.publicUrl, snap.localUrl)
                    Prefs.setActiveVoice(this@EdjoStreamService, snap.activeVoice)
                    Prefs.saveEvents(this@EdjoStreamService, snap.events)
                    StreamStatus.voiceVersion.value++
                    StreamStatus.eventsVersion.value++
                    snap.events.filter { it.triggerAtMs > 0L && it.status == "pending" }.forEach { ev ->
                        AlarmScheduler.schedule(
                            this@EdjoStreamService,
                            OfflineAlarmItem(ev.id, ev.title, ev.body, ev.triggerAtMs, ev.repeatDaily, ev.mandatory, ev.snoozeMinutes)
                        )
                    }
                    retryDelayMs = 4000L
                }

                val latch = CompletableDeferred<Unit>()
                val req = Request.Builder()
                    .url("${url.trimEnd('/')}/companion/events")
                    .addHeader("Authorization", "Bearer $token")
                    .build()

                val handledPendingIds = mutableSetOf<String>()
                eventSource = EventSources.createFactory(ApiClient.sseClient).newEventSource(
                    req,
                    object : EventSourceListener() {
                        override fun onOpen(eventSource: EventSource, response: Response) {
                            retryDelayMs = 4000L
                            StreamStatus.connected.value = true
                            StreamStatus.lastSyncMessage.value = "متصل لحظياً بسيرفر إدجو"
                        }

                        override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                            val obj = runCatching { JSONObject(data) }.getOrNull()
                            val evId = obj?.optString("id").orEmpty()
                            if (evId.isNotBlank()) handledPendingIds.add(evId)
                            handleServerEvent(type ?: "message", data)
                        }

                        override fun onClosed(eventSource: EventSource) {
                            StreamStatus.connected.value = false
                            StreamStatus.lastSyncMessage.value = "السيرفر مغلق أو غير متاح — إعادة المحاولة..."
                            latch.complete(Unit)
                        }

                        override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                            StreamStatus.connected.value = false
                            StreamStatus.lastSyncMessage.value = "السيرفر مغلق أو غير متاح حالياً"
                            latch.complete(Unit)
                        }
                    }
                )
                // Parallel 4s HTTP pending backup so Cloudflare SSE proxy buffering never delays calls or reminders
                val poller = scope.launch {
                    while (!latch.isCompleted && running) {
                        delay(4000)
                        val pending = ApiClient.fetchPendingEvents(url, token)
                        if (pending.isNotEmpty() && !StreamStatus.connected.value) {
                            StreamStatus.connected.value = true
                            StreamStatus.lastSyncMessage.value = "متصل بسيرفر إدجو"
                        }
                        for (ev in pending.reversed()) {
                            if (handledPendingIds.add(ev.id)) {
                                val t = when (ev.kind) {
                                    "call" -> "incoming_call"
                                    "alarm" -> "schedule_alarm"
                                    "download" -> "download"
                                    else -> "reminder"
                                }
                                handleServerEvent(t, Prefs.toJson(ev).toString())
                            }
                        }
                    }
                }
                latch.await()
                poller.cancel()
                delay(retryDelayMs)
                retryDelayMs = (retryDelayMs * 2).coerceAtMost(20_000L)
            }
        }
    }

    private fun handleServerEvent(type: String, data: String) {
        val json = runCatching { JSONObject(data) }.getOrNull() ?: return
        if (type == "connected") {
            val v = json.optString("activeVoice")
            if (v.isNotBlank()) {
                Prefs.setActiveVoice(this, v)
                StreamStatus.voiceVersion.value++
            }
            return
        }
        if (type == "voice_changed") {
            val v = json.optString("voiceId")
            if (v.isNotBlank()) {
                Prefs.setActiveVoice(this, v)
                StreamStatus.voiceVersion.value++
            }
            return
        }
        if (type == "voice_reply") {
            val taskId = json.optString("taskId")
            val replyText = json.optString("replyText")
            val clipId = json.optString("clipId")
            val b64 = json.optString("audioBase64")
            val endCall = json.optBoolean("endCall", false)
            scope.launch {
                val bytes = when {
                    clipId.isNotBlank() -> {
                        val url = ApiClient.activeUrl(this@EdjoStreamService)
                        val token = Prefs.deviceToken(this@EdjoStreamService)
                        if (url.isNotBlank() && token.isNotBlank()) ApiClient.fetchClipBytes(url, token, clipId) else null
                    }
                    b64.isNotBlank() -> runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                    else -> null
                }
                StreamStatus.voiceReplies.tryEmit(
                    LiveVoiceReply(taskId = taskId, replyText = replyText, audioBytes = bytes, endCall = endCall)
                )
            }
            if (!StreamStatus.callActive && replyText.isNotBlank()) {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val notif = NotificationCompat.Builder(this, CH_REMINDER)
                    .setSmallIcon(R.drawable.ic_stat_edjo)
            .setColor(0xFF20FAFD.toInt())
            .setColorized(false)
            .setLargeIcon(android.graphics.BitmapFactory.decodeResource(resources, R.drawable.edjo_face))
                    .setContentTitle("نتيجة طلبك من إدجو")
                    .setContentText(replyText)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(replyText))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .build()
                nm.notify((System.currentTimeMillis() % 90000).toInt(), notif)
            }
            return
        }

        val item = Prefs.parseItem(json)
        Prefs.addOrUpdateEvent(this, item)
        StreamStatus.eventsVersion.value++

        if (item.triggerAtMs > System.currentTimeMillis()) {
            AlarmScheduler.schedule(
                this,
                OfflineAlarmItem(item.id, item.title, item.body, item.triggerAtMs, item.repeatDaily, item.mandatory, item.snoozeMinutes)
            )
            if (type == "schedule_alarm") return
        }

        if (type == "download" || item.kind == "download") {
            val toComputer = item.target.equals("computer", true)
            DownloadStore.upsert(
                this,
                DownloadRecord(
                    id = item.id,
                    url = item.url,
                    fileName = item.fileName.ifBlank { item.title },
                    target = if (toComputer) DownloadTarget.COMPUTER else DownloadTarget.PHONE,
                    status = if (toComputer) "on_computer" else "queued",
                    startedAtMs = System.currentTimeMillis(),
                    deviceLabel = DeviceInfo.summary()
                )
            )
            StreamStatus.eventsVersion.value++
            if (toComputer) return
            val id = FileDownloader.start(this, item)
            if (id != 0L) {
                Prefs.setLastAck(this, item.id + "|download|" + id + "|بدأ التنزيل")
                StreamStatus.eventsVersion.value++
            } else {
                Prefs.setLastAck(this, item.id + "|download_failed|رابط غير صالح")
            }
            return
        }

        if (type == "incoming_call" || item.kind == "call") {
            launchIncomingCall(item)
        } else {
            if (item.kind == "approval") ApprovalNotifier.show(this, item) else showInteractiveNotification(item)
            val isApproval = item.kind == "approval"
            val canDraw = Settings.canDrawOverlays(this)
            // Approvals show the floating card only when another app is in front;
            // in-app he already has the card and the PIN dialog on screen.
            val showOverlay = canDraw && !(isApproval && AppState.foreground)
            if (!canDraw) {
                Prefs.setOverlayBlockedReason(
                    this,
                    "البطاقة العائمة لم تظهر: فعّل \"العرض فوق التطبيقات\" لـ إدجو من إعدادات أندرويد."
                )
            } else if (showOverlay) {
                Prefs.setOverlayBlockedReason(this, "")
            }
            if (showOverlay) {
                startService(
                    Intent(this, OverlayReminderService::class.java).apply {
                        putExtra("event_id", item.id)
                        putExtra("kind", item.kind)
                        putExtra("title", item.title)
                        putExtra("body", item.body)
                        putExtra("snooze_minutes", item.snoozeMinutes)
                        putExtra("mandatory", item.mandatory)
                        putExtra("amount", item.amount)
                        putExtra("currency", item.currency)
                        putExtra("merchant", item.merchant)
                        putExtra("reason", item.reason)
                        putExtra("expires_at_ms", item.expiresAtMs)
                        putExtra("actions_json", Prefs.toJson(item).optJSONArray("actions")?.toString() ?: "[]")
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
            putExtra("mandatory", item.mandatory)
            putExtra("snooze_minutes", item.snoozeMinutes)
            putExtra("reason", item.body.ifBlank { "مكالمة واردة من إدجو" })
            putExtra("opening_line", item.openingLine.ifBlank { "أهلاً يا ميدو، بفكرك بـ ${item.body}" })
        }
        val fullPending = PendingIntent.getActivity(
            this, item.id.hashCode(), callIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notif = NotificationCompat.Builder(this, CH_CALL)
            .setSmallIcon(R.drawable.ic_stat_edjo)
            .setColor(0xFF20FAFD.toInt())
            .setColorized(false)
            .setLargeIcon(android.graphics.BitmapFactory.decodeResource(resources, R.drawable.edjo_face))
            .setContentTitle(if (item.mandatory) "منبه إجباري من إدجو" else "مكالمة واردة من إدجو")
            .setContentText(item.body.ifBlank { "مكالمة صوتية" })
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(fullPending, true)
            .setAutoCancel(true)
            .build()
        nm.notify(item.id.hashCode(), notif)
        runCatching { startActivity(callIntent) }
    }

    private fun showInteractiveNotification(item: ReminderItem) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openPending = PendingIntent.getActivity(
            this, item.id.hashCode(), Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CH_REMINDER)
            .setSmallIcon(R.drawable.ic_stat_edjo)
            .setColor(0xFF20FAFD.toInt())
            .setColorized(false)
            .setLargeIcon(android.graphics.BitmapFactory.decodeResource(resources, R.drawable.edjo_face))
            .setContentTitle(item.title)
            .setContentText(item.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(item.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
            .setContentIntent(openPending)
            .setAutoCancel(!item.mandatory)
            .setOngoing(item.mandatory)

        if (item.actions.isNotEmpty()) {
            item.actions.take(3).forEachIndexed { idx, act ->
                val actIntent = Intent(this, ActionReceiver::class.java).apply {
                    putExtra("event_id", item.id)
                    putExtra("action_type", "action")
                    putExtra("action_id", act.id)
                    putExtra("action_label", act.label)
                    putExtra("title", item.title)
                    putExtra("body", item.body)
                }
                val pi = PendingIntent.getBroadcast(
                    this,
                    (item.id + act.id + idx).hashCode(),
                    actIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(0, act.label, pi)
            }
        } else {
            val doneIntent = Intent(this, ActionReceiver::class.java).apply {
                putExtra("event_id", item.id)
                putExtra("action_type", "dismissed")
                putExtra("title", item.title)
                putExtra("body", item.body)
                putExtra("mandatory", item.mandatory)
            }
            val snoozeIntent = Intent(this, ActionReceiver::class.java).apply {
                putExtra("event_id", item.id)
                putExtra("action_type", "snoozed")
                putExtra("snooze_minutes", item.snoozeMinutes)
                putExtra("title", item.title)
                putExtra("body", item.body)
                putExtra("mandatory", item.mandatory)
            }
            builder.addAction(
                0,
                if (item.mandatory) "قمت / خلص ✅" else "تم",
                PendingIntent.getBroadcast(this, (item.id + "done").hashCode(), doneIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )
            builder.addAction(
                0,
                "تأجيل ${item.snoozeMinutes}د",
                PendingIntent.getBroadcast(this, (item.id + "snz").hashCode(), snoozeIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )
        }
        nm.notify(item.id.hashCode(), builder.build())
    }

    private fun ensureChannels() {
        // Channels (with sound, vibration and the payment channel) live in ApprovalNotifier.
        ApprovalNotifier.ensureChannels(this)
    }

    override fun onDestroy() {
        running = false
        eventSource?.cancel()
        scope.cancel()
        super.onDestroy()
    }
}
