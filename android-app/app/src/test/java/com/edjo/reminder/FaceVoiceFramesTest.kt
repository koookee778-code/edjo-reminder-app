package com.edjo.reminder

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * The face at a range of loudness values, drawn straight through the same `drawFace` the app
 * uses — no activity, no composition, so each frame is exactly the drawing code with a different
 * level. The level in the app comes from the audio session and the microphone; this proves the
 * face follows that number, not that a given phone reports it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FaceVoiceFramesTest {

    private val levels = listOf(0.05f, 0.25f, 0.55f, 0.85f, 0.60f, 0.30f, 0.12f, 0.02f)

    @Test
    fun drawTheFaceAtEachLevel() {
        val sizePx = 480
        val dir = File("build/screenshots/voice").apply { mkdirs() }
        val face = EdjoFaceSpec.Emo
        val pose = poseFor(EdjoMood.speaking)
        val density = Density(2f)
        levels.forEachIndexed { i, level ->
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val image = bitmap.asImageBitmap()
            CanvasDrawScope().draw(
                density = density,
                layoutDirection = LayoutDirection.Rtl,
                canvas = Canvas(image),
                size = Size(sizePx.toFloat(), sizePx.toFloat())
            ) {
                drawFace(
                    pose = pose,
                    face = face,
                    spinnerDeg = 0f,
                    x = 0f, y = 0f,
                    w = sizePx.toFloat(), h = sizePx.toFloat(),
                    r = sizePx * 0.22f,
                    drawScreen = true,
                    level = level
                )
            }
            FileOutputStream(File(dir, "frame-%02d.png".format(i))).use {
                image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }
}
