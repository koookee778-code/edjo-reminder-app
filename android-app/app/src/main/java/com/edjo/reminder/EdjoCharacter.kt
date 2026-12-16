package com.edjo.reminder

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Edjo's character on screen. The drawn 2D vector robot is the character users see; the 3D head
 * is kept in the code behind [EdjoLook.USE_3D_HEAD] and is off, so nothing here can show it
 * unless that constant is changed on purpose. There is no parameter to switch it on from a call
 * site and no automatic fallback towards it.
 */
@Composable
fun EdjoCharacter(
    mood: EdjoMood,
    modifier: Modifier = Modifier
) {
    var glFailed by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf<EdjoHeadView?>(null) }

    if (EdjoLook.USE_3D_HEAD && !glFailed) {
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                EdjoHeadView(ctx).also { v ->
                    v.onGlUnavailable = { glFailed = true }
                    view = v
                }
            }
        )
        LaunchedEffect(mood) {
            val base = poseFor(mood)
            val start = withFrameNanos { it }
            while (true) {
                withFrameNanos { now ->
                    val t = (now - start) / 1_000_000_000f
                    val breath = 1f + 0.015f * kotlin.math.sin(t * 2f * Math.PI.toFloat() / 3.2f)
                    val tilt = base.headTilt + 1.4f * kotlin.math.sin(t * 2f * Math.PI.toFloat() / 3.4f)
                    val phase = t % 5.6f
                    val blink = if (phase > 4.7f && phase < 4.95f) 0.05f else 1f
                    val mouth = if (mood == EdjoMood.TALK) {
                        0.55f + 0.4f * kotlin.math.sin(t * 2f * Math.PI.toFloat() / 0.36f)
                    } else base.mouthOpen
                    view?.update(
                        base.copy(
                            eyeOpen = base.eyeOpen * blink,
                            mouthOpen = mouth,
                            headTilt = tilt,
                            bodyBob = (breath - 1f) * 6f
                        )
                    )
                }
            }
        }
    } else {
        EdjoRobot(mood = mood, modifier = modifier)
    }
}
