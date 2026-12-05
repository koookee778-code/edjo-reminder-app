package com.edjo.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Payment / approval notifications: sound, two actions (confirm, decline),
 * optional PIN gate before the confirm is sent.
 */
object ApprovalNotifier {
    const val CH_PAYMENT = "edjo_payments"
    const val CH_PAYMENT_SILENT = "edjo_payments_silent"
    const val CH_REMINDER = "edjo_reminders"
    const val CH_CALL = "edjo_calls"

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        nm.createNotificationChannel(
            NotificationChannel(EdjoStreamService.CH_SERVICE, "اتصال إدجو بالخلفية", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_REMINDER, "تذكيرات وأسئلة إدجو التفاعلية", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(soundUri, attrs)
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_PAYMENT, "تأكيد الدفعات من إدجو", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "طلبات تأكيد الدفع من إدجو — صوت وأزرار تأكيد أو رفض"
                setSound(soundUri, attrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 250, 150, 250)
                enableLights(true)
                lightColor = 0xFF16A34A.toInt()
                setShowBadge(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_PAYMENT_SILENT, "تأكيد الدفعات (بدون صوت)", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "نفس إشعارات الدفع لكن بدون صوت — يُستخدم عند إيقاف الصوت من الإعدادات"
                setSound(null, null)
                enableVibration(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_CALL, "مكالمات ومنبهات إدجو", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(soundUri, attrs)
                enableVibration(true)
            }
        )
    }

    fun amountLine(item: ReminderItem): String {
        if (item.amount.isBlank()) return ""
        val cur = item.currency.ifBlank { "EGP" }
        return item.amount + " " + cur
    }

    private fun expiryText(ms: Long): String =
        SimpleDateFormat("HH:mm", Locale("ar", "EG")).format(Date(ms))

    private fun openApp(ctx: Context, item: ReminderItem): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
        return PendingIntent.getActivity(
            ctx, item.id.hashCode(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun approvePending(ctx: Context, item: ReminderItem): PendingIntent {
        return if (Prefs.hasPin(ctx)) {
            val i = Intent(ctx, PinGateActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("event_id", item.id)
                putExtra("action_id", "approve")
                putExtra("action_label", "تأكيد الدفع")
                putExtra("title", item.title)
                putExtra("body", item.body)
                putExtra("amount_text", amountLine(item))
                putExtra("merchant", item.merchant)
            }
            PendingIntent.getActivity(
                ctx, (item.id + "pin").hashCode(), i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            val i = Intent(ctx, ActionReceiver::class.java).apply {
                putExtra("event_id", item.id)
                putExtra("action_type", "action")
                putExtra("action_id", "approve")
                putExtra("action_label", "تأكيد الدفع")
                putExtra("title", item.title)
                putExtra("body", item.body)
            }
            PendingIntent.getBroadcast(
                ctx, (item.id + "appr").hashCode(), i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    private fun declinePending(ctx: Context, item: ReminderItem): PendingIntent {
        val i = Intent(ctx, ActionReceiver::class.java).apply {
            putExtra("event_id", item.id)
            putExtra("action_type", "action")
            putExtra("action_id", "decline")
            putExtra("action_label", "تأكيد عدم الدفع")
            putExtra("title", item.title)
            putExtra("body", item.body)
        }
        return PendingIntent.getBroadcast(
            ctx, (item.id + "decl").hashCode(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun show(ctx: Context, item: ReminderItem) {
        ensureChannels(ctx)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val now = System.currentTimeMillis()
        val expired = item.expiresAtMs > 0 && item.expiresAtMs <= now
        val amount = amountLine(item)

        val lines = mutableListOf<String>()
        if (item.merchant.isNotBlank()) lines.add("المتجر: " + item.merchant)
        if (amount.isNotBlank()) lines.add("المبلغ: " + amount)
        if (item.reason.isNotBlank()) lines.add("السبب: " + item.reason)
        if (item.body.isNotBlank() && item.body != item.reason) lines.add(item.body)
        if (item.expiresAtMs > 0) {
            lines.add(if (expired) "انتهت صلاحية الطلب" else "ينتهي في: " + expiryText(item.expiresAtMs))
        }
        if (!android.provider.Settings.canDrawOverlays(ctx)) {
            lines.add("تنبيه: البطاقة العائمة غير مفعّلة — فعّل «العرض فوق التطبيقات» لـ إدجو من الإعدادات.")
        }
        val big = lines.joinToString("\n")

        val title = if (expired) "انتهت صلاحية طلب الدفع • إدجو"
        else item.title.ifBlank { "تأكيد دفع • إدجو" }

        val channel = if (Prefs.paymentSoundEnabled(ctx)) CH_PAYMENT else CH_PAYMENT_SILENT
        val builder = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_payment)
            .setContentTitle(title)
            .setContentText(if (amount.isNotBlank()) amount + (if (item.merchant.isNotBlank()) " — " + item.merchant else "") else big)
            .setStyle(NotificationCompat.BigTextStyle().bigText(big.ifBlank { item.body }))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openApp(ctx, item))
            .setAutoCancel(false)
            .setWhen(now)
            .setShowWhen(true)

        if (channel == CH_PAYMENT) {
            builder.setDefaults(NotificationCompat.DEFAULT_ALL)
            builder.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
            builder.setVibrate(longArrayOf(0, 250, 150, 250))
        }
        if (item.expiresAtMs > now) {
            builder.setTimeoutAfter(item.expiresAtMs - now)
        }
        if (!expired) {
            builder.addAction(0, "تأكيد الدفع ✅", approvePending(ctx, item))
            builder.addAction(0, "تأكيد عدم الدفع ❌", declinePending(ctx, item))
        }
        nm.notify(item.id.hashCode(), builder.build())
    }

    /** Sample approval used by the in-app "test payment notification" button and by CI. */
    fun showTest(ctx: Context) {
        val item = ReminderItem(
            id = "test_payment_" + (System.currentTimeMillis() / 1000),
            kind = "approval",
            title = "تأكيد دفع • إدجو",
            body = "طلب تجريبي من إعدادات التطبيق — جرّب الصوت والأزرار ورمز التأكيد.",
            amount = "150.00",
            currency = "EGP",
            merchant = "متجر تجريبي (اختبار)",
            reason = "تجربة إشعار الدفع من داخل التطبيق",
            expiresAtMs = System.currentTimeMillis() + 10 * 60_000L,
            actions = listOf(
                ActionChoice("approve", "تأكيد الدفع"),
                ActionChoice("decline", "تأكيد عدم الدفع")
            )
        )
        Prefs.addOrUpdateEvent(ctx, item)
        StreamStatus.eventsVersion.value++
        show(ctx, item)
    }
}
