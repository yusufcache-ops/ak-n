package com.lexi.akin

import android.content.Context
import android.media.MediaPlayer

/**
 * Oyunun iki müziği: menü ve oyun. İkisi de kesintisiz döner. Geçişler yumuşaktır: her parçanın bir hedef ses düzeyi vardır,
 * gerçek düzey ona doğru kayar; düzeyi sıfıra inen parça duraklar (kaldığı yerden sürer).
 * Çalıcı açılamazsa (ses aygıtı yok, test ortamı) sessizce vazgeçilir: müzik oyunun çalışması için şart değildir.
 */
class Music(context: Context, ids: IntArray = intArrayOf(R.raw.muzik_menu, R.raw.muzik_oyun)) {
    private val players = arrayOfNulls<MediaPlayer>(ids.size)
    private val level = FloatArray(ids.size)
    private val target = FloatArray(ids.size)
    private var held = true

    init {
        for (i in ids.indices) players[i] = try {
            MediaPlayer.create(context, ids[i])?.apply { isLooping = true; setVolume(0f, 0f) }
        } catch (e: Exception) { null }
    }

    /** İstenen düzeyler (0..1): menü parçası ve oyun parçası. */
    fun aim(menu: Float, game: Float) { target.fill(0f); target[MENU] = menu; target[GAME] = game }

    /** Hikâye filmi: yalnızca [track]. hikâye parçası çalar (0, 1, 2...), öbürleri susar. */
    fun story(track: Int, vol: Float) { target.fill(0f); val i = STORY + track; if (i < target.size) target[i] = vol }

    /** Her karede çağrılır: düzeyleri hedefe doğru kaydırır, susan parçayı duraklatır, sesi gelen parçayı başlatır. */
    fun update(dt: Float) {
        if (held) return
        val step = dt / FADE
        for (i in players.indices) {
            val p = players[i] ?: continue
            val t = target[i]
            if (level[i] == t && (t > 0f) == p.isPlayingSafe()) continue
            level[i] = if (level[i] < t) minOf(t, level[i] + step) else maxOf(t, level[i] - step)
            try {
                if (level[i] > 0f) { p.setVolume(level[i], level[i]); if (!p.isPlaying) p.start() }
                else if (p.isPlaying) p.pause()
            } catch (e: IllegalStateException) { players[i] = null }
        }
    }

    private fun MediaPlayer.isPlayingSafe(): Boolean = try { isPlaying } catch (e: IllegalStateException) { false }

    /** Uygulama arka plana geçti: hemen susar. */
    fun hold() {
        held = true
        for (p in players) try { if (p != null && p.isPlaying) p.pause() } catch (e: IllegalStateException) {}
    }

    /** Uygulama öne geldi: düzeyler sıfırdan yeniden açılır. */
    fun release() { held = false; level.fill(0f) }

    fun close() {
        for (i in players.indices) { try { players[i]?.release() } catch (e: Exception) {}; players[i] = null }
    }

    companion object {
        const val MENU = 0
        const val GAME = 1
        const val STORY = 2
        /** Sesin tam açılma ya da kısılma süresi (saniye). */
        const val FADE = 1.2f
    }
}
