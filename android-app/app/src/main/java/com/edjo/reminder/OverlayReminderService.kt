package com.edjo.reminder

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
        val snoozeMins = intent?.getIntExtra("snooze_minutes", 10) ?: 10

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        showFloatingGlassBanner(eventId, kind, title, body, snoozeMins)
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
        "medicine" -> "💊 تذكير دواء" to Color.parseColor("#30D158")
        "meeting" -> "📅 ميعاد قادم" to Color.parseColor("#0A84FF")
        "monitor" -> "📡 متابعة مباشرة" to Color.parseColor("#64D2FF")
        "urgent" -> "⚡ تنبيه عاجل" to Color.parseColor("#FF453A")
        else -> "🔔 تذكير Edjo" to Color.parseColor("#5E5CE6")
    }

    private fun showFloatingGlassBanner(eventId: String, kind: String, title: String, body: String, snoozeMins: Int) {
        removeOverlay()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val preset = presetById(Prefs.themeId(this))
        val alphaInt = (Prefs.overlayAlpha(this) * 255).toInt().coerceIn(115, 250)
        val baseRgb = if (preset.isDark) Color.rgb(18, 24, 38) else Color.rgb(245, 248, 255)
        val fillColor = Color.argb(alphaInt, Color.red(baseRgb), Color.green(baseRgb), Color.blue(baseRgb))
        val borderColor = if (preset.isDark) Color.argb(90, 255, 255, 255) else Color.argb(220, 255, 255, 255)
        val primaryTextColor = if (preset.isDark) Color.WHITE else Color.parseColor("#0F172A")
        val secondaryTextColor = if (preset.isDark) Color.parseColor("#D0D8E8") else Color.parseColor("#475569")

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(26).toFloat()
                setColor(fillColor)
                setStroke(dp(1), borderColor)
            }
            elevation = dp(18).toFloat()
        }

        val (badgeText, badgeColor) = kindLabel(kind)
        val badge = TextView(this).apply {
            text = badgeText
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(badgeColor)
        }
        val titleView = TextView(this).apply {
            text = title
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(primaryTextColor)
            setPadding(0, dp(4), 0, dp(2))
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

        val snoozeBtn = TextView(this).apply {
            text = "تأجيل ${snoozeMins}د"
            textSize = 13f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (preset.isDark) Color.WHITE else Color.parseColor("#007AFF"))
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = GradientDrawable().apply {
                cornerRadius = dp(50).toFloat()
                setColor(Color.argb(55, Color.red(badgeColor), Color.green(badgeColor), Color.blue(badgeColor)))
                setStroke(dp(1), Color.argb(120, Color.red(badgeColor), Color.green(badgeColor), Color.blue(badgeColor)))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
            setOnClickListener {
                ackAndClose(eventId, "snoozed", snoozeMins)
            }
        }

        val dismissBtn = TextView(this).apply {
            text = "إغلاق"
            textSize = 13f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setTextColor(primaryTextColor)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = GradientDrawable().apply {
                cornerRadius = dp(50).toFloat()
                setColor(Color.argb(45, 255, 255, 255))
                setStroke(dp(1), borderColor)
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                ackAndClose(eventId, "dismissed", null)
            }
        }

        btnRow.addView(snoozeBtn)
        btnRow.addView(dismissBtn)
        card.addView(badge)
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
            y = dp(42)
        }

        overlayView = card
        wm?.addView(card, params)

        // Auto-hide after 35 seconds if left untouched (notification remains in tray)
        mainHandler.postDelayed({ removeOverlay(); stopSelf() }, 35_000)
    }

    private fun ackAndClose(eventId: String, action: String, snoozeMins: Int?) {
        val url = Prefs.serverUrl(this)
        val token = Prefs.deviceToken(this)
        if (url.isNotBlank() && token.isNotBlank() && eventId != "local_test") {
            CoroutineScope(Dispatchers.IO).launch {
                ApiClient.ack(url, token, eventId, action, snoozeMins)
            }
        }
        val list = Prefs.loadEvents(this).map {
            if (it.id == eventId) it.copy(status = action) else it
        }
        Prefs.saveEvents(this, list)
        removeOverlay()
        stopSelf()
    }

    private fun removeOverlay() {
        mainHandler.removeCallbacksAndMessages(null)
        overlayView?.let { v ->
            runCatching { wm?.removeView(v) }
        }
        overlayView = null
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }
}
