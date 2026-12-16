package com.edjo.reminder

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Draws the robot's own frames at chosen animation phases into one sheet, straight from the
 * drawing code — proof of what each state looks like and of the blink curve, not a mockup.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RobotFramesTest {
    @Test
    fun drawTheRobotStateSheet() {
        val cell = 320
        val frames: List<Pair<String, (androidx.compose.ui.graphics.drawscope.DrawScope) -> Unit>> = listOf(
            "idle" to { d -> d.drawEdjoRobotFrame(EdjoMood.IDLE, 1f, 1f, 0f, 0f) },
            "breath" to { d -> d.drawEdjoRobotFrame(EdjoMood.IDLE, 1.018f, 1f, 1.6f, 0f) },
            "blink half" to { d -> d.drawEdjoRobotFrame(EdjoMood.IDLE, 1f, 0.45f, 0f, 0f) },
            "blink shut" to { d -> d.drawEdjoRobotFrame(EdjoMood.IDLE, 1f, 0.06f, 0f, 0f) },
            "wave" to { d -> d.drawEdjoRobotFrame(EdjoMood.WAVE, 1f, 1f, 0f, -38f) },
            "think" to { d -> d.drawEdjoRobotFrame(EdjoMood.THINK, 1f, 1f, 0f, 0f) },
            "happy" to { d -> d.drawEdjoRobotFrame(EdjoMood.HAPPY, 1f, 1f, 0f, 0f) },
            "angry" to { d -> d.drawEdjoRobotFrame(EdjoMood.ANGRY, 1f, 1f, 0f, 0f) },
            "sad" to { d -> d.drawEdjoRobotFrame(EdjoMood.SAD, 1f, 1f, 0f, 0f) },
            "love" to { d -> d.drawEdjoRobotFrame(EdjoMood.LOVE, 1f, 1f, 0f, 0f) }
        )
        val cols = 5
        val rows = 2
        val bmp = Bitmap.createBitmap(cell * cols, cell * rows, Bitmap.Config.ARGB_8888)
        val androidCanvas = android.graphics.Canvas(bmp)
        androidCanvas.drawColor(android.graphics.Color.parseColor("#0B1220"))
        val composeCanvas = Canvas(bmp.asImageBitmap())
        val scope = CanvasDrawScope()
        frames.forEachIndexed { i, entry ->
            val col = i % cols
            val row = i / cols
            scope.draw(
                Density(2f, 1f),
                LayoutDirection.Ltr,
                composeCanvas,
                androidx.compose.ui.geometry.Size((cell * cols).toFloat(), (cell * rows).toFloat())
            ) {
                translate(col * cell.toFloat(), row * cell.toFloat()) {
                    val s = cell / 900f * 0.92f
                    scale(s, s, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                        entry.second(this)
                    }
                }
            }
        }
        val dir = File("build/screenshots").apply { mkdirs() }
        val out = File(dir, "7-robot-states.png")
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("wrote " + out.absolutePath)
        assertTrue("the sheet was not written", out.length() > 1000)
    }
}
