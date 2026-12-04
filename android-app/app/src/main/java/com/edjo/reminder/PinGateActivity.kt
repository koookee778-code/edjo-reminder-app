package com.edjo.reminder

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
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

/**
 * PIN gate shown before an Edjo payment approval is confirmed.
 * Opened from the notification action (or the in-app list) when a PIN is set.
 */
class PinGateActivity : Activity() {
    private var attempts = 0
    private lateinit var input: EditText
    private lateinit var errorView: TextView
    private var eventId: String = ""
    private var actionId: String = "approve"
    private var actionLabel: String = "تأكيد الدفع"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        eventId = intent?.getStringExtra("event_id").orEmpty()
        actionId = intent?.getStringExtra("action_id").orEmpty().ifBlank { "approve" }
        actionLabel = intent?.getStringExtra("action_label").orEmpty().ifBlank { "تأكيد الدفع" }
        val amountText = intent?.getStringExtra("amount_text").orEmpty()
        val merchant = intent?.getStringExtra("merchant").orEmpty()

        if (!Prefs.hasPin(this)) {
            // No PIN configured: confirming needs no extra step.
            finishWithAck()
            return
        }
        buildUi(amountText, merchant)
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    private fun buildUi(amountText: String, merchant: String) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
            setBackgroundColor(Color.parseColor("#0B1220"))
        }

        root.addView(TextView(this).apply {
            text = "تأكيد الدفع"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        })

        if (amountText.isNotBlank() || merchant.isNotBlank()) {
            root.addView(TextView(this).apply {
                text = listOf(merchant, amountText).filter { it.isNotBlank() }.joinToString(" — ")
                textSize = 15f
                setTextColor(Color.parseColor("#93C5FD"))
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(4))
            })
        }

        root.addView(TextView(this).apply {
            text = "أدخل رمز التأكيد (PIN) للمتابعة"
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(16))
        })

        input = EditText(this).apply {
            id = R.id.pin_input
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            hint = "••••"
            setHintTextColor(Color.parseColor("#64748B"))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#16233B"))
                setStroke(dp(1), Color.parseColor("#334155"))
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        root.addView(input)

        errorView = TextView(this).apply {
            id = R.id.pin_error
            text = ""
            textSize = 13f
            setTextColor(Color.parseColor("#FF453A"))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        root.addView(errorView)

        root.addView(Button(this).apply {
            id = R.id.pin_confirm
            text = actionLabel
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
            setOnClickListener { submit() }
        })

        root.addView(Button(this).apply {
            id = R.id.pin_cancel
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

    private fun submit() {
        val pin = input.text?.toString().orEmpty()
        if (Prefs.verifyPin(this, pin)) {
            finishWithAck()
            return
        }
        attempts++
        input.setText("")
        errorView.text = "رمز غير صحيح — محاولة $attempts من 5"
        if (attempts >= 5) {
            finish()
        }
    }

    private fun finishWithAck() {
        EventAck.send(this, eventId, "action", actionId, actionLabel, null)
        setResult(RESULT_OK)
        finish()
    }
}
