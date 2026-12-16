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
 * Edjo's character on screen: the packed Lottie face (MIT, see assets/face/NOTICE.txt) inside a
 * dark rounded screen.
 *
 * The hand-drawn face screen, the 2D robot and the 3D head all stay in the repo but none of them
 * is used any more: Mido's decision (Dec 16) is the packed face. The 3D head is still behind
 * [EdjoLook.USE_3D_HEAD], which is off, so nothing here can show it by accident.
 */
@Composable
fun EdjoCharacter(
    mood: EdjoMood,
    modifier: Modifier = Modifier,
    level: Float = 0f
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
                    val mouth = if (mood == EdjoMood.speaking) {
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
    } else if (EdjoLook.USE_LOTTIE_PACK) {
        // the packed face: one Lottie state at a time, inside the dark screen
        EdjoFace(
            state = EdjoFacePack.packStateFor(mood),
            modifier = modifier
        )
    } else {
        // the drawn face: EMO's measured eye shape, and every state comes from one spec
        EdjoFaceScreen(mood = mood, modifier = modifier, level = level)
    }
}
