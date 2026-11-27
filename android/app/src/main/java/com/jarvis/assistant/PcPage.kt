package com.jarvis.assistant

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Ações do PC usadas pela tela, pelos atalhos rápidos e pelo cérebro local. */
object PcActions {
    fun wake(prefs: JarvisPrefs, ctx: android.content.Context? = null): String {
        WakeOnLan.send(prefs.pcMac, WakeOnLan.targets(ctx, prefs.pcIp))
        JarvisLog.add("📡 Wake-on-LAN enviado")
        return "Ligando o computador"
    }

    fun run(prefs: JarvisPrefs, action: String, args: JSONObject = JSONObject()): String = try {
        val r = PcClient(prefs).command(action, args)
        r.optString("msg", "Feito")
    } catch (e: Exception) {
        if (PcClient(prefs).status() == null) "O PC está desligado ou fora da rede" else "Erro: ${e.message}"
    }
}

private data class PcButton(val label: String, val action: String, val confirm: Boolean = false)

private val POWER_BUTTONS = listOf(
    PcButton("Desligar", "desligar", confirm = true),
    PcButton("Reiniciar", "reiniciar", confirm = true),
    PcButton("Suspender", "suspender"),
    PcButton("Hibernar", "hibernar"),
    PcButton("Bloquear", "bloquear"),
    PcButton("Sair da conta", "sair_da_conta", confirm = true),
    PcButton("Desligar tela", "desligar_tela"),
    PcButton("Cancelar deslig.", "cancelar_desligamento"),
)

@Composable
fun PcPage(prefs: JarvisPrefs) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var paired by remember { mutableStateOf(prefs.pcToken.isNotBlank()) }
    var online by remember { mutableStateOf<Boolean?>(null) }
    var uptime by remember { mutableStateOf(0) }
    var confirm by remember { mutableStateOf<PcButton?>(null) }
    var message by remember { mutableStateOf("") }
    var wolResult by remember { mutableStateOf("") }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

    fun act(action: String, args: JSONObject = JSONObject()) {
        scope.launch {
            val r = withContext(Dispatchers.IO) { PcActions.run(prefs, action, args) }
            JarvisLog.add("🖥️ $r")
            toast(r)
        }
    }

    // Verifica a cada 3 segundos se o PC está online
    LaunchedEffect(paired) {
        var misses = 0
        while (paired) {
            var s = withContext(Dispatchers.IO) { PcClient(prefs).status() }
            // Se o PC sumiu, pode ter mudado de IP: procura de novo pelo nome
            if (s == null && ++misses % 3 == 1) {
                val again = withContext(Dispatchers.IO) { try { PcClient(prefs).discover(1500) } catch (_: Exception) { emptyList() } }
                again.firstOrNull { it.name == prefs.pcName && it.ip != prefs.pcIp }?.let {
                    prefs.pcIp = it.ip; prefs.pcPort = it.port.toString()
                    JarvisLog.add("🔄 IP do PC atualizado: ${it.ip}")
                    s = withContext(Dispatchers.IO) { PcClient(prefs).status() }
                }
            }
            if (s != null) misses = 0
            online = s != null
            uptime = s?.optInt("uptime_min") ?: 0
            delay(3000)
        }
    }

    if (!paired) {
        PairPanel(prefs) { paired = true }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Cabeçalho com status
        HudPanel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val color = when (online) { true -> Color(0xFF3DDC84); false -> Color(0xFFE5534B); null -> HudCyan.copy(alpha = 0.4f) }
                Box(Modifier.size(12.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(prefs.pcName.ifBlank { "Meu PC" }, color = HudText, fontFamily = HudFont, fontSize = 16.sp)
                    val sub = when (online) {
                        true -> "Online · ligado há ${uptime / 60}h${"%02d".format(uptime % 60)}"
                        false -> "Offline"
                        null -> "Verificando…"
                    }
                    Text("$sub · ${prefs.pcIp}", color = HudCyan.copy(alpha = 0.7f), fontFamily = HudFont, fontSize = 12.sp)
                }
            }
        }

        // Botão grande de ligar
        Box(
            Modifier
                .fillMaxWidth()
                .height(72.dp)
                .clip(CutCornerShape(12.dp))
                .background(HudCyan.copy(alpha = if (online == true) 0.06f else 0.18f))
                .border(1.5.dp, HudCyan.copy(alpha = if (online == true) 0.3f else 0.9f), CutCornerShape(12.dp))
                .clickable {
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            try { PcActions.wake(prefs, ctx) } catch (e: Exception) { "Erro: ${e.message}" }
                        }
                        toast(r)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.Canvas(Modifier.size(26.dp)) { drawPower(center, size.minDimension * 0.85f, HudCyan) }
                Spacer(Modifier.width(12.dp))
                Text(if (online == true) "PC LIGADO" else "LIGAR PC", color = HudCyan, fontFamily = HudFont, fontSize = 18.sp, letterSpacing = 3.sp)
            }
        }

        // Diagnóstico do Wake-on-LAN (com o PC ligado, confere se o sinal chega nele)
        if (online == true) {
            HudPanel {
                HudLabel("Teste do ligar PC")
                Text(
                    "Com o PC ligado, toque para conferir se o sinal de ligar chega nele.",
                    color = HudText.copy(alpha = 0.7f), fontFamily = HudFont, fontSize = 12.sp,
                )
                HudButton("Testar sinal de ligar", Modifier.fillMaxWidth()) {
                    scope.launch {
                        val msg = withContext(Dispatchers.IO) {
                            try {
                                PcActions.wake(prefs, ctx)
                                Thread.sleep(1500)
                                val age = PcClient(prefs).status()?.optDouble("wol_age", -1.0) ?: -1.0
                                if (age in 0.0..5.0) {
                                    "✅ O PC recebeu o sinal! Se ele não liga quando está desligado: no PC, clique no ícone do Jarvis → \"Preparar PC para ligar pelo celular\", reinicie, e ative Wake on LAN na BIOS."
                                } else {
                                    "❌ O sinal não chegou ao PC. O PC precisa estar no cabo de rede e no mesmo roteador do celular. Atualize o JarvisPC.exe e use \"Preparar PC para ligar pelo celular\"."
                                }
                            } catch (e: Exception) { "Erro: ${e.message}" }
                        }
                        wolResult = msg
                        JarvisLog.add(msg)
                    }
                }
                if (wolResult.isNotBlank()) Text(wolResult, color = HudText, fontFamily = HudFont, fontSize = 12.sp, lineHeight = 18.sp)
            }
        }

        // Grade de energia
        HudPanel {
            HudLabel("Energia")
            POWER_BUTTONS.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { b ->
                        HudButton(b.label, Modifier.weight(1f)) {
                            if (b.confirm) confirm = b else act(b.action)
                        }
                    }
                }
            }
        }

        // Desligamento agendado
        HudPanel {
            HudLabel("Desligar em")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15, 30, 60, 120).forEach { m ->
                    HudButton(if (m < 60) "${m}min" else "${m / 60}h", Modifier.weight(1f)) {
                        act("desligar_em", JSONObject().put("minutos", m))
                    }
                }
            }
        }

        // Mensagem na tela do PC
        HudPanel {
            HudLabel("Mensagem na tela do PC")
            HudField("Ex: Hora de dormir!", message) { message = it }
            HudButton("Enviar mensagem", Modifier.fillMaxWidth()) {
                if (message.isNotBlank()) { act("mensagem", JSONObject().put("texto", message)); message = "" }
            }
        }

        HudButton("Esquecer este PC", Modifier.fillMaxWidth()) {
            prefs.pcToken = ""; prefs.pcName = ""
            paired = false
        }
        Text(
            "Dica: adicione os atalhos \"Ligar PC\" e \"Desligar PC\" no painel rápido do Android (puxe a barra de notificações e edite os blocos).",
            color = HudText.copy(alpha = 0.5f), fontFamily = HudFont, fontSize = 11.sp,
        )
        Spacer(Modifier.height(8.dp))
    }

    confirm?.let { b ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = HudPanelBg,
            title = { Text("${b.label}?", color = HudCyan, fontFamily = HudFont) },
            text = { Text("Tem certeza que deseja ${b.label.lowercase()} o ${prefs.pcName.ifBlank { "PC" }}?", color = HudText, fontFamily = HudFont) },
            confirmButton = { TextButton(onClick = { act(b.action); confirm = null }) { Text("Sim", color = HudCyan, fontFamily = HudFont) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Não", color = HudText, fontFamily = HudFont) } },
        )
    }
}

@Composable
private fun PairPanel(prefs: JarvisPrefs, onPaired: () -> Unit) {
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf(listOf<FoundPc>()) }
    var chosen by remember { mutableStateOf<FoundPc?>(null) }
    var pin by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var manualIp by remember { mutableStateOf(prefs.pcIp) }

    fun search() {
        searching = true; status = "Procurando computadores na rede…"; found = emptyList()
        scope.launch {
            val list = withContext(Dispatchers.IO) { try { PcClient(prefs).discover() } catch (_: Exception) { emptyList() } }
            found = list; searching = false
            status = if (list.isEmpty()) "Nenhum PC encontrado. No PC, clique no ícone do Jarvis e escolha \"Liberar no Firewall\". Confira se o celular está no mesmo Wi-Fi (sem dados móveis) ou conecte pelo IP abaixo." else ""
        }
    }

    LaunchedEffect(Unit) { search() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        HudPanel {
            HudLabel("Conectar ao computador")
            Text(
                "1. Abra o JarvisPC.exe no computador.\n2. Escolha o PC abaixo.\n3. Digite o PIN que aparece no ícone do Jarvis, perto do relógio do Windows.",
                color = HudText.copy(alpha = 0.8f), fontFamily = HudFont, fontSize = 12.sp, lineHeight = 18.sp,
            )
            HudButton(if (searching) "Procurando…" else "Procurar novamente", Modifier.fillMaxWidth()) { if (!searching) search() }
            if (status.isNotBlank()) Text(status, color = HudCyan.copy(alpha = 0.8f), fontFamily = HudFont, fontSize = 12.sp)
            found.forEach { pc ->
                val sel = chosen == pc
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(CutCornerShape(6.dp))
                        .background(if (sel) HudCyan.copy(alpha = 0.15f) else Color.Transparent)
                        .border(1.dp, HudCyan.copy(alpha = 0.3f), CutCornerShape(6.dp))
                        .clickable { chosen = pc }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.foundation.Canvas(Modifier.size(18.dp)) { drawPower(center, size.minDimension * 0.85f, HudCyan) }
                    Spacer(Modifier.width(10.dp))
                    Text("${pc.name}  ·  ${pc.ip}", color = if (sel) HudCyan else HudText, fontFamily = HudFont, fontSize = 13.sp)
                }
            }
        }

        HudPanel {
            HudLabel("Ou conecte pelo IP")
            Text(
                "O IP aparece no menu do ícone do Jarvis no PC (ex: 192.168.0.10).",
                color = HudText.copy(alpha = 0.7f), fontFamily = HudFont, fontSize = 12.sp,
            )
            HudField("IP do PC", manualIp) { manualIp = it.trim() }
            HudButton("Usar este IP", Modifier.fillMaxWidth()) {
                if (manualIp.count { it == '.' } == 3) {
                    val pc = FoundPc(manualIp, manualIp, 8765)
                    found = (found + pc).distinctBy { it.ip }
                    chosen = pc
                } else status = "Digite um IP válido, como 192.168.0.10"
            }
        }

        chosen?.let { pc ->
            HudPanel {
                HudLabel("PIN de ${pc.name}")
                HudField("PIN de 6 dígitos", pin) { pin = it.filter(Char::isDigit).take(6) }
                HudButton("Parear", Modifier.fillMaxWidth(), primary = true) {
                    status = "Pareando…"
                    scope.launch {
                        val err = withContext(Dispatchers.IO) {
                            try { PcClient(prefs).pair(pc, pin); null } catch (e: Exception) { e.message ?: "erro" }
                        }
                        if (err == null) { JarvisLog.add("✅ Pareado com ${prefs.pcName}"); onPaired() }
                        else status = "Não foi possível parear: $err"
                    }
                }
            }
        }

        Text(
            "Fora de casa? Instale o Tailscale (grátis) no PC e no celular para controlar o computador de qualquer lugar.",
            color = HudText.copy(alpha = 0.5f), fontFamily = HudFont, fontSize = 11.sp, textAlign = TextAlign.Start,
        )
    }
}
