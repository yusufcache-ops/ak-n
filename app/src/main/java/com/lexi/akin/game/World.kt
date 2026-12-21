package com.lexi.akin.game

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Kahraman: dünya birimlerinde konum, can ve animasyon sayaçları. */
class Hero {
    var x = 0f
    var y = 0f
    /** Baktığı yön (birim vektör). Durunca son yön korunur. */
    var faceX = 1f
    var faceY = 0f
    /** Görselin baktığı yön, 0..7 ([World.dir8]): yürürken yürüdüğü, vururken vurduğu yön. Başta güney (ekrana dönük). */
    var dir = 2
    var moving = false
    /** Yürüdüğü toplam süre (adım kareleri bundan seçilir). */
    var walkTime = 0f

    var hp = World.HERO_HP
    var dead = false
    /** Öldükten sonra geçen süre. */
    var deadTime = 0f
    /** Hasar aldıktan sonra kısa süre yeniden hasar almaz (> 0 iken). */
    var invuln = 0f
    /** Hasar görseli için kalan süre. */
    var hurtTime = 0f
    /** Bir sonraki vuruşa kalan süre. */
    var cooldown = 0.4f
    /** Vuruş animasyonunda geçen süre; [World.ATTACK_ANIM] ve üstü = vuruş yok. */
    var attackTime = World.ATTACK_ANIM
    /** Son vuruşun yönü (birim vektör). */
    var attackX = 1f
    var attackY = 0f
    /** Kılıç savruldu ama henüz değmedi: hasar [World.HIT_DELAY] sonra verilir. */
    var hitPending = false
}

/** Canavar türü: hız, can, hasar, çarpışma yarıçapı. */
class EnemyType(val speed: Float, val hp: Float, val damage: Float, val radius: Float)

/**
 * Oyun dünyası. Android'e bağımlı değildir, birim testleriyle denenir.
 * Birimler: 2 dünya birimi = 1 sanat pikseli (48 piksellik karakter 96 birim boyundadır). Arazi sonsuzdur.
 * Canavarlar sabit boyutlu dizilerde tutulur: oyun sırasında bellek ayrılmaz.
 */
class World(seed: Long = System.nanoTime()) {
    private val rng = Random(seed)

    val hero = Hero()
    /** Kameranın baktığı nokta (ekranın ortası). */
    var camX = 0f
    var camY = 0f
    /** Oyun süresi (saniye); kahraman ölünce durur. */
    var time = 0f
    var kills = 0
    /** Kahraman öldü ve ölüm animasyonu bitti. */
    var over = false
        private set

    /** Hareket girdisi: joystick yönü, her eksen -1..1. */
    var moveX = 0f
    var moveY = 0f
    /** Ekranın görünen boyutu (dünya birimi): canavarlar ekranın dışında doğar. */
    var viewW = 2340f
    var viewH = 1080f

    // Canavarlar: i. canavarın verisi her dizinin i. elemanında. Canlılar ve ölmekte olanlar karışıktır.
    var enemyCount = 0
        private set
    val ex = FloatArray(MAX_ENEMIES)
    val ey = FloatArray(MAX_ENEMIES)
    val ehp = FloatArray(MAX_ENEMIES)
    val etype = IntArray(MAX_ENEMIES)
    /** Ölüm animasyonunda kalan süre; 0 = canlı. */
    val edying = FloatArray(MAX_ENEMIES)
    /** Adım karesi herkes için aynı anda değişmesin diye kişisel kayma. */
    val ephase = FloatArray(MAX_ENEMIES)

    // Vuruş kıvılcımları (kısa ömürlü efekt), halka dizi
    val sparkX = FloatArray(MAX_SPARKS)
    val sparkY = FloatArray(MAX_SPARKS)
    /** Kıvılcımın yaşı; [SPARK_LIFE] ve üstü = sönmüş. */
    val sparkAge = FloatArray(MAX_SPARKS) { SPARK_LIFE }
    private var sparkNext = 0

    private var spawnTimer = 1.5f

    fun update(dtRaw: Float) {
        // Takılma ya da arka plandan dönüşte kahraman ışınlanmasın
        val dt = dtRaw.coerceIn(0f, MAX_DT)
        val h = hero

        if (h.dead) {
            h.deadTime += dt
            if (h.deadTime >= DEATH_DELAY) over = true
        } else {
            time += dt
            moveHero(dt)
            spawn(dt)
        }
        if (h.invuln > 0f) h.invuln -= dt
        if (h.hurtTime > 0f) h.hurtTime -= dt
        if (h.attackTime < ATTACK_ANIM) h.attackTime += dt

        moveEnemies(dt)
        if (!h.dead) attack(dt)
        for (i in 0 until MAX_SPARKS) if (sparkAge[i] < SPARK_LIFE) sparkAge[i] += dt

        // Kamera kahramanı yumuşakça izler (kare hızından bağımsız)
        val k = 1f - exp(-CAM_FOLLOW * dt)
        camX += (h.x - camX) * k
        camY += (h.y - camY) * k
    }

    private fun moveHero(dt: Float) {
        val h = hero
        var mx = moveX
        var my = moveY
        val len = hypot(mx, my)
        if (len > 1f) { mx /= len; my /= len }
        h.moving = len > 0.001f
        if (h.moving) {
            h.x += mx * HERO_SPEED * dt
            h.y += my * HERO_SPEED * dt
            h.faceX = moveX / len
            h.faceY = moveY / len
            h.walkTime += dt
            if (h.attackTime >= ATTACK_ANIM) h.dir = dir8(h.faceX, h.faceY)
        }
    }

    // ---------------------------------------------------------------- canavarlar

    /** Yeni canavarlar arasındaki süre: oyun ilerledikçe kısalır. */
    fun spawnInterval(): Float {
        val p = min(time / RAMP_TIME, 1f)
        return SPAWN_SLOW + (SPAWN_FAST - SPAWN_SLOW) * p
    }

    private fun spawn(dt: Float) {
        spawnTimer -= dt
        while (spawnTimer <= 0f) {
            spawnTimer += spawnInterval()
            if (enemyCount >= MAX_ENEMIES) continue
            // Ekranın köşesinden de uzakta, kahramanın çevresindeki bir çemberde
            val dist = hypot(viewW, viewH) / 2f + SPAWN_MARGIN
            val a = rng.nextFloat() * 2f * PI.toFloat()
            // Hayaletler 20., hortlaklar 40. saniyeden sonra, giderek artan oranda gelir
            val wraithChance = ((time - 20f) / 100f).coerceIn(0f, 1f) * 0.25f
            val ghoulChance = ((time - 40f) / 120f).coerceIn(0f, 1f) * 0.2f
            val r = rng.nextFloat()
            val type = when {
                r < wraithChance -> WRAITH
                r < wraithChance + ghoulChance -> GHOUL
                else -> SKELETON
            }
            addEnemy(type, hero.x + cos(a) * dist, hero.y + sin(a) * dist)
        }
    }

    fun addEnemy(type: Int, x: Float, y: Float): Int {
        val i = enemyCount
        if (i >= MAX_ENEMIES) return -1
        ex[i] = x; ey[i] = y
        etype[i] = type
        ehp[i] = TYPES[type].hp
        edying[i] = 0f
        ephase[i] = rng.nextFloat()
        enemyCount++
        return i
    }

    private fun removeEnemy(i: Int) {
        val last = enemyCount - 1
        ex[i] = ex[last]; ey[i] = ey[last]
        ehp[i] = ehp[last]; etype[i] = etype[last]
        edying[i] = edying[last]; ephase[i] = ephase[last]
        enemyCount = last
    }

    private fun moveEnemies(dt: Float) {
        val h = hero
        var i = 0
        while (i < enemyCount) {
            if (edying[i] > 0f) {
                edying[i] -= dt
                if (edying[i] <= 0f) { removeEnemy(i); continue }
                i++; continue
            }
            val t = TYPES[etype[i]]
            val dx = h.x - ex[i]
            val dy = h.y - ey[i]
            val d = sqrt(dx * dx + dy * dy)
            val touch = HERO_RADIUS + t.radius
            // Kahramana değene kadar yürür (ölü kahramanın üstüne yığılmaz, yerinde bekler)
            if (d > touch * 0.85f && !h.dead && d > 0.001f) {
                val step = min(t.speed * dt, d - touch * 0.85f)
                ex[i] += dx / d * step
                ey[i] += dy / d * step
            }
            if (d < touch && !h.dead && h.invuln <= 0f) hurtHero(t.damage)
            i++
        }
        separate()
    }

    /** Canavarlar üst üste binmesin: çakışan çiftleri birbirinden iter. */
    private fun separate() {
        val n = enemyCount
        for (i in 0 until n) {
            if (edying[i] > 0f) continue
            val ri = TYPES[etype[i]].radius
            for (j in i + 1 until n) {
                if (edying[j] > 0f) continue
                val minD = ri + TYPES[etype[j]].radius
                val dx = ex[j] - ex[i]
                if (dx > minD || dx < -minD) continue
                val dy = ey[j] - ey[i]
                if (dy > minD || dy < -minD) continue
                val d2 = dx * dx + dy * dy
                if (d2 >= minD * minD) continue
                if (d2 < 0.0001f) { ex[j] += 1f; continue } // tam üst üste: hafifçe ayır
                val d = sqrt(d2)
                val push = (minD - d) * 0.5f * SEPARATION
                val px = dx / d * push
                val py = dy / d * push
                ex[i] -= px; ey[i] -= py
                ex[j] += px; ey[j] += py
            }
        }
    }

    private fun hurtHero(damage: Float) {
        val h = hero
        h.hp -= damage
        h.invuln = INVULN_TIME
        h.hurtTime = HURT_TIME
        if (h.hp <= 0f) {
            h.hp = 0f
            h.dead = true
            h.moving = false
        }
    }

    // ---------------------------------------------------------------- vuruş

    /**
     * Otomatik vuruş: menzilde canavar varsa en yakınına doğru kılıç savurur.
     * Hasar savurmanın ortasında ([HIT_DELAY] sonra) verilir; o anda yaydaki herkes hasar alır.
     */
    private fun attack(dt: Float) {
        val h = hero
        if (h.hitPending && h.attackTime >= HIT_DELAY) { h.hitPending = false; strike() }
        if (h.cooldown > 0f) { h.cooldown -= dt; if (h.cooldown > 0f) return }

        var best = -1
        var bestD = Float.MAX_VALUE
        for (i in 0 until enemyCount) {
            if (edying[i] > 0f) continue
            val d = hypot(ex[i] - h.x, ey[i] - h.y) - TYPES[etype[i]].radius
            if (d < bestD) { bestD = d; best = i }
        }
        if (best < 0 || bestD > ATTACK_RANGE) return

        val tx = ex[best] - h.x
        val ty = ey[best] - h.y
        val tl = hypot(tx, ty)
        if (tl > 0.001f) { h.attackX = tx / tl; h.attackY = ty / tl }
        h.attackTime = 0f
        h.cooldown = ATTACK_INTERVAL
        h.hitPending = true
        h.dir = dir8(h.attackX, h.attackY)
    }

    /** Kılıç değdi: vuruş yönündeki yayda ve menzilde olan herkes hasar alır. */
    private fun strike() {
        val h = hero
        for (i in 0 until enemyCount) {
            if (edying[i] > 0f) continue
            val dx = ex[i] - h.x
            val dy = ey[i] - h.y
            val d = hypot(dx, dy)
            if (d - TYPES[etype[i]].radius > ATTACK_RANGE) continue
            // Yayın içinde mi: vuruş yönüyle arasındaki açı (çok yakındakiler her zaman içinde)
            if (d > HERO_RADIUS && (dx * h.attackX + dy * h.attackY) / d < ATTACK_ARC_COS) continue
            ehp[i] -= ATTACK_DAMAGE
            spark(ex[i], ey[i] - 30f)
            if (ehp[i] <= 0f) {
                edying[i] = DYING_TIME
                kills++
            } else if (d > 0.001f) {
                // Ölmeyen geri savrulur
                ex[i] += dx / d * KNOCKBACK
                ey[i] += dy / d * KNOCKBACK
            }
        }
    }

    private fun spark(x: Float, y: Float) {
        sparkX[sparkNext] = x; sparkY[sparkNext] = y
        sparkAge[sparkNext] = 0f
        sparkNext = (sparkNext + 1) % MAX_SPARKS
    }

    companion object {
        const val MAX_DT = 0.05f
        const val CAM_FOLLOW = 9f

        const val HERO_SPEED = 420f
        const val HERO_RADIUS = 28f
        const val HERO_HP = 100f
        const val INVULN_TIME = 0.5f
        const val HURT_TIME = 0.25f
        const val DEATH_DELAY = 1.4f

        const val ATTACK_INTERVAL = 0.6f
        /** Saldırı animasyonunun süresi (6 kare). */
        const val ATTACK_ANIM = 0.36f
        /** Savurmanın başından kılıcın değdiği ana kadar geçen süre. */
        const val HIT_DELAY = 0.15f
        /** Kahramanın merkezinden canavarın kenarına en fazla uzaklık. */
        const val ATTACK_RANGE = 150f
        /** Yayın yarı açısı 75 derece. */
        const val ATTACK_ARC_COS = 0.2588f
        const val ATTACK_DAMAGE = 10f
        const val KNOCKBACK = 46f

        const val MAX_ENEMIES = 400
        const val DYING_TIME = 0.9f
        const val SEPARATION = 0.6f
        const val SPAWN_MARGIN = 140f
        const val SPAWN_SLOW = 1.1f
        const val SPAWN_FAST = 0.22f
        /** Doğma hızının en yükseğe çıktığı süre (saniye). */
        const val RAMP_TIME = 240f

        const val MAX_SPARKS = 24
        const val SPARK_LIFE = 0.22f

        /**
         * Yön vektörünü 8 yönden birine çevirir: 0 doğu, 1 güneydoğu, 2 güney, 3 güneybatı,
         * 4 batı, 5 kuzeybatı, 6 kuzey, 7 kuzeydoğu (y aşağı doğru artar).
         */
        fun dir8(x: Float, y: Float): Int {
            val step = Math.round(atan2(y, x) / (PI.toFloat() / 4f))
            return ((step % 8) + 8) % 8
        }

        /** Yön vektörünü 4 yönden birine çevirir: 0 doğu, 1 güney, 2 batı, 3 kuzey (canavarlar için). */
        fun dir4(x: Float, y: Float): Int =
            if (x * x >= y * y) (if (x >= 0f) 0 else 2) else (if (y >= 0f) 1 else 3)

        const val SKELETON = 0
        const val GHOUL = 1
        const val WRAITH = 2
        val TYPES = arrayOf(
            EnemyType(speed = 150f, hp = 10f, damage = 8f, radius = 22f),   // iskelet: zayıf, kalabalık
            EnemyType(speed = 95f, hp = 30f, damage = 14f, radius = 28f),   // hortlak: yavaş, dayanıklı, üç vuruşta ölür
            EnemyType(speed = 235f, hp = 10f, damage = 6f, radius = 20f),   // hayalet: hızlı, kırılgan
        )
    }
}

/**
 * Sabit joystick: merkezi ekranda hep aynı yerdedir ([setCenter]).
 * Çıkış [x], [y]: -1..1 (uzunluk en fazla 1). Ölü bölgenin içinde sıfırdır.
 */
class Joystick(val radius: Float = 100f, private val deadZone: Float = 0.12f) {
    var active = false
        private set
    var centerX = 0f
        private set
    var centerY = 0f
        private set
    var x = 0f
        private set
    var y = 0f
        private set

    fun setCenter(cx: Float, cy: Float) { centerX = cx; centerY = cy }

    /** Parmak (px, py) noktasında: basınca ve sürükledikçe çağrılır. */
    fun touch(px: Float, py: Float) {
        active = true
        val dx = px - centerX
        val dy = py - centerY
        val l = hypot(dx, dy)
        val n = (l / radius).coerceAtMost(1f)
        if (n < deadZone) { x = 0f; y = 0f; return }
        // Ölü bölgeden sonra 0'dan başlasın (ani sıçrama olmasın)
        val out = (n - deadZone) / (1f - deadZone)
        x = dx / l * out
        y = dy / l * out
    }

    fun up() {
        active = false
        x = 0f; y = 0f
    }
}

/**
 * Sonsuz arazi: zemin (çimen ve toprak yollar) ile üstündeki süsler konuma bağlı sabit rastgelelikle belirlenir,
 * yani aynı yere her dönüşte aynı şeyler görülür ve hiçbir şey saklanmaz.
 */
object Terrain {
    /** Süslerin yerleştirildiği hücrenin kenarı (dünya birimi): her hücrede en fazla bir süs olur. */
    const val TILE = 256f
    /** Bir zemin karosunun kenarı (dünya birimi; 32 sanat pikseli). */
    const val GROUND = 64f

    const val NONE = 0
    const val TREE = 1
    const val ROCK = 2
    const val BUSH = 3
    const val GRAVE = 4
    const val BONES = 5
    const val WALL = 6
    const val TORCH = 7

    /** Karo (ix, iy) ve tuz için 0..1 arası sabit değer. */
    fun rand(ix: Int, iy: Int, salt: Int): Float {
        var h = ix * 374761393 + iy * 668265263 + salt * 1274126177
        h = (h xor (h ushr 13)) * 1103515245
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777216f
    }

    /** Yumuşak gürültü: (x, y) noktasında 0..1; [PATH_PERIOD] karoda bir değişir. */
    private fun noise(x: Int, y: Int): Float {
        val gx = Math.floorDiv(x, PATH_PERIOD); val gy = Math.floorDiv(y, PATH_PERIOD)
        var fx = Math.floorMod(x, PATH_PERIOD) / PATH_PERIOD.toFloat()
        var fy = Math.floorMod(y, PATH_PERIOD) / PATH_PERIOD.toFloat()
        fx = fx * fx * (3f - 2f * fx); fy = fy * fy * (3f - 2f * fy)
        val a = rand(gx, gy, 9); val b = rand(gx + 1, gy, 9)
        val c = rand(gx, gy + 1, 9); val d = rand(gx + 1, gy + 1, 9)
        return (a + (b - a) * fx) * (1f - fy) + (c + (d - c) * fx) * fy
    }

    /**
     * Zemin karolarının köşesi (vx, vy) toprak mı. Gürültünün orta değerine yakın yerler toprak sayılır:
     * bu, arazide kıvrılarak dolaşan yollar verir.
     */
    fun isDirt(vx: Int, vy: Int): Boolean {
        val n = noise(vx, vy)
        return n > 0.5f - PATH_WIDTH && n < 0.5f + PATH_WIDTH
    }

    /**
     * Karonun (ix, iy) köşe kodu: KB*8 + KD*4 + GB*2 + GD, köşe çimense 1, topraksa 0.
     * Zemin atlasında karo bu sıradadır (0 = tamamı toprak, 15 = tamamı çimen).
     */
    fun groundCode(ix: Int, iy: Int): Int =
        (if (isDirt(ix, iy)) 0 else 8) + (if (isDirt(ix + 1, iy)) 0 else 4) +
            (if (isDirt(ix, iy + 1)) 0 else 2) + (if (isDirt(ix + 1, iy + 1)) 0 else 1)

    /** Hücredeki süs. Başlangıç noktasının çevresi boş bırakılır. */
    fun prop(ix: Int, iy: Int): Int {
        if (ix in -1..0 && iy in -1..0) return NONE
        val r = rand(ix, iy, 2)
        return when {
            r < 0.06f -> TREE
            r < 0.11f -> ROCK
            r < 0.16f -> BUSH
            r < 0.19f -> GRAVE
            r < 0.22f -> BONES
            r < 0.24f -> WALL
            r < 0.25f -> TORCH
            else -> NONE
        }
    }

    /** Süsün dünyadaki yeri (tabanının ortası): hücrenin kenarlarından uzak, sabit bir nokta. */
    fun propX(ix: Int, iy: Int): Float = ix * TILE + 56f + rand(ix, iy, 3) * (TILE - 112f)
    fun propY(ix: Int, iy: Int): Float = iy * TILE + 56f + rand(ix, iy, 4) * (TILE - 112f)

    private const val PATH_PERIOD = 12
    private const val PATH_WIDTH = 0.045f
}
