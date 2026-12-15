package com.edjo.reminder

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Opened by the link Edjo sends in the chat (edjo://provider?id=…&name=…&event=…).
 * He pastes the provider's key here and it goes straight to the agent over the paired
 * channel. The key is never written to the phone: no prefs entry, no log line.
 */
class ProviderKeyActivity : FragmentActivity() {
    private var providerId = ""
    private var providerName = ""
    private var providerEventId = ""
    private var input: EditText? = null
    private var status: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data: Uri? = intent?.data
        providerId = data?.getQueryParameter("id").orEmpty()
        providerName = data?.getQueryParameter("name").orEmpty().ifBlank { providerId }
        providerEventId = data?.getQueryParameter("event").orEmpty()
        if (providerId.isBlank() && providerEventId.isBlank()) {
            finish()
            return
        }
        buildUi()
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
            setBackgroundColor(Color.parseColor("#0B1220"))
        }
        root.addView(TextView(this).apply {
            text = if (providerName.isNotBlank()) "مفتاح $providerName" else "مفتاح المزوّد"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "الصق المفتاح هنا. بيتبعت لإدجو على طول، ومش بيتخزن على التليفون."
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(16))
        })

        val field = EditText(this).apply {
            id = R.id.provider_key_input
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            hint = "المفتاح"
            setHintTextColor(Color.parseColor("#64748B"))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#16233B"))
                setStroke(dp(1), Color.parseColor("#334155"))
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        input = field
        root.addView(field)

        val line = TextView(this).apply {
            id = R.id.provider_status
            text = ""
            textSize = 13f
            setTextColor(Color.parseColor("#FF453A"))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        status = line
        root.addView(line)

        root.addView(Button(this).apply {
            id = R.id.provider_save
            text = "احفظ المفتاح"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#16A34A"))
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply {
                topMargin = dp(18)
            }
            setOnClickListener { save() }
        })

        root.addView(Button(this).apply {
            text = "إلغاء"
            textSize = 14f
            setTextColor(Color.parseColor("#CBD5E1"))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.TRANSPARENT)
                setStroke(dp(1), Color.parseColor("#334155"))
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply {
                topMargin = dp(10)
            }
            setOnClickListener { finish() }
        })

        setContentView(root)
    }

    private fun save() {
        val key = input?.text?.toString()?.trim().orEmpty()
        if (key.isBlank()) {
            status?.text = "الصق المفتاح الأول"
            return
        }
        val token = Prefs.deviceToken(this)
        status?.setTextColor(Color.parseColor("#86EFAC"))
        status?.text = "بيبعت…"
        val typed = key
        input?.setText("")
        val eventId = providerEventId.ifBlank { "provider_" + providerId }
        lifecycleScope.launch {
            val url = withContext(Dispatchers.IO) { ApiClient.activeUrl(this@ProviderKeyActivity) }
            if (url.isBlank() || token.isBlank()) {
                status?.setTextColor(Color.parseColor("#FF453A"))
                status?.text = "التطبيق مش مربوط بإدجو — اربط الأول وبعدين ابعت المفتاح"
                return@launch
            }
            val ok = withContext(Dispatchers.IO) {
                ApiClient.ack(url, token, eventId, "provider_key", note = typed)
            }
            if (ok) {
                status?.text = "تم — المفتاح وصل إدجو"
                finish()
            } else {
                status?.setTextColor(Color.parseColor("#FF453A"))
                status?.text = "مش راضي يتبعت — جرّب تاني"
            }
        }
    }
}
