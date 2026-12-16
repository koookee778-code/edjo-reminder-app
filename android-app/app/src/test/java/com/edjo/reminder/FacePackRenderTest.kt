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
 * Draws frames straight out of the face pack with Lottie's own renderer, at a fixed progress, so
 * the sheet shows what each state actually looks like — the assets the app ships, not a mockup.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FacePackRenderTest {

    @Test
    fun drawPackStates() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val states = listOf(
            "idle", "thinking", "listening", "speaking", "loading",
            "done", "error", "sleeping", "wake", "charging",
            "low-battery", "no-network", "alert", "suspicious", "shoot", "happy"
        )
        val size = 512
        var drawn = 0
        val dir = File("build/screenshots/face").apply { mkdirs() }
        states.forEach { name ->
            val path = "face/lottie/agt-emo-001-$name.json"
            val comp = LottieCompositionFactory.fromAssetSync(ctx, path).value
            if (comp == null) {
                println("could not load $path")
                return@forEach
            }
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.parseColor("#0B0B14"))
            val drawable = LottieDrawable()
            drawable.composition = comp
            drawable.progress = 0.35f
            drawable.setBounds(0, 0, size, size)
            // the pack's shapes are authored on a 1000 grid inside a 512 canvas
            canvas.save()
            canvas.scale(size / 1000f, size / 1000f, size / 2f, size / 2f)
            drawable.draw(canvas)
            canvas.restore()
            FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            drawn++
        }
        println("wrote ${drawn} state frames to ${dir.absolutePath}")
        assertTrue("no pack state could be loaded", drawn >= 10)
    }
}
