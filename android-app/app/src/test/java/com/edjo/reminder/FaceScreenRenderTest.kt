package com.edjo.reminder

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.dp
import org.robolectric.Shadows.shadowOf
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Draws the character on its own, state by state, plus the two content states, so the sheet shows
 * exactly what the screen does — the same drawing code the app runs, not a mockup.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FaceScreenRenderTest {

    private fun shoot(view: View, name: String, w: Int = 720, h: Int = 720) {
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
    fun drawTheScreenStates() {
        // one activity, one composition, the mood swapped between shots: Robolectric on a 1 GB
        // box does not survive ten activities in one test
        val mood = mutableStateOf(EdjoMood.idle)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            Box(Modifier.fillMaxSize().background(Color(0xFF06060A)), contentAlignment = Alignment.Center) {
                EdjoFaceScreen(mood = mood.value, modifier = Modifier.size(300.dp))
            }
        }
        listOf(
            EdjoMood.idle, EdjoMood.thinking, EdjoMood.listen, EdjoMood.speaking, EdjoMood.loading,
            EdjoMood.file_open, EdjoMood.reading, EdjoMood.browsing, EdjoMood.done, EdjoMood.error
        ).forEach { m ->
            mood.value = m
            shadowOf(activity.mainLooper).idle()
            shoot(activity.window.decorView, "face-${m.name}", 420, 420)
        }
    }

    @Test
    fun drawTheContentStates() {
        val picture = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).apply {
                drawColor(android.graphics.Color.parseColor("#1B1030"))
                val paint = android.graphics.Paint().apply { color = android.graphics.Color.parseColor("#7C4DFF") }
                drawCircle(200f, 170f, 90f, paint)
                paint.color = android.graphics.Color.parseColor("#C9B8FF")
                drawRect(60f, 290f, 340f, 330f, paint)
            }
        }
        val content = mutableStateOf<EdjoScreenContent?>(null)
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            Box(Modifier.fillMaxSize().background(Color(0xFF06060A)), contentAlignment = Alignment.Center) {
                EdjoFaceScreen(mood = EdjoMood.info_card, modifier = Modifier.size(300.dp), content = content.value)
            }
        }
        content.value = EdjoScreenContent.Card(
            "تذكير بكرة",
            listOf("الدوا الساعة ٩ الصبح", "الميعاد محفوظ على السيرفر")
        )
        shadowOf(activity.mainLooper).idle()
        shoot(activity.window.decorView, "face-content-card", 480, 480)
        content.value = EdjoScreenContent.Picture(picture.asImageBitmap())
        shadowOf(activity.mainLooper).idle()
        shoot(activity.window.decorView, "face-content-picture", 480, 480)
        assertTrue(File("build/screenshots/face-content-card.png").length() > 1000)
    }
}
