package com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

private data class SetupItem(val label: String, val ok: Boolean, val fix: () -> Unit)

/** Mostra o que falta configurar para o Jarvis funcionar 100%, com botão para corrigir. */
@Composable
fun SetupChecklist(prefs: JarvisPrefs, onGo: (Page) -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2000); tick++ } }

    val items = remember(tick) { buildItems(ctx, prefs, onGo) }
    if (items.all { it.ok }) return

    HudPanel(Modifier.padding(top = 10.dp)) {
        HudLabel("Falta configurar")
        items.filter { !it.ok }.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("✗", color = Color(0xFFE5534B), fontFamily = HudFont, fontSize = 13.sp)
                Spacer(Modifier.width(8.dp))
                Text(item.label, color = HudText, fontFamily = HudFont, fontSize = 12.sp, modifier = Modifier.weight(1f))
                HudButton("Corrigir") { item.fix() }
            }
        }
    }
}

private fun buildItems(ctx: Context, prefs: JarvisPrefs, onGo: (Page) -> Unit): List<SetupItem> {
    val pkg = Uri.parse("package:${ctx.packageName}")
    fun open(i: Intent) = try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    val pm = ctx.getSystemService(PowerManager::class.java)
    return listOf(
        SetupItem(
            "Microfone",
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        ) { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) },
        SetupItem("Permissão para abrir apps", Settings.canDrawOverlays(ctx)) {
            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
        },
        SetupItem("Rodar em segundo plano (bateria)", pm.isIgnoringBatteryOptimizations(ctx.packageName)) {
            open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
        },
        SetupItem("Responder perguntas (chave grátis Groq)", prefs.groqKey.isNotBlank() || prefs.claudeKey.isNotBlank()) { onGo(Page.CONFIG) },
        SetupItem("Conectar ao PC", prefs.pcToken.isNotBlank()) { onGo(Page.PC) },
    )
}
