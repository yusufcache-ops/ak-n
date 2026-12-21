package com.lexi.akin

import android.app.Activity
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import com.lexi.akin.update.Updater

class MainActivity : Activity() {
    private lateinit var game: GameView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setDecorFitsSystemWindows(false)
        game = GameView(this)
        setContentView(game)
        hideBars()
        preferHighRefresh()
    }

    override fun onResume() {
        super.onResume()
        game.resume()
        Updater.check()
    }

    override fun onPause() {
        game.pause()
        super.onPause()
    }

    override fun onDestroy() {
        game.close()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideBars()
    }

    @Deprecated("Geri tuşu: ayarlar penceresini açar/kapatır")
    override fun onBackPressed() {
        if (!game.onBack()) @Suppress("DEPRECATION") super.onBackPressed()
    }

    /** Tam ekran: durum ve gezinme çubukları gizli, kenardan kaydırınca geçici görünür. */
    private fun hideBars() {
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /** Ekranın desteklediği en yüksek yenileme hızını (120 Hz) iste. */
    private fun preferHighRefresh() {
        val d = display ?: return
        val cur = d.mode
        val best = d.supportedModes
            .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
    }
}
