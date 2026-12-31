package yuedu.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun batteryPercent(): Int? {
    val context = LocalContext.current
    var pct by remember { mutableStateOf(readBattery(context)) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val p = parseBattery(intent) ?: return
                pct = p
            }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return pct
}

private fun readBattery(context: Context): Int? =
    runCatching { parseBattery(context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))) }
        .getOrNull()

private fun parseBattery(intent: Intent?): Int? {
    if (intent == null) return null
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    return if (level >= 0 && scale > 0) level * 100 / scale else null
}
