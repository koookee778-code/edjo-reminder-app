package com.edjo.reminder

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

/**
 * The phone's own state, so the face can show it instead of an error message: charging, nearly
 * flat, or cut off from the network. The face spec asks for these as part of the character.
 */
data class EdjoDeviceState(
    val charging: Boolean,
    val batteryPercent: Int,
    val online: Boolean
)

/** Reads the phone's state right now. Unknown battery reads as -1, never as "flat". */
fun readDeviceState(ctx: Context): EdjoDeviceState {
    val battery = runCatching {
        ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }.getOrNull()
    val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
    val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
        status == BatteryManager.BATTERY_STATUS_FULL
    val online = runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(true)
    return EdjoDeviceState(charging = charging, batteryPercent = percent, online = online)
}

/** Reads the state now and again every 30 s: the phone's battery and network change slowly. */
@Composable
fun rememberDeviceState(): EdjoDeviceState {
    val ctx = LocalContext.current
    var state by remember { mutableStateOf(readDeviceState(ctx)) }
    LaunchedEffect(Unit) {
        while (true) {
            state = readDeviceState(ctx)
            delay(30_000)
        }
    }
    return state
}
