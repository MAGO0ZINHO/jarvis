package com.jarvis.assistant

import android.content.Context

/** Configuracoes salvas no celular. */
class JarvisPrefs(context: Context) {
    private val p = context.getSharedPreferences("jarvis", Context.MODE_PRIVATE)

    private fun get(key: String, def: String = "") = p.getString(key, def) ?: def
    private fun set(key: String, value: String) = p.edit().putString(key, value).apply()

    var claudeKey: String get() = get("claudeKey"); set(v) = set("claudeKey", v)
    var picovoiceKey: String get() = get("picovoiceKey"); set(v) = set("picovoiceKey", v)
    var groqKey: String get() = get("groqKey"); set(v) = set("groqKey", v)
    var groqModel: String get() = get("groqModel", "llama-3.3-70b-versatile"); set(v) = set("groqModel", v)
    var model: String get() = get("model", "claude-haiku-5-5"); set(v) = set("model", v)
    var pcMac: String get() = get("pcMac"); set(v) = set("pcMac", v)
    var pcIp: String get() = get("pcIp"); set(v) = set("pcIp", v)
    var pcPort: String get() = get("pcPort", "8765"); set(v) = set("pcPort", v)
    var pcToken: String get() = get("pcToken"); set(v) = set("pcToken", v)
    var pcName: String get() = get("pcName"); set(v) = set("pcName", v)

    // Voz
    var voiceName: String get() = get("voiceName"); set(v) = set("voiceName", v)
    var pitch: Float get() = p.getFloat("pitch", 0.85f); set(v) = p.edit().putFloat("pitch", v).apply()
    var voiceFx: Boolean get() = p.getBoolean("voiceFx", true); set(v) = p.edit().putBoolean("voiceFx", v).apply()
    var rate: Float get() = p.getFloat("rate", 1.05f); set(v) = p.edit().putFloat("rate", v).apply()
}
