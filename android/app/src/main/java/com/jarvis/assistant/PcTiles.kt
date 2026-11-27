package com.jarvis.assistant

import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

/** Atalho no painel rápido do Android: liga o PC com um toque. */
class WakePcTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
    }

    override fun onClick() {
        val prefs = JarvisPrefs(this)
        Thread {
            val r = try { PcActions.wake(prefs, this) } catch (e: Exception) { "Erro: ${e.message}" }
            Handler(Looper.getMainLooper()).post { Toast.makeText(this, r, Toast.LENGTH_SHORT).show() }
        }.start()
    }
}

/** Atalho no painel rápido do Android: desliga o PC com um toque. */
class ShutdownPcTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
    }

    override fun onClick() {
        val prefs = JarvisPrefs(this)
        Thread {
            val r = PcActions.run(prefs, "desligar")
            Handler(Looper.getMainLooper()).post { Toast.makeText(this, r, Toast.LENGTH_SHORT).show() }
        }.start()
    }
}
