package com.edjo.reminder

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Floating card pinned on top of other apps.
 *
 * For payment approvals it carries the amount, the merchant, the two answers
 * ("تأكيد الدفع ✅" / "تأكيد عدم الدفع ❌") and, when a PIN is set, the PIN field
 * inside the same window — no separate PIN screen.
 */
class OverlayReminderService : Service() {
    private var wm: WindowManager? = null
    private var overlayView: View? = null
    private lateinit var card: LinearLayout
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var pinInput: EditText
    private lateinit var pinError: TextView
    private var pinRowShown = false
    private var pinAttempts = 0
    private val mainHandler = Handler(Looper.getMainLooper())

    private var eventId = "local_test"
    private var eventKind = "reminder"
    private var eventTitle = "تذكير من إدجو"
    private var eventBody = ""
    private var eventSnooze = 5
    private var eventMandatory = false
    private var amountText = ""
    private var currencyText = ""
    private var merchantText = ""
    private var reasonText = ""
    private var expiresAtMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        eventId = intent?.getStringExtra("event_id") ?: "local_test"
        eventKind = intent?.getStringExtra("kind") ?: "reminder"
        eventTitle = intent?.getStringExtra("title") ?: "تذكير من إدجو"
        eventBody = intent?.getStringExtra("body") ?: ""
        eventSnooze = intent?.getIntExtra("snooze_minutes", 5) ?: 5
        eventMandatory = intent?.getBooleanExtra("mandatory", false) ?: false
        amountText = intent?.getStringExtra("amount") ?: ""
        currencyText = intent?.getStringExtra("currency") ?: ""
        merchantText = intent?.getStringExtra("merchant") ?: ""
        reasonText = intent?.getStringExtra("reason") ?: ""
        expiresAtMs = intent?.getLongExtra("expires_at_ms", 0L) ?: 0L
        val actionsJson = intent?.getStringExtra("actions_json") ?: "[]"

        val actions = mutableListOf<ActionChoice>()
        runCatching {
            val arr = JSONArray(actionsJson)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                actions.add(ActionChoice(o.optString("id"), o.optString("label")))
            }
        }

        Log.i(TAG, "onStartCommand event=$eventId kind=$eventKind canDraw=" + Settings.canDrawOverlays(this))
        if (!Settings.canDrawOverlays(this)) {
            Prefs.setOverlayBlockedReason(
                this,
                "البطاقة العائمة لم تظهر: فعّل \"العرض فوق التطبيقات\" لـ إدجو من إعدادات أندرويد."
            )
            stopSelf()
            return START_NOT_STICKY
        }

        Prefs.setOverlayBlockedReason(this, "")
        showFloatingCard(actions)
        if (Prefs.gentleToneEnabled(this)) {
            GentleAudio.playGentleChime()
        }
        return START_NOT_STICKY
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        v.toFloat(),
        resources.displayMetrics
    ).toInt()

    private fun isApproval(): Boolean = eventKind == "approval"

    private fun isExpired(): Boolean = expiresAtMs > 0 && expiresAtMs <= System.currentTimeMillis()

    private fun kindLabel(kind: String): Pair<String, Int> = when (kind) {
        "approval" -> "💳 طلب دفع • إدجو" to Color.parseColor("#16A34A")
        "medicine" -> "💊 تذكير الدواء • إدجو" to Color.parseColor("#1ED760")
        "meeting" -> "📅 موعد قادم • إدجو" to Color.parseColor("#0087FF")
        "monitor" -> "📡 متابعة مباشرة • إدجو" to Color.parseColor("#38BDF8")
        "ask" -> "💬 سؤال تفاعلي من إدجو" to Color.parseColor("#F59E0B")
        "urgent", "alarm" -> "🔔 تنبيه هام • إدجو" to Color.parseColor("#FF3B30")
        else -> "✨ تذكير إدجو" to Color.parseColor("#0087FF")
    }

    private fun moneyLine(): String {
        if (amountText.isBlank()) return ""
        val cur = currencyText.ifBlank { "EGP" }
        return "$amountText $cur"
    }

    private fun expiryLine(): String {
        if (expiresAtMs <= 0) return ""
        if (isExpired()) return "انتهت صلاحية الطلب"
        val fmt = SimpleDateFormat("HH:mm", Locale("ar", "EG"))
        return "ينتهي في: " + fmt.format(Date(expiresAtMs))
    }

    private fun showFloatingCard(actions: List<ActionChoice>) {
        removeOverlay()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val preset = presetById(Prefs.themeId(this))
        val alphaInt = (Prefs.overlayAlpha(this) * 255).toInt().coerceIn(145, 252)
        val baseRgb = if (preset.isDark) Color.rgb(12, 23, 44) else Color.rgb(250, 252, 255)
        val fillColor = Color.argb(alphaInt, Color.red(baseRgb), Color.green(baseRgb), Color.blue(baseRgb))
        val (badgeText, badgeColor) = kindLabel(eventKind)
        val borderColor = if (preset.isDark) Color.argb(120, Color.red(badgeColor), Color.green(badgeColor), Color.blue(badgeColor)) else Color.parseColor("#CBD5E1")
        val primaryTextColor = if (preset.isDark) Color.WHITE else Color.parseColor("#0F172A")
        val secondaryTextColor = if (preset.isDark) Color.parseColor("#CBD5E1") else Color.parseColor("#475569")

        card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(fillColor)
                setStroke(dp(1), borderColor)
            }
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val badge = TextView(this).apply {
            text = badgeText
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(badgeColor)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeX = TextView(this).apply {
            text = "✕"
            textSize = 15f
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setTextColor(secondaryTextColor)
            setOnClickListener { finishCard() }
        }
        headerRow.addView(badge)
        headerRow.addView(closeX)

        val titleView = TextView(this).apply {
            text = if (isApproval() && isExpired()) "انتهت صلاحية طلب الدفع" else eventTitle
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(primaryTextColor)
            setPadding(0, dp(4), 0, dp(3))
        }
        card.addView(headerRow)
        card.addView(titleView)

        if (isApproval()) {
            val money = moneyLine()
            if (money.isNotBlank()) {
                card.addView(TextView(this).apply {
                    text = money
                    textSize = 22f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(badgeColor)
                    setPadding(0, dp(2), 0, dp(4))
                })
            }
            if (merchantText.isNotBlank()) {
                card.addView(TextView(this).apply {
                    text = "المتجر: " + merchantText
                    textSize = 14f
                    setTextColor(primaryTextColor)
                })
            }
            if (reasonText.isNotBlank()) {
                card.addView(TextView(this).apply {
                    text = "السبب: " + reasonText
                    textSize = 13f
                    setTextColor(secondaryTextColor)
                })
            }
            val expiry = expiryLine()
            if (expiry.isNotBlank()) {
                card.addView(TextView(this).apply {
                    text = expiry
                    textSize = 13f
                    setTextColor(secondaryTextColor)
                    setPadding(0, dp(2), 0, dp(8))
                })
            }
        } else if (eventBody.isNotBlank()) {
            card.addView(TextView(this).apply {
                text = eventBody
                textSize = 14f
                setTextColor(secondaryTextColor)
                setPadding(0, 0, 0, dp(12))
            })
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }

        if (isApproval()) {
            if (!isExpired()) {
                btnRow.addView(
                    makeActionPill("تأكيد الدفع ✅", Color.parseColor("#16A34A"), true, primaryTextColor) {
                        if (Prefs.hasPin(this)) showInlinePin(primaryTextColor, secondaryTextColor) else approveNow()
                    }
                )
                btnRow.addView(
                    makeActionPill("تأكيد عدم الدفع ❌", Color.parseColor("#EF4444"), false, primaryTextColor) {
                        declineNow()
                    }
                )
            }
        } else if (actions.isNotEmpty()) {
            actions.forEachIndexed { idx, act ->
                btnRow.addView(
                    makeActionPill(act.label, badgeColor, idx == 0, primaryTextColor) {
                        ackAndClose(act.id, act.label)
                    }
                )
            }
        } else {
            val doneLabel = if (eventMandatory) "قمت / خلص ✅" else "تم"
            btnRow.addView(
                makeActionPill(doneLabel, Color.parseColor("#16A34A"), true, primaryTextColor) {
                    ackAndClose(null, null)
                }
            )
            btnRow.addView(
                makeActionPill("تأجيل ${eventSnooze}د", badgeColor, false, primaryTextColor) {
                    snoozeAndClose()
                }
            )
        }

        if (btnRow.childCount > 0) card.addView(btnRow)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        params = WindowManager.LayoutParams(
            resources.displayMetrics.widthPixels - dp(24),
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(40)
        }

        overlayView = card
        try {
            wm?.addView(card, params)
            Log.i(TAG, "card added to window manager")
            card.post {
                Log.i(TAG, "card measured " + card.width + "x" + card.height + " shown=" + card.isShown)
            }
            mainHandler.postDelayed({
                Log.i(TAG, "card after 2s " + card.width + "x" + card.height + " shown=" + card.isShown +
                    " parent=" + (card.parent != null))
            }, 2000)
        } catch (t: Throwable) {
            Log.e(TAG, "addView failed: " + t, t)
            Prefs.setOverlayBlockedReason(this, "البطاقة العائمة لم تظهر: " + (t.message ?: "خطأ في العرض"))
        }

        scheduleAutoDismiss()
    }

    private fun makeActionPill(
        label: String,
        accentHex: Int,
        filled: Boolean,
        textColor: Int,
        onClick: () -> Unit
    ): TextView = TextView(this).apply {
        text = label
        textSize = 13f
        gravity = Gravity.CENTER
        setTypeface(null, Typeface.BOLD)
        setTextColor(if (filled) Color.WHITE else textColor)
        setPadding(dp(12), dp(9), dp(12), dp(9))
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            if (filled) {
                setColor(accentHex)
            } else {
                setColor(Color.argb(45, Color.red(accentHex), Color.green(accentHex), Color.blue(accentHex)))
                setStroke(dp(1), Color.argb(140, Color.red(accentHex), Color.green(accentHex), Color.blue(accentHex)))
            }
        }
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(6)
        }
        setOnClickListener { onClick() }
    }

    /** The PIN is typed inside this same window: the card becomes focusable only now. */
    private fun showInlinePin(primaryTextColor: Int, secondaryTextColor: Int) {
        if (pinRowShown) {
            pinInput.requestFocus()
            showKeyboard()
            return
        }
        pinRowShown = true

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        row.addView(TextView(this).apply {
            text = "أدخل رمز التأكيد (PIN) للمتابعة"
            textSize = 13f
            setTextColor(secondaryTextColor)
            setPadding(0, 0, 0, dp(6))
        })
        pinInput = EditText(this).apply {
            id = R.id.overlay_pin_input
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(primaryTextColor)
            hint = "••••"
            setHintTextColor(Color.parseColor("#64748B"))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(60, 148, 163, 184))
                setStroke(dp(1), Color.parseColor("#334155"))
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        row.addView(pinInput)

        pinError = TextView(this).apply {
            id = R.id.overlay_pin_error
            text = ""
            textSize = 13f
            setTextColor(Color.parseColor("#FF453A"))
            setPadding(0, dp(6), 0, 0)
        }
        row.addView(pinError)

        val confirmRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        confirmRow.addView(
            makeActionPill("تأكيد الدفع ✅", Color.parseColor("#16A34A"), true, primaryTextColor) { submitPin() }
        )
        confirmRow.addView(
            makeActionPill("إلغاء", Color.parseColor("#64748B"), false, primaryTextColor) {
                pinInput.setText("")
                pinError.text = ""
                collapseKeyboard()
            }
        )
        row.addView(confirmRow)
        card.addView(row)

        makeWindowFocusable()
        pinInput.requestFocus()
        showKeyboard()
    }

    private fun makeWindowFocusable() {
        val view = overlayView ?: return
        params.flags = (params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()) or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
        runCatching { wm?.updateViewLayout(view, params) }
    }

    private fun showKeyboard() {
        mainHandler.postDelayed({
            runCatching {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(pinInput, InputMethodManager.SHOW_IMPLICIT)
            }
        }, 150)
    }

    private fun collapseKeyboard() {
        runCatching {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(pinInput.windowToken, 0)
        }
    }

    private fun submitPin() {
        val pin = pinInput.text?.toString().orEmpty()
        if (Prefs.verifyPin(this, pin)) {
            approveNow()
            return
        }
        pinAttempts++
        pinInput.setText("")
        pinError.text = "رمز غير صحيح — محاولة $pinAttempts من 5"
        if (pinAttempts >= 5) finishCard()
    }

    private fun approveNow() {
        EventAck.send(this, eventId, "action", "approve", "تأكيد الدفع", null)
        finishCard()
    }

    private fun declineNow() {
        EventAck.send(this, eventId, "action", "decline", "تأكيد عدم الدفع", null)
        finishCard()
    }

    private fun ackAndClose(actionId: String?, actionLabel: String?) {
        EventAck.send(this, eventId, "action", actionId, actionLabel, null)
        finishCard()
    }

    private fun snoozeAndClose() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(eventId.hashCode())
        AlarmScheduler.snoozeNow(this, eventId, eventTitle, eventBody, eventSnooze, eventMandatory)
        val token = Prefs.deviceToken(this)
        if (token.isNotBlank() && eventId != "local_test") {
            CoroutineScope(Dispatchers.IO).launch {
                val url = ApiClient.activeUrl(this@OverlayReminderService)
                if (url.isNotBlank()) ApiClient.ack(url, token, eventId, "snoozed", eventSnooze, null, null)
            }
        }
        val list = Prefs.loadEvents(this).map {
            if (it.id == eventId) it.copy(status = "snoozed") else it
        }
        Prefs.saveEvents(this, list)
        StreamStatus.eventsVersion.value++
        finishCard()
    }

    private fun scheduleAutoDismiss() {
        val delay = when {
            isApproval() && expiresAtMs > System.currentTimeMillis() ->
                (expiresAtMs - System.currentTimeMillis()).coerceAtMost(15 * 60_000L)
            isApproval() && isExpired() -> 10_000L
            isApproval() -> 120_000L
            eventMandatory -> return
            else -> 40_000L
        }
        mainHandler.postDelayed({ finishCard() }, delay)
    }

    private fun finishCard() {
        removeOverlay()
        stopSelf()
    }

    private fun removeOverlay() {
        mainHandler.removeCallbacksAndMessages(null)
        overlayView?.let { v -> runCatching { wm?.removeView(v) } }
        overlayView = null
        pinRowShown = false
        pinAttempts = 0
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "EdjoOverlay"

        /** Used by the in-app "test overlay" button and by CI. */
        fun showTestApproval(ctx: Context) {
            val intent = Intent(ctx, OverlayReminderService::class.java).apply {
                putExtra("event_id", "test_overlay")
                putExtra("kind", "approval")
                putExtra("title", "تأكيد دفع • إدجو")
                putExtra("body", "طلب تجريبي للنافذة العائمة")
                putExtra("amount", "150.00")
                putExtra("currency", "EGP")
                putExtra("merchant", "متجر تجريبي (اختبار)")
                putExtra("reason", "تجربة النافذة العائمة")
                putExtra("expires_at_ms", System.currentTimeMillis() + 5 * 60_000L)
            }
            ctx.startService(intent)
        }
    }
}
