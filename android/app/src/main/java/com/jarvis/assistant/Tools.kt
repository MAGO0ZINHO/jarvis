package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/**
 * Ferramentas que a IA pode usar. Para criar uma nova tarefa:
 * 1) adicione a definicao em TOOLS_JSON
 * 2) trate o nome dela em execute()
 */
class Tools(
    private val ctx: Context,
    private val prefs: JarvisPrefs,
    private val say: (String) -> Unit,
) {
    private val pc = PcClient(prefs)
    val definitions = JSONArray(TOOLS_JSON)

    fun execute(name: String, input: JSONObject): String = when (name) {
        "ligar_pc" -> ligarPc()
        "status_pc" -> if (pc.status() != null) "O PC esta ligado e online." else "O PC esta desligado ou o servidor Jarvis nao esta rodando."
        "comando_pc" -> {
            if (pc.status() == null) "O PC esta desligado ou o servidor Jarvis nao esta rodando. Ligue o PC antes, se fizer sentido."
            else pc.command(input.getString("acao"), input).toString()
        }
        "abrir_app_celular" -> abrirApp(input.getString("nome"))
        "abrir_url_celular" -> {
            var url = input.getString("url")
            if (!url.startsWith("http")) url = "https://$url"
            startAct(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            "Abrindo $url."
        }
        "lanterna" -> lanterna(input.getBoolean("ligar"))
        "alarme" -> {
            startAct(
                Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, input.getInt("hora"))
                    .putExtra(AlarmClock.EXTRA_MINUTES, input.optInt("minuto", 0))
                    .putExtra(AlarmClock.EXTRA_MESSAGE, input.optString("mensagem", "Jarvis"))
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            )
            "Alarme criado."
        }
        "timer" -> {
            startAct(
                Intent(AlarmClock.ACTION_SET_TIMER)
                    .putExtra(AlarmClock.EXTRA_LENGTH, input.getInt("segundos"))
                    .putExtra(AlarmClock.EXTRA_MESSAGE, input.optString("mensagem", "Jarvis"))
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            )
            "Timer iniciado."
        }
        else -> "Ferramenta desconhecida: $name"
    }

    private fun ligarPc(): String {
        if (pc.status() != null) return "O PC ja esta ligado."
        if (prefs.pcMac.isBlank()) return "O MAC do PC nao foi configurado no app."
        WakeOnLan.send(prefs.pcMac, WakeOnLan.broadcastFor(prefs.pcIp))
        say("Ligando o computador, aguarde.")
        return if (pc.waitOnline(120)) "PC ligado e online."
        else "Pacote enviado, mas o PC nao respondeu em 2 minutos. Ele pode ainda estar iniciando, ou o servidor Jarvis nao abriu com o Windows."
    }

    private fun abrirApp(nomeFalado: String): String {
        val nome = norm(nomeFalado)
        val pm = ctx.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0).map { it to norm(it.loadLabel(pm).toString()) }
        val hit = apps.firstOrNull { it.second == nome }
            ?: apps.firstOrNull { it.second.contains(nome) }
            ?: apps.firstOrNull { it.second.length > 2 && nome.contains(it.second) }
            ?: return "Nao encontrei o app $nomeFalado no celular."
        val ai = hit.first.activityInfo
        startAct(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(ai.packageName, ai.name))
        return "Abrindo ${hit.first.loadLabel(pm)}."
    }

    private fun lanterna(ligar: Boolean): String {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "Este celular nao tem flash."
        cm.setTorchMode(id, ligar)
        return if (ligar) "Lanterna ligada." else "Lanterna desligada."
    }

    /** Abrir telas a partir do servico exige a permissao "Sobrepor a outros apps". */
    private fun startAct(intent: Intent) {
        if (!Settings.canDrawOverlays(ctx)) {
            throw IllegalStateException("Falta a permissao 'Sobrepor a outros apps' no app Jarvis.")
        }
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase().trim()
}

private const val TOOLS_JSON = """
[
  {
    "name": "ligar_pc",
    "description": "Liga o computador do usuario via Wake-on-LAN e espera ate ele ficar online (pode levar ate 2 minutos).",
    "input_schema": {"type": "object", "properties": {}}
  },
  {
    "name": "status_pc",
    "description": "Verifica se o PC esta ligado e com o servidor Jarvis respondendo.",
    "input_schema": {"type": "object", "properties": {}}
  },
  {
    "name": "comando_pc",
    "description": "Executa uma acao no PC (ele precisa estar ligado). Acoes: abrir_app (campo nome), abrir_url (campo url), desligar, reiniciar, suspender, hibernar, bloquear, sair_da_conta, desligar_tela, desligar_em (campo minutos), cancelar_desligamento, mensagem (campo texto), volume (campos direcao e passos), midia (campo tecla), listar_apps.",
    "input_schema": {
      "type": "object",
      "properties": {
        "acao": {"type": "string", "enum": ["abrir_app", "abrir_url", "desligar", "reiniciar", "suspender", "hibernar", "bloquear", "sair_da_conta", "desligar_tela", "desligar_em", "cancelar_desligamento", "mensagem", "volume", "midia", "listar_apps"]},
        "nome": {"type": "string", "description": "Nome do programa, ex: spotify, chrome, steam"},
        "url": {"type": "string"},
        "direcao": {"type": "string", "enum": ["subir", "baixar", "mudo"]},
        "passos": {"type": "integer", "description": "Cada passo muda cerca de 2 por cento do volume. Padrao 5."},
        "tecla": {"type": "string", "enum": ["play_pause", "proxima", "anterior"]},
        "minutos": {"type": "integer"},
        "texto": {"type": "string"}
      },
      "required": ["acao"]
    }
  },
  {
    "name": "abrir_app_celular",
    "description": "Abre um aplicativo instalado no celular pelo nome.",
    "input_schema": {"type": "object", "properties": {"nome": {"type": "string"}}, "required": ["nome"]}
  },
  {
    "name": "abrir_url_celular",
    "description": "Abre um site no navegador do celular.",
    "input_schema": {"type": "object", "properties": {"url": {"type": "string"}}, "required": ["url"]}
  },
  {
    "name": "lanterna",
    "description": "Liga ou desliga a lanterna do celular.",
    "input_schema": {"type": "object", "properties": {"ligar": {"type": "boolean"}}, "required": ["ligar"]}
  },
  {
    "name": "alarme",
    "description": "Cria um alarme no celular.",
    "input_schema": {"type": "object", "properties": {"hora": {"type": "integer"}, "minuto": {"type": "integer"}, "mensagem": {"type": "string"}}, "required": ["hora"]}
  },
  {
    "name": "timer",
    "description": "Inicia um timer (contagem regressiva) no celular.",
    "input_schema": {"type": "object", "properties": {"segundos": {"type": "integer"}, "mensagem": {"type": "string"}}, "required": ["segundos"]}
  }
]
"""
