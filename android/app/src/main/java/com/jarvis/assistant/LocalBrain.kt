package com.jarvis.assistant

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import org.json.JSONObject
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cérebro GRATUITO e offline: entende comandos em português por palavras-chave,
 * sem precisar de chave de API. Usado quando a chave do Claude está em branco.
 *
 * Entende comandos encadeados: "liga o PC e abre o Spotify".
 */
class LocalBrain(private val ctx: Context, private val tools: Tools) {

    private val audio = ctx.getSystemService(AudioManager::class.java)

    /** Resposta local, ou um aviso se não entendeu. */
    fun ask(raw: String): String = tryAsk(raw)
        ?: "Desculpe, ainda não sei responder isso sem a IA. Coloque a chave grátis da Groq nas Configurações para eu responder qualquer pergunta."

    /** Tenta entender como comando. Retorna null se não for um comando conhecido. */
    fun tryAsk(raw: String): String? {
        val text = norm(raw)
            .replace(Regex("^(ei|ok|e ai|oi)?\\s*(jarvis|jarbas)[,!. ]*"), "")
            .replace(Regex("\\be meia\\b"), ":30")
            .replace(Regex("\\be quinze\\b"), ":15")
            .replace(Regex("\\bmeio dia\\b"), "12")
            .replace(Regex("\\bponto com\\b"), ".com")
            .trim()
        if (text.isBlank()) return "Pois não, senhor?"

        val parts = text.split(Regex("\\s*(?:,|\\be depois\\b|\\bdepois\\b|\\be\\b)\\s+")).filter { it.isNotBlank() }
        val replies = mutableListOf<String>()
        var pcContext = false
        for (p in parts) {
            val r = handle(p, pcContext) ?: continue
            if (r.second) pcContext = true
            replies.add(r.first)
        }
        return if (replies.isEmpty()) null else replies.joinToString(" ")
    }

    /** Perguntas abertas ("o que é", "como", "por que"...) vão direto para a IA quando ela está configurada. */
    fun looksLikeQuestion(raw: String): Boolean {
        val t = norm(raw).replace(Regex("^(ei|ok|oi)?\\s*(jarvis|jarbas)[,!. ]*"), "")
        return Regex("^(o que|oque|quem|como|quando|por que|porque|pq|qual|quais|quanto|quantos|quantas|onde|me explica|explica|explique|me conta|conta|me fala|fala sobre|sabe|voce sabe|traduz|traduza|calcula|calcule|escreve|escreva|me ajuda|me de|me da|resume|resuma|crie|cria|faz uma|faca)\\b").containsMatchIn(t) ||
            t.endsWith("?")
    }

    private fun handle(t: String, pcCtx: Boolean): Pair<String, Boolean>? {
        val mentionsPc = has(t, "pc", "computador", "notebook", "maquina")
        val onPc = mentionsPc || (pcCtx && !has(t, "celular", "telefone"))

        return when {
            has(t, "ajuda", "o que voce faz", "comandos") -> Pair(HELP, false)

            has(t, "cancela", "cancelar", "cancele") && has(t, "desligamento", "desligar", "reiniciar") ->
                pc("cancelar_desligamento")
            (mentionsPc || has(t, "tela", "monitor")) && has(t, "desliga", "desligar", "apaga", "apague") && has(t, "tela", "monitor") ->
                pc("desligar_tela")
            mentionsPc && has(t, "desliga", "desligar", "desligue") && Regex("\\d+").containsMatchIn(wordsToDigits(t)) -> {
                val n = Regex("(\\d+)").find(wordsToDigits(t))!!.groupValues[1].toInt()
                pc("desligar_em", JSONObject().put("minutos", if (has(t, "hora", "horas")) n * 60 else n))
            }
            mentionsPc && has(t, "desliga", "desligar", "desligue") -> pc("desligar")
            mentionsPc && has(t, "hiberna", "hibernar", "hiberne") -> pc("hibernar")
            mentionsPc && has(t, "sair da conta", "deslogar", "logoff", "sai da conta") -> pc("sair_da_conta")
            has(t, "mensagem", "avisa", "avise") && onPc -> {
                val texto = t.replace(Regex(".*?\\b(mensagem|avisa|avise)\\b\\s*(no|na|pro|para o|para a)?\\s*(pc|computador)?\\s*(dizendo|falando|que)?\\s*"), "")
                pc("mensagem", JSONObject().put("texto", texto.ifBlank { "Mensagem do Jarvis" }))
            }
            mentionsPc && has(t, "reinicia", "reiniciar", "reinicie") -> pc("reiniciar")
            mentionsPc && has(t, "suspende", "suspender", "dormir") -> pc("suspender")
            mentionsPc && has(t, "bloqueia", "bloquear", "bloqueie", "trava", "travar") -> pc("bloquear")
            mentionsPc && has(t, "status", "esta ligado", "ta ligado", "online") -> Pair(tool("status_pc"), true)
            mentionsPc && has(t, "liga", "ligar", "ligue", "acorda", "acende", "inicia", "iniciar") ->
                Pair(tool("ligar_pc"), true)

            has(t, "lanterna", "flash") ->
                Pair(tool("lanterna", JSONObject().put("ligar", !has(t, "desliga", "desligar", "apaga", "apague"))), false)

            has(t, "volume", "som", "mudo", "silencia", "silenciar", "muta", "mutar") -> volume(t, onPc)

            has(t, "proxima", "pula", "pular", "avanca") -> media("proxima", KeyEvent.KEYCODE_MEDIA_NEXT, onPc)
            has(t, "anterior") || (has(t, "volta", "voltar") && has(t, "musica", "faixa")) ->
                media("anterior", KeyEvent.KEYCODE_MEDIA_PREVIOUS, onPc)
            has(t, "pausa", "pause", "pausar", "continua", "continuar", "play", "despausa", "solta") ->
                media("play_pause", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, onPc)

            has(t, "me acorda", "despertador", "alarme", "desperta", "despertar") -> alarm(t)
            has(t, "timer", "temporizador", "cronometro", "contagem") -> timer(t)

            has(t, "que horas", "horas sao") ->
                Pair("São ${SimpleDateFormat("HH:mm", PT).format(Date())}.", false)
            has(t, "que dia", "data de hoje", "dia e hoje") ->
                Pair("Hoje é ${SimpleDateFormat("EEEE, d 'de' MMMM", PT).format(Date())}.", false)

            has(t, "abre", "abrir", "abra", "inicia", "iniciar", "executa", "executar", "entra", "entrar", "coloca", "bota") ->
                open(t, onPc)

            has(t, "obrigado", "obrigada", "valeu") -> Pair("Às ordens, senhor.", false)
            has(t, "oi", "ola", "bom dia", "boa tarde", "boa noite", "tudo bem", "esta ai", "ta ai") ->
                Pair("Às suas ordens, senhor. Como posso ajudar?", false)
            else -> null
        }
    }

    // ---------- Ações ----------

    private fun pc(acao: String, extra: JSONObject = JSONObject()): Pair<String, Boolean> =
        Pair(tool("comando_pc", extra.put("acao", acao)), true)

    private fun tool(name: String, input: JSONObject = JSONObject()): String = try {
        friendly(tools.execute(name, input))
    } catch (e: Exception) {
        "Não consegui: ${e.message}"
    }

    private fun volume(t: String, onPc: Boolean): Pair<String, Boolean> {
        val dir = when {
            has(t, "mudo", "silencia", "silenciar", "muta", "mutar", "tira o som") -> "mudo"
            has(t, "diminui", "diminuir", "abaixa", "abaixar", "baixa", "baixar", "menos") -> "baixar"
            else -> "subir"
        }
        if (onPc) return pc("volume", JSONObject().put("direcao", dir).put("passos", 6))
        when (dir) {
            "mudo" -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
            else -> repeat(3) {
                audio.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    if (dir == "subir") AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                    if (it == 0) AudioManager.FLAG_SHOW_UI else 0,
                )
            }
        }
        return Pair(if (dir == "mudo") "Som do celular silenciado." else "Volume ajustado.", false)
    }

    private fun media(tecla: String, keyCode: Int, onPc: Boolean): Pair<String, Boolean> {
        if (onPc) return pc("midia", JSONObject().put("tecla", tecla))
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        return Pair("Feito.", false)
    }

    private fun alarm(raw: String): Pair<String, Boolean> {
        val t = wordsToDigits(raw)
        val m = Regex("(\\d{1,2})(?:\\s*(?::|h|horas?)\\s*(\\d{1,2}))?").find(t)
            ?: return Pair("Para que horas devo colocar o alarme?", false)
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toIntOrNull() ?: 0
        if (has(t, "tarde", "noite") && h < 12) h += 12
        val r = tool("alarme", JSONObject().put("hora", h % 24).put("minuto", min).put("mensagem", "Jarvis"))
        return Pair(if (r.startsWith("Alarme")) "Alarme marcado para ${"%02d:%02d".format(h % 24, min)}." else r, false)
    }

    private fun timer(raw: String): Pair<String, Boolean> {
        val t = wordsToDigits(raw)
        var secs = 0
        Regex("(\\d+)\\s*(segundos?|minutos?|horas?)").findAll(t).forEach {
            val n = it.groupValues[1].toInt()
            secs += when {
                it.groupValues[2].startsWith("seg") -> n
                it.groupValues[2].startsWith("min") -> n * 60
                else -> n * 3600
            }
        }
        if (has(t, "meia hora")) secs += 1800
        if (secs == 0) return Pair("De quanto tempo é o timer?", false)
        return Pair(tool("timer", JSONObject().put("segundos", secs).put("mensagem", "Jarvis")), false)
    }

    private fun open(t: String, onPc: Boolean): Pair<String, Boolean> {
        var name = t.replace(
            Regex(".*?\\b(abre|abrir|abra|inicia|iniciar|executa|executar|entra|entrar|coloca|bota)\\b\\s+(?:(no|na|o|a|os|as|em|um|uma)\\s+)?"),
            "",
        )
        name = name
            .replace(Regex("\\b(no|na|do|da|pelo|pela|em)\\s+(pc|computador|notebook|celular|telefone)\\b"), "")
            .replace(Regex("\\b(o|a)?\\s*(aplicativo|app|programa|site|jogo)\\b"), "")
            .trim()
            .replace(Regex("^(do|da|de)\\s+"), "")
        if (name.isBlank() || name == t) return Pair("O que devo abrir?", onPc)

        val isSite = Regex("\\.(com|br|net|org|tv|io)\\b").containsMatchIn(name) || has(t, "site")
        if (isSite) {
            var url = name.replace(" ", "")
            if (!url.contains('.')) url += ".com"
            return if (onPc) pc("abrir_url", JSONObject().put("url", url))
            else Pair(tool("abrir_url_celular", JSONObject().put("url", url)), false)
        }
        return if (onPc) pc("abrir_app", JSONObject().put("nome", name))
        else Pair(tool("abrir_app_celular", JSONObject().put("nome", name)), false)
    }

    // ---------- Utilidades ----------

    /** Transforma a resposta JSON do PC em frase falável. */
    private fun friendly(res: String): String = try {
        val j = JSONObject(res)
        when {
            j.has("msg") -> j.getString("msg") + "."
            j.has("erro") -> "O PC respondeu com erro: ${j.getString("erro")}."
            else -> res
        }
    } catch (_: Exception) {
        res
    }

    private fun has(t: String, vararg words: String) = words.any { Regex("\\b$it\\b").containsMatchIn(t) }

    private fun wordsToDigits(t: String): String {
        var s = " $t "
        NUMBERS.forEach { (w, n) -> s = s.replace(Regex("\\b$w\\b"), n.toString()) }
        return s.trim()
    }

    private fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase().trim()

    companion object {
        private val PT = Locale("pt", "BR")
        private val NUMBERS = listOf(
            "quarenta" to 40, "trinta" to 30, "vinte" to 20, "quinze" to 15, "doze" to 12, "onze" to 11,
            "dez" to 10, "nove" to 9, "oito" to 8, "sete" to 7, "seis" to 6, "cinco" to 5, "quatro" to 4,
            "tres" to 3, "dois" to 2, "duas" to 2, "uma" to 1, "um" to 1,
        )
        private const val HELP =
            "Eu sei ligar, desligar, reiniciar, suspender e bloquear o PC; abrir programas e sites no PC ou no celular; " +
                "controlar volume e música; ligar a lanterna; criar alarmes e timers; e dizer a hora. " +
                "Por exemplo: liga o PC e abre o Spotify."
    }
}
