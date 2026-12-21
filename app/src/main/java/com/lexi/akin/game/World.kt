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

/**
 * Canavar türü: hız, can, hasar, çarpışma yarıçapı. [range] > 0 ise uzaktan saldırır: kahramana o kadar yaklaşıp durur,
 * [reload] saniyede bir [shotSpeed] hızında mermi atar (hasarı [damage]); değerek hasar vermez.
 */
class EnemyType(
    val speed: Float, val hp: Float, val damage: Float, val radius: Float,
    val range: Float = 0f, val reload: Float = 0f, val shotSpeed: Float = 0f,
)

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
    /** Bir sonraki atışa (okçu, büyücü) ya da savurmaya (boss) kalan süre. */
    val etimer = FloatArray(MAX_ENEMIES)
    /** Saldırı animasyonunda (boss savurması, ok ya da büyü atışı) geçen süre; türün [ATTACK_TIME] değeri ve üstü = saldırmıyor. */
    val eattack = FloatArray(MAX_ENEMIES)
    /** Bu karede yürüdü mü (duranlar adım atmasın). */
    val emove = BooleanArray(MAX_ENEMIES)
    /** Yarasaların uçuş hızı (sürü düz bir hat boyunca geçer); diğer türlerde kullanılmaz. */
    val evx = FloatArray(MAX_ENEMIES)
    val evy = FloatArray(MAX_ENEMIES)

    // Düşman mermileri (ok, büyü): sabit dizi, ömrü biten yer yeniden kullanılır
    val shotX = FloatArray(MAX_SHOTS)
    val shotY = FloatArray(MAX_SHOTS)
    val shotVX = FloatArray(MAX_SHOTS)
    val shotVY = FloatArray(MAX_SHOTS)
    /** Mermiyi atan canavarın türü ([ARCHER] ya da [MAGE]). */
    val shotType = IntArray(MAX_SHOTS)
    /** Kalan ömür; 0 ve altı = boş. */
    val shotLife = FloatArray(MAX_SHOTS)

    // Vuruş kıvılcımları (kısa ömürlü efekt), halka dizi
    val sparkX = FloatArray(MAX_SPARKS)
    val sparkY = FloatArray(MAX_SPARKS)
    /** Kıvılcımın yaşı; [SPARK_LIFE] ve üstü = sönmüş. */
    val sparkAge = FloatArray(MAX_SPARKS) { SPARK_LIFE }
    private var sparkNext = 0

    // Ganimet: ölen canavarlardan düşer, kahraman yaklaşınca ona doğru çekilir. Halka dizi: dolunca en eskisi silinir.
    val lootX = FloatArray(MAX_LOOT)
    val lootY = FloatArray(MAX_LOOT)
    /** [SOUL], [COIN] ya da [POTION]. */
    val lootKind = IntArray(MAX_LOOT)
    val lootLive = BooleanArray(MAX_LOOT)
    /** Yerde geçirdiği süre (görselin salınması için). */
    val lootAge = FloatArray(MAX_LOOT)
    private var lootNext = 0
    /** Toplanan ruhlar bu seviyede ([xp] / [xpNeed]), seviye ve sikke. */
    var xp = 0
        private set
    var level = 1
        private set
    var coins = 0
        private set

    // Saldırı yetenekleri: her seviye atlayışta üç seçenekten biri alınır. Her yeteneğin [MAX_POWER] kademesi vardır;
    // son kademede nihai hâline dönüşür (görünüşü ve davranışı değişir).
    /** Saldırı yeteneklerinin kademesi ([ORBIT] ... sırasıyla), 0 = alınmamış. */
    val power = IntArray(POWER_COUNT)
    /** Kalıcı karakter yükseltmelerinin kademesi ([SKILL_DAMAGE] ...). Oyun içinde sunulmaz: sikke sistemine ayrıldı. */
    val skill = IntArray(SKILL_COUNT)
    /** Seçilmeyi bekleyen yetenek sayısı (> 0 iken oyun ekranı seçim penceresini açar ve dünyayı durdurur). */
    var pendingChoices = 0
        private set
    /** Sunulan seçenekler: ilk [offerCount] tanesi geçerlidir. */
    val offer = IntArray(3)
    var offerCount = 0
        private set
    /** Kahramanın en yüksek canı (Demir Beden artırır). */
    var maxHp = HERO_HP
        private set

    fun damage(): Float = ATTACK_DAMAGE * (1f + 0.25f * skill[SKILL_DAMAGE])
    fun attackInterval(): Float {
        var t = ATTACK_INTERVAL
        repeat(skill[SKILL_HASTE]) { t *= 0.88f }
        return t.coerceAtLeast(ATTACK_ANIM + 0.02f)
    }
    fun heroSpeed(): Float = HERO_SPEED * (1f + 0.08f * skill[SKILL_SPEED])
    fun attackRange(): Float = ATTACK_RANGE * (1f + 0.12f * skill[SKILL_REACH])
    /** Yayın yarı açısının kosinüsü: Geniş Yay her kademede 6 derece açar (75 dereceden başlar). */
    fun attackArcCos(): Float = cos((75f + 6f * skill[SKILL_REACH]) * PI.toFloat() / 180f)
    fun magnetRange(): Float = MAGNET_RANGE * (1f + 0.4f * skill[SKILL_MAGNET])

    // Düşman başına: dönen kılıcın ve baltanın aynı düşmana yeniden vurabilmesine kalan süre, sersemleme süresi
    val ehitA = FloatArray(MAX_ENEMIES)
    val ehitB = FloatArray(MAX_ENEMIES)
    val estun = FloatArray(MAX_ENEMIES)

    private val pcd = FloatArray(POWER_COUNT)
    /** Dönen kılıçların açısı (radyan) ve nihai baltaların zamanı. */
    var orbitAngle = 0f
        private set
    var spiralTime = 0f
        private set

    // Kahramanın mermileri (ruh küreleri ve baltalar)
    val boltX = FloatArray(MAX_BOLTS)
    val boltY = FloatArray(MAX_BOLTS)
    val boltVX = FloatArray(MAX_BOLTS)
    val boltVY = FloatArray(MAX_BOLTS)
    /** [ORB] ya da [AXE]. */
    val boltKind = IntArray(MAX_BOLTS)
    /** Kalan ömür; 0 ve altı = boş. */
    val boltLife = FloatArray(MAX_BOLTS)
    val boltAge = FloatArray(MAX_BOLTS)
    /** Küre: delip geçebileceği düşman sayısı. Balta: 1 = dönüş yolunda. */
    val boltState = IntArray(MAX_BOLTS)
    /** Küre: bir düşmanı delip geçtikten sonra yeniden vurana kadar bekleme. Balta: gidişte kalan yol. */
    val boltAux = FloatArray(MAX_BOLTS)

    // Şimşekler (kısa ömürlü görsel): gökten (x2, y2) noktasına iner; zincir halkası ise (x1, y1) -> (x2, y2)
    val zapX1 = FloatArray(MAX_ZAPS)
    val zapY1 = FloatArray(MAX_ZAPS)
    val zapX2 = FloatArray(MAX_ZAPS)
    val zapY2 = FloatArray(MAX_ZAPS)
    val zapChain = BooleanArray(MAX_ZAPS)
    val zapAge = FloatArray(MAX_ZAPS) { ZAP_LIFE }
    private var zapNext = 0

    // Sarsıntı halkaları ve küre patlamaları (görsel)
    val quakeX = FloatArray(MAX_QUAKES)
    val quakeY = FloatArray(MAX_QUAKES)
    val quakeR = FloatArray(MAX_QUAKES)
    val quakeAge = FloatArray(MAX_QUAKES) { QUAKE_LIFE }
    private var quakeNext = 0
    private var quakeLeft = 0
    private var quakeWait = 0f
    val boomX = FloatArray(MAX_BOOMS)
    val boomY = FloatArray(MAX_BOOMS)
    val boomAge = FloatArray(MAX_BOOMS) { BOOM_LIFE }
    private var boomNext = 0
    private var auraTick = 0f
    private val chosen = IntArray(8)

    fun orbitCount(): Int = when (power[ORBIT]) { 0 -> 0; MAX_POWER -> 8; else -> power[ORBIT] }
    /** [s]. kılıcın açısı ve yarıçapı. Nihai hâlde iki halka ters yönlere döner. */
    fun orbitA(s: Int): Float {
        val n = orbitCount()
        if (power[ORBIT] < MAX_POWER) return orbitAngle + s * 2f * PI.toFloat() / n
        return if (s < 4) orbitAngle + s * PI.toFloat() / 2f else -orbitAngle * 0.8f + (s - 4) * PI.toFloat() / 2f + 0.7f
    }
    fun orbitR(s: Int): Float = if (power[ORBIT] < MAX_POWER) ORBIT_R else if (s < 4) ORBIT_R - 10f else ORBIT_R + 80f
    /** Nihai baltalar (Kasırga Baltası): üç balta, yarıçapı açılıp kapanan bir sarmalda sürekli döner. */
    fun spiralA(s: Int): Float = spiralTime * 4.2f + s * 2f * PI.toFloat() / 3f
    fun spiralR(s: Int): Float = 175f + 85f * sin(spiralTime * 1.7f + s * 2.1f)
    fun auraRadius(): Float = when (power[AURA]) { 0 -> 0f; MAX_POWER -> 280f; else -> 110f + 24f * power[AURA] }

    /** Üç farklı, henüz nihai hâle gelmemiş saldırı yeteneği sunar (kalan azsa daha az). */
    private fun rollOffer() {
        offerCount = 0
        var free = 0
        for (k in 0 until POWER_COUNT) if (power[k] < MAX_POWER) free++
        while (offerCount < 3 && offerCount < free) {
            val k = rng.nextInt(POWER_COUNT)
            if (power[k] >= MAX_POWER) continue
            var dup = false
            for (j in 0 until offerCount) if (offer[j] == k) dup = true
            if (dup) continue
            offer[offerCount++] = k
        }
        // Hepsi nihai hâldeyse seçilecek bir şey kalmamıştır
        if (offerCount == 0) pendingChoices = 0
    }

    /** Sunulan [slot]. seçeneği alır. Bekleyen başka seçim varsa yenileri sunulur. */
    fun pick(slot: Int) {
        if (pendingChoices <= 0 || slot !in 0 until offerCount) return
        val k = offer[slot]
        power[k]++
        // Nihai balta sürekli döner: uçmakta olan baltalar bırakılır
        if (k == AXE && power[k] == MAX_POWER) for (b in 0 until MAX_BOLTS) if (boltKind[b] == AXE) boltLife[b] = 0f
        pendingChoices--
        if (pendingChoices > 0) rollOffer() else offerCount = 0
    }

    // Pasif yaratıklar: arada bir sürü hâlinde ekrandan geçer (kargalar uçar, geyikler koşar); zarar vermez, zarar görmez
    val critX = FloatArray(MAX_CRITTERS)
    val critY = FloatArray(MAX_CRITTERS)
    val critVX = FloatArray(MAX_CRITTERS)
    val critVY = FloatArray(MAX_CRITTERS)
    /** [CROW] ya da [DEER]. */
    val critKind = IntArray(MAX_CRITTERS)
    val critPhase = FloatArray(MAX_CRITTERS)
    /** Kalan ömür; 0 ve altı = boş. */
    val critLife = FloatArray(MAX_CRITTERS)
    private var flockTimer = FIRST_FLOCK

    private var spawnTimer = 1.5f
    private var batTimer = FIRST_BATS
    private var wolfTimer = FIRST_WOLVES
    /** Bir sonraki boss'un geleceği oyun süresi. */
    private var nextBoss = BOSS_EVERY

    fun update(dtRaw: Float) {
        // Takılma ya da arka plandan dönüşte kahraman ışınlanmasın
        val dt = dtRaw.coerceIn(0f, MAX_DT)
        val h = hero

        if (h.dead) {
            h.deadTime += dt
            if (h.deadTime >= DEATH_DELAY) over = true
        } else {
            time += dt
            // Yenilenme: zamanla can dolar
            if (skill[SKILL_REGEN] > 0 && h.hp < maxHp) h.hp = min(maxHp, h.hp + REGEN_STEP * skill[SKILL_REGEN] * dt)
            moveHero(dt)
            spawn(dt)
        }
        if (h.invuln > 0f) h.invuln -= dt
        if (h.hurtTime > 0f) h.hurtTime -= dt
        if (h.attackTime < ATTACK_ANIM) h.attackTime += dt

        moveEnemies(dt)
        moveShots(dt)
        moveLoot(dt)
        moveCritters(dt)
        if (!h.dead) { attack(dt); powers(dt) }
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
            val sp = heroSpeed()
            h.x += mx * sp * dt
            h.y += my * sp * dt
            Terrain.push(h.x, h.y, HERO_FOOT)
            h.x = Terrain.outX; h.y = Terrain.outY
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
            // Hayaletler 20., hortlaklar 40., okçular 45., büyücüler 70. saniyeden sonra, giderek artan oranda gelir
            val wraithChance = ((time - 20f) / 100f).coerceIn(0f, 1f) * 0.25f
            val ghoulChance = ((time - 40f) / 120f).coerceIn(0f, 1f) * 0.2f
            val archerChance = ((time - 45f) / 120f).coerceIn(0f, 1f) * 0.12f
            val mageChance = ((time - 70f) / 150f).coerceIn(0f, 1f) * 0.08f
            val giantChance = ((time - 60f) / 180f).coerceIn(0f, 1f) * 0.04f
            val r = rng.nextFloat()
            val type = when {
                r < wraithChance -> WRAITH
                r < wraithChance + ghoulChance -> GHOUL
                r < wraithChance + ghoulChance + archerChance -> ARCHER
                r < wraithChance + ghoulChance + archerChance + mageChance -> MAGE
                r < wraithChance + ghoulChance + archerChance + mageChance + giantChance -> GIANT
                else -> SKELETON
            }
            addEnemy(type, hero.x + cos(a) * dist, hero.y + sin(a) * dist)
        }
        // Leş kurtları sürü hâlinde, aynı yönden gelir
        wolfTimer -= dt
        if (wolfTimer <= 0f) {
            wolfTimer = WOLVES_MIN + rng.nextFloat() * (WOLVES_MAX - WOLVES_MIN)
            val dist = hypot(viewW, viewH) / 2f + SPAWN_MARGIN
            val a = rng.nextFloat() * 2f * PI.toFloat()
            repeat(3 + rng.nextInt(2)) { j ->
                val b = a + (j - 1.5f) * 0.12f
                addEnemy(WOLF, hero.x + cos(b) * (dist + j * 30f), hero.y + sin(b) * (dist + j * 30f))
            }
        }
        // Yarasa sürüsü: pasiftir, ekranın bir yanından girip öbür yanından çıkar
        batTimer -= dt
        if (batTimer <= 0f) {
            batTimer = BATS_MIN + rng.nextFloat() * (BATS_MAX - BATS_MIN)
            addBats()
        }
        // Boss belirli aralıklarla tek başına gelir
        if (time >= nextBoss) {
            nextBoss += BOSS_EVERY
            val dist = hypot(viewW, viewH) / 2f + SPAWN_MARGIN
            val a = rng.nextFloat() * 2f * PI.toFloat()
            addEnemy(BOSS, hero.x + cos(a) * dist, hero.y + sin(a) * dist)
        }
    }

    /** Yarasa sürüsü: 8-12 yarasa, kahramanın yakınından geçen düz bir hat boyunca uçar. */
    fun addBats() {
        val a = rng.nextFloat() * 2f * PI.toFloat()
        val dx = cos(a); val dy = sin(a)
        val dist = hypot(viewW, viewH) / 2f + SPAWN_MARGIN
        // Hattın kahramana en yakın noktası biraz yandan geçer
        val off = (rng.nextFloat() - 0.5f) * 500f
        val sx = hero.x - dx * dist - dy * off
        val sy = hero.y - dy * dist + dx * off
        repeat(8 + rng.nextInt(5)) {
            val back = rng.nextFloat() * 320f
            val side = (rng.nextFloat() - 0.5f) * 240f
            val i = addEnemy(BAT, sx - dx * back - dy * side, sy - dy * back + dx * side)
            if (i >= 0) { evx[i] = dx * TYPES[BAT].speed; evy[i] = dy * TYPES[BAT].speed }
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
        // İlk atış hemen gelmesin; herkes aynı anda atmasın
        etimer[i] = TYPES[type].reload * (0.4f + 0.6f * rng.nextFloat())
        eattack[i] = NO_ATTACK
        emove[i] = false
        evx[i] = 0f; evy[i] = 0f
        ehitA[i] = 0f; ehitB[i] = 0f; estun[i] = 0f
        enemyCount++
        return i
    }

    private fun removeEnemy(i: Int) {
        val last = enemyCount - 1
        ex[i] = ex[last]; ey[i] = ey[last]
        ehp[i] = ehp[last]; etype[i] = etype[last]
        edying[i] = edying[last]; ephase[i] = ephase[last]
        etimer[i] = etimer[last]; eattack[i] = eattack[last]; emove[i] = emove[last]
        evx[i] = evx[last]; evy[i] = evy[last]
        ehitA[i] = ehitA[last]; ehitB[i] = ehitB[last]; estun[i] = estun[last]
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
            val type = etype[i]
            val t = TYPES[type]
            val dx = h.x - ex[i]
            val dy = h.y - ey[i]
            val d = sqrt(dx * dx + dy * dy)
            val touch = HERO_RADIUS + t.radius
            if (etimer[i] > 0f) etimer[i] -= dt
            if (ehitA[i] > 0f) ehitA[i] -= dt
            if (ehitB[i] > 0f) ehitB[i] -= dt
            emove[i] = false
            // Sersemleyen (Deprem) kıpırdayamaz
            if (estun[i] > 0f) { estun[i] -= dt; i++; continue }

            // Yarasa pasiftir: kendi yolunda uçar, kimseye dokunmaz; uzaklaşınca kaybolur
            if (type == BAT) {
                ex[i] += evx[i] * dt
                ey[i] += evy[i] * dt
                emove[i] = true
                if (d > hypot(viewW, viewH) + BAT_GONE) { removeEnemy(i); continue }
                i++; continue
            }

            // Saldırı animasyonu sürerken yerinde durur. Boss'un kılıcı inerken kahraman yakındaysa hasar verir;
            // okçu yayı bırakınca, büyücü asayı uzatınca mermi kahramanın o anki yerine doğru çıkar.
            val anim = ATTACK_TIME[type]
            if (anim > 0f && eattack[i] < anim) {
                val before = eattack[i]
                eattack[i] += dt
                val hit = ATTACK_HIT[type]
                if (before < hit && eattack[i] >= hit && !h.dead) {
                    if (t.range <= 0f) {
                        if (h.invuln <= 0f && d < touch + ATTACK_REACH[type]) hurtHero(t.damage)
                    } else if (d > 0.001f) {
                        shoot(type, ex[i], ey[i] - SHOT_HEIGHT, dx / d, dy / d, t.shotSpeed)
                    }
                }
                i++; continue
            }

            // Yakın dövüşçüler değene kadar, uzaktan saldıranlar menzile girene kadar yürür
            // (ölü kahramanın üstüne yığılmazlar, yerinde beklerler)
            val stop = if (t.range > 0f) t.range else touch * 0.85f
            if (d > stop && !h.dead && d > 0.001f) {
                var step = min(t.speed * dt, d - stop)
                // Ölüm Halesi içindekiler yavaşlar
                if (power[AURA] == MAX_POWER && d < auraRadius()) step *= AURA_SLOW
                var mx = dx / d; var my = dy / d
                if (type == WOLF && d > WOLF_CLOSE) {
                    // Kurt dümdüz gelmez: yarısı soldan, yarısı sağdan dolanarak yaklaşır
                    val side = if (ephase[i] < 0.5f) WOLF_FLANK else -WOLF_FLANK
                    val fx = mx - my * side; val fy = my + mx * side
                    val fl = sqrt(fx * fx + fy * fy)
                    mx = fx / fl; my = fy / fl
                }
                ex[i] += mx * step
                ey[i] += my * step
                emove[i] = true
                // Hayalet her şeyin içinden geçer; diğerleri gövdelerin ve kayaların çevresinden dolanır
                if (type != WRAITH) {
                    Terrain.push(ex[i], ey[i], ENEMY_FOOT)
                    ex[i] = Terrain.outX; ey[i] = Terrain.outY
                }
            }
            if (!h.dead) when {
                t.range > 0f -> if (d < t.range + SHOT_SLACK && d > 0.001f && etimer[i] <= 0f) {
                    etimer[i] = t.reload
                    eattack[i] = 0f
                }
                anim > 0f -> if (d < touch + ATTACK_REACH[type] * 0.5f && etimer[i] <= 0f) {
                    // Savurarak vuranlar (boss, dev, kurt): animasyon başlar, hasar vuruş anında verilir
                    eattack[i] = 0f
                    etimer[i] = ATTACK_EVERY[type]
                }
                else -> if (d < touch && h.invuln <= 0f) hurtHero(t.damage)
            }
            i++
        }
        separate()
    }

    /** Canavarlar üst üste binmesin: çakışan çiftleri birbirinden iter. */
    private fun separate() {
        val n = enemyCount
        for (i in 0 until n) {
            if (edying[i] > 0f || etype[i] == BAT) continue
            val ri = TYPES[etype[i]].radius
            for (j in i + 1 until n) {
                if (edying[j] > 0f) continue
                if (etype[j] == BAT) continue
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

    // ---------------------------------------------------------------- mermiler

    private fun shoot(type: Int, x: Float, y: Float, dirX: Float, dirY: Float, speed: Float) {
        for (i in 0 until MAX_SHOTS) {
            if (shotLife[i] > 0f) continue
            shotX[i] = x; shotY[i] = y
            shotVX[i] = dirX * speed; shotVY[i] = dirY * speed
            shotType[i] = type
            shotLife[i] = SHOT_LIFE
            return
        }
    }

    /** Mermiler düz uçar (ağaçların üstünden geçer); kahramana değen hasar verip kaybolur. */
    private fun moveShots(dt: Float) {
        val h = hero
        for (i in 0 until MAX_SHOTS) {
            if (shotLife[i] <= 0f) continue
            shotLife[i] -= dt
            shotX[i] += shotVX[i] * dt
            shotY[i] += shotVY[i] * dt
            if (h.dead) continue
            // Mermi gövde hizasında uçar: kahramanın gövdesiyle karşılaştırılır
            val dx = shotX[i] - h.x
            val dy = shotY[i] - (h.y - SHOT_HEIGHT)
            if (dx * dx + dy * dy < SHOT_HIT * SHOT_HIT) {
                shotLife[i] = 0f
                if (h.invuln <= 0f) hurtHero(TYPES[shotType[i]].damage)
            }
        }
    }

    // ---------------------------------------------------------------- ganimet

    /** Ölen canavar ruhunu bırakır (tecrübe); bazen sikke, nadiren can iksiri düşer. Boss bol ganimet verir. */
    private fun dropLoot(i: Int) {
        if (etype[i] == BOSS) {
            repeat(BOSS_SOULS) { addLoot(SOUL, ex[i] + (rng.nextFloat() - 0.5f) * 180f, ey[i] + (rng.nextFloat() - 0.5f) * 120f) }
            repeat(BOSS_COINS) { addLoot(COIN, ex[i] + (rng.nextFloat() - 0.5f) * 180f, ey[i] + (rng.nextFloat() - 0.5f) * 120f) }
            addLoot(POTION, ex[i], ey[i])
            return
        }
        if (etype[i] == GIANT) {
            repeat(GIANT_SOULS) { addLoot(SOUL, ex[i] + (rng.nextFloat() - 0.5f) * 120f, ey[i] + (rng.nextFloat() - 0.5f) * 80f) }
            repeat(GIANT_COINS) { addLoot(COIN, ex[i] + (rng.nextFloat() - 0.5f) * 120f, ey[i] + (rng.nextFloat() - 0.5f) * 80f) }
            return
        }
        addLoot(SOUL, ex[i], ey[i])
        val r = rng.nextFloat()
        if (r < POTION_CHANCE) addLoot(POTION, ex[i] + 26f, ey[i] + 8f)
        else if (r < POTION_CHANCE + COIN_CHANCE) addLoot(COIN, ex[i] - 24f, ey[i] + 10f)
    }

    fun addLoot(kind: Int, x: Float, y: Float) {
        val i = lootNext
        lootNext = (lootNext + 1) % MAX_LOOT
        lootX[i] = x; lootY[i] = y
        lootKind[i] = kind
        lootAge[i] = 0f
        lootLive[i] = true
    }

    /** Bir sonraki seviye için gereken ruh sayısı. */
    fun xpNeed(): Int = XP_BASE + (level - 1) * XP_STEP

    private fun moveLoot(dt: Float) {
        val h = hero
        for (i in 0 until MAX_LOOT) {
            if (!lootLive[i]) continue
            lootAge[i] += dt
            if (h.dead) continue
            val dx = h.x - lootX[i]
            val dy = h.y - lootY[i]
            val d2 = dx * dx + dy * dy
            val mr = magnetRange()
            if (d2 > mr * mr) continue
            // Can doluyken iksir yerde kalır (boşa gitmesin)
            if (lootKind[i] == POTION && h.hp >= maxHp) continue
            val d = sqrt(d2)
            if (d <= PICKUP_RANGE) {
                lootLive[i] = false
                when (lootKind[i]) {
                    SOUL -> {
                        xp++
                        if (xp >= xpNeed()) {
                            xp -= xpNeed(); level++
                            pendingChoices++
                            if (offerCount == 0) rollOffer()
                        }
                    }
                    COIN -> coins++
                    else -> h.hp = min(maxHp, h.hp + POTION_HEAL)
                }
                continue
            }
            val step = min(MAGNET_SPEED * dt, d)
            lootX[i] += dx / d * step
            lootY[i] += dy / d * step
        }
    }

    // ---------------------------------------------------------------- pasif yaratıklar

    /**
     * Arada bir sürü geçer: ekranın bir yanından girer, kahramanın yakınından geçip öbür yanından çıkar.
     * Görselleri yandan çizildiği için sürüler hep yataya yakın gider.
     */
    private fun moveCritters(dt: Float) {
        if (!hero.dead) {
            flockTimer -= dt
            if (flockTimer <= 0f) {
                flockTimer = FLOCK_MIN + rng.nextFloat() * (FLOCK_MAX - FLOCK_MIN)
                addFlock(if (rng.nextFloat() < 0.6f) CROW else DEER)
            }
        }
        for (i in 0 until MAX_CRITTERS) {
            if (critLife[i] <= 0f) continue
            critLife[i] -= dt
            critX[i] += critVX[i] * dt
            critY[i] += critVY[i] * dt
            if (critKind[i] == DEER) {
                // Geyikler yerde koşar: gövdelerin ve kayaların çevresinden dolanır
                Terrain.push(critX[i], critY[i], ENEMY_FOOT)
                critX[i] = Terrain.outX; critY[i] = Terrain.outY
            }
        }
    }

    fun addFlock(kind: Int) {
        val side = if (rng.nextFloat() < 0.5f) 1f else -1f
        val speed = if (kind == CROW) CROW_SPEED else DEER_SPEED
        // Yataydan en fazla 20 derece sapar
        val a = (rng.nextFloat() - 0.5f) * 0.7f
        val vx = cos(a) * speed * side
        val vy = sin(a) * speed
        val count = if (kind == CROW) 5 + rng.nextInt(5) else 3 + rng.nextInt(3)
        val startX = hero.x - side * (viewW / 2f + FLOCK_MARGIN)
        val passY = hero.y + (rng.nextFloat() - 0.5f) * viewH * 0.6f
        // Ekranı boydan boya geçip çıkana kadar yaşar
        val life = (viewW + FLOCK_MARGIN * 4f) / (speed * cos(a))
        var made = 0
        for (i in 0 until MAX_CRITTERS) {
            if (made >= count) break
            if (critLife[i] > 0f) continue
            // Sürü dağınık bir küme hâlinde: önde gidenler, geride kalanlar
            val back = rng.nextFloat() * FLOCK_MARGIN * 1.6f
            critX[i] = startX - side * back
            critY[i] = passY - vy / kotlin.math.abs(vx) * (viewW / 2f + FLOCK_MARGIN + back) + (rng.nextFloat() - 0.5f) * 260f
            critVX[i] = vx; critVY[i] = vy
            critKind[i] = kind
            critPhase[i] = rng.nextFloat()
            critLife[i] = life
            made++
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
        if (best < 0 || bestD > attackRange()) return

        val tx = ex[best] - h.x
        val ty = ey[best] - h.y
        val tl = hypot(tx, ty)
        if (tl > 0.001f) { h.attackX = tx / tl; h.attackY = ty / tl }
        h.attackTime = 0f
        h.cooldown = attackInterval()
        h.hitPending = true
        h.dir = dir8(h.attackX, h.attackY)
    }

    /** Kılıç değdi: vuruş yönündeki yayda ve menzilde olan herkes hasar alır. */
    private fun strike() {
        val h = hero
        val range = attackRange(); val arc = attackArcCos(); val dmg = damage()
        for (i in 0 until enemyCount) {
            if (edying[i] > 0f) continue
            val dx = ex[i] - h.x
            val dy = ey[i] - h.y
            val d = hypot(dx, dy)
            if (d - TYPES[etype[i]].radius > range) continue
            // Yayın içinde mi: vuruş yönüyle arasındaki açı (çok yakındakiler her zaman içinde)
            if (d > HERO_RADIUS && (dx * h.attackX + dy * h.attackY) / d < arc) continue
            spark(ex[i], ey[i] - 30f)
            hit(i, dmg, h.x, h.y, KNOCKBACK)
        }
    }

    /**
     * [i]. düşmana hasar verir. Ölürse ganimetini bırakır ve true döner; ölmezse ([fromX], [fromY]) noktasından
     * [knock] kadar geri savrulur (boss ve dev yerinden oynamaz).
     */
    private fun hit(i: Int, dmg: Float, fromX: Float, fromY: Float, knock: Float): Boolean {
        ehp[i] -= dmg
        if (ehp[i] <= 0f) {
            edying[i] = DYING_TIME
            kills++
            // Can Çalma: her öldürme biraz can verir
            if (skill[SKILL_LIFESTEAL] > 0) hero.hp = min(maxHp, hero.hp + skill[SKILL_LIFESTEAL])
            dropLoot(i)
            return true
        }
        if (knock > 0f && etype[i] != BOSS && etype[i] != GIANT) {
            val dx = ex[i] - fromX; val dy = ey[i] - fromY
            val d = hypot(dx, dy)
            if (d > 0.001f) { ex[i] += dx / d * knock; ey[i] += dy / d * knock }
        }
        return false
    }

    // ---------------------------------------------------------------- saldırı yetenekleri

    /** En yakın canlı düşman ([chosen]'ın ilk [skip] elemanındakiler hariç), ([x], [y]) noktasına [range] içinde; yoksa -1. */
    private fun nearest(x: Float, y: Float, range: Float, skip: Int): Int {
        var best = -1
        var bestD = range * range
        for (i in 0 until enemyCount) {
            if (edying[i] > 0f) continue
            val dx = ex[i] - x; val dy = ey[i] - y
            val d2 = dx * dx + dy * dy
            if (d2 >= bestD) continue
            var used = false
            for (j in 0 until skip) if (chosen[j] == i) used = true
            if (used) continue
            bestD = d2; best = i
        }
        return best
    }

    private fun addBolt(kind: Int, x: Float, y: Float, vx: Float, vy: Float, life: Float, state: Int, aux: Float) {
        for (b in 0 until MAX_BOLTS) {
            if (boltLife[b] > 0f) continue
            boltX[b] = x; boltY[b] = y; boltVX[b] = vx; boltVY[b] = vy
            boltKind[b] = kind; boltLife[b] = life; boltAge[b] = 0f
            boltState[b] = state; boltAux[b] = aux
            return
        }
    }

    private fun zap(x1: Float, y1: Float, x2: Float, y2: Float, chain: Boolean) {
        val z = zapNext
        zapNext = (zapNext + 1) % MAX_ZAPS
        zapX1[z] = x1; zapY1[z] = y1; zapX2[z] = x2; zapY2[z] = y2
        zapChain[z] = chain; zapAge[z] = 0f
    }

    private fun powers(dt: Float) {
        val h = hero
        val hx = h.x; val hy = h.y - BODY_HEIGHT   // yetenekler gövde hizasından çıkar

        // Dönen Kılıçlar: değdiği düşmana vurur; aynı düşmana kısa bir süre yeniden vurmaz
        val swords = orbitCount()
        if (swords > 0) {
            orbitAngle += ORBIT_SPEED * dt
            val dmg = ORBIT_DAMAGE + ORBIT_DAMAGE_STEP * power[ORBIT]
            for (s in 0 until swords) {
                val a = orbitA(s); val r = orbitR(s)
                val sx = h.x + cos(a) * r; val sy = h.y + sin(a) * r
                for (i in 0 until enemyCount) {
                    if (edying[i] > 0f || ehitA[i] > 0f) continue
                    val dx = ex[i] - sx; val dy = ey[i] - sy
                    val reach = TYPES[etype[i]].radius + ORBIT_HIT
                    if (dx * dx + dy * dy > reach * reach) continue
                    ehitA[i] = HIT_AGAIN
                    spark(ex[i], ey[i] - 30f)
                    hit(i, dmg, h.x, h.y, 16f)
                }
            }
        }

        // Ruh Küresi: en yakın düşmanlara küre fırlatır
        if (power[ORB] > 0) {
            pcd[ORB] -= dt
            if (pcd[ORB] <= 0f) {
                val n = min(power[ORB], 5)
                var fired = 0
                for (j in 0 until n) {
                    val t = nearest(h.x, h.y, ORB_RANGE, fired)
                    if (t < 0) break
                    chosen[fired++] = t
                    val dx = ex[t] - h.x; val dy = ey[t] - h.y
                    val d = hypot(dx, dy).coerceAtLeast(0.001f)
                    addBolt(ORB, hx, hy, dx / d * ORB_SPEED, dy / d * ORB_SPEED, ORB_LIFE, if (power[ORB] in 3 until MAX_POWER) 1 else 0, 0f)
                }
                // Hedef yoksa beklemeden yeniden dener
                pcd[ORB] = if (fired > 0) ORB_EVERY else 0.2f
            }
        }

        // Şimşek: menzildeki düşmanlara yıldırım düşer; nihai hâlde düşmandan düşmana sıçrar
        if (power[BOLT] > 0) {
            pcd[BOLT] -= dt
            if (pcd[BOLT] <= 0f) {
                val lv = power[BOLT]
                val dmg = BOLT_DAMAGE + BOLT_DAMAGE_STEP * lv
                var struck = 0
                if (lv == MAX_POWER) {
                    var lx = 0f; var ly = 0f
                    while (struck < chosen.size) {
                        val t = if (struck == 0) randomEnemy(h.x, h.y, BOLT_RANGE) else nearest(lx, ly, BOLT_JUMP, struck)
                        if (t < 0) break
                        chosen[struck] = t
                        zap(lx, ly - BODY_HEIGHT, ex[t], ey[t], struck > 0)
                        lx = ex[t]; ly = ey[t]
                        struck++
                        hit(t, dmg, 0f, 0f, 0f)
                    }
                } else {
                    val n = (lv + 1) / 2
                    while (struck < n) {
                        val t = randomEnemy(h.x, h.y, BOLT_RANGE, struck)
                        if (t < 0) break
                        chosen[struck++] = t
                        zap(0f, 0f, ex[t], ey[t], false)
                        hit(t, dmg, 0f, 0f, 0f)
                    }
                }
                pcd[BOLT] = if (struck > 0) BOLT_EVERY - 0.15f * lv else 0.2f
            }
        }

        // Yer Sarsıntısı: çevreye halka hâlinde darbe; nihai hâlde art arda üç halka ve sersemletme
        if (power[QUAKE] > 0) {
            pcd[QUAKE] -= dt
            if (pcd[QUAKE] <= 0f && nearest(h.x, h.y, quakeRadius() + 60f, 0) >= 0) {
                pcd[QUAKE] = QUAKE_EVERY - 0.2f * power[QUAKE]
                quakeLeft = if (power[QUAKE] == MAX_POWER) 3 else 1
                quakeWait = 0f
            }
            if (quakeLeft > 0) {
                quakeWait -= dt
                if (quakeWait <= 0f) {
                    quakeLeft--
                    quakeWait = QUAKE_GAP
                    val r = quakeRadius()
                    val q = quakeNext
                    quakeNext = (quakeNext + 1) % MAX_QUAKES
                    quakeX[q] = h.x; quakeY[q] = h.y; quakeR[q] = r; quakeAge[q] = 0f
                    val dmg = QUAKE_DAMAGE + QUAKE_DAMAGE_STEP * power[QUAKE]
                    for (i in 0 until enemyCount) {
                        if (edying[i] > 0f) continue
                        val dx = ex[i] - h.x; val dy = ey[i] - h.y
                        val reach = r + TYPES[etype[i]].radius
                        if (dx * dx + dy * dy > reach * reach) continue
                        if (!hit(i, dmg, h.x, h.y, QUAKE_KNOCK) && power[QUAKE] == MAX_POWER) estun[i] = QUAKE_STUN
                    }
                }
            }
        }

        // Lanet Halesi: çevredeki düşmanlara aralıklarla az hasar; nihai hâlde içinde ölenler can verir
        if (power[AURA] > 0) {
            auraTick -= dt
            if (auraTick <= 0f) {
                auraTick = AURA_EVERY
                val r = auraRadius()
                val dmg = AURA_DAMAGE + power[AURA]
                for (i in 0 until enemyCount) {
                    if (edying[i] > 0f) continue
                    val dx = ex[i] - h.x; val dy = ey[i] - h.y
                    val reach = r + TYPES[etype[i]].radius
                    if (dx * dx + dy * dy > reach * reach) continue
                    if (hit(i, dmg, 0f, 0f, 0f) && power[AURA] == MAX_POWER) h.hp = min(maxHp, h.hp + AURA_HEAL)
                }
            }
        }

        // Savrulan Balta: bakılan yöne fırlar, menzilin sonunda kahramana geri döner
        if (power[AXE] in 1 until MAX_POWER) {
            pcd[AXE] -= dt
            if (pcd[AXE] <= 0f) {
                pcd[AXE] = AXE_EVERY
                val n = (power[AXE] + 1) / 2
                val base = atan2(h.faceY, h.faceX)
                for (j in 0 until n) {
                    val a = base + (j - (n - 1) / 2f) * 0.42f
                    addBolt(AXE, hx, hy, cos(a) * AXE_SPEED, sin(a) * AXE_SPEED, AXE_LIFE, 0, AXE_REACH + AXE_REACH_STEP * power[AXE])
                }
            }
        } else if (power[AXE] == MAX_POWER) {
            // Kasırga Baltası: üç balta sarmal çizerek sürekli döner
            spiralTime += dt
            for (s in 0 until 3) {
                val a = spiralA(s); val r = spiralR(s)
                axeHit(h.x + cos(a) * r, h.y + sin(a) * r, AXE_DAMAGE + AXE_DAMAGE_STEP * MAX_POWER + 6f)
            }
        }
        moveBolts(dt)

        for (z in 0 until MAX_ZAPS) if (zapAge[z] < ZAP_LIFE) zapAge[z] += dt
        for (q in 0 until MAX_QUAKES) if (quakeAge[q] < QUAKE_LIFE) quakeAge[q] += dt
        for (b in 0 until MAX_BOOMS) if (boomAge[b] < BOOM_LIFE) boomAge[b] += dt
    }

    fun quakeRadius(): Float = if (power[QUAKE] == MAX_POWER) 340f else 170f + 26f * power[QUAKE]

    /** Menzildeki canlı düşmanlardan rastgele biri ([chosen]'ın ilk [skip] elemanındakiler hariç); yoksa -1. */
    private fun randomEnemy(x: Float, y: Float, range: Float, skip: Int = 0): Int {
        var pick = -1
        var seen = 0
        for (i in 0 until enemyCount) {
            if (edying[i] > 0f) continue
            val dx = ex[i] - x; val dy = ey[i] - y
            if (dx * dx + dy * dy > range * range) continue
            var used = false
            for (j in 0 until skip) if (chosen[j] == i) used = true
            if (used) continue
            seen++
            if (rng.nextInt(seen) == 0) pick = i
        }
        return pick
    }

    /** Baltanın (x, y) noktasında değdiği düşmanlara vurur; aynı düşmana kısa süre yeniden vurmaz. */
    private fun axeHit(x: Float, y: Float, dmg: Float) {
        for (i in 0 until enemyCount) {
            if (edying[i] > 0f || ehitB[i] > 0f) continue
            val dx = ex[i] - x; val dy = ey[i] - BODY_HEIGHT - y
            val reach = TYPES[etype[i]].radius + AXE_HIT
            if (dx * dx + dy * dy > reach * reach) continue
            ehitB[i] = HIT_AGAIN
            spark(ex[i], ey[i] - 30f)
            hit(i, dmg, hero.x, hero.y, 26f)
        }
    }

    private fun moveBolts(dt: Float) {
        val h = hero
        for (b in 0 until MAX_BOLTS) {
            if (boltLife[b] <= 0f) continue
            boltLife[b] -= dt
            boltAge[b] += dt
            if (boltKind[b] == ORB) {
                val lv = power[ORB]
                if (lv == MAX_POWER) {
                    // Ruh Seli: küre en yakın düşmana doğru kıvrılır
                    val t = nearest(boltX[b], boltY[b] + BODY_HEIGHT, ORB_SEEK, 0)
                    if (t >= 0) {
                        val dx = ex[t] - boltX[b]; val dy = ey[t] - BODY_HEIGHT - boltY[b]
                        val d = hypot(dx, dy).coerceAtLeast(0.001f)
                        boltVX[b] += (dx / d * ORB_SPEED - boltVX[b]) * min(1f, ORB_TURN * dt)
                        boltVY[b] += (dy / d * ORB_SPEED - boltVY[b]) * min(1f, ORB_TURN * dt)
                    }
                }
                boltX[b] += boltVX[b] * dt; boltY[b] += boltVY[b] * dt
                if (boltAux[b] > 0f) { boltAux[b] -= dt; continue }
                val dmg = ORB_DAMAGE + ORB_DAMAGE_STEP * lv
                for (i in 0 until enemyCount) {
                    if (edying[i] > 0f) continue
                    val dx = ex[i] - boltX[b]; val dy = ey[i] - BODY_HEIGHT - boltY[b]
                    val reach = TYPES[etype[i]].radius + ORB_HIT
                    if (dx * dx + dy * dy > reach * reach) continue
                    spark(ex[i], ey[i] - 30f)
                    hit(i, dmg, boltX[b] - boltVX[b], boltY[b] - boltVY[b], 18f)
                    if (lv == MAX_POWER) {
                        // Patlar: çevresindekiler de hasar alır
                        val o = boomNext
                        boomNext = (boomNext + 1) % MAX_BOOMS
                        boomX[o] = boltX[b]; boomY[o] = boltY[b]; boomAge[o] = 0f
                        for (k in 0 until enemyCount) {
                            if (edying[k] > 0f || k == i) continue
                            val bx = ex[k] - boltX[b]; val by = ey[k] - BODY_HEIGHT - boltY[b]
                            if (bx * bx + by * by < ORB_BLAST * ORB_BLAST) hit(k, dmg * 0.6f, boltX[b], boltY[b] + BODY_HEIGHT, 30f)
                        }
                        boltLife[b] = 0f
                    } else if (boltState[b] > 0) {
                        boltState[b]--; boltAux[b] = 0.12f
                    } else boltLife[b] = 0f
                    break
                }
            } else {
                // Balta: gidişte düz uçar, yolu bitince kahramana döner
                if (boltState[b] == 0) {
                    val step = AXE_SPEED * dt
                    boltX[b] += boltVX[b] * dt; boltY[b] += boltVY[b] * dt
                    boltAux[b] -= step
                    if (boltAux[b] <= 0f) boltState[b] = 1
                } else {
                    val dx = h.x - boltX[b]; val dy = h.y - BODY_HEIGHT - boltY[b]
                    val d = hypot(dx, dy)
                    if (d < AXE_CATCH) { boltLife[b] = 0f; continue }
                    boltX[b] += dx / d * AXE_SPEED * 1.15f * dt; boltY[b] += dy / d * AXE_SPEED * 1.15f * dt
                }
                axeHit(boltX[b], boltY[b], AXE_DAMAGE + AXE_DAMAGE_STEP * power[AXE])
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
        /** Engellere çarpışmada ayak izinin yarıçapı (gövdeden küçük: ağaçların arasından geçilebilsin). */
        const val HERO_FOOT = 14f
        const val ENEMY_FOOT = 12f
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

        const val MAX_SHOTS = 48
        const val SHOT_LIFE = 3f
        /** Merminin yerden yüksekliği (gövde hizası) ve kahramana değme uzaklığı. */
        const val SHOT_HEIGHT = 40f
        const val SHOT_HIT = 30f
        /** Menzilin biraz dışına çıkan kahramana da atış yapılır. */
        const val SHOT_SLACK = 60f

        // Saldırı yetenekleri (seviye atlayınca seçilir)
        const val ORBIT = 0   // Dönen Kılıçlar -> Kılıç Fırtınası
        const val ORB = 1     // Ruh Küresi -> Ruh Seli
        const val BOLT = 2    // Şimşek -> Gök Gazabı
        const val QUAKE = 3   // Yer Sarsıntısı -> Deprem
        const val AURA = 4    // Lanet Halesi -> Ölüm Halesi
        const val AXE = 5     // Savrulan Balta -> Kasırga Baltası
        const val POWER_COUNT = 6
        /** Son kademe: yeteneğin nihai hâli. */
        const val MAX_POWER = 6
        /** Yeteneklerin çıktığı yükseklik (kahramanın gövdesi; konum ayakların yeridir). */
        const val BODY_HEIGHT = 40f
        /** Dönen kılıç ve balta aynı düşmana bu süre geçmeden yeniden vurmaz. */
        const val HIT_AGAIN = 0.4f

        const val ORBIT_R = 120f
        const val ORBIT_SPEED = 3.1f
        const val ORBIT_HIT = 20f
        const val ORBIT_DAMAGE = 6f
        const val ORBIT_DAMAGE_STEP = 1.5f

        const val MAX_BOLTS = 24
        const val ORB_EVERY = 1.5f
        const val ORB_RANGE = 700f
        const val ORB_SPEED = 560f
        const val ORB_LIFE = 1.7f
        const val ORB_HIT = 16f
        const val ORB_DAMAGE = 12f
        const val ORB_DAMAGE_STEP = 2f
        /** Nihai küre: hedef arama menzili, dönüş hızı ve patlama yarıçapı. */
        const val ORB_SEEK = 420f
        const val ORB_TURN = 7f
        const val ORB_BLAST = 100f
        const val MAX_BOOMS = 8
        const val BOOM_LIFE = 0.32f

        const val MAX_ZAPS = 12
        const val ZAP_LIFE = 0.28f
        const val BOLT_EVERY = 2.3f
        const val BOLT_RANGE = 520f
        const val BOLT_JUMP = 240f
        const val BOLT_DAMAGE = 18f
        const val BOLT_DAMAGE_STEP = 3f

        const val MAX_QUAKES = 3
        const val QUAKE_LIFE = 0.5f
        const val QUAKE_EVERY = 4.2f
        const val QUAKE_GAP = 0.35f
        const val QUAKE_DAMAGE = 14f
        const val QUAKE_DAMAGE_STEP = 3f
        const val QUAKE_KNOCK = 70f
        const val QUAKE_STUN = 0.8f

        const val AURA_EVERY = 0.5f
        const val AURA_DAMAGE = 3f
        const val AURA_SLOW = 0.6f
        const val AURA_HEAL = 1f

        const val AXE_EVERY = 2.4f
        const val AXE_SPEED = 620f
        const val AXE_LIFE = 4f
        const val AXE_REACH = 300f
        const val AXE_REACH_STEP = 30f
        const val AXE_HIT = 26f
        const val AXE_CATCH = 34f
        const val AXE_DAMAGE = 14f
        const val AXE_DAMAGE_STEP = 2f

        // Kalıcı karakter yükseltmeleri (sikke sistemi için ayrıldı; oyun içinde sunulmaz)
        const val SKILL_DAMAGE = 0     // Keskin Kılıç: +%25 hasar
        const val SKILL_HASTE = 1      // Hızlı Savuruş: vuruş aralığı %12 kısalır
        const val SKILL_SPEED = 2      // Çevik Adımlar: +%8 hız
        const val SKILL_HEALTH = 3     // Demir Beden: +20 en yüksek can
        const val SKILL_REACH = 4      // Geniş Yay: +%12 menzil, daha geniş yay
        const val SKILL_MAGNET = 5     // Ruh Çağrısı: +%40 toplama menzili
        const val SKILL_LIFESTEAL = 6  // Can Çalma: öldürme başına +1 can
        const val SKILL_REGEN = 7      // Yenilenme: saniyede +0,4 can
        const val SKILL_COUNT = 8
        const val MAX_SKILL = 5
        const val HEALTH_STEP = 20f
        const val REGEN_STEP = 0.4f

        const val SOUL = 0
        const val COIN = 1
        const val POTION = 2
        const val MAX_LOOT = 256
        /** Ganimetin kahramana doğru çekilmeye başladığı ve toplandığı uzaklık; çekilme hızı. */
        const val MAGNET_RANGE = 150f
        const val PICKUP_RANGE = 26f
        const val MAGNET_SPEED = 760f
        const val COIN_CHANCE = 0.25f
        const val POTION_CHANCE = 0.02f
        const val POTION_HEAL = 25f
        const val BOSS_SOULS = 12
        const val BOSS_COINS = 8
        /** İlk seviye için gereken ruh ve her seviyede eklenen. */
        const val XP_BASE = 5
        const val XP_STEP = 3

        const val CROW = 0
        const val DEER = 1
        const val MAX_CRITTERS = 24
        const val CROW_SPEED = 340f
        const val DEER_SPEED = 300f
        /** İlk sürünün geldiği an ve sonraki sürüler arasındaki süre aralığı (saniye). */
        const val FIRST_FLOCK = 8f
        const val FLOCK_MIN = 22f
        const val FLOCK_MAX = 40f
        /** Sürünün ekranın dışında başladığı pay. */
        const val FLOCK_MARGIN = 200f

        const val GIANT_SOULS = 5
        const val GIANT_COINS = 2
        /** İlk yarasa sürüsünün ve ilk kurt sürüsünün geldiği an; sonrakilerin aralığı (saniye). */
        const val FIRST_BATS = 14f
        const val BATS_MIN = 28f
        const val BATS_MAX = 48f
        const val FIRST_WOLVES = 35f
        const val WOLVES_MIN = 20f
        const val WOLVES_MAX = 34f
        /** Yarasa, ekranın köşegeninden bu kadar daha uzaklaşınca kaybolur. */
        const val BAT_GONE = 500f
        /** Kurdun dolanma eğimi ve dolanmayı bırakıp dümdüz saldırdığı uzaklık. */
        const val WOLF_FLANK = 0.9f
        const val WOLF_CLOSE = 170f

        /** Saldırı yok: [eattack] bu değerdeyken hiçbir türün animasyonu oynamaz. */
        const val NO_ATTACK = 100f
        /** Okçu ve büyücünün atış animasyonu (9 kare) ve merminin çıktığı an. */
        const val SHOT_ANIM = 0.72f
        const val SHOT_RELEASE = 0.44f

        /** Boss'un geliş aralığı (saniye). */
        const val BOSS_EVERY = 120f
        /** Boss savurması: 8 kare; kılıç [BOSS_HIT_DELAY] anında iner. */
        const val BOSS_ATTACK_ANIM = 0.8f
        const val BOSS_HIT_DELAY = 0.5f
        const val BOSS_ATTACK_INTERVAL = 1.8f
        /** Boss'un kılıcının gövdesinden öteye uzandığı mesafe. */
        const val BOSS_REACH = 70f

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
        const val ARCHER = 3
        const val MAGE = 4
        const val BOSS = 5
        const val BAT = 6
        const val WOLF = 7
        const val GIANT = 8
        /** Saldırı animasyonunun süresi ve vuruşun/atışın anı, türe göre (0 = animasyonsuz, değerek vurur). */
        val ATTACK_TIME = floatArrayOf(0f, 0f, 0f, SHOT_ANIM, SHOT_ANIM, BOSS_ATTACK_ANIM, 0f, 0.45f, 0.9f)
        val ATTACK_HIT = floatArrayOf(0f, 0f, 0f, SHOT_RELEASE, SHOT_RELEASE, BOSS_HIT_DELAY, 0f, 0.22f, 0.55f)
        /** Savurarak vuranların uzanma mesafesi (gövdenin ötesine) ve iki vuruş arasındaki süre. */
        val ATTACK_REACH = floatArrayOf(0f, 0f, 0f, 0f, 0f, BOSS_REACH, 0f, 22f, 50f)
        val ATTACK_EVERY = floatArrayOf(0f, 0f, 0f, 0f, 0f, BOSS_ATTACK_INTERVAL, 0f, 0.95f, 2.1f)
        val TYPES = arrayOf(
            EnemyType(speed = 150f, hp = 10f, damage = 8f, radius = 22f),   // iskelet: zayıf, kalabalık
            EnemyType(speed = 95f, hp = 30f, damage = 14f, radius = 28f),   // hortlak: yavaş, dayanıklı, üç vuruşta ölür
            EnemyType(speed = 235f, hp = 10f, damage = 6f, radius = 20f),   // hayalet: hızlı, kırılgan
            EnemyType(speed = 140f, hp = 10f, damage = 7f, radius = 22f, range = 400f, reload = 2.2f, shotSpeed = 520f),  // okçu: uzaktan ok atar
            EnemyType(speed = 105f, hp = 20f, damage = 12f, radius = 22f, range = 430f, reload = 3.2f, shotSpeed = 300f), // büyücü: yavaş ama sert büyü
            EnemyType(speed = 115f, hp = 300f, damage = 25f, radius = 44f), // Ölüm Şövalyesi (boss): ağır savurma
            EnemyType(speed = 300f, hp = 10f, damage = 0f, radius = 16f),   // yarasa: pasif, sürüyle geçer, tek vuruşta ölür
            EnemyType(speed = 265f, hp = 20f, damage = 9f, radius = 20f),   // leş kurdu: sürüyle gelir, hızlı, dolanarak saldırır
            EnemyType(speed = 80f, hp = 120f, damage = 22f, radius = 36f),  // mezar devi: yavaş, çok canlı, ağır yumruk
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
 * Sonsuz arazi: zemin (çimen ve toprak yollar), ormanlar, süsler ve küçük bitkiler konuma bağlı sabit
 * rastgelelikle belirlenir; aynı yere her dönüşte aynı şeyler görülür ve hiçbir şey saklanmaz.
 */
object Terrain {
    /** Süslerin yerleştirildiği hücrenin kenarı (dünya birimi): her hücrede en fazla bir süs olur. */
    const val TILE = 256f
    /** Ağaçların yerleştirildiği hücrenin kenarı: her hücrede en fazla bir ağaç olur. */
    const val TREE_CELL = 128f
    /** Bir zemin karosunun kenarı (dünya birimi; 32 sanat pikseli). */
    const val GROUND = 64f

    // Süsler
    const val NONE = 0
    const val ROCK = 1
    const val BUSH = 2
    const val GRAVE = 3
    const val BONES = 4
    const val WALL = 5
    const val TORCH = 6

    // Ağaçlar (yoksa -1)
    const val PINE = 0
    const val FIR = 1
    const val OAK = 2
    const val BIRCH = 3
    const val DEAD = 4

    // Küçük bitkiler (yoksa 0)
    const val TUFT = 1
    const val FLOWER_WHITE = 2
    const val FLOWER_BLUE = 3
    const val MUSHROOM = 4

    /** Hücre (ix, iy) ve tuz için 0..1 arası sabit değer. */
    fun rand(ix: Int, iy: Int, salt: Int): Float {
        var h = ix * 374761393 + iy * 668265263 + salt * 1274126177
        h = (h xor (h ushr 13)) * 1103515245
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777216f
    }

    /** Yumuşak gürültü: (x, y) noktasında 0..1; [period] adımda bir değişir. */
    fun noise(x: Int, y: Int, period: Int, salt: Int): Float {
        val gx = Math.floorDiv(x, period); val gy = Math.floorDiv(y, period)
        var fx = Math.floorMod(x, period) / period.toFloat()
        var fy = Math.floorMod(y, period) / period.toFloat()
        fx = fx * fx * (3f - 2f * fx); fy = fy * fy * (3f - 2f * fy)
        val a = rand(gx, gy, salt); val b = rand(gx + 1, gy, salt)
        val c = rand(gx, gy + 1, salt); val d = rand(gx + 1, gy + 1, salt)
        return (a + (b - a) * fx) * (1f - fy) + (c + (d - c) * fx) * fy
    }

    // ---------------------------------------------------------------- zemin

    /**
     * Zemin karolarının köşesi (vx, vy) toprak mı. İki katmanlı gürültünün orta değerine yakın yerler toprak sayılır:
     * bu, arazide kıvrılarak dolaşan, yer yer genişleyip daralan yollar verir.
     */
    fun isDirt(vx: Int, vy: Int): Boolean {
        val n = noise(vx, vy, 16, 9) * 0.72f + noise(vx, vy, 5, 10) * 0.28f
        val width = 0.018f + 0.05f * noise(vx, vy, 9, 11)
        return n > 0.5f - width && n < 0.5f + width
    }

    /**
     * Karonun (ix, iy) köşe kodu: KB*8 + KD*4 + GB*2 + GD, köşe çimense 1, topraksa 0.
     * Zemin atlasında karo bu sıradadır (0 = tamamı toprak, 15 = tamamı çimen).
     */
    fun groundCode(ix: Int, iy: Int): Int =
        (if (isDirt(ix, iy)) 0 else 8) + (if (isDirt(ix + 1, iy)) 0 else 4) +
            (if (isDirt(ix, iy + 1)) 0 else 2) + (if (isDirt(ix + 1, iy + 1)) 0 else 1)

    /**
     * Karonun atlastaki yeri: düz çimen ve düz toprak için dört çeşitten biri (asıl ya da aynalı; tekrar hissini kırar),
     * geçiş karoları için köşe kodunun kendisi.
     */
    fun groundTile(ix: Int, iy: Int, code: Int): Int {
        if (code != 15 && code != 0) return code
        val v = (rand(ix, iy, 12) * 4f).toInt().coerceAtMost(3)
        return if (v == 0) code else (if (code == 15) 15 else 18) + v
    }

    /**
     * Çimen karosundaki küçük bitki (ot öbeği, çiçek, mantar) ya da 0. Çiçekler çayırlarda, mantarlar ormanda sıklaşır.
     * [code] karonun köşe kodudur: yalnız düz çimende bitki olur.
     */
    fun decal(ix: Int, iy: Int, code: Int): Int {
        if (code != 15) return 0
        val r = rand(ix, iy, 13)
        val meadow = noise(ix, iy, 7, 14)
        if (meadow > 0.62f) {
            // Çiçekli çayır
            return when {
                r < 0.16f -> FLOWER_WHITE
                r < 0.30f -> FLOWER_BLUE
                r < 0.44f -> TUFT
                else -> 0
            }
        }
        val wood = forest(Math.floorDiv(ix, 2), Math.floorDiv(iy, 2))
        return when {
            r < 0.11f -> TUFT
            wood > FOREST_EDGE && r < 0.16f -> MUSHROOM
            r > 0.985f -> FLOWER_WHITE
            else -> 0
        }
    }

    /** Bitkinin karo içindeki yeri (tabanının ortası, dünya birimi). */
    fun decalX(ix: Int, iy: Int): Float = ix * GROUND + 14f + rand(ix, iy, 15) * (GROUND - 28f)
    fun decalY(ix: Int, iy: Int): Float = iy * GROUND + 30f + rand(ix, iy, 16) * (GROUND - 34f)

    // ---------------------------------------------------------------- ağaçlar ve süsler

    /** Ağaç hücresinde (cx, cy) orman yoğunluğu, 0..1: [FOREST_EDGE] üstü ormandır. */
    fun forest(cx: Int, cy: Int): Float = noise(cx, cy, 9, 5) * 0.8f + noise(cx, cy, 3, 6) * 0.2f

    /** Hücredeki ağacın türü ya da -1. Ormanda sık, dışarıda tek tük; başlangıç noktasının çevresi boştur. */
    fun tree(cx: Int, cy: Int): Int {
        if (cx in -2..1 && cy in -2..1) return -1
        val r = rand(cx, cy, 7)
        val wood = r < FOREST_FILL && forest(cx, cy) > FOREST_EDGE
        if (!wood && r > 0.03f) return -1
        val t = rand(cx, cy, 8)
        // Ormanın bir kısmı iğne yapraklı, bir kısmı yapraklıdır
        return if (noise(cx, cy, 14, 17) < 0.5f) {
            if (t < 0.55f) PINE else if (t < 0.93f) FIR else DEAD
        } else {
            if (t < 0.5f) OAK else if (t < 0.82f) BIRCH else DEAD
        }
    }

    /** Ağacın dünyadaki yeri (gövdesinin dibi). */
    fun treeX(cx: Int, cy: Int): Float = cx * TREE_CELL + 24f + rand(cx, cy, 18) * (TREE_CELL - 48f)
    fun treeY(cx: Int, cy: Int): Float = cy * TREE_CELL + 24f + rand(cx, cy, 19) * (TREE_CELL - 48f)

    /** Hücredeki süs. Başlangıç noktasının çevresi boş bırakılır. */
    fun prop(ix: Int, iy: Int): Int {
        if (ix in -1..0 && iy in -1..0) return NONE
        val r = rand(ix, iy, 2)
        return when {
            r < 0.05f -> ROCK
            r < 0.11f -> BUSH
            r < 0.14f -> GRAVE
            r < 0.17f -> BONES
            r < 0.19f -> WALL
            r < 0.20f -> TORCH
            else -> NONE
        }
    }

    /** Süsün dünyadaki yeri (tabanının ortası): hücrenin kenarlarından uzak, sabit bir nokta. */
    fun propX(ix: Int, iy: Int): Float = ix * TILE + 56f + rand(ix, iy, 3) * (TILE - 112f)
    fun propY(ix: Int, iy: Int): Float = iy * TILE + 56f + rand(ix, iy, 4) * (TILE - 112f)

    // ---------------------------------------------------------------- çarpışma

    /** Son [push] çağrısının sonucu (bellek ayırmamak için alanlarda tutulur). */
    var outX = 0f
        private set
    var outY = 0f
        private set

    /**
     * (x, y) noktasındaki [r] yarıçaplı bir ayak izini ağaç gövdelerinin, kayaların, mezar taşlarının ve duvarların
     * dışına iter. Sonuç [outX], [outY]'dedir. Çalı, kemik, meşale ve küçük bitkiler engel değildir.
     */
    fun push(x: Float, y: Float, r: Float) {
        var px = x; var py = y
        // Ağaç dibi hücrenin kenarından en az 24 birim içeridedir: en yakın 2x2 hücreye bakmak yeter
        val tx = Math.floor((x - TREE_CELL / 2f) / TREE_CELL.toDouble()).toInt()
        val ty = Math.floor((y - TREE_CELL / 2f) / TREE_CELL.toDouble()).toInt()
        for (cy in ty..ty + 1) for (cx in tx..tx + 1) {
            if (tree(cx, cy) < 0) continue
            val dx = px - treeX(cx, cy); val dy = py - (treeY(cx, cy) - TRUNK_UP)
            val min = r + TRUNK_R
            val d2 = dx * dx + dy * dy
            if (d2 >= min * min) continue
            if (d2 < 0.0001f) { py += min; continue }
            val d = sqrt(d2)
            px += dx / d * (min - d); py += dy / d * (min - d)
        }
        val qx = Math.floor((x - TILE / 2f) / TILE.toDouble()).toInt()
        val qy = Math.floor((y - TILE / 2f) / TILE.toDouble()).toInt()
        for (cy in qy..qy + 1) for (cx in qx..qx + 1) {
            val kind = prop(cx, cy)
            if (kind == ROCK || kind == GRAVE) {
                val pr = if (kind == ROCK) ROCK_R else GRAVE_R
                val dx = px - propX(cx, cy); val dy = py - (propY(cx, cy) - pr * 0.5f)
                val min = r + pr
                val d2 = dx * dx + dy * dy
                if (d2 >= min * min) continue
                if (d2 < 0.0001f) { py += min; continue }
                val d = sqrt(d2)
                px += dx / d * (min - d); py += dy / d * (min - d)
            } else if (kind == WALL) {
                // Duvar: yatay bir kutu; en az taşan eksenden dışarı itilir
                val dx = px - propX(cx, cy); val dy = py - (propY(cx, cy) - WALL_HALF_H)
                val ox = WALL_HALF_W + r - kotlin.math.abs(dx)
                val oy = WALL_HALF_H + r - kotlin.math.abs(dy)
                if (ox <= 0f || oy <= 0f) continue
                if (ox < oy) px += if (dx >= 0f) ox else -ox else py += if (dy >= 0f) oy else -oy
            }
        }
        outX = px; outY = py
    }

    const val FOREST_EDGE = 0.6f
    /** Ormanın içinde bir hücrede ağaç olma oranı (seyrek: aralarında rahat yürünür). */
    const val FOREST_FILL = 0.42f
    /** Gövdenin yarıçapı ve merkezinin ağacın dibinden yukarı uzaklığı. */
    const val TRUNK_R = 13f
    const val TRUNK_UP = 8f
    const val ROCK_R = 30f
    const val GRAVE_R = 14f
    const val WALL_HALF_W = 70f
    const val WALL_HALF_H = 22f
}
