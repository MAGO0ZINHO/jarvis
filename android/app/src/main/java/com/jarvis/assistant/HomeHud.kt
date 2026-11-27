package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Painéis de informação do HUD (bateria, rede, PC e status do Jarvis). */
@Composable
fun HudInfoRow(prefs: JarvisPrefs, top: Boolean) {
    val ctx = LocalContext.current
    var battery by remember { mutableStateOf("--") }
    var charging by remember { mutableStateOf(false) }
    var net by remember { mutableStateOf("--") }
    var pc by remember { mutableStateOf("--") }

    LaunchedEffect(Unit) {
        while (true) {
            val (b, ch) = batteryInfo(ctx)
            battery = b; charging = ch
            net = networkInfo(ctx)
            delay(5000)
        }
    }
    if (!top) {
        LaunchedEffect(Unit) {
            while (true) {
                pc = if (prefs.pcToken.isBlank()) "NÃO PAREADO" else {
                    val s = withContext(Dispatchers.IO) { PcClient(prefs).status(2000) }
                    if (s != null) "ONLINE" else "OFFLINE"
                }
                delay(8000)
            }
        }
    }

    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        if (top) {
            InfoBlock("ENERGIA", battery, if (charging) "CARREGANDO" else "BATERIA", false, Modifier.weight(1f))
            Spacer(Modifier.width(24.dp))
            InfoBlock("REDE", net, "CONEXÃO", true, Modifier.weight(1f))
        } else {
            InfoBlock("COMPUTADOR", pc, prefs.pcName.ifBlank { "PC" }.uppercase().take(14), false, Modifier.weight(1f))
            Spacer(Modifier.width(24.dp))
            InfoBlock("SISTEMA", if (JarvisLog.wakeWordOn.value) "OUVINDO" else "ATIVO", "J.A.R.V.I.S", true, Modifier.weight(1f))
        }
    }
}

@Composable
private fun InfoBlock(title: String, value: String, sub: String, alignEnd: Boolean, modifier: Modifier) {
    val align = if (alignEnd) Alignment.End else Alignment.Start
    Column(horizontalAlignment = align, modifier = modifier) {
        Text(title, color = HudCyan.copy(alpha = 0.7f), fontFamily = HudFont, fontSize = 10.sp, letterSpacing = 2.sp)
        // linha de chamada
        Canvas(Modifier.fillMaxWidth().height(8.dp)) {
            val y = size.height / 2
            val w = size.width
            if (alignEnd) {
                drawLine(HudCyan.copy(alpha = 0.6f), Offset(w * 0.15f, y), Offset(w, y), 1.5f)
                drawLine(Ice2, Offset(w * 0.15f, y), Offset(0f, size.height), 1.5f)
            } else {
                drawLine(HudCyan.copy(alpha = 0.6f), Offset(0f, y), Offset(w * 0.85f, y), 1.5f)
                drawLine(Ice2, Offset(w * 0.85f, y), Offset(w, size.height), 1.5f)
            }
        }
        Text(value, color = HudText, fontFamily = HudFont, fontSize = 17.sp, textAlign = if (alignEnd) TextAlign.End else TextAlign.Start)
        Text(sub, color = HudCyan.copy(alpha = 0.5f), fontFamily = HudFont, fontSize = 9.sp, letterSpacing = 1.sp)
    }
}

private val Ice2 = androidx.compose.ui.graphics.Color(0x99EFFFFF)

private fun batteryInfo(ctx: Context): Pair<String, Boolean> = try {
    val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val pct = if (level >= 0 && scale > 0) "${level * 100 / scale}%" else "--"
    pct to (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
} catch (_: Exception) {
    "--" to false
}

private fun networkInfo(ctx: Context): String = try {
    val cm = ctx.getSystemService(ConnectivityManager::class.java)
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    when {
        caps == null -> "OFFLINE"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WI-FI"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "DADOS"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "CABO"
        else -> "ONLINE"
    }
} catch (_: Exception) {
    "--"
}
