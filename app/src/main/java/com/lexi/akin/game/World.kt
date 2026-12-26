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
    /** Saldırı yeteneklerinin kademesi ([BOLT] ... sırasıyla), 0 = alınmamış. */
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

    /** Sikkeyle alınan kalıcı yükseltmelerin kademeleri: can, zırh, hız, saldırı (bkz. [upgrade]). */
    val up = IntArray(UP_COUNT)

    /** Oyun başlarken kalıcı yükseltmeleri uygular: azami can artar ve kahraman tam canla başlar. */
    /**
     * Bu karede olan sesli olaylar (SND_ sabitleri): dünya yalnızca sayar, sesi arayüz çalar ve sayaçları sıfırlar.
     */
    val snd = IntArray(SND_COUNT)

    fun upgrade(hp: Int, armor: Int, speed: Int, attack: Int) {
        up[UP_HP] = hp; up[UP_ARMOR] = armor; up[UP_SPEED] = speed; up[UP_ATTACK] = attack
        maxHp = HERO_HP + UP_HP_STEP * hp
        hero.hp = maxHp
    }

    /** Zırh: alınan hasarın çarpanı. */
    fun armorFactor(): Float = 1f - UP_ARMOR_STEP * up[UP_ARMOR]

    // Saldırı yükseltmesi yalnızca kılıcı güçlendirir (yetenekleri değil)
    fun damage(): Float = ATTACK_DAMAGE * (1f + 0.25f * skill[SKILL_DAMAGE]) * (1f + UP_ATTACK_STEP * up[UP_ATTACK])
    fun attackInterval(): Float {
        var t = ATTACK_INTERVAL
        repeat(skill[SKILL_HASTE]) { t *= 0.88f }
        return t.coerceAtLeast(ATTACK_ANIM + 0.02f)
    }
    fun heroSpeed(): Float = HERO_SPEED * (1f + 0.08f * skill[SKILL_SPEED]) * (1f + UP_SPEED_STEP * up[UP_SPEED])
    fun attackRange(): Float = ATTACK_RANGE * (1f + 0.12f * skill[SKILL_REACH])
    /** Yayın yarı açısının kosinüsü: Geniş Yay her kademede 6 derece açar (75 dereceden başlar). */
    fun attackArcCos(): Float = cos((75f + 6f * skill[SKILL_REACH]) * PI.toFloat() / 180f)
    fun magnetRange(): Float = MAGNET_RANGE * (1f + 0.4f * skill[SKILL_MAGNET])

    /** Düşman başına sersemleme süresi (> 0 iken kıpırdayamaz). */
    val estun = FloatArray(MAX_ENEMIES)

    private val pcd = FloatArray(POWER_COUNT)

    // Yıldırım halkaları (kısa ömürlü görsel): (x1, y1) noktasından (x2, y2) noktasına. İlki gökten iner.
    val zapX1 = FloatArray(MAX_ZAPS)
    val zapY1 = FloatArray(MAX_ZAPS)
    val zapX2 = FloatArray(MAX_ZAPS)
    val zapY2 = FloatArray(MAX_ZAPS)
    val zapAge = FloatArray(MAX_ZAPS) { ZAP_LIFE }
    private var zapNext = 0

        private set
    /** Düşman başına: yıldırım çarpmasının görseli için kalan süre. */
    val eshock = FloatArray(MAX_ENEMIES)
    /** Yanan yaratığın kalan yanma süresi; yaratığa en son vuran ateş dalgasının numarası. */
    val eburn = FloatArray(MAX_ENEMIES)
    val ewave = IntArray(MAX_ENEMIES)
    /** Yaratığa en son değen mızrak geçişinin numarası (aynı geçiş aynı yaratığa bir kez vurur). */
    val espear = IntArray(MAX_ENEMIES)
    /** Yaratığın doğduğu andaki canı (can çubukları için). */
    val emax = FloatArray(MAX_ENEMIES)
    /** Ölürken baktığı yön (sekiz yön; ölüm animasyonu o yöne düşer). */
    val edir = IntArray(MAX_ENEMIES)
    /** Kılıç ya da patlama yiyince kısa süre sarsılır (yalnızca sarsılma animasyonu olan türlerde görünür). */
    val ehurt = FloatArray(MAX_ENEMIES)
    /** Zehrin kalan süresi (saniye); 0 ise yaratık zehirli değildir. */
    val epoison = FloatArray(MAX_ENEMIES)

    private var auraTick = 0f
    private var boltTick = 0f
    private var poisonTick = 0f
    private var poisonBeat = 0f
    /** Auranın yarıçapı (0 = yetenek yok), yarım saniyede verdiği hasar ve hasarın cana dönen payı. */
    fun auraRadius(): Float = if (power[AURA] == 0) 0f else AURA_R + AURA_R_STEP * power[AURA]
    fun auraDamage(): Float = AURA_DAMAGE + AURA_DAMAGE_STEP * power[AURA]
    fun auraDrain(): Float = AURA_DRAIN + AURA_DRAIN_STEP * power[AURA]

    /** Yıldırımın kendiliğinden çakma aralığı (saniye). */
    fun boltEvery(): Float = BOLT_EVERY - BOLT_EVERY_STEP * power[BOLT]
    fun chainJumps(): Int = if (power[BOLT] == MAX_POWER) CHAIN_JUMPS_MAX else CHAIN_JUMPS + power[BOLT]
    fun chainRange(): Float = CHAIN_RANGE + CHAIN_RANGE_STEP * power[BOLT]
    fun chainDamage(): Float = CHAIN_DAMAGE + CHAIN_DAMAGE_STEP * power[BOLT]

    /**
     * Yıldırım zinciri: gökten kahramana en yakın [first] düşmana iner, oradan her seferinde en yakın vurulmamış düşmana seker
     * ([chainRange] içinde, [chainJumps] kez). Her halka hasar verir ve kısa ömürlü bir yıldırım çizgisi bırakır.
     */
    private fun chain(first: Int) {
        val h = hero
        snd[SND_BOLT]++
        // İlk yıldırım gökten, düşmanın üstüne iner (hafif yandan, dümdüz değil)
        var lx = ex[first] + (rng.nextFloat() - 0.5f) * SKY_DRIFT; var ly = ey[first] - SKY_HEIGHT
        var t = first
        var n = 0
        val dmg = chainDamage()
        val limit = min(chosen.size, chainJumps() + 1)
        while (t >= 0 && n < limit) {
            // Yıldırım halkadan halkaya ilerler: her sekme bir öncekinden biraz sonra görünür
            zap(lx, ly, ex[t], ey[t] - BODY_HEIGHT, n * CHAIN_HOP)
            eshock[t] = SHOCK_TIME + n * CHAIN_HOP
            chosen[n++] = t
            lx = ex[t]; ly = ey[t] - BODY_HEIGHT
            val px = ex[t]; val py = ey[t]
            hit(t, dmg, 0f, 0f, 0f)
            t = if (n < limit) nearest(px, py, chainRange(), n) else -1
        }
        // Nihai hâl (Gök Gazabı): zincirin son halkasında yıldırım patlar, çevresindeki herkese hasar verir ve iter
        if (power[BOLT] == MAX_POWER && n > 0) {
            val cx = lx; val cy = ly + BODY_HEIGHT
            val delay = (n - 1) * CHAIN_HOP + BLAST_DELAY
            val b = blastNext
            blastNext = (blastNext + 1) % MAX_BLASTS
            blastX[b] = cx; blastY[b] = cy; blastAge[b] = -delay
            snd[SND_BLAST]++
            val bd = blastDamage()
            for (i in 0 until enemyCount) {
                if (edying[i] > 0f) continue
                val dx = ex[i] - cx; val dy = ey[i] - cy
                val reach = BLAST_R + TYPES[etype[i]].radius
                if (dx * dx + dy * dy > reach * reach) continue
                eshock[i] = SHOCK_TIME + delay
                hit(i, bd, cx, cy, KNOCKBACK)
            }
        }
    }

    /** Nihai yıldırımın son halkadaki patlamaları (konum yerdedir; yaşı eksi olan henüz başlamamıştır). */
    val blastX = FloatArray(MAX_BLASTS)
    val blastY = FloatArray(MAX_BLASTS)
    val blastAge = FloatArray(MAX_BLASTS) { BLAST_LIFE }
    private var blastNext = 0
    fun blastDamage(): Float = chainDamage() * BLAST_FACTOR

    // ---- Veba: aralıklarla bir yaratığı zehirler; zehirli ölen, çevresine bulaştırır ve yerde zehir birikintisi bırakır
    fun poisonEvery(): Float = POISON_EVERY - POISON_EVERY_STEP * power[POISON]
    fun poisonDamage(): Float = POISON_DAMAGE + POISON_DAMAGE_STEP * power[POISON]
    fun poisonTime(): Float = POISON_TIME + POISON_TIME_STEP * power[POISON]
    fun poisonRange(): Float = POISON_RANGE + POISON_RANGE_STEP * power[POISON]
    fun poisonSpread(): Int = POISON_SPREAD + power[POISON]

    /** Yerdeki zehir birikintileri (yaşı [PUDDLE_TIME]'a varınca biter). */
    val pudX = FloatArray(MAX_PUDDLES)
    val pudY = FloatArray(MAX_PUDDLES)
    val pudAge = FloatArray(MAX_PUDDLES) { PUDDLE_TIME }
    private var pudNext = 0
    /** Zehirli ölenlerin saçtığı bulutlar (görsel). */
    val cloudX = FloatArray(MAX_CLOUDS)
    val cloudY = FloatArray(MAX_CLOUDS)
    val cloudAge = FloatArray(MAX_CLOUDS) { CLOUD_LIFE }
    private var cloudNext = 0
    /** Bulaşma izleri: zehrin bir noktadan yeni kurbana süzülüşü (görsel). */
    val sporeX1 = FloatArray(MAX_SPORES)
    val sporeY1 = FloatArray(MAX_SPORES)
    val sporeX2 = FloatArray(MAX_SPORES)
    val sporeY2 = FloatArray(MAX_SPORES)
    val sporeAge = FloatArray(MAX_SPORES) { SPORE_LIFE }
    private var sporeNext = 0

    /** [i] yaratığını zehirler; zehir ([fromX], [fromY]) noktasından ona süzülür. */
    private fun infect(i: Int, fromX: Float, fromY: Float) {
        epoison[i] = poisonTime()
        snd[SND_POISON]++
        val s = sporeNext
        sporeNext = (sporeNext + 1) % MAX_SPORES
        sporeX1[s] = fromX; sporeY1[s] = fromY; sporeX2[s] = ex[i]; sporeY2[s] = ey[i] - BODY_HEIGHT
        sporeAge[s] = 0f
    }

    /** En yakın, zehirli olmayan canlı yaratık ([range] içinde, [skip] hariç); yoksa -1. */
    private fun nearestClean(x: Float, y: Float, range: Float, skip: Int): Int {
        var best = -1
        var bestD = range * range
        for (i in 0 until enemyCount) {
            if (i == skip || edying[i] > 0f || epoison[i] > 0f) continue
            val dx = ex[i] - x; val dy = ey[i] - y
            val d2 = dx * dx + dy * dy
            if (d2 < bestD) { bestD = d2; best = i }
        }
        return best
    }

    /** Zehirli [i] öldü: bulut saçar, yerde birikinti bırakır, yakındaki temiz yaratıklara bulaşır. */
    private fun plague(i: Int) {
        val x = ex[i]; val y = ey[i]
        val c = cloudNext
        cloudNext = (cloudNext + 1) % MAX_CLOUDS
        cloudX[c] = x; cloudY[c] = y; cloudAge[c] = 0f
        val p = pudNext
        pudNext = (pudNext + 1) % MAX_PUDDLES
        pudX[p] = x; pudY[p] = y; pudAge[p] = 0f
        var left = poisonSpread()
        while (left-- > 0) {
            val t = nearestClean(x, y, poisonRange(), i)
            if (t < 0) break
            infect(t, x, y - BODY_HEIGHT)
        }
    }

    // ---------------------------------------------------------------- Kan Mızrağı
    // Aralıklarla, yaratıkların en kalabalık olduğu yöne tek bir kan mızrağı fırlar; yolundaki herkesi delip geçer.
    // Menzilin sonunda dönüp kahramana geri gelir, dönüşte de deler. Kademeyle hasar, menzil ve sıklık artar.
    // Nihai hâl (Kan Avcısı): mızrak düz gitmez, yaratıkları tek tek kovalar; birini delip geçince en yakındaki
    // vurulmamış yaratığa döner, avını bitirince kahramana geri gelir.
    val spX = FloatArray(MAX_SPEARS)
    val spY = FloatArray(MAX_SPEARS)
    val spDX = FloatArray(MAX_SPEARS)
    val spDY = FloatArray(MAX_SPEARS)
    /** Gidilen yol; mızrak ölüyken [spLife] sıfırdır (sönerken 1'den 0'a iner). */
    val spDist = FloatArray(MAX_SPEARS)
    val spLife = FloatArray(MAX_SPEARS)
    val spAge = FloatArray(MAX_SPEARS)
    /** Mızrağın deldiği yaratık sayısı. */
    val spHits = IntArray(MAX_SPEARS)
    /** Mızrak dönüş yolunda mı. */
    val spBack = BooleanArray(MAX_SPEARS)
    private val spPass = IntArray(MAX_SPEARS)
    private var spearTick = 0f
    private var spearPass = 0
    private val sector = FloatArray(SPEAR_SECTORS)
    private val sectorX = FloatArray(SPEAR_SECTORS)
    private val sectorY = FloatArray(SPEAR_SECTORS)

    fun spearEvery(): Float = SPEAR_EVERY - SPEAR_EVERY_STEP * power[SPEAR]
    fun spearDamage(): Float = SPEAR_DAMAGE + SPEAR_DAMAGE_STEP * power[SPEAR]
    fun spearRange(): Float = SPEAR_RANGE + SPEAR_RANGE_STEP * power[SPEAR]

    /** Menzildeki yaratıkların en kalabalık olduğu yöne mızrağı fırlatır (yakındakiler daha ağır sayılır); yaratık yoksa false. */
    private fun throwSpear(): Boolean {
        val h = hero
        val range = spearRange()
        sector.fill(0f); sectorX.fill(0f); sectorY.fill(0f)
        var any = false
        for (i in 0 until enemyCount) {
            if (edying[i] > 0f) continue
            val dx = ex[i] - h.x; val dy = ey[i] - h.y
            val d = hypot(dx, dy)
            if (d > range + TYPES[etype[i]].radius) continue
            any = true
            val a = (atan2(dy, dx) + 2f * PI.toFloat()) % (2f * PI.toFloat())
            val k = (a / (2f * PI.toFloat()) * SPEAR_SECTORS).toInt().coerceIn(0, SPEAR_SECTORS - 1)
            val wgt = 1f + (1f - d / (range + 60f))
            // Komşu dilimlere de pay verilir: kalabalığın ortası seçilsin
            sector[k] += wgt
            sector[(k + 1) % SPEAR_SECTORS] += wgt * 0.5f
            sector[(k + SPEAR_SECTORS - 1) % SPEAR_SECTORS] += wgt * 0.5f
            if (d > 0.001f) { sectorX[k] += dx / d * wgt; sectorY[k] += dy / d * wgt }
        }
        if (!any) return false
        var best = 0
        for (k in 1 until SPEAR_SECTORS) if (sector[k] > sector[best]) best = k
        // Nişan: seçilen dilimin ve iki komşusunun içindeki yaratıkların ağırlıklı ortalama yönü (dilimin ortası değil)
        val p = (best + SPEAR_SECTORS - 1) % SPEAR_SECTORS; val q = (best + 1) % SPEAR_SECTORS
        val ax = sectorX[best] + (sectorX[p] + sectorX[q]) * 0.5f; val ay = sectorY[best] + (sectorY[p] + sectorY[q]) * 0.5f
        val mid = if (ax == 0f && ay == 0f) (best + 0.5f) / SPEAR_SECTORS * 2f * PI.toFloat() else atan2(ay, ax)
        var s = -1
        for (j in 0 until MAX_SPEARS) if (spLife[j] <= 0f) { s = j; break }
        if (s < 0) return false
        spDX[s] = cos(mid); spDY[s] = sin(mid)
        spX[s] = h.x + spDX[s] * 20f; spY[s] = h.y - BODY_HEIGHT * 0.6f + spDY[s] * 20f
        spDist[s] = 0f; spLife[s] = 1f; spAge[s] = 0f; spHits[s] = 0; spBack[s] = false
        spPass[s] = ++spearPass
        snd[SND_SPEAR]++
        return true
    }

    private fun moveSpears(dt: Float) {
        val h = hero
        val dmg = spearDamage()
        val hunter = power[SPEAR] == MAX_POWER
        val range = if (hunter) SPEAR_HUNT_RANGE else spearRange()
        for (s in 0 until MAX_SPEARS) {
            if (spLife[s] <= 0f) continue
            spAge[s] += dt
            // Çok uzun süren mızrak (kahraman ölmüş ya da ondan kaçıyor olabilir) olduğu yerde söner
            if (spAge[s] >= SPEAR_MAX_AGE) { spLife[s] -= dt / SPEAR_FADE; continue }
            // Menzili (avcıysa av payını) doldurunca döner: dönüş yeni bir geçiştir, yolundakilere bir daha vurur
            if (!spBack[s] && (spDist[s] >= range || (hunter && spHits[s] >= SPEAR_HUNT_HITS))) {
                spBack[s] = true
                spPass[s] = ++spearPass
            }
            val pass = spPass[s]
            // Hedef: dönüşte kahraman; avcı gidişte henüz delmediği en yakın yaratık; yoksa düz gider
            var tx = 0f; var ty = 0f; var aim = false
            if (spBack[s]) {
                tx = h.x; ty = h.y - BODY_HEIGHT * 0.6f; aim = true
                val dx = tx - spX[s]; val dy = ty - spY[s]
                if (dx * dx + dy * dy < SPEAR_HOME * SPEAR_HOME) { spLife[s] = 0f; continue }
            } else if (hunter) {
                var t = -1; var best = SPEAR_SEEK * SPEAR_SEEK
                for (i in 0 until enemyCount) {
                    if (edying[i] > 0f || espear[i] == pass) continue
                    val dx = ex[i] - spX[s]; val dy = ey[i] - BODY_HEIGHT * 0.6f - spY[s]
                    val d2 = dx * dx + dy * dy
                    if (d2 < best) { best = d2; t = i }
                }
                if (t >= 0) { tx = ex[t]; ty = ey[t] - BODY_HEIGHT * 0.6f; aim = true }
                // Kovalayacak kimse kalmadıysa döner
                else { spBack[s] = true; spPass[s] = ++spearPass; continue }
            }
            if (aim) {
                // Keskin değil, kavis çizerek döner: yönü hedefe doğru saniyede en çok SPEAR_TURN radyan çevirir
                val cur = atan2(spDY[s], spDX[s])
                var diff = atan2(ty - spY[s], tx - spX[s]) - cur
                while (diff > PI.toFloat()) diff -= 2f * PI.toFloat()
                while (diff < -PI.toFloat()) diff += 2f * PI.toFloat()
                // Hedef yakınsa daha keskin döner: dönüş çemberi hedefe olan uzaklıktan dar kalır, çevresinde dolanmaz
                val d = hypot(tx - spX[s], ty - spY[s])
                val rate = maxOf(if (spBack[s]) SPEAR_TURN_BACK else SPEAR_TURN, 1.4f * SPEAR_SPEED / maxOf(d, 1f)) * dt
                val a2 = cur + diff.coerceIn(-rate, rate)
                spDX[s] = cos(a2); spDY[s] = sin(a2)
            }
            val step = SPEAR_SPEED * dt
            spX[s] += spDX[s] * step; spY[s] += spDY[s] * step
            spDist[s] += step
            // Yolundaki herkesi deler: aynı geçiş bir yaratığa bir kez vurur
            for (i in 0 until enemyCount) {
                if (edying[i] > 0f || espear[i] == pass) continue
                val dx = ex[i] - spX[s]; val dy = ey[i] - BODY_HEIGHT * 0.6f - spY[s]
                val reach = TYPES[etype[i]].radius + SPEAR_W
                if (dx * dx + dy * dy > reach * reach) continue
                espear[i] = pass
                if (!spBack[s]) spHits[s]++
                spark(ex[i], ey[i] - 30f)
                hit(i, dmg, spX[s] - spDX[s] * 40f, spY[s] - spDY[s] * 40f, KNOCKBACK * 0.5f)
            }
        }
    }

    // ---------------------------------------------------------------- Ateş Dalgası
    // Kılıç her birkaç vuruşta bir, savrulduğu yöne yay biçiminde bir ateş dalgası salar. Dalga ilerledikçe genişler,
    // değdiği herkese vurur ve onları tutuşturur: bir süre yanmaya devam ederler. Kademeyle dalganın boyu, genişliği,
    // hasarı ve yanma süresi artar; daha sık çıkar. Nihai hâl (Ateş Sütunu): dalganın
    // vurduklarından birkaçının altından alev sütunu fışkırır, çevresine ağır hasar verir.
    val wvX = FloatArray(MAX_WAVES)
    val wvY = FloatArray(MAX_WAVES)
    /** Dalganın yönü (radyan), gittiği yol ve canlılığı (sönerken 1'den 0'a iner; 0 ölü). */
    val wvA = FloatArray(MAX_WAVES)
    val wvDist = FloatArray(MAX_WAVES)
    val wvLife = FloatArray(MAX_WAVES)
    private val wvId = IntArray(MAX_WAVES)
    /** Dalganın daha çıkarabileceği ateş sütunu sayısı. */
    private val wvLeft = IntArray(MAX_WAVES)
    val plX = FloatArray(MAX_PILLARS)
    val plY = FloatArray(MAX_PILLARS)
    /** Sütunun yaşı: eksiyken yer kızarır (fışkırmasına kalan süre), 0'da fışkırıp vurur, PILLAR_TIME'da sönmüştür. */
    val plAge = FloatArray(MAX_PILLARS) { PILLAR_TIME }
    private var swings = 0
    private var waveId = 0
    private var burnBeat = 0f
    private var pillarNext = 0

    /** Kaç kılıç vuruşunda bir dalga çıkar. */
    fun waveEvery(): Int = if (power[FLAME] >= 4) 2 else 3
    fun waveRange(): Float = WAVE_RANGE + WAVE_RANGE_STEP * power[FLAME]
    fun waveArc(): Float = WAVE_ARC + WAVE_ARC_STEP * power[FLAME]
    fun waveDamage(): Float = WAVE_DAMAGE + WAVE_DAMAGE_STEP * power[FLAME]
    fun burnTime(): Float = BURN_TIME + BURN_TIME_STEP * power[FLAME]
    fun burnDamage(): Float = BURN_DAMAGE + BURN_DAMAGE_STEP * power[FLAME]

    private fun throwWave() {
        val h = hero
        var s = -1
        for (j in 0 until MAX_WAVES) if (wvLife[j] <= 0f) { s = j; break }
        if (s < 0) return
        wvX[s] = h.x; wvY[s] = h.y
        wvA[s] = atan2(h.attackY, h.attackX)
        wvDist[s] = 24f; wvLife[s] = 1f
        wvLeft[s] = if (power[FLAME] == MAX_POWER) PILLARS else 0
        wvId[s] = ++waveId
        snd[SND_FLAME]++
    }

    private fun flames(dt: Float) {
        val range = waveRange(); val arc = waveArc(); val dmg = waveDamage()
        for (s in 0 until MAX_WAVES) {
            if (wvLife[s] <= 0f) continue
            if (wvDist[s] >= range) { wvLife[s] -= dt / WAVE_FADE; continue }
            wvDist[s] += WAVE_SPEED * dt
            val d0 = wvDist[s]
            // Yayın üstündeki herkese vurur: bir dalga bir yaratığa bir kez vurur
            for (i in 0 until enemyCount) {
                if (edying[i] > 0f || ewave[i] == wvId[s]) continue
                val dx = ex[i] - wvX[s]; val dy = ey[i] - wvY[s]
                val d = hypot(dx, dy)
                val r = TYPES[etype[i]].radius
                if (d > d0 + WAVE_THICK + r || d < d0 - WAVE_THICK * 2f - r) continue
                var da = atan2(dy, dx) - wvA[s]
                while (da > PI.toFloat()) da -= 2f * PI.toFloat()
                while (da < -PI.toFloat()) da += 2f * PI.toFloat()
                // Yayın ucundakiler için yaratığın kendi genişliği kadar pay
                if (da > arc + r / maxOf(d, 1f) || da < -arc - r / maxOf(d, 1f)) continue
                ewave[i] = wvId[s]
                eburn[i] = burnTime()
                // Ateş Sütunu: vurulanlardan birkaçının altından alev fışkırır (üst üste binmesinler diye aralıklı)
                if (wvLeft[s] > 0 && rng.nextFloat() < PILLAR_CHANCE) {
                    var free = true
                    for (q in 0 until MAX_PILLARS) if (plAge[q] < PILLAR_TIME && hypot(plX[q] - ex[i], plY[q] - ey[i]) < PILLAR_GAP) { free = false; break }
                    if (free) {
                        val q = pillarNext; pillarNext = (pillarNext + 1) % MAX_PILLARS
                        plX[q] = ex[i]; plY[q] = ey[i]; plAge[q] = -PILLAR_DELAY
                        wvLeft[s]--
                    }
                }
                // Dalga itmez: yaratıkların içinden geçer, arkadakilere de aynı gücüyle vurur
                if (!hit(i, dmg, wvX[s], wvY[s], 0f)) ehurt[i] = ENEMY_HURT
            }
        }
        // Sütunlar: fışkırdığı an çevresindeki herkese ağır hasar verir, tutuşturur
        for (q in 0 until MAX_PILLARS) {
            if (plAge[q] >= PILLAR_TIME) continue
            val before = plAge[q]
            plAge[q] += dt
            if (before < 0f && plAge[q] >= 0f) {
                val pd = dmg * PILLAR_POWER; val bt0 = burnTime()
                for (i in 0 until enemyCount) {
                    if (edying[i] > 0f) continue
                    val r = PILLAR_R + TYPES[etype[i]].radius
                    val dx = ex[i] - plX[q]; val dy = ey[i] - plY[q]
                    if (dx * dx + dy * dy > r * r) continue
                    eburn[i] = bt0
                    hit(i, pd, plX[q], plY[q], KNOCKBACK * 0.5f)
                }
                snd[SND_BLAST]++
            }
        }
        // Yanma: tutuşmuş yaratık aralıklarla hasar alır
        burnBeat -= dt
        val tick = burnBeat <= 0f
        if (tick) burnBeat = BURN_BEAT
        val bd = burnDamage()
        for (i in 0 until enemyCount) {
            if (edying[i] > 0f) continue
            if (eburn[i] <= 0f) continue
            eburn[i] -= dt
            if (tick) hit(i, bd, 0f, 0f, 0f)
        }
    }

    /** Nihai aura (Kan Halesi) içindeki yaratık yavaşlar. */
    fun slowed(i: Int): Boolean {
        if (power[AURA] != MAX_POWER || hero.dead) return false
        val dx = ex[i] - hero.x; val dy = ey[i] - hero.y
        val reach = auraRadius() + TYPES[etype[i]].radius
        return dx * dx + dy * dy <= reach * reach
    }
    private val chosen = IntArray(12)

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

    /** Zorluk: oyun ilerledikçe canavarların canı ve verdiği hasar artar (0. saniyede 1 kat). */
    fun hpScale(): Float = 1f + maxOf(0f, time - EASY_TIME) / HP_RAMP
    fun damageScale(): Float = 1f + maxOf(0f, time - EASY_TIME) / DAMAGE_RAMP
    /** Kaçıncı akın geliyor (0: henüz gelmedi). */
    var wave = 0
        private set
    private var nextWave = WAVE_EVERY
    private var bosses = 0

    /** Yeni canavarlar arasındaki süre: oyun ilerledikçe kısalır. */
    fun spawnInterval(): Float {
        val p = min(time / RAMP_TIME, 1f)
        val base = SPAWN_SLOW + (SPAWN_FAST - SPAWN_SLOW) * p
        // İlk tırmanış bittikten sonra da yavaş yavaş sıklaşır (alt sınıra kadar)
        return if (time <= RAMP_TIME) base else maxOf(SPAWN_MIN, base / (1f + (time - RAMP_TIME) / LATE_RAMP))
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
            val b = addEnemy(BOSS, hero.x + cos(a) * dist, hero.y + sin(a) * dist)
            // Her boss bir öncekinden dayanıklıdır
            if (b >= 0) { ehp[b] *= 1f + BOSS_GROWTH * bosses; emax[b] = ehp[b] }
            bosses++
        }
        // Akın: belirli aralıklarla tek yönden kalabalık bir dalga gelir; her akın bir öncekinden kalabalıktır
        if (time >= nextWave) {
            nextWave += WAVE_EVERY
            wave++
            val dist = hypot(viewW, viewH) / 2f + SPAWN_MARGIN
            val a = rng.nextFloat() * 2f * PI.toFloat()
            val n = min(WAVE_MAX, WAVE_SIZE + WAVE_GROWTH * (wave - 1))
            for (j in 0 until n) {
                val b = a + (rng.nextFloat() - 0.5f) * WAVE_SPREAD
                val d = dist + rng.nextFloat() * 260f
                addEnemy(if (j % 5 == 4 && time > 40f) GHOUL else SKELETON, hero.x + cos(b) * d, hero.y + sin(b) * d)
            }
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
        // Yarasalar hariç herkes oyun ilerledikçe dayanıklılaşır
        ehp[i] = TYPES[type].hp * (if (type == BAT) 1f else hpScale())
        emax[i] = ehp[i]
        edying[i] = 0f
        ephase[i] = rng.nextFloat()
        // İlk atış hemen gelmesin; herkes aynı anda atmasın
        etimer[i] = TYPES[type].reload * (0.4f + 0.6f * rng.nextFloat())
        eattack[i] = NO_ATTACK
        emove[i] = false
        evx[i] = 0f; evy[i] = 0f
        estun[i] = 0f; eshock[i] = 0f; epoison[i] = 0f; ehurt[i] = 0f; edir[i] = 2
        espear[i] = 0; eburn[i] = 0f; ewave[i] = 0
        enemyCount++
        return i
    }

    private fun removeEnemy(i: Int) {
        val last = enemyCount - 1
        ex[i] = ex[last]; ey[i] = ey[last]
        ehp[i] = ehp[last]; emax[i] = emax[last]; etype[i] = etype[last]
        edying[i] = edying[last]; ephase[i] = ephase[last]
        etimer[i] = etimer[last]; eattack[i] = eattack[last]; emove[i] = emove[last]
        evx[i] = evx[last]; evy[i] = evy[last]
        estun[i] = estun[last]; eshock[i] = eshock[last]; epoison[i] = epoison[last]; ehurt[i] = ehurt[last]; edir[i] = edir[last]
        espear[i] = espear[last]; eburn[i] = eburn[last]; ewave[i] = ewave[last]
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
            if (eshock[i] > 0f) eshock[i] -= dt
            if (epoison[i] > 0f) epoison[i] -= dt
            if (ehurt[i] > 0f) ehurt[i] -= dt
            emove[i] = false
            // Sersemleyen kıpırdayamaz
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
                        if (type == BOSS || type == GIANT) snd[SND_SLAM]++
                        if (h.invuln <= 0f && d < touch + ATTACK_REACH[type]) hurtHero(t.damage * damageScale())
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
                val step = min(t.speed * (if (slowed(i)) AURA_SLOW else 1f) * dt, d - stop)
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
                else -> if (d < touch && h.invuln <= 0f) hurtHero(t.damage * damageScale())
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
            snd[if (type == ARCHER) SND_ARROW else SND_SPELL]++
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
                if (h.invuln <= 0f) hurtHero(TYPES[shotType[i]].damage * damageScale())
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
                        snd[SND_SOUL]++
                        if (xp >= xpNeed()) {
                            xp -= xpNeed(); level++
                            snd[SND_LEVEL]++
                            pendingChoices++
                            if (offerCount == 0) rollOffer()
                        }
                    }
                    COIN -> { coins++; snd[SND_COIN]++ }
                    else -> { h.hp = min(maxHp, h.hp + POTION_HEAL); snd[SND_POTION]++ }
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
        h.hp -= damage * armorFactor()
        h.invuln = INVULN_TIME
        h.hurtTime = HURT_TIME
        snd[if (h.hp <= 0f) SND_DIE else SND_HURT]++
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
        snd[SND_SWING]++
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
            snd[SND_HIT]++
            hit(i, dmg, h.x, h.y, KNOCKBACK)
        }
        // Ateş Dalgası: her birkaç vuruşta bir kılıçtan ateş çıkar
        if (power[FLAME] > 0 && ++swings >= waveEvery()) { swings = 0; throwWave() }
    }

    /**
     * [i]. düşmana hasar verir. Ölürse ganimetini bırakır ve true döner; ölmezse ([fromX], [fromY]) noktasından
     * [knock] kadar geri savrulur (boss ve dev yerinden oynamaz).
     */
    private fun hit(i: Int, dmg: Float, fromX: Float, fromY: Float, knock: Float): Boolean {
        ehp[i] -= dmg
        if (ehp[i] <= 0f) {
            edying[i] = DYING_TIME
            edir[i] = dir8(hero.x - ex[i], hero.y - ey[i])
            kills++
            snd[SND_DEATH + etype[i]]++
            // Can Çalma: her öldürme biraz can verir
            if (skill[SKILL_LIFESTEAL] > 0) hero.hp = min(maxHp, hero.hp + skill[SKILL_LIFESTEAL])
            dropLoot(i)
            if (epoison[i] > 0f) plague(i)
            return true
        }
        if (knock > 0f) ehurt[i] = ENEMY_HURT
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

    /** Yıldırım halkası ekler; [delay] saniye sonra görünür (yaşı eksiden başlar). */
    private fun zap(x1: Float, y1: Float, x2: Float, y2: Float, delay: Float) {
        val z = zapNext
        zapNext = (zapNext + 1) % MAX_ZAPS
        zapX1[z] = x1; zapY1[z] = y1; zapX2[z] = x2; zapY2[z] = y2
        zapAge[z] = -delay
    }

    private fun powers(dt: Float) {
        // Seken Yıldırım sürekli açıktır: kılıçtan bağımsız, aralıklarla en yakın düşmana gökten iner ve
        // düşmandan düşmana seker (bkz. [chain]). Menzilde düşman yoksa bekler, biri girer girmez çakar.
        if (power[BOLT] > 0) {
            boltTick -= dt
            if (boltTick <= 0f) {
                boltTick = 0f
                val t = nearest(hero.x, hero.y, BOLT_REACH, 0)
                if (t >= 0) { chain(t); boltTick = boltEvery() }
            }
        }

        // Aura sürekli açıktır: çevresindeki yaratıklara aralıklarla hasar verir, verdiği hasarın bir payı kahramana can olur
        if (power[AURA] > 0) {
            auraTick -= dt
            if (auraTick <= 0f) {
                auraTick = AURA_EVERY
                val h = hero
                val r = auraRadius(); val dmg = auraDamage(); val share = auraDrain()
                for (i in 0 until enemyCount) {
                    if (edying[i] > 0f) continue
                    val dx = ex[i] - h.x; val dy = ey[i] - h.y
                    val reach = r + TYPES[etype[i]].radius
                    if (dx * dx + dy * dy > reach * reach) continue
                    // Çekilen can, yaratığın gerçekten kaybettiği kadardır (son vuruşta kalan canı)
                    val dealt = min(dmg, ehp[i])
                    snd[SND_AURA]++
                    hit(i, dmg, 0f, 0f, 0f)
                    h.hp = min(maxHp, h.hp + dealt * share)
                }
            }
        }
        if (power[SPEAR] > 0) {
            spearTick -= dt
            // Tek mızrak vardır: öncekisi geri gelmeden (ya da sönmeden) yenisi atılmaz
            var out = false
            for (j in 0 until MAX_SPEARS) if (spLife[j] > 0f) out = true
            if (spearTick <= 0f) { spearTick = 0f; if (!out && throwSpear()) spearTick = spearEvery() }
        }
        moveSpears(dt)
        if (power[FLAME] > 0) flames(dt)
        if (power[POISON] > 0) {
            // Kendiliğinden: aralıklarla kahramana en yakın temiz yaratık zehirlenir
            poisonTick -= dt
            if (poisonTick <= 0f) {
                poisonTick = 0f
                val t = nearestClean(hero.x, hero.y, POISON_REACH, -1)
                // Zehir kahramandan atılmaz: kurbanın ayağının dibinde, yerden sızıp gövdesine tırmanır
                if (t >= 0) { infect(t, ex[t] + (rng.nextFloat() - 0.5f) * 40f, ey[t] + 6f); poisonTick = poisonEvery() }
            }
            poisonBeat -= dt
            if (poisonBeat <= 0f) {
                poisonBeat = POISON_BEAT
                val dmg = poisonDamage()
                for (i in 0 until enemyCount) {
                    if (edying[i] > 0f) continue
                    // Birikintiye basan zehirlenir
                    if (epoison[i] <= 0f) {
                        for (p in 0 until MAX_PUDDLES) {
                            if (pudAge[p] >= PUDDLE_TIME) continue
                            val dx = ex[i] - pudX[p]; val dy = ey[i] - pudY[p]
                            val reach = PUDDLE_R + TYPES[etype[i]].radius
                            if (dx * dx + dy * dy <= reach * reach) { epoison[i] = poisonTime(); break }
                        }
                    }
                    if (epoison[i] > 0f) hit(i, dmg, 0f, 0f, 0f)
                }
                // Nihai hâl (Kara Veba): zehirli yaratık ölmeden de bulaştırır. Her vuruşta, yanındaki bir temiz
                // yaratığa geçer; bu vuruşta yeni zehirlenenler aynı vuruşta taşımaz (salgın adım adım ilerler).
                if (power[POISON] == MAX_POWER) {
                    val fresh = poisonTime() - 0.01f
                    val n = enemyCount
                    for (i in 0 until n) {
                        if (edying[i] > 0f || epoison[i] <= 0f || epoison[i] >= fresh) continue
                        val t = nearestClean(ex[i], ey[i], CARRY_R + TYPES[etype[i]].radius, i)
                        if (t >= 0) infect(t, ex[i], ey[i] - BODY_HEIGHT)
                    }
                }
            }
        }
        for (p in 0 until MAX_PUDDLES) if (pudAge[p] < PUDDLE_TIME) pudAge[p] += dt
        for (c in 0 until MAX_CLOUDS) if (cloudAge[c] < CLOUD_LIFE) cloudAge[c] += dt
        for (s in 0 until MAX_SPORES) if (sporeAge[s] < SPORE_LIFE) sporeAge[s] += dt
        for (z in 0 until MAX_ZAPS) if (zapAge[z] < ZAP_LIFE) zapAge[z] += dt
        for (b in 0 until MAX_BLASTS) if (blastAge[b] < BLAST_LIFE) blastAge[b] += dt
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
        /** Kalıcı yükseltmeler: sıra, en yüksek kademe, kademe başına etki ve kademe fiyatları (sikke). */
        const val UP_HP = 0
        const val UP_ARMOR = 1
        const val UP_SPEED = 2
        const val UP_ATTACK = 3
        const val UP_COUNT = 4
        const val UP_MAX = 10
        const val UP_HP_STEP = 10f
        const val UP_ARMOR_STEP = 0.04f
        const val UP_SPEED_STEP = 0.03f
        const val UP_ATTACK_STEP = 0.10f
        val UP_COST = intArrayOf(20, 30, 45, 70, 100, 150, 230, 340, 500, 760)
        const val INVULN_TIME = 0.5f
        const val HURT_TIME = 0.25f
        const val ENEMY_HURT = 0.24f
        const val DEATH_DELAY = 1.4f

        const val ATTACK_INTERVAL = 0.6f
        /** Saldırı animasyonunun süresi (6 kare). */
        const val ATTACK_ANIM = 0.36f
        /** Savurmanın başından kılıcın değdiği ana kadar geçen süre. */
        const val HIT_DELAY = 0.15f
        /** Kahramanın merkezinden canavarın kenarına en fazla uzaklık. */
        const val ATTACK_RANGE = 100f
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
        /** İlk tırmanıştan sonra: gelme sıklığının iki katına çıkma süresi ve en kısa aralık. */
        const val LATE_RAMP = 300f
        const val SPAWN_MIN = 0.09f
        /** Canavar canının ve hasarının bir kat daha artması için geçen süre (saniye). */
        /** Oyunun başındaki, güçlenmenin henüz başlamadığı süre. */
        const val EASY_TIME = 30f
        const val HP_RAMP = 180f
        const val DAMAGE_RAMP = 480f
        /** Akınlar: aralık, ilk akının kalabalığı, akın başına artış, üst sınır, yayıldığı açı (radyan). */
        const val WAVE_EVERY = 60f
        const val WAVE_SIZE = 12
        const val WAVE_GROWTH = 5
        const val WAVE_MAX = 60
        const val WAVE_SPREAD = 0.9f
        /** Her yeni boss'un canındaki artış (ilk boss'un canının katı). */
        const val BOSS_GROWTH = 0.6f

        const val MAX_SHOTS = 48
        const val SHOT_LIFE = 3f
        /** Merminin yerden yüksekliği (gövde hizası) ve kahramana değme uzaklığı. */
        const val SHOT_HEIGHT = 40f
        const val SHOT_HIT = 30f
        /** Menzilin biraz dışına çıkan kahramana da atış yapılır. */
        const val SHOT_SLACK = 60f

        // Saldırı yetenekleri (seviye atlayınca seçilir). Tek tek, baştan tasarlanıyor: şimdilik Seken Yıldırım ve Aura var.
        const val BOLT = 0   // Seken Yıldırım
        const val AURA = 1   // Aura: hasar verir, can çeker
        const val POISON = 2
        const val SPEAR = 3
        const val FLAME = 4
        const val POWER_COUNT = 5
        /** Son kademe: yeteneğin nihai hâli. */
        const val MAX_POWER = 6
        /** Yeteneklerin çıktığı yükseklik (kahramanın gövdesi; konum ayakların yeridir). */
        const val BODY_HEIGHT = 40f

        const val MAX_ZAPS = 40
        /** Bir yıldırım halkasının ömrü: çizgi kısa sürer, çarpma kıvılcımları sonuna kadar. */
        const val ZAP_LIFE = 0.55f
        /** Yıldırım kılıçtan bağımsız, kendiliğinden çakar: aralık (taban − kademe başına) ve hedef aradığı uzaklık. */
        const val BOLT_EVERY = 1.3f
        const val BOLT_EVERY_STEP = 0.12f
        const val BOLT_REACH = 520f
        /** Seken yıldırım: sekme sayısı, mesafesi ve hasarı (1. kademe değeri + kademe başına artış). */
        const val CHAIN_JUMPS = 1
        const val CHAIN_JUMPS_MAX = 10
        const val CHAIN_RANGE = 190f
        const val CHAIN_RANGE_STEP = 30f
        const val CHAIN_DAMAGE = 10f
        const val CHAIN_DAMAGE_STEP = 3f
        /** Aura: yarıçap, yarım saniyede hasar ve cana dönen pay (taban + kademe başına artış). */
        const val AURA_EVERY = 0.5f
        const val AURA_R = 62f
        const val AURA_R_STEP = 4f
        const val AURA_DAMAGE = 1f
        const val AURA_DAMAGE_STEP = 1f
        const val AURA_DRAIN = 0.12f
        const val AURA_DRAIN_STEP = 0.03f
        const val SHOCK_TIME = 0.5f
        /** Nihai yıldırımın patlaması: yarıçap, hasar (zincir hasarının katı), son halkadan sonraki gecikme ve görsel ömrü. */
        const val MAX_BLASTS = 6
        const val BLAST_R = 120f
        const val BLAST_FACTOR = 1.5f
        const val BLAST_DELAY = 0.08f
        const val BLAST_LIFE = 0.8f
        /**
         * Veba: zehirleme aralığı, yarım saniyede hasar, zehrin süresi, bulaşma mesafesi ve ölünce kaç kişiye sıçradığı
         * (taban + kademe başına); ilk kurbanı aradığı uzaklık; birikintinin yarıçapı ve ömrü.
         */
        const val POISON_EVERY = 2.6f
        const val POISON_EVERY_STEP = 0.2f
        const val POISON_BEAT = 0.5f
        const val POISON_DAMAGE = 2f
        const val POISON_DAMAGE_STEP = 1f
        const val POISON_TIME = 3f
        const val POISON_TIME_STEP = 0.5f
        const val POISON_RANGE = 110f
        const val POISON_RANGE_STEP = 15f
        const val POISON_SPREAD = 1
        const val POISON_REACH = 520f
        /** Nihai vebada zehirli yaratığın yanındakine bulaştırdığı uzaklık (kendi yarıçapına eklenir). */
        const val CARRY_R = 70f
        const val MAX_PUDDLES = 24
        const val PUDDLE_R = 46f
        const val PUDDLE_TIME = 4f
        const val MAX_CLOUDS = 16
        const val CLOUD_LIFE = 0.7f
        const val MAX_SPORES = 48
        const val SPORE_LIFE = 0.4f
        /** Nihai auranın içindeki yaratıkların hız çarpanı. */
        const val AURA_SLOW = 0.55f
        /** Yıldırımın bir düşmandan ötekine sekmesi arasındaki süre (görsel). */
        const val CHAIN_HOP = 0.06f
        /** Gökten inen ilk yıldırımın başladığı yükseklik (ekranın üstünde kalır) ve yana kayması. */
        const val SKY_HEIGHT = 1100f
        const val SKY_DRIFT = 260f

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

        // Sesli olaylar. SND_DEATH'ten sonraki dokuz yer yaratık türlerinin ölümüdür (tür sırasıyla).
        const val SND_SWING = 0
        const val SND_HIT = 1
        const val SND_HURT = 2
        const val SND_DIE = 3
        const val SND_DEATH = 4
        const val SND_ARROW = 13
        const val SND_SPELL = 14
        const val SND_SLAM = 15
        const val SND_BOLT = 16
        const val SND_BLAST = 17
        const val SND_AURA = 18
        const val SND_POISON = 19
        const val SND_SOUL = 20
        const val SND_COIN = 21
        const val SND_POTION = 22
        const val SND_LEVEL = 23
        const val SND_SPEAR = 24
        const val SND_FLAME = 25
        const val SND_COUNT = 26

        // Ateş Dalgası
        const val MAX_WAVES = 4
        /** Dalganın ilerleme hızı, menzili, yayının yarı açısı (radyan) ve kalınlığı. */
        const val WAVE_SPEED = 560f
        const val WAVE_RANGE = 200f
        const val WAVE_RANGE_STEP = 22f
        const val WAVE_ARC = 0.46f
        const val WAVE_ARC_STEP = 0.03f
        const val WAVE_THICK = 30f
        const val WAVE_DAMAGE = 12f
        const val WAVE_DAMAGE_STEP = 4f
        /** Menzil sonunda sönme süresi. */
        const val WAVE_FADE = 0.22f
        /** Tutuşan yaratık bu kadar yanar; yanma hasarı aralığı ve hasarı. */
        const val BURN_TIME = 2f
        const val BURN_TIME_STEP = 0.3f
        const val BURN_BEAT = 0.5f
        const val BURN_DAMAGE = 1f
        const val BURN_DAMAGE_STEP = 0.5f
        // Nihai hâl (Ateş Sütunu): dalganın vurduklarından birkaçının altından fışkıran alev
        const val MAX_PILLARS = 10
        /** Bir dalganın çıkarabileceği en çok sütun ve vurulan her yaratıkta sütun çıkma olasılığı. */
        const val PILLARS = 1
        const val PILLAR_CHANCE = 0.2f
        /** İki sütun arasında kalması gereken en az uzaklık. */
        const val PILLAR_GAP = 90f
        /** Yerin kızarmasından fışkırmaya kadar geçen süre; sütunun görünür ömrü. */
        const val PILLAR_DELAY = 0.22f
        const val PILLAR_TIME = 0.8f
        const val PILLAR_R = 48f
        /** Sütunun hasarı: dalga hasarının katı. */
        const val PILLAR_POWER = 2.5f

        // Kan Mızrağı
        const val MAX_SPEARS = 4
        const val SPEAR_EVERY = 2.4f
        const val SPEAR_EVERY_STEP = 0.18f
        const val SPEAR_DAMAGE = 9f
        const val SPEAR_DAMAGE_STEP = 3f
        const val SPEAR_RANGE = 430f
        const val SPEAR_RANGE_STEP = 45f
        const val SPEAR_SPEED = 820f
        /** Mızrağın gövdesinin yarı kalınlığı (isabet için). */
        const val SPEAR_W = 16f
        /** Yön seçilirken çember bu kadar dilime bölünür. */
        const val SPEAR_SECTORS = 16
        /** Sönme süresi. */
        const val SPEAR_FADE = 0.18f
        // Nihai hâl (Kan Avcısı): av arama yarıçapı, dönüş çevikliği, en çok kaç yaratık deler, en çok ne kadar yol gider
        const val SPEAR_SEEK = 420f
        const val SPEAR_TURN = 11f
        /** Geri dönerken çeviklik (daha keskin: kalabalığın içinden geri geçsin). */
        const val SPEAR_TURN_BACK = 22f
        const val SPEAR_HUNT_HITS = 8
        const val SPEAR_HUNT_RANGE = 1800f
        /** Dönen mızrağın kahramana varınca bittiği uzaklık; bir mızrağın en uzun ömrü (sn). */
        const val SPEAR_HOME = 44f
        const val SPEAR_MAX_AGE = 5f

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
        val ATTACK_TIME = floatArrayOf(0.5f, 0.6f, 0.5f, SHOT_ANIM, SHOT_ANIM, BOSS_ATTACK_ANIM, 0f, 0.45f, 0.9f)
        val ATTACK_HIT = floatArrayOf(0.28f, 0.34f, 0.26f, SHOT_RELEASE, SHOT_RELEASE, BOSS_HIT_DELAY, 0f, 0.22f, 0.55f)
        /** Savurarak vuranların uzanma mesafesi (gövdenin ötesine) ve iki vuruş arasındaki süre. */
        val ATTACK_REACH = floatArrayOf(18f, 22f, 18f, 0f, 0f, BOSS_REACH, 0f, 22f, 50f)
        val ATTACK_EVERY = floatArrayOf(0.95f, 1.25f, 1.0f, 0f, 0f, BOSS_ATTACK_INTERVAL, 0f, 0.95f, 2.1f)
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
