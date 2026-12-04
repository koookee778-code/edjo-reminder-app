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
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray

class OverlayReminderService : Service() {
    private var wm: WindowManager? = null
    private var overlayView: View? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val eventId = intent?.getStringExtra("event_id") ?: "local_test"
        val kind = intent?.getStringExtra("kind") ?: "reminder"
        val title = intent?.getStringExtra("title") ?: "تذكير من Edjo"
        val body = intent?.getStringExtra("body") ?: ""
        val snoozeMins = intent?.getIntExtra("snooze_minutes", 5) ?: 5
        val mandatory = intent?.getBooleanExtra("mandatory", false) ?: false
        val actionsJson = intent?.getStringExtra("actions_json") ?: "[]"

        val actions = mutableListOf<ActionChoice>()
        runCatching {
            val arr = JSONArray(actionsJson)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                actions.add(ActionChoice(o.optString("id"), o.optString("label")))
            }
        }

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        showTruecallerFloatingBanner(eventId, kind, title, body, snoozeMins, mandatory, actions)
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

    private fun kindLabel(kind: String): Pair<String, Int> = when (kind) {
        "medicine" -> "💊 تذكير الدواء • Edjo" to Color.parseColor("#1ED760")
        "meeting" -> "📅 موعد قادم • Edjo" to Color.parseColor("#0087FF")
        "monitor" -> "📡 متابعة مباشرة • Edjo" to Color.parseColor("#38BDF8")
        "ask" -> "💬 سؤال تفاعلي من Edjo" to Color.parseColor("#F59E0B")
        "urgent", "alarm" -> "🔔 تنبيه هام • Edjo" to Color.parseColor("#FF3B30")
        else -> "✨ تذكير Edjo" to Color.parseColor("#0087FF")
    }

    private fun showTruecallerFloatingBanner(
        eventId: String,
        kind: String,
        title: String,
        body: String,
        snoozeMins: Int,
        mandatory: Boolean,
        actions: List<ActionChoice>
    ) {
        removeOverlay()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val preset = presetById(Prefs.themeId(this))
        val alphaInt = (Prefs.overlayAlpha(this) * 255).toInt().coerceIn(145, 252)
        val baseRgb = if (preset.isDark) Color.rgb(12, 23, 44) else Color.rgb(250, 252, 255)
        val fillColor = Color.argb(alphaInt, Color.red(baseRgb), Color.green(baseRgb), Color.blue(baseRgb))
        val (badgeText, badgeColor) = kindLabel(kind)
        val borderColor = if (preset.isDark) Color.argb(120, Color.red(badgeColor), Color.green(badgeColor), Color.blue(badgeColor)) else Color.parseColor("#CBD5E1")
        val primaryTextColor = if (preset.isDark) Color.WHITE else Color.parseColor("#0F172A")
        val secondaryTextColor = if (preset.isDark) Color.parseColor("#CBD5E1") else Color.parseColor("#475569")

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(fillColor)
                setStroke(dp(1), borderColor)
            }
            elevation = dp(20).toFloat()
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
            setOnClickListener { removeOverlay(); stopSelf() }
        }
        headerRow.addView(badge)
        headerRow.addView(closeX)

        val titleView = TextView(this).apply {
            text = title
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(primaryTextColor)
            setPadding(0, dp(4), 0, dp(3))
        }
        val bodyView = TextView(this).apply {
            text = body
            textSize = 14f
            setTextColor(secondaryTextColor)
            setPadding(0, 0, 0, dp(12))
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        fun makeActionPill(label: String, accentHex: Int, filled: Boolean, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setTypeface(null, Typeface.BOLD)
                setTextColor(if (filled) Color.WHITE else primaryTextColor)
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
        }

        if (actions.isNotEmpty()) {
            actions.forEachIndexed { idx, act ->
                btnRow.addView(
                    makeActionPill(act.label, badgeColor, idx == 0) {
                        ackAndClose(eventId, "action", null, act.id, act.label, title, body, mandatory)
                    }
                )
            }
        } else {
            val doneLabel = if (mandatory) "قمت / خلص ✅" else "تم"
            btnRow.addView(
                makeActionPill(doneLabel, Color.parseColor("#16A34A"), true) {
                    ackAndClose(eventId, "dismissed", null, null, null, title, body, mandatory)
                }
            )
            btnRow.addView(
                makeActionPill("تأجيل ${snoozeMins}د", badgeColor, false) {
                    ackAndClose(eventId, "snoozed", snoozeMins, null, null, title, body, mandatory)
                }
            )
        }

        card.addView(headerRow)
        card.addView(titleView)
        if (body.isNotBlank()) card.addView(bodyView)
        card.addView(btnRow)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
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
        wm?.addView(card, params)

        if (!mandatory) {
            mainHandler.postDelayed({ removeOverlay(); stopSelf() }, 40_000)
        }
    }

    private fun ackAndClose(
        eventId: String,
        action: String,
        snoozeMins: Int?,
        actionId: String?,
        actionLabel: String?,
        title: String,
        body: String,
        mandatory: Boolean
    ) {
        // Confirming a payment with a PIN set goes through the PIN screen first.
        if (actionId == "approve" && Prefs.hasPin(this)) {
            startActivity(Intent(this, PinGateActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("event_id", eventId)
                putExtra("action_id", actionId)
                putExtra("action_label", actionLabel)
            })
            removeOverlay()
            stopSelf()
            return
        }

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(eventId.hashCode())
        if (action == "snoozed" && snoozeMins != null) {
            AlarmScheduler.snoozeNow(this, eventId, title, body, snoozeMins, mandatory)
        }
        val token = Prefs.deviceToken(this)
        if (token.isNotBlank() && eventId != "local_test") {
            CoroutineScope(Dispatchers.IO).launch {
                val url = ApiClient.activeUrl(this@OverlayReminderService)
                if (url.isNotBlank()) ApiClient.ack(url, token, eventId, action, snoozeMins, actionId, actionLabel)
            }
        }
        val list = Prefs.loadEvents(this).map {
            if (it.id == eventId) it.copy(status = if (action == "action") (actionLabel ?: actionId ?: "تم") else action) else it
        }
        Prefs.saveEvents(this, list)
        StreamStatus.eventsVersion.value++
        removeOverlay()
        stopSelf()
    }

    private fun removeOverlay() {
        mainHandler.removeCallbacksAndMessages(null)
        overlayView?.let { v -> runCatching { wm?.removeView(v) } }
        overlayView = null
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }
}
