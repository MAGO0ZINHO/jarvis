package com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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

/** Quantos itens ainda faltam configurar (aparece no aviso da barra de cima). */
fun missingSetupCount(ctx: Context, prefs: JarvisPrefs): Int = buildItems(ctx, prefs) {}.count { !it.ok }

/** Aba "Configurar": o que falta para o Jarvis funcionar 100%, com botão para corrigir. */
@Composable
fun SetupPage(prefs: JarvisPrefs, onGo: (Page) -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2000); tick++ } }
    val items = remember(tick) { buildItems(ctx, prefs, onGo) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HudPanel {
            HudLabel(if (items.all { it.ok }) "Tudo pronto" else "Falta configurar")
            items.forEach { item ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (item.ok) "✓" else "✗",
                        color = if (item.ok) Color(0xFF3DDC84) else Color(0xFFE5534B),
                        fontFamily = HudFont, fontSize = 14.sp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(item.label, color = HudText, fontFamily = HudFont, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    if (!item.ok) HudButton("Corrigir") { item.fix() }
                }
            }
        }
        HudButton("Voltar ao início", Modifier.fillMaxWidth()) { onGo(Page.HOME) }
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
        SetupItem("Conectar ao PC", prefs.pcToken.isNotBlank()) { onGo(Page.PC) },
    )
}
