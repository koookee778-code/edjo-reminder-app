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
        val cell = 420
        // the states the face spec puts first, plus Edjo's own payment moment
        val moods = listOf(
            EdjoMood.idle, EdjoMood.listen, EdjoMood.thinking, EdjoMood.speaking,
            EdjoMood.done, EdjoMood.error, EdjoMood.sleep, EdjoMood.charging,
            EdjoMood.offline, EdjoMood.greeting, EdjoMood.happy, EdjoMood.sad,
            EdjoMood.angry, EdjoMood.love, EdjoMood.happy, EdjoMood.approval_wait
        )
        val frames = ArrayList<Pair<String, (androidx.compose.ui.graphics.drawscope.DrawScope) -> Unit>>()
        moods.forEach { m ->
            val pose = poseFor(m)
            frames.add(m.name to { d: androidx.compose.ui.graphics.drawscope.DrawScope -> d.drawEdjoRobotFrame(pose, 40f) })
        }
        val half = poseFor(EdjoMood.idle).copy(eyeOpen = 0.45f)
        val shut = poseFor(EdjoMood.idle).copy(eyeOpen = 0.05f)
        frames.add("blink half" to { d: androidx.compose.ui.graphics.drawscope.DrawScope -> d.drawEdjoRobotFrame(half) })
        frames.add("blink shut" to { d: androidx.compose.ui.graphics.drawscope.DrawScope -> d.drawEdjoRobotFrame(shut) })
        val cols = 4
        val rows = (frames.size + cols - 1) / cols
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
