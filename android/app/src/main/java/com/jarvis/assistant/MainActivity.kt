package com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val prefs = JarvisPrefs(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = HudCyan, background = HudDeep, surface = HudDeep)) {
                JarvisApp(prefs)
            }
        }
    }
}

private fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

private fun sendToService(ctx: Context, action: String, text: String? = null) {
    val i = Intent(ctx, JarvisService::class.java).setAction(action)
    if (text != null) i.putExtra(JarvisService.EXTRA_TEXT, text)
    ContextCompat.startForegroundService(ctx, i)
}

private fun micGranted(ctx: Context) =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

@Composable
fun JarvisApp(prefs: JarvisPrefs) {
    val ctx = LocalContext.current
    var page by remember { mutableStateOf(Page.HOME) }
    var missing by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) { missing = missingSetupCount(ctx, prefs); delay(2000) }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.RECORD_AUDIO] == true && !JarvisLog.running.value) {
            sendToService(ctx, JarvisService.ACTION_START)
        }
    }
    // Quando você diz "Ei Jarvis", volta para a tela da esfera
    LaunchedEffect(JarvisLog.wakeTick.intValue) {
        if (JarvisLog.wakeTick.intValue > 0) page = Page.HOME
    }
    LaunchedEffect(Unit) {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        permLauncher.launch(perms.toTypedArray())
    }

    val activate = {
        when {
            !micGranted(ctx) -> toast(ctx, "Permita o microfone nas configurações do app")
            !JarvisLog.running.value -> sendToService(ctx, JarvisService.ACTION_START)
            else -> sendToService(ctx, JarvisService.ACTION_LISTEN)
        }
    }

    HudBackground {
        // safeDrawingPadding: nada fica embaixo da barra de status, do entalhe ou da barra de gestos
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            HudTopBar(missing) { page = Page.SETUP }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (page) {
                    Page.HOME -> HomePage(prefs, activate) { page = it }
                    Page.LOG -> LogPage()
                    Page.TEXT -> TextPage { text ->
                        if (micGranted(ctx)) sendToService(ctx, JarvisService.ACTION_TEXT, text)
                        page = Page.HOME
                    }
                    Page.PC -> PcPage(prefs)
                    Page.SETUP -> SetupPage(prefs) { page = it }
                    Page.CONFIG -> ConfigPage(prefs)
                }
            }
            HudBottomBar(
                page = page,
                onPage = { page = it },
                onMic = { page = Page.HOME; activate() },
            )
        }
    }
}

private fun wakePc(ctx: Context, prefs: JarvisPrefs) {
    if (prefs.pcMac.isBlank()) { toast(ctx, "Configure o MAC do PC primeiro"); return }
    toast(ctx, "Ligando o PC…")
    Thread {
        try {
            WakeOnLan.send(prefs.pcMac, WakeOnLan.targets(ctx, prefs.pcIp))
            JarvisLog.add("📡 Pacote Wake-on-LAN enviado")
        } catch (e: Exception) {
            JarvisLog.add("Erro Wake-on-LAN: ${e.message}")
        }
    }.start()
}

private fun statusText(s: JState) = when (s) {
    JState.OFF -> "TOQUE PARA ATIVAR"
    JState.IDLE -> if (JarvisLog.wakeWordOn.value) "DIGA \"EI JARVIS\"" else "TOQUE NA ESFERA PARA FALAR"
    JState.LISTENING -> "OUVINDO…"
    JState.THINKING -> "PROCESSANDO…"
    JState.SPEAKING -> "RESPONDENDO…"
}

@Composable
fun HomePage(prefs: JarvisPrefs, onOrb: () -> Unit, onGo: (Page) -> Unit) {
    val state = JarvisLog.state.value
    val reply = JarvisLog.lastReply.value
    // A resposta aparece discreta embaixo e some sozinha depois de alguns segundos
    var showReply by remember { mutableStateOf(false) }
    LaunchedEffect(reply) {
        if (reply.isNotBlank()) { showReply = true; delay(9000); showReply = false }
    }
    val replyAlpha by animateFloatAsState(if (showReply) 0.75f else 0f, tween(800), label = "resposta")

    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HudInfoRow(prefs, top = true)
        JarvisOrb(
            state, JarvisLog.level.value,
            Modifier.weight(1f).fillMaxWidth().semantics { contentDescription = "Esfera do Jarvis" },
            onTap = onOrb,
        )
        HudInfoRow(prefs, top = false)
        Spacer(Modifier.height(10.dp))
        Text(statusText(state), color = HudCyan.copy(alpha = 0.8f), fontFamily = HudFont, fontSize = 12.sp, letterSpacing = 3.sp)
        Text(
            reply,
            color = HudText.copy(alpha = replyAlpha),
            fontFamily = HudFont, fontSize = 11.sp, lineHeight = 15.sp,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().height(36.dp).padding(top = 4.dp).clickable { onGo(Page.LOG) },
        )
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
fun LogPage() {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        HudPanel(Modifier.fillMaxSize()) {
            HudLabel("Histórico")
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(JarvisLog.lines) { line ->
                    Text(line, color = HudText.copy(alpha = 0.85f), fontFamily = HudFont, fontSize = 12.sp)
                    Box(Modifier.fillMaxWidth().height(1.dp).background(HudCyan.copy(alpha = 0.12f)))
                }
            }
        }
    }
}

@Composable
fun TextPage(onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val examples = listOf(
        "Liga o PC e abre o Spotify",
        "Aumenta o volume do PC",
        "Liga a lanterna",
        "Me acorda às 7 horas",
        "Desliga o computador",
    )
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HudPanel {
            HudLabel("Comando por texto")
            HudField("Digite um comando", text) { text = it }
            HudButton("Enviar", Modifier.fillMaxWidth(), primary = true) {
                if (text.isNotBlank()) { onSend(text.trim()); text = "" }
            }
        }
        HudPanel {
            HudLabel("Sugestões")
            examples.forEach { ex ->
                Text(
                    "› $ex",
                    color = HudText.copy(alpha = 0.8f),
                    fontFamily = HudFont,
                    fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth().clickable { text = ex }.padding(vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
fun ConfigPage(prefs: JarvisPrefs) {
    val ctx = LocalContext.current
    var claude by remember { mutableStateOf(prefs.claudeKey) }
    var groq by remember { mutableStateOf(prefs.groqKey) }
    var pico by remember { mutableStateOf(prefs.picovoiceKey) }
    var model by remember { mutableStateOf(prefs.model) }
    var mac by remember { mutableStateOf(prefs.pcMac) }
    var ip by remember { mutableStateOf(prefs.pcIp) }
    var port by remember { mutableStateOf(prefs.pcPort) }
    var token by remember { mutableStateOf(prefs.pcToken) }

    fun save() {
        prefs.claudeKey = claude.trim(); prefs.groqKey = groq.trim(); prefs.picovoiceKey = pico.trim(); prefs.model = model.trim()
        prefs.pcMac = mac.trim(); prefs.pcIp = ip.trim(); prefs.pcPort = port.trim(); prefs.pcToken = token.trim()
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        HudPanel {
            HudLabel("Inteligência (responder perguntas)")
            Text(
                "O Jarvis já responde qualquer pergunta sem chave (IA grátis). Opcional: uma chave grátis da Groq deixa as respostas mais rápidas e permite comandos em linguagem livre.",
                color = HudText.copy(alpha = 0.7f), fontFamily = HudFont, fontSize = 11.sp, lineHeight = 16.sp,
            )
            HudField("Chave Groq (opcional, grátis)", groq, secret = true) { groq = it }
            HudButton("Abrir console.groq.com", Modifier.fillMaxWidth()) {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://console.groq.com/keys")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        HudPanel {
            HudLabel("Opcional")
            Text(
                "\"Ei Jarvis\" já funciona sem chave (modo offline). A Picovoice é opcional e mais precisa. O Claude é uma IA paga opcional.",
                color = HudText.copy(alpha = 0.6f), fontFamily = HudFont, fontSize = 11.sp, lineHeight = 16.sp,
            )
            HudField("Picovoice (opcional)", pico, secret = true) { pico = it }
            HudField("API Claude (opcional, paga)", claude, secret = true) { claude = it }
            HudField("Modelo do Claude", model) { model = it }
        }
        HudPanel {
            HudLabel("Computador (avançado)")
            HudField("MAC (AA:BB:CC:DD:EE:FF)", mac) { mac = it }
            HudField("IP (ex: 192.168.0.10)", ip) { ip = it }
            HudField("Porta", port) { port = it }
            HudField("Token do servidor", token, secret = true) { token = it }
        }
        HudButton("Salvar", Modifier.fillMaxWidth(), primary = true) {
            save(); toast(ctx, "Configurações salvas")
        }
        VoicePanel(prefs)
        HudPanel {
            HudLabel("Sistema")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HudButton(if (JarvisLog.running.value) "Desativar" else "Ativar", Modifier.weight(1f)) {
                    save()
                    if (JarvisLog.running.value) sendToService(ctx, JarvisService.ACTION_STOP)
                    else if (micGranted(ctx)) sendToService(ctx, JarvisService.ACTION_START)
                    else toast(ctx, "Permita o microfone")
                }
                HudButton("Testar PC", Modifier.weight(1f)) { save(); wakePc(ctx, prefs) }
            }
            HudButton("Permitir abrir apps", Modifier.fillMaxWidth()) {
                if (Settings.canDrawOverlays(ctx)) toast(ctx, "Permissão já concedida")
                else ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
