package com.edjo.reminder

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Draws the loading screen at each moment — arriving, blinking, shaking with joy — with the same
 * drawing code the app runs. The sheet is how the shape and the colour get looked at before a
 * device ever shows them.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SplashRenderTest {

    private fun shoot(name: String, atMs: Int, w: Int = 540, h: Int = 1170) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent { EdjoSplash(freezeAtMs = atMs) }
        shadowOf(Looper.getMainLooper()).idle()
        val view: View = controller.get().window.decorView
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

    @Test
    fun drawTheLoadingScreen() {
        shoot("splash-1-settle", EdjoSplashTiming.SETTLE_END)
        shoot("splash-2-blink", EdjoSplashTiming.BLINK_START +
            ((EdjoSplashTiming.BLINK_END - EdjoSplashTiming.BLINK_START) * 0.4f).toInt())
        shoot("splash-3-look-right", EdjoSplashTiming.LOOK_RIGHT_END + 20)
        shoot("splash-4-look-left", EdjoSplashTiming.LOOK_LEFT_END + 20)
        shoot("splash-5-happy", EdjoSplashTiming.HAPPY_END - 30)
        shoot("splash-6-hop", EdjoSplashTiming.HOP_START +
            ((EdjoSplashTiming.HOP_END - EdjoSplashTiming.HOP_START) * 0.40f).toInt())
        shoot("splash-7-held", EdjoSplashTiming.TOTAL + 1_000)
    }
}
