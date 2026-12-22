package com.lexi.akin

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import com.lexi.akin.game.World

/**
 * Ses efektleri: kısa sesler belleğe bir kez yüklenir ve üst üste çalınabilir. Aynı ses çok sık istenirse (bir vuruşta
 * on yaratık ölünce) araya en az [GAP] kadar süre konur; her çalışta perde çok az oynatılır ki tekrarlar makine gibi
 * durmasın. Ses aygıtı açılamazsa (test ortamı) sessizce vazgeçilir.
 */
class Sfx(context: Context) {
    private val pool: SoundPool? = try {
        SoundPool.Builder().setMaxStreams(12).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        ).build()
    } catch (e: Exception) { null }
    private val ids = IntArray(COUNT)
    private val last = LongArray(COUNT)
    private val rng = java.util.Random()
    /** Genel efekt düzeyi (0..1). */
    var volume = 1f

    init {
        val p = pool
        if (p != null) for (k in 0 until COUNT) ids[k] = try { p.load(context, RES[k], 1) } catch (e: Exception) { 0 }
    }

    fun play(k: Int) {
        val p = pool ?: return
        if (volume <= 0f || ids[k] == 0) return
        val now = SystemClock.uptimeMillis()
        if (now - last[k] < GAP[k]) return
        last[k] = now
        val v = VOL[k] * volume
        val rate = if (PITCH[k]) 0.94f + rng.nextFloat() * 0.12f else 1f
        try { p.play(ids[k], v, v, PRIO[k], 0, rate) } catch (e: Exception) {}
    }

    /** Dünyanın bu karede biriktirdiği olayları çalar ve sayaçları sıfırlar. */
    fun drain(w: World) {
        val s = w.snd
        for (k in 0 until World.SND_COUNT) if (s[k] > 0) { s[k] = 0; play(k) }
    }

    fun hold() { try { pool?.autoPause() } catch (e: Exception) {} }
    fun close() { try { pool?.release() } catch (e: Exception) {} }

    companion object {
        // İlk World.SND_COUNT ses dünyanın olaylarıdır (sıra World'deki SND_ sabitleriyle aynı); kalanı arayüz sesleri
        const val CLICK = World.SND_COUNT
        const val WINDOW = CLICK + 1
        const val BUY = CLICK + 2
        const val DENY = CLICK + 3
        const val OVER = CLICK + 4
        const val CARD = CLICK + 5
        const val COUNT = CLICK + 6

        private val RES = intArrayOf(
            R.raw.ses_kilic, R.raw.ses_isabet, R.raw.ses_kahraman_hasar, R.raw.ses_kahraman_olum,
            R.raw.ses_iskelet_olum, R.raw.ses_hortlak_olum, R.raw.ses_hayalet_olum, R.raw.ses_iskelet_olum, R.raw.ses_hortlak_olum,
            R.raw.ses_boss_olum, R.raw.ses_yarasa_olum, R.raw.ses_kurt_olum, R.raw.ses_dev_olum,
            R.raw.ses_ok, R.raw.ses_buyu, R.raw.ses_boss_vurus,
            R.raw.ses_yildirim, R.raw.ses_patlama, R.raw.ses_aura, R.raw.ses_veba,
            R.raw.ses_ruh, R.raw.ses_sikke, R.raw.ses_iksir, R.raw.ses_seviye, R.raw.ses_mizrak, R.raw.ses_ates,
            R.raw.ses_dugme, R.raw.ses_pencere, R.raw.ses_yukseltme, R.raw.ses_yetmiyor, R.raw.ses_bitti, R.raw.ses_kart,
        )
        // Sık çalan sesler kısık, seyrek ve önemli olanlar yüksek
        private val VOL = floatArrayOf(
            0.30f, 0.45f, 0.75f, 0.9f,
            0.40f, 0.40f, 0.40f, 0.40f, 0.40f,
            0.9f, 0.35f, 0.45f, 0.7f,
            0.5f, 0.5f, 0.8f,
            0.45f, 0.7f, 0.22f, 0.35f,
            0.28f, 0.45f, 0.6f, 0.85f, 0.5f, 0.5f,
            0.6f, 0.5f, 0.8f, 0.7f, 0.9f, 0.75f,
        )
        /** Aynı sesin iki çalışı arasındaki en kısa süre (ms). */
        private val GAP = longArrayOf(
            90, 70, 150, 0,
            110, 110, 110, 110, 110,
            0, 110, 110, 150,
            120, 120, 200,
            150, 250, 1000, 300,
            60, 70, 200, 300, 200, 250,
            60, 100, 100, 150, 500, 150,
        )
        private val PRIO = intArrayOf(
            1, 1, 3, 4,
            1, 1, 1, 1, 1,
            4, 1, 1, 2,
            2, 2, 3,
            2, 3, 0, 1,
            0, 1, 2, 4, 2, 2,
            3, 3, 3, 3, 4, 4,
        )
        /** Perdesi her çalışta hafifçe oynatılan sesler (sık tekrarlananlar). */
        private val PITCH = booleanArrayOf(
            true, true, true, false,
            true, true, true, true, true,
            false, true, true, true,
            true, true, true,
            true, true, true, true,
            true, true, false, false, true, true,
            false, false, false, false, false, false,
        )
    }
}
