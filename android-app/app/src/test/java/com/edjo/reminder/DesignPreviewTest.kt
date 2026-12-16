package com.edjo.reminder

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Draws the two designs that are not a screen of the app: how a notification looks, and how the
 * small floating Edjo sits on the side of another app. These are design previews built from the
 * same tokens as the app, drawn with the Android text stack so the Arabic shapes for real.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DesignPreviewTest {
    private lateinit var ctx: Context

    private val bg = Color.parseColor("#000000")
    private val surface = Color.parseColor("#101014")
    private val line = Color.parseColor("#23232B")
    private val accent = Color.parseColor("#20FAFD")
    private val text = Color.parseColor("#F4F6F8")
    private val dim = Color.parseColor("#9A9AA6")
    private val bubble = Color.parseColor("#1B1B21")

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
    }

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    private fun round(fill: Int, radiusDp: Float, stroke: Int? = null): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.cornerRadius = dp(radiusDp).toFloat()
        d.setColor(fill)
        if (stroke != null) d.setStroke(dp(1f), stroke)
        return d
    }

    private fun label(t: String, sizeSp: Float, color: Int, bold: Boolean = false, align: Int = Gravity.END): TextView {
        val v = TextView(ctx)
        v.text = t
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        v.setTextColor(color)
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD)
        v.gravity = align or Gravity.CENTER_VERTICAL
        v.setTextDirection(View.TEXT_DIRECTION_RTL)
        v.maxLines = 3
        v.ellipsize = TextUtils.TruncateAt.END
        return v
    }

    private fun face(sizePx: Int): ImageView {
        val iv = ImageView(ctx)
        iv.setImageBitmap(
            android.graphics.BitmapFactory.decodeResource(ctx.resources, R.drawable.edjo_face)
        )
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        iv.layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
        return iv
    }

    private fun shoot(view: View, name: String) {
        val w = 1080
        val h = 2200
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        val dir = File("build/screenshots").apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("wrote " + File(dir, "$name.png").absolutePath)
    }

    /** A notification in the system's own shape, with Edjo's mark, colours and words. */
    @Test
    fun renderThePaymentNotification() {
        val root = FrameLayout(ctx)
        root.setBackgroundColor(bg)

        // the status bar: the small face mark and the clock, as the system draws them
        val status = LinearLayout(ctx)
        status.orientation = LinearLayout.HORIZONTAL
        status.gravity = Gravity.CENTER_VERTICAL
        status.setPadding(dp(20f), dp(10f), dp(20f), dp(6f))
        val mark = ImageView(ctx)
        mark.setImageResource(R.drawable.ic_stat_edjo)
        mark.layoutParams = LinearLayout.LayoutParams(dp(14f), dp(14f))
        status.addView(mark)
        status.addView(label("٩:٥٨", 12f, dim, align = Gravity.START), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // the notification card
        val card = LinearLayout(ctx)
        card.orientation = LinearLayout.VERTICAL
        card.background = round(surface, 24f, line)
        card.setPadding(dp(18f), dp(16f), dp(18f), dp(12f))
        val head = LinearLayout(ctx)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.addView(face(dp(44f)))
        val texts = LinearLayout(ctx)
        texts.orientation = LinearLayout.VERTICAL
        texts.setPadding(dp(12f), 0, 0, 0)
        texts.addView(label("تأكيد دفع • إدجو", 15f, text, bold = true))
        texts.addView(label("مبلغ ٤٨٠٫٠٠ جنيه لـ نون مصر — الموافقة بـ PIN", 13f, dim))
        texts.addView(label("دلوقتي", 11f, Color.parseColor("#6C6C78")))
        head.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(head)
        val actions = LinearLayout(ctx)
        actions.orientation = LinearLayout.HORIZONTAL
        actions.gravity = Gravity.END
        actions.setPadding(0, dp(12f), 0, 0)
        for (t in listOf("تأكيد الدفع", "رفض")) {
            val b = label(t, 13f, accent, bold = true, align = Gravity.CENTER)
            b.setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
            b.background = round(Color.parseColor("#1F20FAFD"), 14f, Color.parseColor("#5520FAFD"))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.marginStart = dp(8f)
            actions.addView(b, lp)
        }
        card.addView(actions)
        val clp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        clp.topMargin = dp(96f)
        clp.leftMargin = dp(16f)
        clp.rightMargin = dp(16f)
        root.addView(card, clp)

        val hint = label("شكل الإشعار بالنظام — الرسم ده من نفس توكنز التطبيق", 11f, Color.parseColor("#6C6C78"), align = Gravity.CENTER)
        val hlp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        hlp.topMargin = dp(250f)
        root.addView(hint, hlp)
        shoot(root, "20-notification")
    }

    /** The small Edjo on the side of another app, answering on screen. */
    @Test
    fun renderTheFloatingEdjo() {
        val root = FrameLayout(ctx)
        root.setBackgroundColor(Color.parseColor("#0B0F14"))

        // another app behind it, so the side character reads as an overlay
        val other = LinearLayout(ctx)
        other.orientation = LinearLayout.VERTICAL
        other.setPadding(dp(20f), dp(60f), dp(20f), dp(20f))
        other.addView(label("خرائط", 20f, Color.parseColor("#C9D2DC"), bold = true))
        other.addView(label("الطريق إلى المهندسين — ٢٤ دقيقة", 14f, Color.parseColor("#7E8B99")))
        root.addView(other)

        // the side character: the face mark, half out of the edge, with its state ring
        val orb = FrameLayout(ctx)
        val orbBg = GradientDrawable()
        orbBg.shape = GradientDrawable.OVAL
        orbBg.setColor(Color.parseColor("#0C0C10"))
        orbBg.setStroke(dp(1f), line)
        orb.background = orbBg
        val inner = ImageView(ctx)
        inner.setImageBitmap(android.graphics.BitmapFactory.decodeResource(ctx.resources, R.drawable.edjo_face))
        inner.scaleType = ImageView.ScaleType.FIT_CENTER
        val ilp = FrameLayout.LayoutParams(dp(34f), dp(34f), Gravity.CENTER)
        orb.addView(inner, ilp)
        val olp = FrameLayout.LayoutParams(dp(52f), dp(52f), Gravity.END or Gravity.CENTER_VERTICAL)
        olp.rightMargin = dp(-14f)
        root.addView(orb, olp)

        // what it says, on the screen, in one line and one action
        val reply = LinearLayout(ctx)
        reply.orientation = LinearLayout.VERTICAL
        reply.background = round(bubble, 20f, line)
        reply.setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        reply.addView(label("وصلت قبل الميعاد بـ ٦ دقايق. أفتكرلك الموعد؟", 14f, text))
        val act = label("أيوه فكّرني", 13f, accent, bold = true)
        act.setPadding(0, dp(8f), 0, 0)
        reply.addView(act)
        val rlp = FrameLayout.LayoutParams(dp(250f), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL)
        rlp.rightMargin = dp(56f)
        root.addView(reply, rlp)

        val hint = label("الشخصية الصغيرة على الجنب بترد على الشاشة — تصميم بس، مستني موافقة ميدو", 11f, Color.parseColor("#6C6C78"), align = Gravity.CENTER)
        val hlp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        hlp.bottomMargin = dp(40f)
        root.addView(hint, hlp)
        shoot(root, "21-floating")
    }
}
