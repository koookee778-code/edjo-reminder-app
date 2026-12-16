package com.edjo.reminder

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Frames of the loading animation, one per progress step, straight out of the shipped asset with
 * Lottie's own renderer — the frames the short GIF is cut from.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LoadingFramesTest {

    @Test
    fun drawTheLoadingLoop() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val comp = LottieCompositionFactory.fromAssetSync(ctx, "face/lottie/agt-emo-001-loading.json").value
        assertTrue("the loading state must load", comp != null)
        val size = 480
        val dir = File("build/screenshots/loading").apply { mkdirs() }
        val steps = 14
        for (i in 0 until steps) {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.parseColor("#050506"))
            val drawable = LottieDrawable()
            drawable.composition = comp
            drawable.progress = i.toFloat() / steps
            drawable.setBounds(0, 0, size, size)
            canvas.save()
            canvas.scale(size / 1000f, size / 1000f, size / 2f, size / 2f)
            drawable.draw(canvas)
            canvas.restore()
            FileOutputStream(File(dir, "loading-%02d.png".format(i))).use {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }
}
