package com.edjo.reminder

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The pack's shapes live on a 1000 grid inside a 512 canvas: this brings them back inside. */
private const val PACK_FIT = 512f / 1000f

/** One state of the face pack: which animation, how long, and how it plays. */
data class PackedFace(
    val file: String,
    val seconds: Float,
    val kind: String,      // loop | oneshot | ramp
    val category: String
)

/**
 * The face pack: MIT-licensed Lottie animations, generated from the agent-face project (see
 * assets/face/NOTICE.txt). The manifest is read once and kept, so a state change costs nothing.
 */
object EdjoFacePack {
    private var states: Map<String, PackedFace> = emptyMap()
    private var loaded = false

    suspend fun load(ctx: Context): Map<String, PackedFace> = withContext(Dispatchers.IO) {
        if (loaded) return@withContext states
        val text = runCatching {
            ctx.assets.open("face/manifest.json").bufferedReader().use { it.readText() }
        }.getOrNull()
        states = if (text == null) emptyMap() else runCatching {
            val root = JSONObject(text).getJSONObject("states")
            val out = HashMap<String, PackedFace>(root.length())
            root.keys().forEach { key ->
                val o = root.getJSONObject(key)
                out[key] = PackedFace(
                    file = o.getString("file"),
                    seconds = o.optDouble("seconds", 3.0).toFloat(),
                    kind = o.optString("kind", "loop"),
                    category = o.optString("category", "")
                )
            }
            out
        }.getOrDefault(emptyMap())
        loaded = true
        states
    }

    /** The pack state for each of the app's states. Names are the pack's own. */
    fun packStateFor(mood: EdjoMood): String = when (mood) {
        EdjoMood.idle -> "idle"
        EdjoMood.thinking -> "thinking"
        EdjoMood.listen -> "listening"
        EdjoMood.speaking -> "speaking"
        EdjoMood.loading -> "loading"
        EdjoMood.file_open -> "processing"
        EdjoMood.reading -> "reading"
        EdjoMood.browsing -> "curious"
        EdjoMood.done -> "done"
        EdjoMood.error -> "error"
        EdjoMood.confused -> "confused"
        EdjoMood.approval_wait -> "suspicious"
        EdjoMood.quiet -> "bored"
        EdjoMood.sleep -> "sleeping"
        EdjoMood.happy -> "happy"
        EdjoMood.sad -> "sad"
        EdjoMood.angry -> "angry"
        EdjoMood.love -> "in-love"
        EdjoMood.startled -> "shocked"
        EdjoMood.scared -> "scared"
        EdjoMood.excited -> "party"
        EdjoMood.upset -> "annoyed"
        EdjoMood.laser -> "shoot"
        EdjoMood.greeting -> "greeting"
        EdjoMood.memory_search -> "processing"
        EdjoMood.tool_run -> "working"
        EdjoMood.download -> "loading"
        EdjoMood.upload -> "loading"
        EdjoMood.screenshot -> "wink"
        EdjoMood.voice_call -> "recording"
        EdjoMood.wake_up -> "wake"
        EdjoMood.low_battery -> "low-battery"
        EdjoMood.offline -> "no-network"
        EdjoMood.info_card -> "content"
        EdjoMood.image_view -> "content"
        EdjoMood.data_view -> "content"
        EdjoMood.source_view -> "content"
        EdjoMood.media_playing -> "vibing"
        EdjoMood.celebrate -> "party"
        EdjoMood.explore -> "curious"
        EdjoMood.charging -> "charging"
        EdjoMood.reminder -> "alert"
    }
}

/**
 * Edjo's face: the packed Lottie animation for the current state, inside the dark screen.
 *
 * [level] is only used by the two ramp states (listening-level, speaking-level), where the frame
 * follows the audio loudness — that is the lip-sync. Pass null when there is no audio yet.
 */
@Composable
fun EdjoFace(
    state: String,
    level: Float? = null,
    modifier: Modifier = Modifier,
    onFinished: (() -> Unit)? = null
) {
    val ctx = LocalContext.current
    var pack by remember { mutableStateOf<Map<String, PackedFace>>(emptyMap()) }
    LaunchedEffect(Unit) { pack = EdjoFacePack.load(ctx) }

    val chosen = pack[state] ?: pack["idle"]
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF0B0B14)),
        contentAlignment = Alignment.Center
    ) {
        if (chosen != null) {
            val composition by rememberLottieComposition(
                LottieCompositionSpec.Asset("face/" + chosen.file)
            )
            // the pack draws its shapes on a 1000 grid inside a 512 canvas, so the animation
            // is scaled down to sit inside the screen instead of overflowing it
            val fit = Modifier.fillMaxSize().scale(PACK_FIT)
            if (chosen.kind == "ramp") {
                val fixed = (level ?: 0.35f).coerceIn(0f, 1f)
                LottieAnimation(
                    composition = composition,
                    progress = { fixed },
                    modifier = fit
                )
            } else {
                val iterations = if (chosen.kind == "oneshot") 1 else LottieConstants.IterateForever
                val progress by animateLottieCompositionAsState(
                    composition = composition,
                    iterations = iterations
                )
                LottieAnimation(
                    composition = composition,
                    progress = { progress },
                    modifier = fit
                )
                if (chosen.kind == "oneshot" && onFinished != null && progress >= 1f) {
                    LaunchedEffect(progress) { onFinished() }
                }
            }
        }
    }
}
