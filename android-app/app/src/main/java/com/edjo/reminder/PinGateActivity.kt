package com.edjo.reminder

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
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Gate shown before an Edjo payment is confirmed.
 *
 * Fingerprint first when the phone has one enrolled; the typed code is the fallback,
 * and when neither is set up the confirmation goes through without an extra step.
 * Opened from a notification action or from the in-app list.
 */
class PinGateActivity : FragmentActivity() {
    private var attempts = 0
    private var input: EditText? = null
    private var errorView: TextView? = null
    private var eventId: String = ""
    private var actionId: String = "approve"
    private var actionLabel: String = "تأكيد الدفع"
    private var amountText: String = ""
    private var merchant: String = ""
    private var prompt: BiometricPrompt? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        eventId = intent?.getStringExtra("event_id").orEmpty()
        actionId = intent?.getStringExtra("action_id").orEmpty().ifBlank { "approve" }
        actionLabel = intent?.getStringExtra("action_label").orEmpty().ifBlank { "تأكيد الدفع" }
        amountText = intent?.getStringExtra("amount_text").orEmpty()
        merchant = intent?.getStringExtra("merchant").orEmpty()

        when {
            Biometrics.available(this) -> {
                buildBiometricUi()
                askFingerprint()
            }
            Prefs.hasPin(this) -> buildPinUi()
            // Nothing to check against: confirming needs no extra step.
            else -> finishWithAck()
        }
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics
    ).toInt()

    private fun subtitleText(): String =
        listOf(merchant, amountText).filter { it.isNotBlank() }.joinToString(" — ")

    private fun rootLayout(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(24), dp(48), dp(24), dp(24))
        setBackgroundColor(Color.parseColor("#0B1220"))
    }

    private fun header(root: LinearLayout, title: String, hint: String) {
        root.addView(TextView(this).apply {
            text = title
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        })
        if (subtitleText().isNotBlank()) {
            root.addView(TextView(this).apply {
                text = subtitleText()
                textSize = 15f
                setTextColor(Color.parseColor("#93C5FD"))
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(4))
            })
        }
        root.addView(TextView(this).apply {
            text = hint
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(16))
        })
    }

    private fun outlineButton(label: String, id: Int, onClick: () -> Unit): Button = Button(this).apply {
        text = label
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
        setOnClickListener { onClick() }
        if (id != 0) this.id = id
    }

    // ---------- fingerprint ----------

    private fun buildBiometricUi() {
        val root = rootLayout()
        header(root, actionLabel, "أكّد ببصمتك — أو استخدم رمز التطبيق")

        root.addView(TextView(this).apply {
            text = "👆"
            textSize = 56f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        })

        root.addView(TextView(this).apply {
            id = R.id.pin_bio_status
            text = "المس مستشعر البصمة"
            textSize = 15f
            setTextColor(Color.parseColor("#86EFAC"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10))
        })

        root.addView(Button(this).apply {
            text = "أعد المحاولة"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#16A34A"))
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply {
                topMargin = dp(12)
            }
            setOnClickListener { askFingerprint() }
        })

        if (Prefs.hasPin(this)) {
            root.addView(outlineButton("استخدم رمز التطبيق", R.id.pin_use_code) { buildPinUi() })
        }
        root.addView(outlineButton("إلغاء", R.id.pin_cancel) { finish() })

        setContentView(root)
    }

    private fun askFingerprint() {
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                finishWithAck()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                // Cancelled, or he chose the typed code instead.
                if (Prefs.hasPin(this@PinGateActivity)) buildPinUi() else finish()
            }

            override fun onAuthenticationFailed() {
                // Finger not recognised: Android keeps the prompt open for another try.
                runCatching {
                    findViewById<TextView>(R.id.pin_bio_status)?.text = "مش متطابقة — جرّب تاني"
                }
            }
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("تأكيد الدفع ببصمتك")
            .setSubtitle(subtitleText().ifBlank { actionLabel })
            .setNegativeButtonText("استخدم رمز التطبيق")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .setConfirmationRequired(false)
            .build()

        val built = runCatching {
            BiometricPrompt(this, ContextCompat.getMainExecutor(this), callback)
        }.getOrNull()
        if (built == null) {
            // The prompt itself could not start: never leave him stuck, use the typed code.
            if (Prefs.hasPin(this)) buildPinUi() else finish()
            return
        }
        prompt = built
        runCatching { built.authenticate(info) }
            .onFailure { if (Prefs.hasPin(this)) buildPinUi() else finish() }
    }

    // ---------- typed code ----------

    private fun buildPinUi() {
        runCatching { prompt?.cancelAuthentication() }
        val root = rootLayout()
        header(root, actionLabel, "أدخل رمز التأكيد (PIN) للمتابعة")

        val field = EditText(this).apply {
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
        input = field
        root.addView(field)

        val err = TextView(this).apply {
            id = R.id.pin_error
            text = ""
            textSize = 13f
            setTextColor(Color.parseColor("#FF453A"))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        errorView = err
        root.addView(err)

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

        root.addView(outlineButton("إلغاء", R.id.pin_cancel) { finish() })

        setContentView(root)
    }

    private fun submit() {
        val pin = input?.text?.toString().orEmpty()
        if (Prefs.verifyPin(this, pin)) {
            finishWithAck()
            return
        }
        attempts++
        input?.setText("")
        errorView?.text = "رمز غير صحيح — محاولة $attempts من 5"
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
