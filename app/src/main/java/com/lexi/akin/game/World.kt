package com.lexi.akin.game

import kotlin.math.exp
import kotlin.math.hypot

/** Kahraman: dünya birimlerinde konum, baktığı yön ve yürüyüş animasyonu için sayaç. */
class Hero {
    var x = 0f
    var y = 0f
    /** Baktığı yön (birim vektör). Durunca son yön korunur. */
    var faceX = 1f
    var faceY = 0f
    var moving = false
    /** Yürüdüğü toplam süre (adım sallanması bundan hesaplanır). */
    var walkTime = 0f
}

/**
 * Oyun dünyası. Android'e bağımlı değildir, birim testleriyle denenir.
 * Birimler: ekran yüksekliği her telefonda [VIEW_H] dünya birimidir.
 * Arazi sonsuzdur; canavarlar ve dövüş sonraki adımlarda buraya eklenecek.
 */
class World {
    val hero = Hero()
    /** Kameranın baktığı nokta (ekranın ortası). */
    var camX = 0f
    var camY = 0f
    var time = 0f

    /** Hareket girdisi: joystick yönü, her eksen -1..1. */
    var moveX = 0f
    var moveY = 0f

    fun update(dtRaw: Float) {
        // Takılma ya da arka plandan dönüşte kahraman ışınlanmasın
        val dt = dtRaw.coerceIn(0f, MAX_DT)
        time += dt

        var mx = moveX
        var my = moveY
        val len = hypot(mx, my)
        if (len > 1f) { mx /= len; my /= len }
        hero.moving = len > 0.001f
        if (hero.moving) {
            hero.x += mx * HERO_SPEED * dt
            hero.y += my * HERO_SPEED * dt
            hero.faceX = moveX / len
            hero.faceY = moveY / len
            hero.walkTime += dt
        }

        // Kamera kahramanı yumuşakça izler (kare hızından bağımsız)
        val k = 1f - exp(-CAM_FOLLOW * dt)
        camX += (hero.x - camX) * k
        camY += (hero.y - camY) * k
    }

    companion object {
        const val VIEW_H = 1080f
        const val HERO_SPEED = 420f
        const val HERO_RADIUS = 34f
        const val CAM_FOLLOW = 9f
        const val MAX_DT = 0.05f
    }
}

/**
 * Yüzen joystick: parmağın ilk dokunduğu yer merkez olur.
 * Çıkış [x], [y]: -1..1 (uzunluk en fazla 1). Ölü bölgenin içinde sıfırdır.
 */
class Joystick(var radius: Float = 150f, private val deadZone: Float = 0.12f) {
    var active = false
        private set
    var originX = 0f
        private set
    var originY = 0f
        private set
    var knobX = 0f
        private set
    var knobY = 0f
        private set
    var x = 0f
        private set
    var y = 0f
        private set

    fun down(px: Float, py: Float) {
        active = true
        originX = px; originY = py
        knobX = px; knobY = py
        x = 0f; y = 0f
    }

    fun move(px: Float, py: Float) {
        if (!active) return
        var dx = px - originX
        var dy = py - originY
        val d = hypot(dx, dy)
        // Parmak dairenin dışına taşarsa merkez parmağı izler: yön değiştirmek için geri gelmek gerekmez
        if (d > radius) {
            originX += dx / d * (d - radius)
            originY += dy / d * (d - radius)
            dx = px - originX; dy = py - originY
        }
        knobX = px; knobY = py
        val n = (hypot(dx, dy) / radius).coerceAtMost(1f)
        if (n < deadZone) { x = 0f; y = 0f; return }
        // Ölü bölgeden sonra 0'dan başlasın (ani sıçrama olmasın)
        val out = (n - deadZone) / (1f - deadZone)
        val l = hypot(dx, dy)
        x = dx / l * out
        y = dy / l * out
    }

    fun up() {
        active = false
        x = 0f; y = 0f
    }
}

/**
 * Sonsuz arazi: karolar ve üstündeki süsler (ağaç, kaya, çalı) konuma bağlı sabit rastgelelikle belirlenir,
 * yani aynı yere her dönüşte aynı şeyler görülür ve hiçbir şey saklanmaz.
 */
object Terrain {
    /** Bir zemin karosunun kenarı (dünya birimi). */
    const val TILE = 256f

    const val NONE = 0
    const val TREE = 1
    const val ROCK = 2
    const val BUSH = 3

    /** Karo (ix, iy) ve tuz için 0..1 arası sabit değer. */
    fun rand(ix: Int, iy: Int, salt: Int): Float {
        var h = ix * 374761393 + iy * 668265263 + salt * 1274126177
        h = (h xor (h ushr 13)) * 1103515245
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777216f
    }

    /** Karodaki çimen çeşidi: 0 ya da 1. */
    fun grass(ix: Int, iy: Int): Int = if (rand(ix, iy, 1) < 0.5f) 0 else 1

    /** Karodaki süs. Başlangıç noktasının çevresi boş bırakılır. */
    fun prop(ix: Int, iy: Int): Int {
        if (ix in -1..0 && iy in -1..0) return NONE
        val r = rand(ix, iy, 2)
        return when {
            r < 0.07f -> TREE
            r < 0.14f -> ROCK
            r < 0.20f -> BUSH
            else -> NONE
        }
    }

    /** Süsün dünyadaki yeri (tabanının ortası): karonun kenarlarından uzak, sabit bir nokta. */
    fun propX(ix: Int, iy: Int): Float = ix * TILE + 56f + rand(ix, iy, 3) * (TILE - 112f)
    fun propY(ix: Int, iy: Int): Float = iy * TILE + 56f + rand(ix, iy, 4) * (TILE - 112f)
}
