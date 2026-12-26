package com.lexi.akin

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import com.lexi.akin.game.Joystick
import com.lexi.akin.game.Terrain
import com.lexi.akin.game.World
import com.lexi.akin.update.UpdateState
import com.lexi.akin.update.Updater
import kotlin.math.ceil
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Oyun ekranı: her karede dünyayı ilerletir ve çizer (donanım hızlandırmalı Canvas).
 * Görseller Claude Design tasarımından gelir (tasarim/svg -> res/drawable-nodpi);
 * arayüz ölçüleri tasarımdaki 2340x1080 ekranlarla aynıdır (1 dünya birimi = tasarımda 1 px).
 * Kare başına bellek ayrılmaz: görseller ekrana göre bir kez ölçeklenir, yazılar değişince yenilenir.
 */
@SuppressLint("ViewConstructor")
class GameView(ctx: Context) : View(ctx) {
    private var world = World()
    private val stick = Joystick(radius = STICK_TRAVEL)
    private val prefs = ctx.getSharedPreferences("akin", Context.MODE_PRIVATE)

    private enum class Screen { MENU, UPGRADES, GAME, PAUSE, SETTINGS, OVER, LEVELUP, STORY, SCENE }

    private var running = false
    private var lastNanos = 0L
    private var screen = Screen.MENU
    /** Ayarlar kapanınca dönülecek ekran (ana menü ya da duraklatma). */
    private var settingsFrom = Screen.PAUSE
    private var viewPxW = 0; private var viewPxH = 0
    private lateinit var menuBg: Bitmap
    private var bestTime = prefs.getInt("bestTime", -1)
    private var bestKills = prefs.getInt("bestKills", 0)
    /** Kalıcı cüzdan (oyunlarda toplanan sikkeler) ve kalıcı yükseltmelerin kademeleri. */
    private var wallet = prefs.getInt("wallet", 0)
    private val upLevel = IntArray(World.UP_COUNT) { prefs.getInt("up$it", 0).coerceIn(0, World.UP_MAX) }
    /** Bu oyunun sikkeleri cüzdana eklendi mi (iki kez eklenmesin). */
    private var banked = true
    /** Yükseltme ekranında seçili yuva. */
    private var upSel = World.UP_ATTACK
    private lateinit var upIcons: Array<Bitmap>
    private val upCards = Array(World.UP_COUNT) { RectF() }
    private val upBuy = Array(World.UP_COUNT) { RectF() }
    private var recordText = ""
    private var showFps = prefs.getBoolean("fps", true)
    private var musicOn = prefs.getBoolean("music", true)
    /** Müzik düzeyi, 0..100 (0: sessiz). Eski sürümün 0..10 basamağı yüzdeye çevrilir. */
    private var musicVol = if (prefs.contains("musicPct")) prefs.getInt("musicPct", 70).coerceIn(0, 100)
        else (prefs.getInt("musicVol", 7) * 10).coerceIn(0, 100)
    /** Kaydırıcıyı sürükleyen parmak (-1: yok). */
    private var volPointer = -1
    /** Tutulan kaydırıcı: 0 müzik, 1 efekt. */
    private var volWhich = 0
    private var sfxVol = prefs.getInt("sfxPct", 80).coerceIn(0, 100)
    private val sfxBar = RectF()
    private val music = Music(ctx, intArrayOf(R.raw.muzik_menu, R.raw.muzik_oyun, R.raw.muzik_hikaye, R.raw.muzik_lanet, R.raw.muzik_son))
    /** Ortam sesleri (menüde kamp ateşi, oyunda rüzgâr): müzik gibi döner ve yumuşak geçer, düzeyi efektlere bağlıdır. */
    private val ambient = Music(ctx, intArrayOf(R.raw.ortam_kamp, R.raw.ortam_ruzgar))
    private val sfx = Sfx(ctx).also { it.volume = sfxVol / 100f }

    /**
     * İki ayrı ölçek vardır:
     * - Dünya: 1 sanat pikseli ekranda tam [k] piksel olur (piksel art bozulmasın); 2 dünya birimi = 1 sanat pikseli,
     *   yani bir dünya birimi [ws] = k / 2 pikseldir. Görünen alan ekrana göre biraz değişir.
     * - Arayüz: ekran yüksekliği her telefonda [UI_H] birimdir (tasarımdaki 2340x1080 ekran); bir birim [us] pikseldir.
     */
    private var k = 0
    private var ws = 0f
    private var us = 0f
    /** Arayüz birimiyle ekran genişliği. */
    private var viewW = UI_H * 2f
    /** Dünya birimiyle görünen alan. */
    private var wvW = UI_H * 2f
    private var wvH = UI_H
    private var insetL = 0f
    private var insetR = 0f

    private var stickPointer = -1
    private var fpsFrames = 0
    private var fpsTime = 0f

    // Arayüz yazıları: yalnız değer değişince yeniden üretilir
    private var fpsShown = -1
    private var fpsText = ""
    private var hpShown = -1
    private var maxShown = -1
    private var hpText = ""
    private var secShown = -1
    private var timeText = ""

    // ---------------------------------------------------------------- arayüz animasyonları
    /** Arayüz saati (gerçek zaman; oyun dursa da akar). */
    private var uiTime = 0f
    /** Bu karenin arayüz adımı. */
    private var uiDt = 0f
    /** Sınamalar için: 0'dan büyükse her kare bu kadar ilerler (gerçek saat yerine). */
    private var uiStep = -1f
    /** Açık ekranın yaşı (sn): pencereler bununla açılır. */
    private var screenAge = 0f
    private var shownScreen = Screen.MENU
    // Basılı tutulan parmak: düğmeler basılıyken çöker, parmak aynı düğmenin üstünde kalkınca çalışır
    private var pressId = -1
    private var pressHeld = false
    private var pressX = -1e9f; private var pressY = -1e9f
    private var curX = -1e9f; private var curY = -1e9f
    private var pressT = 0f
    private var pressScreen = Screen.MENU
    private var uiTint: android.graphics.ColorFilter? = null
    private val pressTint = android.graphics.LightingColorFilter(0xFFBDBDBD.toInt(), 0)
    // Seviye atlama: kartların geliş yaşı, seçilen kart ve seçim animasyonunun yaşı
    private var offerAge = 0f
    private var pickJ = -1
    private var pickT = 0f
    // Ayar anahtarlarının topuzları (0 kapalı .. 1 açık), yumuşak kayar
    private var knobFps = -1f
    private var knobMusic = -1f
    // Gösterge: can azalınca geride kalan açık şerit, yumuşak dolan ruh çubuğu, sayaç zıplamaları, joystick
    private var hpGhost = 1f
    private var xpShown = 0f
    private var coinBump = 0f
    private var killBump = 0f
    private var stickT = 0f
    // Yükseltme: alınınca parlama, sikke yetmeyince düğmenin sallanması
    private var buyT = 0f
    private var denyT = 0f
    private var killsShown = -1
    private var killsText = ""
    private var coinsShown = -1
    private var coinsText = ""
    private var levelShown = -1
    private var levelText = ""

    // ---------------------------------------------------------------- varlıklar

    /** Zemin atlası: 16 karo yan yana, sırası Terrain.groundCode. */
    private lateinit var ground: Bitmap
    // Süs, ağaç ve küçük bitki görselleri, Terrain'deki kod sırasıyla. Tabanı görselin alt kenarıdır.
    // Rüzgârda sallananlar (ağaçlar, çalı, ot, çiçekler) WIND_FRAMES karelik yatay şerittir.
    private lateinit var props: Array<Bitmap?>
    private lateinit var trees: Array<Bitmap>
    private lateinit var decals: Array<Bitmap?>
    // Kahraman (PixelLab piksel art): atlasta satır = yön (World.dir8 sırası), sütun = kare, hücre CELL piksel
    private lateinit var heroIdle: Bitmap
    private lateinit var heroWalk: Bitmap
    private lateinit var heroAttack: Bitmap
    private lateinit var heroDeath: Bitmap
    private lateinit var heroHurt: Bitmap
    // Arayüz takımı (oyma taş ve demir): pencere, düğmeler, yuva, kapat, portre çerçevesi, çubuklar, topuz, anahtar, nokta
    private lateinit var uiWindow: Bitmap
    private lateinit var uiBtn1: Bitmap
    private lateinit var uiBtn2: Bitmap
    private lateinit var uiSlot: Bitmap
    private lateinit var uiClose: Bitmap
    private lateinit var uiAvatar: Bitmap
    private lateinit var uiBar1: Bitmap
    private lateinit var uiBar2: Bitmap
    private lateinit var uiKnob: Bitmap
    private lateinit var uiToggle: Bitmap
    private lateinit var uiDot: Bitmap
    private lateinit var uiRing: Bitmap
    private lateinit var uiTitle: Bitmap
    /** Menzilde bekleyenlerin (okçu, büyücü) nefes alma ve ağır yaratıkların (boss, dev) sarsılma atlasları. */
    private lateinit var enemyIdle: Array<Bitmap?>
    private lateinit var enemyHurt: Array<Bitmap?>
    private lateinit var spark: Bitmap
    private lateinit var skull: Bitmap
    // Canavarlar (PixelLab), World'deki tür sırasıyla: yürüyüş atlası satır = yön (World.dir4 sırası);
    // ölüm atlası tek satır (hayaletin yok, solarak kaybolur)
    private lateinit var enemyWalk: Array<Bitmap>
    private lateinit var enemyDeath: Array<Bitmap?>
    /** Saldırı atlasları (okçu ve büyücünün atışı, boss'un savurması); yakın dövüşçülerin yok. */
    private lateinit var enemyAttack: Array<Bitmap?>
    // Ganimet (ruh şeridi, sikke, iksir), pasif yaratıklar (kare şeritleri, sağa bakar) ve sikke simgesi
    private lateinit var soul: Bitmap
    private lateinit var coin: Bitmap
    private lateinit var coinSmall: Bitmap
    /** Sol üstteki birleşik gösterge: portre + can ve ruh çubuklarının çerçevesi tek görsel (PixelLab). */
    private lateinit var hud: Bitmap
    /** Saldırı yeteneklerinin simgeleri, World'deki yetenek sırasıyla. */
    private lateinit var skillIcons: Array<Bitmap>
    private lateinit var spear: Bitmap
    // Alevin ısı resmi (sanat çözünürlüğünde): alev topakları üst üste eklenir, sonra her pikselin ısısı renge çevrilir
    private val fireBmp = Bitmap.createBitmap(FIRE_SZ, FIRE_SZ, Bitmap.Config.ARGB_8888)
    private val fireCv = Canvas(fireBmp)
    private val firePx = IntArray(FIRE_SZ * FIRE_SZ)
    private val heatPaint = Paint().apply { isAntiAlias = false; xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val heatClear = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private var hx0 = 0; private var hy0 = 0; private var hx1 = 0; private var hy1 = 0
    private var hBmp: Bitmap = fireBmp; private var hCv: Canvas = fireCv; private var hPx: IntArray = firePx
    private var hcx = 0f; private var hcy = 0f
    // Yerdeki ateşin ısı resmi: ekran boyunda, ilk gerektiğinde açılır
    private var gndBmp: Bitmap? = null; private var gndCv: Canvas? = null; private var gndPx: IntArray? = null
    /** Aura: dikenli halka ve kızıl sis (PixelLab, kuşbakışı); oyunda yavaşça, ters yönlere döndürülür. */
    /** Auranın çizildiği sanat pikseli çözünürlüğündeki tuval. */
    private val auraBmp: Bitmap = Bitmap.createBitmap(AURA_ART, AURA_ART, Bitmap.Config.ARGB_8888)
    private val auraCanvas = Canvas(auraBmp)
    // Auranın can zerreleri (yalnız görsel): yaratıktan kahramana doğru süzülür. Dünya konumunda tutulur.
    private val moteX = FloatArray(MAX_MOTES)
    private val moteY = FloatArray(MAX_MOTES)
    /** Zerrenin yaşı 0..1; 1 ve üstü = boş. */
    private val moteT = FloatArray(MAX_MOTES) { 1f }
    private val moteSpeed = FloatArray(MAX_MOTES)
    private val moteBend = FloatArray(MAX_MOTES)
    private val moteRng = java.util.Random(7)
    /** Son karenin süresi (oyun akarken), efektlerin akıcı ilerlemesi için. */
    private var frameDt = 0f
    private lateinit var potion: Bitmap
    private lateinit var crow: Bitmap
    private lateinit var deer: Bitmap
    private lateinit var shotArrow: Bitmap
    private lateinit var shotBolt: Bitmap

    private fun raw(id: Int): Bitmap =
        BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false })

    private fun loadSprites() {
        ground = raw(R.drawable.ground)
        props = arrayOf(
            null, raw(R.drawable.prop_rock), raw(R.drawable.prop_bush), raw(R.drawable.prop_gravestone),
            raw(R.drawable.prop_bones), raw(R.drawable.prop_wall), raw(R.drawable.prop_torch),
        )
        trees = arrayOf(
            raw(R.drawable.prop_tree_pine), raw(R.drawable.prop_tree_fir), raw(R.drawable.prop_tree_oak),
            raw(R.drawable.prop_tree_birch), raw(R.drawable.prop_tree_dead),
        )
        decals = arrayOf(
            null, raw(R.drawable.prop_decal_tuft), raw(R.drawable.prop_decal_flower_white),
            raw(R.drawable.prop_decal_flower_blue), raw(R.drawable.prop_decal_mushroom),
        )
        // Piksel art olduğu gibi yüklenir; çizerken tam sayı katıyla, yumuşatmadan büyütülür
        heroIdle = raw(R.drawable.hero_idle)
        menuBg = raw(R.drawable.menu_bg)
        heroWalk = raw(R.drawable.hero_walk)
        heroAttack = raw(R.drawable.hero_attack)
        heroDeath = raw(R.drawable.hero_death)
        heroHurt = raw(R.drawable.hero_hurt)
        uiWindow = raw(R.drawable.ui_window); uiBtn1 = raw(R.drawable.ui_btn1); uiBtn2 = raw(R.drawable.ui_btn2)
        uiSlot = raw(R.drawable.ui_slot); uiClose = raw(R.drawable.ui_close); uiAvatar = raw(R.drawable.ui_avatar)
        uiBar1 = raw(R.drawable.ui_bar1); uiBar2 = raw(R.drawable.ui_bar2); uiKnob = raw(R.drawable.ui_knob)
        uiToggle = raw(R.drawable.ui_toggle); uiDot = raw(R.drawable.ui_dot)
        uiRing = raw(R.drawable.ui_ring); uiTitle = raw(R.drawable.ui_title)
        upIcons = arrayOf(raw(R.drawable.up_0), raw(R.drawable.up_1), raw(R.drawable.up_2), raw(R.drawable.up_3))
        enemyIdle = arrayOf(null, null, null, raw(R.drawable.archer_idle), raw(R.drawable.mage_idle), null, null, null, null)
        enemyHurt = arrayOf(null, null, null, null, null, raw(R.drawable.boss_hurt), null, null, raw(R.drawable.giant_hurt))
        spark = raw(R.drawable.px_spark)
        skull = raw(R.drawable.px_skull)
        enemyWalk = arrayOf(
            raw(R.drawable.skeleton_walk), raw(R.drawable.ghoul_walk), raw(R.drawable.wraith_walk),
            raw(R.drawable.archer_walk), raw(R.drawable.mage_walk), raw(R.drawable.boss_walk),
            // Yarasanın atlası yok: kanat çırpma şeridi (drawStrip ile çizilir)
            raw(R.drawable.px_bat), raw(R.drawable.wolf_walk), raw(R.drawable.giant_walk),
        )
        enemyDeath = arrayOf(
            raw(R.drawable.skeleton_death), raw(R.drawable.ghoul_death), raw(R.drawable.wraith_death),
            raw(R.drawable.archer_death), raw(R.drawable.mage_death), raw(R.drawable.boss_death),
            null, raw(R.drawable.wolf_death), raw(R.drawable.giant_death),
        )
        enemyAttack = arrayOf(raw(R.drawable.skeleton_attack), raw(R.drawable.ghoul_attack), raw(R.drawable.wraith_attack), raw(R.drawable.archer_attack), raw(R.drawable.mage_attack), raw(R.drawable.boss_attack),
            null, raw(R.drawable.wolf_attack), raw(R.drawable.giant_attack))
        soul = raw(R.drawable.px_soul)
        coin = raw(R.drawable.px_coin)
        coinSmall = raw(R.drawable.px_coin_small)
        hud = raw(R.drawable.px_hud)
        skillIcons = arrayOf(raw(R.drawable.skill_0), raw(R.drawable.skill_1), raw(R.drawable.skill_2), raw(R.drawable.skill_3), raw(R.drawable.skill_4))
        potion = raw(R.drawable.px_potion)
        crow = raw(R.drawable.px_crow)
        deer = raw(R.drawable.px_deer)
        spear = raw(R.drawable.px_spear)
        shotArrow = raw(R.drawable.prop_shot_arrow)
        shotBolt = raw(R.drawable.prop_shot_bolt)
    }

    // Piksel yazı tipi (Jersey 15): tek kalınlık; rakamları net okunur. Üç ad da aynı yazı tipini gösterir.
    private val pxBold: Typeface = Typeface.createFromAsset(context.assets, "jersey15.ttf")
    private val pxMed: Typeface = pxBold
    private val pxReg: Typeface = pxBold

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    /** Piksel tarzı arayüz kutuları için: kenar yumuşatma yok. */
    private val flat = Paint()
    /** Yıldırım çizgileri için: kenar yumuşatma yok, köşeli uç. */
    private val bolt = Paint().apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.SQUARE }
    private val arcPts = FloatArray((ARC_MAX + 2) * 4)
    private val forkPts = FloatArray(12)
    /** Yıldırım çarpan canavar kısa süre mavi-beyaz parlar. */
    private val poisonTint = PorterDuffColorFilter(0x705FA82E, PorterDuff.Mode.SRC_ATOP)
    /** Zehir birikintisinin çizildiği sanat pikseli çözünürlüğündeki tuval (her karede bir kez çizilir, hepsi onu kullanır). */
    private val pudBmp: Bitmap = Bitmap.createBitmap(PUD_W, PUD_H, Bitmap.Config.ARGB_8888)
    private val pudCanvas = Canvas(pudBmp)
    private val burnTint = PorterDuffColorFilter(0x66FF6A14.toInt(), PorterDuff.Mode.SRC_ATOP)
    private val slowTint = PorterDuffColorFilter(0x709A1420.toInt(), PorterDuff.Mode.SRC_ATOP)
    private val shockTint = PorterDuffColorFilter(0xB0CDE9FF.toInt(), PorterDuff.Mode.SRC_ATOP)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    /** Piksel art için: yumuşatma yok (yeni Android sürümlerinde Paint varsayılan olarak yumuşatır; açıkça kapatılır). */
    private val pixel = Paint().apply { isFilterBitmap = false; isAntiAlias = false; isDither = false }
    /** Ana menünün sol tarafını kesintisiz karartan geçiş. */
    private val menuShade = Paint()
    private var menuShadeW = 0f
    private val hurtTint = PorterDuffColorFilter(0x99E0483A.toInt(), PorterDuff.Mode.SRC_ATOP)
    private val src = Rect()
    private val dstPx = Rect()
    private val rect = RectF()
    private val dst = RectF()
    private val knobClip = Path()

    private val pauseBtn = RectF()
    private val btnResume = RectF()
    private val btnPlay = RectF()
    private val btnUpgrades = RectF()
    private val btnMenuSettings = RectF()
    private val btnToMenu = RectF()
    private val btnSettings = RectF()
    private val btnClose = RectF()
    private val rowFps = RectF()
    private val rowMusic = RectF()
    private val volBar = RectF()
    private val btnUpdate = RectF()
    private val btnAgain = RectF()

    // ---------------------------------------------------------------- hikâye (izlenen film)
    /** Filmde kalınan sahne (yarıda bırakılırsa buradan sürer); bitince sıfırlanır. */
    private var storyAt = prefs.getInt("storyAt", 0)
    // İzlenen sahne: sıradaki resim ve satır, satırın açılan harf sayısı, bekleme, çıkış
    private val slides = Story.film
    private var slideI = 0
    private var lineI = 0
    private var lineChars = 0f
    private var lineHold = 0f
    private var slideAge = 0f
    private var slideLeave = -1f
    private val sceneBmp = HashMap<Int, Bitmap>()
    private val btnStory = RectF()
    private val btnStoryGo = RectF()
    private val btnStoryNew = RectF()
    private val btnStoryClose = RectF()
    private val btnSkip = RectF()

    private val cards = Array(3) { RectF() }

    // Derinlik sırası: kahraman, canavarlar ve süsler y'ye göre sıralanıp çizilir (aşağıdaki öndedir)
    private val drawKey = FloatArray(World.MAX_ENEMIES + MAX_PROPS + World.MAX_CRITTERS + 1)
    private val drawId = IntArray(World.MAX_ENEMIES + MAX_PROPS + World.MAX_CRITTERS + 1)
    private val propX = FloatArray(MAX_PROPS)
    private val propY = FloatArray(MAX_PROPS)
    /** Süs kodu; ağaçlar için TREE_KIND + ağaç türü. */
    private val propKind = IntArray(MAX_PROPS)
    /** Görünen zemin karolarının köşe kodları (bir karede iki kez hesaplanmasın). */
    private var groundCodes = IntArray(0)
    /** Rüzgâr için durmadan akan süre (oyun duraklayınca durur). */
    private var windTime = 0f

    fun resume() {
        running = true
        music.release()
        ambient.release()
        lastNanos = 0L
        invalidate()
    }

    /** Etkinlik kapanırken çalıcılar bırakılır. */
    fun close() { music.close(); ambient.close(); sfx.close() }

    fun pause() {
        running = false
        music.hold()
        ambient.hold()
        sfx.hold()
        releaseStick()
        // Uygulamadan çıkılınca oyun duraklar
        if (screen == Screen.GAME) screen = Screen.PAUSE
    }

    /** Geri tuşu: ayarlar -> duraklatma -> oyun; oyundayken duraklatır. */
    fun onBack(): Boolean {
        screen = when (screen) {
            // Ana menüde geri tuşu uygulamadan çıkar
            Screen.MENU -> return false
            Screen.UPGRADES -> Screen.MENU
            Screen.GAME -> Screen.PAUSE
            Screen.PAUSE -> Screen.GAME
            Screen.SETTINGS -> settingsFrom
            Screen.OVER -> Screen.OVER
            // Yetenek seçmeden çıkılmaz
            Screen.LEVELUP -> Screen.LEVELUP
            Screen.STORY -> Screen.MENU
            Screen.SCENE -> { leaveScene(); return true }
        }
        releaseStick()
        return true
    }

    private fun releaseStick() {
        stickPointer = -1
        stick.up()
        world.moveX = 0f; world.moveY = 0f
    }

    /** Ana menü: menüye özel tablo (kamp ateşi başında sürgün); oyun arkada çalışmaz. */
    private fun openMenu() {
        bank()
        world = World()
        world.viewW = wvW; world.viewH = wvH
        recordText = if (bestTime < 0) "Henüz oynanmadı" else "${clock(bestTime)}  ·  $bestKills öldürme"
        screen = Screen.MENU
    }

    /** Bu oyunda toplanan sikkeleri kalıcı cüzdana ekler (oyun bitince ya da oyundan menüye dönülünce; bir kez). */
    private fun bank() {
        if (banked) return
        banked = true
        if (world.coins <= 0) return
        wallet += world.coins
        prefs.edit().putInt("wallet", wallet).apply()
    }

    /** Sikke yetiyorsa yükseltmenin bir sonraki kademesini alır. */
    private fun buy(k: Int) {
        val lv = upLevel[k]
        if (lv >= World.UP_MAX) return
        val cost = World.UP_COST[lv]
        if (wallet < cost) { denyT = 1f; sfx.play(Sfx.DENY); return }
        buyT = 1f
        sfx.play(Sfx.BUY)
        wallet -= cost
        upLevel[k] = lv + 1
        prefs.edit().putInt("wallet", wallet).putInt("up$k", upLevel[k]).apply()
    }

    /** Oyun bitince rekoru saklar (en uzun süre; o oyundaki öldürme sayısıyla birlikte). */
    private fun saveRecord() {
        val sec = world.time.toInt()
        if (sec <= bestTime) return
        bestTime = sec; bestKills = world.kills
        prefs.edit().putInt("bestTime", bestTime).putInt("bestKills", bestKills).apply()
    }

    private fun newGame() {
        world = World()
        world.viewW = wvW; world.viewH = wvH
        world.upgrade(upLevel[World.UP_HP], upLevel[World.UP_ARMOR], upLevel[World.UP_SPEED], upLevel[World.UP_ATTACK])
        banked = false
        hpShown = -1; secShown = -1; killsShown = -1; coinsShown = -1; levelShown = -1
        hpGhost = 1f; xpShown = 0f; coinBump = 0f; killBump = 0f; pickJ = -1
        screen = Screen.GAME
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w == 0 || h == 0) return
        // Bir sanat pikseli ekranda kaç piksel: ekranda yaklaşık 480 sanat pikseli yükseklik görünsün
        val nk = maxOf(2, Math.round(h / 480f))
        val reload = nk != k || us != h / UI_H
        k = nk
        ws = k / 2f
        us = h / UI_H
        viewW = w / us
        viewPxW = w; viewPxH = h
        wvW = w / ws; wvH = h / ws
        world.viewW = wvW; world.viewH = wvH
        if (reload) loadSprites()
        // İlk açılışta ana menü kurulur (ekran boyutu belli olunca)
        if (screen == Screen.MENU) openMenu()
        placeStick()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        // Kamera deliği/çentik tarafında arayüzü içeri al
        val c = insets.displayCutout
        insetL = (c?.safeInsetLeft ?: 0).toFloat()
        insetR = (c?.safeInsetRight ?: 0).toFloat()
        if (us > 0f) placeStick()
        return super.onApplyWindowInsets(insets)
    }

    private val padL get() = insetL / us + 64f
    private val padR get() = insetR / us + 64f

    /** Joystick'in yeri sabittir: tasarımdaki gibi sol altta. */
    private fun placeStick() = stick.setCenter(padL + 32f + STICK_BASE, UI_H - 88f - STICK_BASE)

    // ---------------------------------------------------------------- dokunma

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (us == 0f) return true
        val i = e.actionIndex
        // Dokunma konumları arayüz birimine çevrilir (çizimle aynı birim)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = e.getX(i) / us
                val y = e.getY(i) / us
                val onMusic = x >= volBar.left - 40f && x <= volBar.right + 40f && y >= volBar.top - 50f && y <= volBar.bottom + 50f
                val onSfx = x >= sfxBar.left - 40f && x <= sfxBar.right + 40f && y >= sfxBar.top - 50f && y <= sfxBar.bottom + 50f
                if (screen == Screen.SETTINGS && volPointer == -1 && (onMusic || onSfx)) {
                    volWhich = if (onSfx) 1 else 0
                    // Kaydırıcı tutuldu: parmak kalkana kadar düzeyi o yönetir (ses anında değişir, kalkınca saklanır)
                    volPointer = e.getPointerId(i)
                    setVolume(volAt(x), save = false)
                    return true
                }
                if (screen != Screen.GAME) {
                    // Pencerelerde düğme basılınca çöker, parmak kalkınca çalışır
                    if (pressId == -1) {
                        pressId = e.getPointerId(i); pressHeld = true; pressScreen = screen
                        pressX = x; pressY = y; curX = x; curY = y
                    }
                    return true
                }
                if (pauseBtn.contains(x, y)) { sfx.play(Sfx.CLICK); screen = Screen.PAUSE; releaseStick(); return true }
                // Joystick'e ya da yakın çevresine basılınca tutulur
                if (stickPointer == -1 && hypot(x - stick.centerX, y - stick.centerY) < STICK_BASE * STICK_REACH) {
                    stickPointer = e.getPointerId(i)
                    stick.touch(x, y)
                    world.moveX = stick.x; world.moveY = stick.y
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val vi = e.findPointerIndex(volPointer)
                if (volPointer != -1 && vi >= 0) setVolume(volAt(e.getX(vi) / us), save = false)
                val pi = e.findPointerIndex(pressId)
                if (pressId != -1 && pi >= 0) { curX = e.getX(pi) / us; curY = e.getY(pi) / us }
                val idx = e.findPointerIndex(stickPointer)
                if (stickPointer != -1 && idx >= 0) {
                    stick.touch(e.getX(idx) / us, e.getY(idx) / us)
                    world.moveX = stick.x; world.moveY = stick.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (e.getPointerId(i) == stickPointer) releaseStick()
                if (e.getPointerId(i) == volPointer) { volPointer = -1; setVolume(if (volWhich == 1) sfxVol else musicVol, save = true) }
                if (e.getPointerId(i) == pressId) {
                    pressId = -1; pressHeld = false
                    curX = e.getX(i) / us; curY = e.getY(i) / us
                    // Ekran arada değişmediyse ve parmak bastığı düğmenin üstünde kalktıysa düğme çalışır
                    if (screen == pressScreen) menuTap()
                }
            }
            MotionEvent.ACTION_CANCEL -> { pressId = -1; pressHeld = false; curX = -1e9f; releaseStick(); if (volPointer != -1) { volPointer = -1; setVolume(if (volWhich == 1) sfxVol else musicVol, save = true) } }
        }
        return true
    }

    /** Müzik düzeyini ayarlar ve saklar; düzey değişince müzik de açılır (kısık düzeyde kapalı kalmasın). */
    private fun setVolume(v: Int, save: Boolean) {
        if (volWhich == 1) {
            // Efekt düzeyi: parmak kalkınca bir örnek ses çalar ki düzey duyulsun
            sfxVol = v.coerceIn(0, 100)
            sfx.volume = sfxVol / 100f
            if (save) { prefs.edit().putInt("sfxPct", sfxVol).apply(); sfx.play(Sfx.CLICK) }
            return
        }
        musicVol = v.coerceIn(0, 100)
        musicOn = musicVol > 0
        if (save) prefs.edit().putInt("musicPct", musicVol).putBoolean("music", musicOn).apply()
    }

    /** Kaydırıcıda [x] konumunun (arayüz birimi) karşılığı olan düzey. */
    private fun volAt(x: Float): Int = Math.round((x - volBar.left) / volBar.width() * 100f)

    private fun menuTap() {
        when (screen) {
            Screen.UPGRADES -> {
                if (hit(btnClose)) screen = Screen.MENU
                else if (hit(upBuy[0])) buy(upSel)
                else for (k in 0 until World.UP_COUNT) {
                    // Yuvaya (ve altındaki ada) dokununca seçilir
                    val s0 = upCards[k]
                    rect.set(s0.left - 20f, s0.top - 20f, s0.right + 20f, s0.bottom + 70f)
                    if (hit(rect)) upSel = k
                }
            }
            Screen.STORY -> when {
                hit(btnStoryClose) -> screen = Screen.MENU
                hit(btnStoryGo) -> playFilm(storyAt)
                hit(btnStoryNew) -> playFilm(0)
            }
            Screen.SCENE -> if (hit(btnSkip)) leaveScene() else nextLine()
            Screen.MENU -> when {
                hit(btnPlay) -> newGame()
                // Yarıda kalan film varsa önce sorulur: devam mı, baştan mı
                hit(btnStory) -> if (storyAt > 0) screen = Screen.STORY else playFilm(0)
                hit(btnUpgrades) -> screen = Screen.UPGRADES
                hit(btnMenuSettings) -> { settingsFrom = Screen.MENU; screen = Screen.SETTINGS }
            }
            Screen.PAUSE -> when {
                hit(btnResume) -> screen = Screen.GAME
                hit(btnSettings) -> { settingsFrom = Screen.PAUSE; screen = Screen.SETTINGS }
                hit(btnToMenu) -> openMenu()
            }
            Screen.OVER -> if (hit(btnAgain)) newGame() else if (hit(btnToMenu)) openMenu()
            // Kartlar yerine oturmadan ve bir seçim sürerken dokunma sayılmaz; seçilen kart parlar, sonra yetenek alınır
            Screen.LEVELUP -> if (pickJ == -1 && offerAge >= CARDS_READY) for (j in 0 until world.offerCount) if (hit(cards[j])) {
                pickJ = j; pickT = 0f
                sfx.play(Sfx.CARD)
                break
            }
            Screen.SETTINGS -> when {
                hit(btnClose) -> screen = settingsFrom
                hit(rowFps) -> {
                    showFps = !showFps
                    prefs.edit().putBoolean("fps", showFps).apply()
                }
                hit(rowMusic) -> {
                    musicOn = !musicOn
                    prefs.edit().putBoolean("music", musicOn).apply()
                }
                hit(btnUpdate) -> when (Updater.state) {
                    is UpdateState.Available -> Updater.install(context)
                    is UpdateState.Downloading, is UpdateState.Installing, is UpdateState.Checking -> {}
                    else -> Updater.check(force = true)
                }
            }
            Screen.GAME -> {}
        }
    }

    private fun playFilm(from: Int) {
        slideI = from.coerceIn(0, slides.size - 1); lineI = 0; lineChars = 0f; lineHold = 0f; slideAge = 0f; slideLeave = -1f
        screen = Screen.SCENE
    }

    /** Filmden çıkış (yarıda): kalınan sahne saklanır. */
    private fun leaveScene() {
        storyAt = slideI
        prefs.edit().putInt("storyAt", storyAt).apply()
        sceneBmp.clear()
        screen = Screen.MENU
    }

    /** Film bitti: baştan izlenmek üzere sıfırlanır. */
    private fun endScene() {
        storyAt = 0
        prefs.edit().putInt("storyAt", 0).apply()
        sceneBmp.clear()
        screen = Screen.MENU
    }

    /** Dokunma: satır yazılırken tamamlar, yazılmışsa sıradaki satıra (ya da resme) geçer. */
    private fun nextLine() {
        if (slideLeave >= 0f) return
        val sl = slides[slideI]
        if (sl.lines.isEmpty()) { slideLeave = 0f; return }
        val full = sl.lines[lineI].length.toFloat()
        if (lineChars < full) { lineChars = full; lineHold = 0f; return }
        if (lineI + 1 < sl.lines.size) { lineI++; lineChars = 0f; lineHold = 0f } else slideLeave = 0f
    }

    /** Sahnenin saati: harfler açılır, satır bitince bekler, resim bitince kararıp sıradakine geçer. */
    private fun stepScene(dt: Float) {
        slideAge += dt
        if (slideLeave >= 0f) {
            slideLeave += dt
            if (slideLeave >= SCENE_FADE) {
                if (slideI + 1 < slides.size) { slideI++; lineI = 0; lineChars = 0f; lineHold = 0f; slideAge = 0f; slideLeave = -1f }
                else endScene()
            }
            return
        }
        if (slideAge < SCENE_FADE) return
        val sl = slides[slideI]
        // Yazısız sahne (perde başlığı): bir süre durur, geçer
        if (sl.lines.isEmpty()) { if (slideAge >= CARD_TIME) slideLeave = 0f; return }
        val full = sl.lines[lineI].length.toFloat()
        if (lineChars < full) { lineChars = minOf(full, lineChars + dt * SCENE_CPS); return }
        lineHold += dt
        if (lineHold >= SCENE_HOLD + full * 0.03f) {
            if (lineI + 1 < sl.lines.size) { lineI++; lineChars = 0f; lineHold = 0f } else slideLeave = 0f
        }
    }

    /** Parmak bu düğmeye basıp yine bu düğmenin üstünde mi kalktı? */
    private fun hit(r: RectF): Boolean {
        val ok = r.contains(pressX, pressY) && r.contains(curX, curY)
        // Yükseltme düğmesinin ve kartların kendi sesi var
        if (ok && r !== upBuy[0] && screen != Screen.LEVELUP) sfx.play(Sfx.CLICK)
        return ok
    }

    /** Düğmenin basılma miktarı (0..1): basılıyken çöker, bırakınca yumuşakça geri gelir. */
    private fun pressOf(r: RectF): Float =
        if (screen == pressScreen && r.contains(pressX, pressY) && (!pressHeld || r.contains(curX, curY))) pressT else 0f

    /** [draw] ile çizilen düğmeyi basılma miktarına göre küçültüp aşağı iter ve koyulaştırır. */
    private inline fun pressable(c: Canvas, r: RectF, draw: () -> Unit) {
        val p = pressOf(r)
        if (p < 0.02f) { draw(); return }
        c.save()
        val sc = 1f - 0.05f * p
        c.translate(0f, 5f * p)
        c.scale(sc, sc, r.centerX(), r.centerY())
        if (p > 0.35f) uiTint = pressTint
        draw()
        uiTint = null
        c.restore()
    }

    /** Yavaşlayarak duran geçiş (0..1). */
    private fun ease(t: Float): Float { val u = 1f - t.coerceIn(0f, 1f); return 1f - u * u * u }

    /** Hedefi biraz aşıp geri oturan geçiş (0..1): pencereler ve kartlar bununla "yerine oturur". */
    private fun back(t: Float): Float { val u = t.coerceIn(0f, 1f) - 1f; return 1f + 2.70158f * u * u * u + 1.70158f * u * u }

    /** Sırayla gelen parçalar: [order] sırasındaki parça gecikmeyle belirir ve (dx, dy) kadar öteden kayarak gelir. */
    private inline fun slideIn(c: Canvas, order: Int, dx: Float, dy: Float, draw: () -> Unit) {
        val t = (screenAge - order * 0.06f) / 0.34f
        if (t >= 1f) { draw(); return }
        if (t <= 0f) return
        val e = ease(t)
        c.saveLayerAlpha(0f, 0f, viewW, UI_H, (255 * minOf(1f, t * 1.8f)).toInt())
        c.translate(dx * (1f - e), dy * (1f - e))
        draw()
        c.restore()
    }

    // ---------------------------------------------------------------- kare

    override fun onDraw(c: Canvas) {
        if (us == 0f) return
        val now = System.nanoTime()
        val dt = if (lastNanos == 0L) 0f else (now - lastNanos) / 1e9f
        lastNanos = now
        frameDt = 0f
        if (screen == Screen.GAME) {
            frameDt = dt.coerceAtMost(World.MAX_DT)
            windTime += dt.coerceAtMost(World.MAX_DT)
            world.update(dt)
            if (world.over) { saveRecord(); bank(); screen = Screen.OVER; releaseStick() }
            else if (world.pendingChoices > 0) { screen = Screen.LEVELUP; releaseStick() }
        }

        // Arayüz saati ve geçişler
        val udt = if (uiStep > 0f) uiStep else dt.coerceAtMost(0.05f)
        uiDt = udt
        uiTime += udt
        if (screen == Screen.LEVELUP && pickJ >= 0) {
            pickT += udt
            if (pickT >= PICK_TIME) {
                world.pick(pickJ)
                pickJ = -1
                // Bir kerede birden çok seviye atlandıysa yeni kartlar baştan gelir
                if (world.pendingChoices == 0) screen = Screen.GAME else offerAge = 0f
            }
        }
        if (screen != shownScreen) {
            when (screen) {
                Screen.PAUSE, Screen.SETTINGS, Screen.UPGRADES, Screen.STORY -> sfx.play(Sfx.WINDOW)
                Screen.OVER -> sfx.play(Sfx.OVER)
                else -> {}
            }
            shownScreen = screen; screenAge = 0f
            if (screen == Screen.LEVELUP) { offerAge = 0f; pickJ = -1 }
        } else { screenAge += udt; offerAge += udt }
        pressT = if (pressHeld) minOf(1f, pressT + udt * 16f) else maxOf(0f, pressT - udt * 7f)
        coinBump = maxOf(0f, coinBump - udt * 4f); killBump = maxOf(0f, killBump - udt * 4f)
        buyT = maxOf(0f, buyT - udt * 2.2f); denyT = maxOf(0f, denyT - udt * 2.6f)
        stickT += ((if (stickPointer != -1) 1f else 0f) - stickT) * minOf(1f, udt * 16f)
        val kf = if (showFps) 1f else 0f; val km = if (musicOn) 1f else 0f
        knobFps = if (knobFps < 0f) kf else knobFps + (kf - knobFps) * minOf(1f, udt * 16f)
        knobMusic = if (knobMusic < 0f) km else knobMusic + (km - knobMusic) * minOf(1f, udt * 16f)

        if (screen == Screen.SCENE) stepScene(udt)
        val inScene = screen == Screen.SCENE
        val inMenu = screen == Screen.MENU || screen == Screen.UPGRADES || screen == Screen.STORY || (screen == Screen.SETTINGS && settingsFrom == Screen.MENU)
        // Müzik: menüde menü parçası; oyunda oyun parçası, pencere açıkken (duraklatma, oyun bitti) kısılır
        val vol = if (musicOn) musicVol / 100f else 0f
        if (inScene) music.story(slides[slideI].music, MUSIC_STORY * vol)
        else if (inMenu) music.aim(MUSIC_MENU * vol, 0f)
        else music.aim(0f, vol * (if (screen == Screen.GAME || screen == Screen.LEVELUP) MUSIC_GAME else MUSIC_GAME * MUSIC_DUCK))
        music.update(dt.coerceAtMost(0.1f))
        // Ortam: menüde kamp ateşi; oyunda rüzgâr (pencere açıkken de sürer). Dünyanın sesli olayları her kare çalınır.
        val sv = sfxVol / 100f
        if (inScene) ambient.aim(0f, 0f) else if (inMenu) ambient.aim(AMBIENT_MENU * sv, 0f) else ambient.aim(0f, AMBIENT_GAME * sv)
        ambient.update(dt.coerceAtMost(0.1f))
        sfx.drain(world)
        // Menü tablosunun hareketi (ateş, kıvılcım, sis) bu saatle akar
        if (inMenu) windTime += dt.coerceAtMost(World.MAX_DT)

        fpsFrames++; fpsTime += dt
        if (fpsTime >= 0.5f) {
            val f = Math.round(fpsFrames / fpsTime)
            if (f != fpsShown) { fpsShown = f; fpsText = "$f FPS" }
            fpsFrames = 0; fpsTime = 0f
        }

        // Kamera tam ekran pikseline oturtulur: piksel art kayarken titremez
        left = Math.round((world.camX - wvW / 2f) * ws) / ws
        top = Math.round((world.camY - wvH / 2f) * ws) / ws

        // Dünya
        if (inScene) c.drawColor(0xFF000000.toInt()) else if (inMenu) drawMenuScene(c) else {
            drawGround(c)
            c.save()
            c.scale(ws, ws)
            drawAura(c)
            drawPuddles(c)
            drawWaves(c)
            drawFallen(c)
            drawSorted(c)
            drawEffects(c)
            c.restore()
        }

        // Arayüz
        c.save()
        c.scale(us, us)
        // Pencere açıkken oyun arayüzü gizlenir (tasarımdaki gibi)
        if (screen == Screen.GAME) drawHud(c)
        if (screen != Screen.GAME && screen != Screen.MENU && screen != Screen.SCENE) {
            // Pencerenin arkası yumuşakça kararır
            val over = screen == Screen.OVER
            val dimC = if (over) DIM_OVER else DIM
            flat.color = dimC
            flat.alpha = ((dimC ushr 24) * ease(screenAge / (if (over) 0.5f else 0.2f))).toInt()
            c.drawRect(0f, 0f, viewW, UI_H, flat)
            flat.alpha = 255
        }
        // Pencere küçükten büyüyerek, hafifçe aşıp yerine oturarak açılır (oyun bitti penceresi daha ağır iner)
        val openT = screenAge / (if (screen == Screen.OVER) 0.42f else 0.24f)
        val opening = openT < 1f && (screen == Screen.PAUSE || screen == Screen.SETTINGS || screen == Screen.OVER || screen == Screen.UPGRADES ||
            screen == Screen.STORY)
        if (opening) {
            c.saveLayerAlpha(0f, 0f, viewW, UI_H, (255 * minOf(1f, openT * 2.4f)).toInt())
            val sc = 0.9f + 0.1f * back(openT)
            c.scale(sc, sc, viewW / 2f, UI_H / 2f)
            if (screen == Screen.OVER) c.translate(0f, -60f * (1f - ease(openT)))
        }
        when (screen) {
            Screen.PAUSE -> drawPause(c)
            Screen.SETTINGS -> drawSettings(c)
            Screen.OVER -> drawOver(c)
            Screen.LEVELUP -> drawLevelUp(c)
            Screen.MENU -> drawMenu(c)
            Screen.UPGRADES -> drawUpgrades(c)
            Screen.STORY -> drawStoryAsk(c)
            Screen.SCENE -> drawScene(c)
            Screen.GAME -> {}
        }
        if (opening) c.restore()
        c.restore()

        if (running) postInvalidateOnAnimation()
    }

    /** Ekranın sol üst köşesinin dünyadaki yeri (her karede hesaplanır). */
    private var left = 0f
    private var top = 0f

    /**
     * Zemin: çimen ve toprak yol karoları (piksel art, tam [k] katıyla), üstünde rüzgârda sallanan küçük bitkiler.
     * Her karo dört köşesinin çimen/toprak oluşuna göre atlastan seçilir; kamera piksele oturduğu için karolar tam biter.
     */
    private fun drawGround(c: Canvas) {
        val t = Terrain.GROUND
        val size = GROUND_PX * k
        val ix0 = floor(left / t).toInt()
        val iy0 = floor(top / t).toInt()
        val ix1 = floor((left + wvW) / t).toInt()
        val iy1 = floor((top + wvH) / t).toInt()
        val cols = ix1 - ix0 + 1
        val need = cols * (iy1 - iy0 + 1)
        if (groundCodes.size < need) groundCodes = IntArray(need)
        val ox = Math.round(left * ws)
        val oy = Math.round(top * ws)
        pixel.colorFilter = null
        pixel.alpha = 255
        for (iy in iy0..iy1) {
            val y = iy * size - oy
            for (ix in ix0..ix1) {
                val code = Terrain.groundCode(ix, iy)
                groundCodes[(iy - iy0) * cols + ix - ix0] = code
                val tile = Terrain.groundTile(ix, iy, code)
                val x = ix * size - ox
                src.set(tile * GROUND_PX, 0, (tile + 1) * GROUND_PX, GROUND_PX)
                dstPx.set(x, y, x + size, y + size)
                c.drawBitmap(ground, src, dstPx, pixel)
            }
        }
        // Küçük bitkiler karoların üstüne, hepsi bittikten sonra (komşu karo üstünü örtmesin)
        for (iy in iy0..iy1) for (ix in ix0..ix1) {
            val kind = Terrain.decal(ix, iy, groundCodes[(iy - iy0) * cols + ix - ix0])
            if (kind == 0) continue
            val wx = Terrain.decalX(ix, iy); val wy = Terrain.decalY(ix, iy)
            drawWind(c, decals[kind]!!, if (kind == Terrain.MUSHROOM) 1 else WIND_FRAMES, Math.round((wx - left) * ws), Math.round((wy - top) * ws), wx, wy)
        }
    }

    /**
     * Aura: kahramanın çevresinde girdap gibi dönen kan sisi. Sis kolları dış kenardan içeri doğru sarılarak akar;
     * dışta koyu ve geniş, içe yaklaştıkça parlak ve dar. Her şey zamandan hesaplanır (hazır kare yok), bu yüzden ekranın
     * kare hızında kesintisiz döner. Önce sanat pikseli çözünürlüğünde küçük bir tuvale çizilir, sonra tam [k] katı
     * büyütülür: kenarları oyunun geri kalanı gibi pikseldir.
     */
    private fun drawAura(c: Canvas) {
        val w = world
        val h = w.hero
        val r = w.auraRadius()
        if (r <= 0f || h.dead) return
        val t = windTime
        val half = AURA_ART / 2f
        // Yarıçap, sanat pikseli (2 dünya birimi = 1 sanat pikseli)
        val ra = (r / 2f).coerceAtMost(half - 4f)
        // Nihai hâlde sis yoğunlaşır: bir kol daha
        val arms = if (w.power[World.AURA] == World.MAX_POWER) AURA_ARMS + 2 else AURA_ARMS
        auraBmp.eraseColor(0)
        val a = auraCanvas
        a.save()
        a.translate(half, half)
        a.scale(1f, AURA_SQUASH)
        // Zemin: halenin altı hafifçe kararır, kenarı biraz daha koyu
        flat.color = AURA_DARK; flat.alpha = 34
        a.drawCircle(0f, 0f, ra, flat)
        flat.alpha = 26
        a.drawCircle(0f, 0f, ra * 0.72f, flat)
        // Sis kolları: üç geçiş (koyu geniş, kan kırmızısı, parlak öz)
        for (pass in 0..2) {
            for (arm in 0 until arms) {
                for (j in 0 until AURA_PUFFS) {
                    val rnd = Terrain.rand(arm, j, 91)
                    // 0 = dış kenar, 1 = merkeze yakın; zamanla içeri akar
                    val f = (j / AURA_PUFFS.toFloat() + t * AURA_FLOW + arm * 0.19f) % 1f
                    val bell = sin(f * 3.1416f)
                    val rad = ra * (1f - 0.7f * f) * (0.94f + 0.08f * rnd)
                    val ang = arm * (6.2832f / arms) + t * AURA_SPIN + f * AURA_TWIST + sin(t * 1.3f + j) * 0.08f
                    val px = cos(ang) * rad; val py = sin(ang) * rad
                    val size = ra * (0.08f + 0.1f * bell) * (0.75f + 0.5f * rnd)
                    when (pass) {
                        0 -> { flat.color = AURA_DARK; flat.alpha = (bell * 46f).toInt(); a.drawCircle(px, py, size * 1.6f, flat) }
                        1 -> { flat.color = AURA_RED; flat.alpha = (bell * 38f).toInt(); a.drawCircle(px, py, size * 0.9f, flat) }
                        else -> if (rnd > 0.5f) {
                            // Sisin içinde kolla birlikte sürüklenen tek piksellik közler
                            flat.color = AURA_HOT; flat.alpha = (bell * (120f + 100f * Terrain.rand(j, (t * 8f).toInt() + arm, 95))).toInt()
                            val qx = Math.round(px + (rnd - 0.75f) * size * 3f).toFloat(); val qy = Math.round(py + (Terrain.rand(arm, j, 97) - 0.5f) * size * 2f).toFloat()
                            a.drawRect(qx, qy, qx + 1f, qy + 1f, flat)
                        }
                    }
                }
            }
        }
        // Kenar: ters yöne dönen seyrek közler, auranın nereye kadar uzandığını gösterir
        for (j in 0 until AURA_EMBERS) {
            val ang = j * (6.2832f / AURA_EMBERS) - t * 0.35f
            val tw = Terrain.rand(j, (t * 6f).toInt(), 93)
            flat.color = if (j % 3 == 0) AURA_HOT else AURA_RED
            flat.alpha = 90 + (tw * 130f).toInt()
            val rad = ra * (0.985f + 0.02f * sin(t * 2f + j))
            val ex = Math.round(cos(ang) * rad).toFloat(); val ey = Math.round(sin(ang) * rad).toFloat()
            a.drawRect(ex, ey, ex + 1f, ey + 1f, flat)
        }
        a.restore()
        flat.alpha = 255
        // Sanat pikselleri ekran piksellerine tam otursun
        val x = Math.round((h.x - left) * ws / k) * k.toFloat(); val y = Math.round((h.y - top) * ws / k) * k.toFloat()
        pixel.colorFilter = null; pixel.alpha = 255
        dst.set(x - half * k, y - half * k, x + half * k, y + half * k)
        c.save(); c.scale(1f / ws, 1f / ws)
        c.drawBitmap(auraBmp, null, dst, pixel)
        c.restore()
    }

    /**
     * Zehir birikintileri (yerde, herkesin altında): kenarları ağır ağır dalgalanan koyu yeşil bir leke, içinde açık yeşil
     * bir göz ve patlayan kabarcıklar. Belirirken büyür, biterken solar.
     */
    private fun drawPuddles(c: Canvas) {
        val w = world
        var any = false
        for (p in 0 until World.MAX_PUDDLES) if (w.pudAge[p] < World.PUDDLE_TIME) { any = true; break }
        if (!any) return
        val t = windTime
        pudBmp.eraseColor(0)
        val a = pudCanvas
        val cx = PUD_W / 2f; val cy = PUD_H / 2f
        val rx = World.PUDDLE_R / 2f; val ry = rx * 0.62f
        // Leke: çevresine dizili, soluk alıp veren öbekler
        for (pass in 0..1) {
            flat.color = if (pass == 0) POISON_DARK else POISON; flat.alpha = if (pass == 0) 190 else 150
            val sc = if (pass == 0) 1f else 0.62f
            a.drawOval(cx - rx * 0.7f * sc, cy - ry * 0.7f * sc, cx + rx * 0.7f * sc, cy + ry * 0.7f * sc, flat)
            for (j in 0 until 7) {
                val ang = j * (6.2832f / 7f) + 0.3f
                val wob = 0.82f + 0.18f * sin(t * 1.7f + j * 1.9f)
                val bx = cx + cos(ang) * rx * 0.55f * sc; val by = cy + sin(ang) * ry * 0.55f * sc
                val br = rx * 0.42f * wob * sc
                a.drawOval(bx - br, by - br * 0.62f, bx + br, by + br * 0.62f, flat)
            }
        }
        // Kabarcıklar: büyür, patlar
        for (j in 0 until 5) {
            val ph = (t * (0.7f + 0.13f * j) + j * 0.37f) % 1f
            val ang = Terrain.rand(j, (t * (0.7f + 0.13f * j) + j * 0.37f).toInt(), 121) * 6.2832f
            val rad = Terrain.rand(j, (t * (0.7f + 0.13f * j) + j * 0.37f).toInt(), 123) * rx * 0.6f
            val bx = Math.round(cx + cos(ang) * rad).toFloat(); val by = Math.round(cy + sin(ang) * rad * 0.62f).toFloat()
            if (ph < 0.8f) {
                flat.color = POISON_HOT; flat.alpha = 230
                val sz = if (ph < 0.4f) 1f else 2f
                a.drawRect(bx, by, bx + sz, by + sz, flat)
            } else {
                // Patlama: dört yana birer piksel
                flat.color = POISON_HOT; flat.alpha = 160
                a.drawRect(bx - 2f, by, bx - 1f, by + 1f, flat); a.drawRect(bx + 2f, by, bx + 3f, by + 1f, flat)
                a.drawRect(bx, by - 2f, bx + 1f, by - 1f, flat)
            }
        }
        flat.alpha = 255
        pixel.colorFilter = null
        c.save(); c.scale(1f / ws, 1f / ws)
        for (p in 0 until World.MAX_PUDDLES) {
            val age = w.pudAge[p]
            if (age >= World.PUDDLE_TIME) continue
            val x = w.pudX[p] - left; val y = w.pudY[p] - top
            if (x < -CULL || x > wvW + CULL || y < -CULL || y > wvH + CULL) continue
            val grow = if (age < 0.25f) 0.4f + 0.6f * age / 0.25f else 1f
            pixel.alpha = if (age > World.PUDDLE_TIME - 0.8f) ((World.PUDDLE_TIME - age) / 0.8f * 255f).toInt() else 255
            val px = Math.round(x * ws / k) * k.toFloat(); val py = Math.round(y * ws / k) * k.toFloat()
            dst.set(px - PUD_W / 2f * k * grow, py - PUD_H / 2f * k * grow, px + PUD_W / 2f * k * grow, py + PUD_H / 2f * k * grow)
            c.drawBitmap(pudBmp, null, dst, pixel)
        }
        c.restore()
        pixel.alpha = 255
    }

    /**
     * Vebanın havadaki kısmı (ekran pikseli): zehirli yaratıklardan yükselen kabarcıklar, zehirli ölenin saçtığı bulut
     * ve zehrin yeni kurbana süzülen izi. Hepsi zamandan hesaplanır.
     */
    private fun drawPlague(c: Canvas) {
        val w = world
        val kf = k.toFloat()
        c.save(); c.scale(1f / ws, 1f / ws)
        val carrier = w.power[World.POISON] == World.MAX_POWER
        // Zehirli yaratıkların üstünde yükselen kabarcıklar
        for (i in 0 until w.enemyCount) {
            if (w.epoison[i] <= 0f || w.edying[i] > 0f) continue
            val x = (w.ex[i] - left) * ws; val y = (w.ey[i] - top) * ws
            val r = World.TYPES[w.etype[i]].radius * ws
            for (j in 0 until 5) {
                val ph = (w.time * (0.9f + 0.1f * j) + j * 0.23f + i * 0.37f) % 1f
                val ox = (Terrain.rand(i, j, 131) - 0.5f) * r * 1.7f + sin(ph * 6.28f + j) * 2f * kf
                val bx = Math.round((x + ox) / kf) * kf
                val by = Math.round((y - 12f * kf - ph * 34f * kf) / kf) * kf
                flat.color = if (j % 2 == 0) POISON_HOT else POISON
                flat.alpha = if (ph < 0.15f) (ph / 0.15f * 255f).toInt() else if (ph > 0.7f) ((1f - ph) / 0.3f * 255f).toInt() else 255
                val sz = (if (ph < 0.5f) 2f else 1f) * kf
                c.drawRect(bx, by, bx + sz, by + sz, flat)
            }
            // Nihai hâlde zehirli yaratık taşıyıcıdır: ayaklarının çevresinde dönen zehir zerreleri bulaşma alanını gösterir
            if (carrier) {
                val cr = (World.CARRY_R + World.TYPES[w.etype[i]].radius) * ws
                for (j in 0 until 8) {
                    val ang = j * 0.7854f + w.time * 1.6f + i
                    val px = Math.round((x + cos(ang) * cr) / kf) * kf; val py = Math.round((y + sin(ang) * cr * 0.6f) / kf) * kf
                    flat.color = if (j % 2 == 0) POISON else POISON_DARK; flat.alpha = 200
                    c.drawRect(px, py, px + kf, py + kf, flat)
                }
            }
        }
        // Ölenin saçtığı bulut: dışarı açılıp yükselerek dağılan öbekler
        for (n in 0 until World.MAX_CLOUDS) {
            val age = w.cloudAge[n]
            if (age >= World.CLOUD_LIFE) continue
            val p = age / World.CLOUD_LIFE
            val e = 1f - (1f - p) * (1f - p)
            val x = (w.cloudX[n] - left) * ws; val y = (w.cloudY[n] - top) * ws - 14f * kf
            for (pass in 0..1) {
                for (j in 0 until CLOUD_PUFFS) {
                    val ang = j * (6.2832f / CLOUD_PUFFS) + Terrain.rand(n, j, 137) * 0.6f
                    val reach = (10f + 22f * Terrain.rand(n, j, 139)) * kf * e
                    val px = Math.round((x + cos(ang) * reach) / kf) * kf
                    val py = Math.round((y + sin(ang) * reach * 0.7f - 12f * kf * p) / kf) * kf
                    val sz = Math.round((6f - 4f * p) * (0.7f + 0.6f * Terrain.rand(n, j, 141)) * (if (pass == 0) 1f else 0.5f)).coerceAtLeast(1) * kf
                    flat.color = if (pass == 0) POISON_DARK else if (j % 3 == 0) POISON_HOT else POISON
                    flat.alpha = ((1f - p) * (if (pass == 0) 200f else 235f)).toInt()
                    // Artı biçimli öbek: köşeleri kırık, yuvarlağa yakın
                    c.drawRect(px - sz, py - sz / 2f, px + sz, py + sz / 2f, flat)
                    c.drawRect(px - sz / 2f, py - sz, px + sz / 2f, py + sz, flat)
                }
            }
        }
        // Bulaşma izi: kavis çizerek kurbana süzülen zehir damlası, arkasında kısa iz
        for (n in 0 until World.MAX_SPORES) {
            val age = w.sporeAge[n]
            if (age >= World.SPORE_LIFE) continue
            val p = age / World.SPORE_LIFE
            val x1 = (w.sporeX1[n] - left) * ws; val y1 = (w.sporeY1[n] - top) * ws
            val x2 = (w.sporeX2[n] - left) * ws; val y2 = (w.sporeY2[n] - top) * ws
            val lift = hypot(x2 - x1, y2 - y1) * 0.25f
            for (sg in 6 downTo 0) {
                val u = (p - sg * 0.045f).coerceAtLeast(0f)
                val e = u * u * (3f - 2f * u)
                val sx = Math.round((x1 + (x2 - x1) * e) / kf) * kf
                val sy = Math.round((y1 + (y2 - y1) * e - sin(e * 3.1416f) * lift) / kf) * kf
                flat.color = if (sg == 0) POISON_HOT else if (sg < 3) POISON else POISON_DARK
                flat.alpha = 255 - sg * 28
                val sz = (if (sg < 2) 2f else 1f) * kf
                c.drawRect(sx, sy, sx + sz, sy + sz, flat)
            }
        }
        c.restore()
        flat.alpha = 255
    }

    /**
     * Auranın can zerreleri: halenin içindeki her yaratıktan ara ara bir zerre kopar, kavis çizerek kahramana süzülür
     * (başta yavaş, sonda hızlı) ve gövdesinde söner. Arkasında kısa bir iz bırakır.
     */
    private fun drawMotes(c: Canvas) {
        val w = world
        val h = w.hero
        val r = w.auraRadius()
        val tx = h.x; val ty = h.y - World.BODY_HEIGHT
        if (r > 0f && !h.dead && frameDt > 0f) {
            for (i in 0 until w.enemyCount) {
                if (w.edying[i] > 0f) continue
                val dx = w.ex[i] - h.x; val dy = w.ey[i] - h.y
                val reach = r + World.TYPES[w.etype[i]].radius
                if (dx * dx + dy * dy > reach * reach) continue
                if (moteRng.nextFloat() > MOTE_RATE * frameDt) continue
                for (m in 0 until MAX_MOTES) {
                    if (moteT[m] < 1f) continue
                    moteX[m] = w.ex[i] + (moteRng.nextFloat() - 0.5f) * 24f
                    moteY[m] = w.ey[i] - World.BODY_HEIGHT + (moteRng.nextFloat() - 0.5f) * 30f
                    moteT[m] = 0f
                    moteSpeed[m] = 1.5f + moteRng.nextFloat() * 0.8f
                    moteBend[m] = (moteRng.nextFloat() - 0.5f) * 90f
                    break
                }
            }
        }
        for (m in 0 until MAX_MOTES) {
            if (moteT[m] >= 1f) continue
            moteT[m] += moteSpeed[m] * frameDt
            val t = moteT[m].coerceAtMost(1f)
            // İz: zerrenin biraz gerisindeki iki nokta, giderek küçük ve soluk
            for (s in 7 downTo 0) {
                val u = (t - s * 0.03f).coerceAtLeast(0f)
                val e = u * u * (3f - 2f * u)               // yumuşak hızlanma ve yavaşlama
                val sx = moteX[m] + (tx - moteX[m]) * e
                val sy = moteY[m] + (ty - moteY[m]) * e
                // Kavis: yolun ortasında yana açılır
                val bend = sin(e * 3.1416f) * moteBend[m]
                val len = hypot(tx - moteX[m], ty - moteY[m]).coerceAtLeast(1f)
                val px = (sx - (ty - moteY[m]) / len * bend - left) * ws
                val py = (sy + (tx - moteX[m]) / len * bend - top) * ws
                val fade = if (t < 0.15f) t / 0.15f else if (t > 0.85f) (1f - t) / 0.15f else 1f
                val size = (if (s <= 2) 2f else 1f) * k
                val qx = Math.round(px / k) * k.toFloat(); val qy = Math.round(py / k) * k.toFloat()
                c.save(); c.scale(1f / ws, 1f / ws)
                if (s == 0) {
                    // Başın çevresinde soluk bir parıltı
                    flat.color = MOTE_TRAIL; flat.alpha = (fade * 110f).toInt()
                    c.drawRect(qx - 2f * k, qy - 1f * k, qx + 2f * k, qy + 1f * k, flat)
                    c.drawRect(qx - 1f * k, qy - 2f * k, qx + 1f * k, qy + 2f * k, flat)
                }
                flat.color = if (s == 0) MOTE_CORE else MOTE_TRAIL
                flat.alpha = (fade * (if (s == 0) 255 else 230 - s * 28)).toInt().coerceIn(0, 255)
                c.drawRect(qx - size / 2f, qy - size / 2f, qx + size / 2f, qy + size / 2f, flat)
                c.restore()
            }
        }
        flat.alpha = 255
    }

    /**
     * Görseli ortası dünyadaki (x, y) noktasına gelecek biçimde, [deg] derece döndürerek çizer (piksel art, tam [k] katı).
     * [frames] > 1 ise görsel bir kare şerididir ve [f]. karesi çizilir. [len] > 0 ise görsel o uzunluğa (dünya birimi)
     * gerilir: zincirleme şimşek iki nokta arasına böyle uzanır. [x], [y] kameraya göre dünya birimidir.
     */
    private fun drawRot(c: Canvas, b: Bitmap, x: Float, y: Float, deg: Float, frames: Int = 1, f: Int = 0, len: Float = 0f) {
        val fw = b.width / frames
        val px = Math.round(x * ws); val py = Math.round(y * ws)
        val hh = if (len > 0f) Math.round(len * ws) else b.height * k
        src.set(f * fw, 0, (f + 1) * fw, b.height)
        dstPx.set(px - fw * k / 2, py - hh / 2, px - fw * k / 2 + fw * k, py - hh / 2 + hh)
        c.save()
        c.scale(1f / ws, 1f / ws)
        if (deg != 0f) c.rotate(deg, px.toFloat(), py.toFloat())
        c.drawBitmap(b, src, dstPx, pixel)
        c.restore()
    }

    /** Yerde yatanlar (ölen canavarlar, ölü kahraman): herkesin altında çizilir, canavarlar solarak kaybolur. */
    private fun drawFallen(c: Canvas) {
        val w = world
        val l = left; val tp = top
        for (i in 0 until w.enemyCount) {
            val d = w.edying[i]
            if (d <= 0f) continue
            val x = w.ex[i] - l; val y = w.ey[i] - tp
            if (x < -CULL || x > wvW + CULL || y < -CULL || y > wvH + CULL) continue
            val type = w.etype[i]
            val death = enemyDeath[type]
            val elapsed = World.DYING_TIME - d
            pixel.colorFilter = null
            if (death != null) {
                // Düşme karelerini oynat, son karede kal, sonunda sol
                pixel.alpha = (d / FADE_TIME * 255f).toInt().coerceIn(0, 255)
                drawCell(c, death, minOf(ENEMY_DEATH_FRAMES[type] - 1, (elapsed / ENEMY_DEATH_FRAME).toInt()), w.edir[i], x, y, ENEMY_CELL[type], ENEMY_FOOT_Y[type])
            } else if (type == World.BAT) {
                // Yarasa: düşerek kaybolur
                pixel.alpha = (d / World.DYING_TIME * 255f).toInt().coerceIn(0, 255)
                drawStrip(c, enemyWalk[type], BAT_FRAMES, 0, x, y, maxOf(0, BAT_LIFT - (elapsed * 60f).toInt()), false)
            } else {
                // Hayalet: yükselerek kaybolur
                pixel.alpha = (d / World.DYING_TIME * 255f).toInt().coerceIn(0, 255)
                drawCell(c, enemyWalk[type], 0, 1, x, y - elapsed * 60f, CELL, FOOT_Y)
            }
        }
        pixel.alpha = 255
        drawLoot(c)
        if (w.hero.dead) drawHero(c)
    }

    /** Yerdeki ganimet: ruhlar titreşir, hepsi hafifçe yükselip alçalır. */
    private fun drawLoot(c: Canvas) {
        val w = world
        val l = left; val tp = top
        pixel.colorFilter = null
        pixel.alpha = 255
        for (i in 0 until World.MAX_LOOT) {
            if (!w.lootLive[i]) continue
            val x = w.lootX[i] - l; val y = w.lootY[i] - tp
            if (x < -CULL || x > wvW + CULL || y < -CULL || y > wvH + CULL) continue
            val age = w.lootAge[i]
            fill.color = SHADOW
            c.drawOval(x - 12f, y - 4f, x + 12f, y + 4f, fill)
            val b: Bitmap; val frames: Int
            when (w.lootKind[i]) {
                World.SOUL -> { b = soul; frames = SOUL_FRAMES }
                World.COIN -> { b = coinSmall; frames = 1 }
                else -> { b = potion; frames = 1 }
            }
            val f = if (frames == 1) 0 else (age * 8f + i).toInt() % frames
            // Yerden biraz yukarıda, tam sanat pikseli adımlarıyla salınır
            val bob = Math.round(sin(age * 4f + i) * 2f) + 5
            drawStrip(c, b, frames, f, x, y, bob, false)
        }
    }

    /**
     * Şeritteki [f]. kareyi çizer: karenin alt kenarının ortası dünyadaki (x, y) noktasının [lift] sanat pikseli üstüne gelir.
     * [flip] ise yatay aynalanır (görseller sağa bakar). [x], [y] kameraya göre dünya birimidir.
     */
    private fun drawStrip(c: Canvas, b: Bitmap, frames: Int, f: Int, x: Float, y: Float, lift: Int, flip: Boolean) {
        val fw = b.width / frames
        val px = Math.round(x * ws); val py = Math.round(y * ws) - lift * k
        val x0 = px - fw * k / 2
        src.set(f * fw, 0, (f + 1) * fw, b.height)
        dstPx.set(x0, py - b.height * k, x0 + fw * k, py)
        c.save()
        c.scale(1f / ws, 1f / ws)
        if (flip) c.scale(-1f, 1f, x0 + fw * k / 2f, 0f)
        c.drawBitmap(b, src, dstPx, pixel)
        c.restore()
    }

    /** Kahraman, canlı canavarlar ve süsler: y'ye göre sıralanır, aşağıdaki öndekinin üstüne çizilir. */
    private fun drawSorted(c: Canvas) {
        val w = world
        val l = left; val tp = top
        var n = 0

        if (!w.hero.dead) { drawKey[n] = w.hero.y; drawId[n] = HERO_ID; n++ }

        for (i in 0 until w.enemyCount) {
            if (w.edying[i] > 0f) continue
            val x = w.ex[i] - l; val y = w.ey[i] - tp
            if (x < -CULL || x > wvW + CULL || y < -CULL || y > wvH + CULL) continue
            drawKey[n] = w.ey[i]; drawId[n] = i; n++
        }

        // Yerde koşan pasif yaratıklar (geyikler); kargalar herkesin üstünde uçar, efektlerle çizilir
        for (j in 0 until World.MAX_CRITTERS) {
            if (w.critLife[j] <= 0f || w.critKind[j] != World.DEER) continue
            val x = w.critX[j] - l; val y = w.critY[j] - tp
            if (x < -CULL || x > wvW + CULL || y < -CULL || y > wvH + CULL) continue
            drawKey[n] = w.critY[j]; drawId[n] = CRIT_ID + j; n++
        }

        // Görünen süsler (taşan görseller için bir karo pay)
        val t = Terrain.TILE
        val ix0 = floor(l / t).toInt() - 1
        val iy0 = floor(tp / t).toInt() - 1
        val ix1 = floor((l + wvW) / t).toInt() + 1
        val iy1 = floor((tp + wvH) / t).toInt() + 1
        var p = 0
        for (iy in iy0..iy1) for (ix in ix0..ix1) {
            val kind = Terrain.prop(ix, iy)
            if (kind == Terrain.NONE || p >= MAX_PROPS) continue
            propX[p] = Terrain.propX(ix, iy); propY[p] = Terrain.propY(ix, iy); propKind[p] = kind
            drawKey[n] = propY[p]; drawId[n] = PROP_ID - p; n++
            p++
        }

        // Görünen ağaçlar (boyları uzun: altta iki hücre pay)
        val tc = Terrain.TREE_CELL
        val cx0 = floor(l / tc).toInt() - 1
        val cy0 = floor(tp / tc).toInt() - 1
        val cx1 = floor((l + wvW) / tc).toInt() + 1
        val cy1 = floor((tp + wvH) / tc).toInt() + 2
        for (cy in cy0..cy1) for (cx in cx0..cx1) {
            val kind = Terrain.tree(cx, cy)
            if (kind < 0 || p >= MAX_PROPS) continue
            propX[p] = Terrain.treeX(cx, cy); propY[p] = Terrain.treeY(cx, cy); propKind[p] = TREE_KIND + kind
            drawKey[n] = propY[p]; drawId[n] = PROP_ID - p; n++
            p++
        }

        // Araya sokarak sıralama: eleman sayısı az, bellek ayırmaz
        for (a in 1 until n) {
            val key = drawKey[a]; val id = drawId[a]
            var b = a - 1
            while (b >= 0 && drawKey[b] > key) { drawKey[b + 1] = drawKey[b]; drawId[b + 1] = drawId[b]; b-- }
            drawKey[b + 1] = key; drawId[b + 1] = id
        }

        for (a in 0 until n) {
            val id = drawId[a]
            when {
                id == HERO_ID -> drawHero(c)
                id >= CRIT_ID -> drawDeer(c, id - CRIT_ID)
                id >= 0 -> drawEnemy(c, id)
                else -> {
                    val q = PROP_ID - id
                    drawProp(c, q)
                }
            }
        }
    }

    /** Süsü ya da ağacı çizer: görselin alt kenarının ortası (tabanı) dünyadaki yerine gelir. */
    private fun drawProp(c: Canvas, q: Int) {
        val kind = propKind[q]
        val b: Bitmap
        val frames: Int
        if (kind >= TREE_KIND) {
            b = trees[kind - TREE_KIND]
            frames = WIND_FRAMES
        } else {
            b = props[kind]!!
            frames = if (kind == Terrain.BUSH) WIND_FRAMES else 1
        }
        val px = Math.round((propX[q] - left) * ws)
        val py = Math.round((propY[q] - top) * ws)
        pixel.colorFilter = null
        pixel.alpha = 255
        if (kind >= TREE_KIND) {
            // Kahraman ağacın arkasında kalıyorsa ağaç saydamlaşır: kahraman hep görünsün
            val h = world.hero
            val bw = b.width / frames
            val dx = h.x - propX[q]; val dy = propY[q] - h.y
            if (dy > 0f && dy < b.height * 2f + 30f && dx > -bw - 20f && dx < bw + 20f) pixel.alpha = 105
        }
        c.save()
        c.scale(1f / ws, 1f / ws)
        drawWind(c, b, frames, px, py, propX[q], propY[q])
        c.restore()
        pixel.alpha = 255
    }

    /**
     * Görseli ekran pikseli (px, py) tabanına oturtup çizer. [frames] > 1 ise görsel rüzgârda sallanma karelerinin
     * şerididir (PixelLab'de çizilmiş: yapraklar ve dallar kare kare oynar, gövde sabittir); kare, dünyadaki konuma göre
     * kaydırılır: esinti araziyi süpürür gibi dalga dalga geçer, yan yana iki ağaç aynı anda aynı kareyi göstermez.
     * Tuval ekran pikseli ölçeğinde olmalıdır.
     */
    private fun drawWind(c: Canvas, b: Bitmap, frames: Int, px: Int, py: Int, wx: Float, wy: Float) {
        val fw = b.width / frames
        val f = if (frames == 1) 0 else Math.floorMod(floor(windTime * WIND_FPS + wx * 0.0045f + wy * 0.0031f).toInt(), frames)
        val w = fw * k
        val x0 = px - w / 2
        src.set(f * fw, 0, (f + 1) * fw, b.height)
        dstPx.set(x0, py - b.height * k, x0 + w, py)
        c.drawBitmap(b, src, dstPx, pixel)
    }

    private fun drawDeer(c: Canvas, j: Int) {
        val w = world
        val x = w.critX[j] - left; val y = w.critY[j] - top
        fill.color = SHADOW
        c.drawOval(x - 34f, y - 9f, x + 34f, y + 9f, fill)
        pixel.colorFilter = null
        pixel.alpha = 255
        val f = (windTime * 12f + w.critPhase[j] * DEER_FRAMES).toInt() % DEER_FRAMES
        drawStrip(c, deer, DEER_FRAMES, f, x, y, 0, w.critVX[j] < 0f)
    }

    private fun drawEnemy(c: Canvas, i: Int) {
        val w = world
        val x = w.ex[i] - left
        val y = w.ey[i] - top
        val type = w.etype[i]
        // Kahramana doğru yürür: baktığı yön ona göre seçilir
        val row = World.dir8(w.hero.x - w.ex[i], w.hero.y - w.ey[i])
        val r = World.TYPES[type].radius
        fill.color = SHADOW
        c.drawOval(x - r, y - r * 0.36f, x + r, y + r * 0.36f, fill)
        pixel.colorFilter = null
        pixel.alpha = 255
        // Yıldırım çarpmışsa parlar
        if (w.eshock[i] > World.SHOCK_TIME - SHOCK_GLOW && w.eshock[i] <= World.SHOCK_TIME) pixel.colorFilter = shockTint
        // Nihai auranın yavaşlattığı yaratık kana bulanmış gibi kızarır
        else if (w.eburn[i] > 0f) pixel.colorFilter = burnTint
        else if (w.epoison[i] > 0f) pixel.colorFilter = poisonTint
        else if (w.slowed(i)) pixel.colorFilter = slowTint
        if (type == World.BAT) {
            // Yarasa yerden yukarıda kanat çırpar (gölgesi yerde)
            val f = ((w.time / ENEMY_FRAME[type] + w.ephase[i] * BAT_FRAMES).toInt()) % BAT_FRAMES
            drawStrip(c, enemyWalk[type], BAT_FRAMES, f, x, y, BAT_LIFT, false)
            pixel.colorFilter = null
            return
        }
        val anim = World.ATTACK_TIME[type]
        if (anim > 0f && w.eattack[i] < anim) {
            val frames = ENEMY_ATTACK_FRAMES[type]
            val col = minOf(frames - 1, (w.eattack[i] / anim * frames).toInt())
            drawCell(c, enemyAttack[type]!!, col, row, x, y, ENEMY_CELL[type], ENEMY_FOOT_Y[type])
        } else if (enemyHurt[type] != null && w.ehurt[i] > 0f) {
            // Darbe yiyen ağır yaratık sarsılır
            val col = minOf(HURT_FRAMES - 1, ((World.ENEMY_HURT - w.ehurt[i]) / World.ENEMY_HURT * HURT_FRAMES).toInt())
            drawCell(c, enemyHurt[type]!!, col, row, x, y, ENEMY_CELL[type], ENEMY_FOOT_Y[type])
        } else if (enemyIdle[type] != null && !w.emove[i]) {
            // Menzilde bekleyen okçu ve büyücü nefes alır
            drawCell(c, enemyIdle[type]!!, ((w.time / IDLE_FRAME + w.ephase[i] * IDLE_FRAMES).toInt()) % IDLE_FRAMES, row, x, y, ENEMY_CELL[type], ENEMY_FOOT_Y[type])
        } else {
            val n = ENEMY_FRAMES[type]
            // Hayalet hep süzülür; duran diğerleri adım atmaz
            val col = if (w.emove[i] || type == World.WRAITH) ((w.time / ENEMY_FRAME[type] + w.ephase[i] * n).toInt()) % n else 0
            drawCell(c, enemyWalk[type], col, row, x, y, ENEMY_CELL[type], ENEMY_FOOT_Y[type])
        }
        pixel.colorFilter = null
        if (type == World.BOSS || type == World.GIANT) {
            // Boss'un ve devin can çubuğu, başının üstünde
            val frac = (w.ehp[i] / w.emax[i]).coerceIn(0f, 1f)
            val by = if (type == World.BOSS) 232f else 176f
            val hw = if (type == World.BOSS) 62f else 46f
            fill.color = INK
            c.drawRect(x - hw, y - by, x + hw, y - by + 14f, fill)
            fill.color = HP_RED
            c.drawRect(x - hw + 3f, y - by + 3f, x - hw + 3f + (hw * 2f - 6f) * frac, y - by + 11f, fill)
        }
    }

    /**
     * Atlastaki bir hücreyi (piksel art) çizer: hücredeki ayak noktası ekrandaki (x, y) dünya noktasına gelir.
     * Ekran pikseline oturtulup tam [k] katıyla, yumuşatmadan çizilir. [x], [y] kameraya göre dünya birimidir.
     * [cell] hücrenin kenarı, [footY] ayakların hücredeki satırıdır (ayaklar yatayda hücrenin ortasındadır).
     */
    private fun drawCell(c: Canvas, atlas: Bitmap, col: Int, row: Int, x: Float, y: Float, cell: Int = CELL, footY: Int = FOOT_Y) {
        src.set(col * cell, row * cell, (col + 1) * cell, (row + 1) * cell)
        val px = Math.round(x * ws)
        val py = Math.round(y * ws)
        dstPx.set(px - cell / 2 * k, py - footY * k, px + (cell - cell / 2) * k, py + (cell - footY) * k)
        c.save()
        c.scale(1f / ws, 1f / ws)
        c.drawBitmap(atlas, src, dstPx, pixel)
        c.restore()
    }

    /**
     * Kahraman: duruma göre atlas ve kare seçilir, baktığı yön atlasın satırıdır.
     */
    private fun drawHero(c: Canvas) {
        val h = world.hero
        val atlas: Bitmap
        var row = h.dir
        val col: Int
        when {
            h.dead -> { atlas = heroDeath; col = minOf(DEATH_FRAMES - 1, (h.deadTime / DEATH_FRAME).toInt()) }
            h.attackTime < World.ATTACK_ANIM -> { atlas = heroAttack; col = minOf(ATTACK_FRAMES - 1, (h.attackTime / World.ATTACK_ANIM * ATTACK_FRAMES).toInt()) }
            // Darbe yiyince sarsılır (savururken kesilmez)
            h.hurtTime > 0f -> { atlas = heroHurt; col = minOf(HURT_FRAMES - 1, ((World.HURT_TIME - h.hurtTime) / World.HURT_TIME * HURT_FRAMES).toInt()) }
            h.moving -> { atlas = heroWalk; col = (h.walkTime / WALK_FRAME).toInt() % WALK_FRAMES }
            else -> { atlas = heroIdle; col = (world.time / IDLE_FRAME).toInt() % IDLE_FRAMES }
        }
        val x = h.x - left
        val y = h.y - top

        // Ayak altı gölgesi
        if (!h.dead) {
            fill.color = SHADOW
            c.drawOval(x - 26f, y - 9f, x + 26f, y + 9f, fill)
        }

        pixel.colorFilter = if (h.hurtTime > 0f && !h.dead) hurtTint else null
        // Hasardan sonraki korunma süresinde yanıp söner
        pixel.alpha = if (!h.dead && h.invuln > 0f && h.hurtTime <= 0f && ((h.invuln * 14f).toInt() and 1) == 0) 120 else 255

        drawCell(c, atlas, col, row, x, y)
        pixel.colorFilter = null
        pixel.alpha = 255
    }

    /** Mermiler ve vuruş kıvılcımları: her şeyin üstünde. */
    private fun drawEffects(c: Canvas) {
        val w = world
        val l = left; val tp = top
        pixel.colorFilter = null
        pixel.alpha = 255
        for (i in 0 until World.MAX_SHOTS) {
            if (w.shotLife[i] <= 0f) continue
            val x = w.shotX[i] - l; val y = w.shotY[i] - tp
            if (x < -CULL || x > wvW + CULL || y < -CULL || y > wvH + CULL) continue
            val arrow = w.shotType[i] == World.ARCHER
            val b = if (arrow) shotArrow else shotBolt
            val px = Math.round(x * ws); val py = Math.round(y * ws)
            c.save()
            c.scale(1f / ws, 1f / ws)
            // Ok uçtuğu yöne döner (görsel sağa bakar); büyü topu dönmez
            if (arrow) c.rotate(Math.toDegrees(atan2(w.shotVY[i], w.shotVX[i]).toDouble()).toFloat(), px.toFloat(), py.toFloat())
            dstPx.set(px - b.width * k / 2, py - b.height * k / 2, px + b.width * k - b.width * k / 2, py + b.height * k - b.height * k / 2)
            c.drawBitmap(b, null, dstPx, pixel)
            c.restore()
        }
        drawPowers(c)
        for (i in 0 until World.MAX_SPARKS) {
            val age = w.sparkAge[i]
            if (age >= World.SPARK_LIFE) continue
            val p = age / World.SPARK_LIFE
            val x = w.sparkX[i] - l; val y = w.sparkY[i] - tp
            // Piksel kıvılcım: önce parlar, sonra solar; art arda vuruşlar aynı görünmesin diye bir kısmı aynalanır
            pixel.alpha = if (p < 0.4f) 255 else ((1f - p) / 0.6f * 255f).toInt()
            drawStrip(c, spark, 1, 0, x, y, -spark.height / 2, (i and 1) == 1)
        }
        pixel.alpha = 255

        // Kargalar: yerdeki gölgeleri ve yukarıda kanat çırpan kendileri
        for (j in 0 until World.MAX_CRITTERS) {
            if (w.critLife[j] <= 0f || w.critKind[j] != World.CROW) continue
            val x = w.critX[j] - l; val y = w.critY[j] - tp
            if (x < -CULL || x > wvW + CULL || y < -CULL || y > wvH + CROW_HEIGHT + CULL) continue
            fill.color = SHADOW
            c.drawOval(x - 14f, y - 5f, x + 14f, y + 5f, fill)
            val f = (windTime * 14f + w.critPhase[j] * CROW_FRAMES).toInt() % CROW_FRAMES
            drawStrip(c, crow, CROW_FRAMES, f, x, y - CROW_HEIGHT, 0, w.critVX[j] < 0f)
        }
    }

    /** Saldırı yeteneklerinin efektleri. */
    /**
     * Kan mızrağı: uçtuğu yöne dönük mızrak görseli (ucu sağa bakar). Arkasında hızdan kalan iki soluk izi ve savrulan
     * kan damlaları vardır. Menzil sonunda solar; nihai hâlde yaratıkları kovalarken kavis çizer.
     */
    private fun drawSpears(c: Canvas) {
        val w = world
        val kf = k.toFloat()
        val bw = spear.width * kf; val bh = spear.height * kf
        for (s in 0 until World.MAX_SPEARS) {
            val life = w.spLife[s]
            if (life <= 0f) continue
            val x = Math.round((w.spX[s] - left) * ws).toFloat(); val y = Math.round((w.spY[s] - top) * ws).toFloat()
            val age = w.spAge[s]
            val a = (255 * life.coerceIn(0f, 1f)).toInt()
            c.save(); c.scale(1f / ws, 1f / ws)
            c.rotate(Math.toDegrees(atan2(w.spDY[s], w.spDX[s]).toDouble()).toFloat(), x, y)
            // Arkada kalan kan damlaları: uzaklaştıkça küçülür ve solar, hafifçe iki yana savrulur
            for (j in 0 until 12) {
                val r1 = Terrain.rand(s * 13 + j, (age * 22f).toInt() + j, 301)
                val bx = x - bw - (4f + j * 6f + r1 * 5f) * kf
                val by = y + (Terrain.rand(j, s, 307) - 0.5f) * (3f + j * 1.1f) * kf
                val z = if (j < 4) 2f * kf else kf
                flat.color = if (j % 3 == 0) SPEAR_LIGHT else SPEAR_DARK
                flat.alpha = (a * (1f - j / 12f) * 0.85f).toInt()
                c.drawRect(bx, by - z / 2f, bx + z, by + z / 2f, flat)
            }
            // Hızdan kalan iki soluk iz, sonra mızrağın kendisi (ucu mızrağın bulunduğu noktadadır)
            pixel.colorFilter = null
            for (g in 2 downTo 0) {
                pixel.alpha = if (g == 0) a else a * (if (g == 1) 70 else 34) / 255
                val off = g * 9f * kf
                dst.set(x - bw - off, y - bh / 2f, x - off, y + bh / 2f)
                c.drawBitmap(spear, null, dst, pixel)
            }
            pixel.alpha = 255
            flat.alpha = 255
            c.restore()
        }
    }

    // ---------------------------------------------------------------- alev
    // Alev tek tek parçacıklarla değil "ısı" ile çizilir: topaklar sanat çözünürlüğündeki bir resme üst üste eklenir,
    // sonra her pikselin ısısı alev rengine çevrilir (çekirdek beyaz, sonra sarı, turuncu, kızıl, en dışta is). Böylece
    // alev tek parça, kenarları kare kare titreyen bir gövde olur.

    /** Çizilecek ısı resmini seçer, temizler; (cx, cy) resimde "orta" sayılan sanat pikselidir. */
    private fun heatUse(bmp: Bitmap, cv: Canvas, px: IntArray, cx: Float, cy: Float) {
        hBmp = bmp; hCv = cv; hPx = px; hcx = cx; hcy = cy
        cv.drawColor(0, PorterDuff.Mode.CLEAR)
        hx0 = bmp.width; hy0 = bmp.height; hx1 = 0; hy1 = 0
    }

    /** Ortaya göre (x, y) sanat pikselinde, [r] yarıçaplı, [heat] (0..255) sıcaklığında bir alev topağı ekler. */
    private fun heatBlob(x: Float, y: Float, r: Float, heat: Int) {
        if (heat <= 0) return
        val px = hcx + x; val py = hcy + y
        if (px < -r || py < -r || px > hBmp.width + r || py > hBmp.height + r) return
        heatPaint.color = (heat.coerceAtMost(255) shl 24) or 0xFFFFFF
        hCv.drawCircle(px, py, r, heatPaint)
        hCv.drawCircle(px, py, r * 0.55f, heatPaint)
        hx0 = minOf(hx0, (px - r).toInt()); hy0 = minOf(hy0, (py - r).toInt()); hx1 = maxOf(hx1, (px + r).toInt() + 1); hy1 = maxOf(hy1, (py + r).toInt() + 1)
    }

    /** Isıyı renge çevirir ve resmin ortası ekranda (sx, sy) pikseline gelecek biçimde çizer (ekran pikseli uzayında). */
    private fun heatDraw(c: Canvas, sx: Float, sy: Float) {
        val bmp = hBmp; val buf = hPx
        val x0 = hx0.coerceIn(0, bmp.width); val y0 = hy0.coerceIn(0, bmp.height); val x1 = hx1.coerceIn(0, bmp.width); val y1 = hy1.coerceIn(0, bmp.height)
        if (x1 <= x0 || y1 <= y0) return
        val bw = x1 - x0; val bh = y1 - y0
        bmp.getPixels(buf, 0, bw, x0, y0, bw, bh)
        val frame = (windTime * 15f).toInt()
        for (q in 0 until bw * bh) {
            val heat = buf[q] ushr 24
            if (heat == 0) continue
            // Kenarlar kare kare titresin diye ısıya küçük bir gürültü eklenir
            val xx = q % bw + x0; val yy = q / bw + y0
            var hsh = xx * 374761393 + yy * 668265263 + frame * 1274126177
            hsh = (hsh xor (hsh ushr 13)) * 1103515245
            val hh = heat + ((hsh ushr 16) and 31) - 16
            buf[q] = if (hh > 214) FIRE_WHITE else if (hh > 150) FIRE_YELLOW else if (hh > 92) FIRE_ORANGE else if (hh > 52) FIRE_RED
                else if (hh > 30) FIRE_DEEP else if (hh > 18) FIRE_SOOT else 0
        }
        bmp.setPixels(buf, 0, bw, x0, y0, bw, bh)
        val kf = k.toFloat()
        val ox = Math.round((sx - hcx * kf) / kf) * k; val oy = Math.round((sy - hcy * kf) / kf) * k
        src.set(x0, y0, x1, y1)
        dstPx.set(ox + x0 * k, oy + y0 * k, ox + x1 * k, oy + y1 * k)
        pixel.colorFilter = null; pixel.alpha = 255
        c.drawBitmap(bmp, src, dstPx, pixel)
    }

    /** Ateş dalgası yerden, yaratıkların ALTINDAN çizilir: onları örtmez, aralarından geçer. */
    private fun drawWaves(c: Canvas) {
        val w = world
        if (w.power[World.FLAME] <= 0) return
        val kf = k.toFloat()
        c.save(); c.scale(1f / ws, 1f / ws)
        // Dalga: yayın ön yüzü en sıcak; arkasında incelen, yukarı kıvrılan alevler
        for (s in 0 until World.MAX_WAVES) {
            val life = w.wvLife[s]
            if (life <= 0f) continue
            val d0 = w.wvDist[s] / 2f; val arc = w.waveArc(); val a0 = w.wvA[s]
            heatUse(fireBmp, fireCv, firePx, FIRE_SZ / 2f, FIRE_SZ / 2f)
            val n = (60 + d0 * 1.1f).toInt().coerceAtMost(FLAME_N)
            for (j in 0 until n) {
                val r1 = Terrain.rand(j, s + 1, 431); val r2 = Terrain.rand(j, s + 2, 433); val r3 = Terrain.rand(j, s + 3, 437)
                val u = (r1 - 0.5f) * 2f
                val back = r2 * r2 * FLAME_TRAIL
                val d = d0 - back + kotlin.math.sin(windTime * 11f + j * 1.7f) * 1.5f
                if (d < 4f) continue
                val a = a0 + u * arc
                // Yayın uçlarına doğru alev incelir
                val edge = 1f - u * u * u * u * 0.7f
                val heat = (9f + 44f * (1f - back / FLAME_TRAIL) * (1f - back / FLAME_TRAIL)) * life * edge
                heatBlob(cos(a) * d, sin(a) * d - back * 0.35f, (2f + 3.4f * r3) * (0.55f + 0.45f * life), heat.toInt())
            }
            heatDraw(c, (w.wvX[s] - left) * ws, (w.wvY[s] - 8f - top) * ws)
            // Dalganın önünde savrulan kıvılcımlar
            for (j in 0 until 14) {
                val r1 = Terrain.rand(j, s + 5, 451); val r2 = Terrain.rand(j, s + 6, 453)
                val a = a0 + (r1 - 0.5f) * 2f * arc
                val d = (d0 + 4f + r2 * 14f) * kf
                val sx = (w.wvX[s] - left) * ws + cos(a) * d; val sy = (w.wvY[s] - 8f - top) * ws + sin(a) * d - r2 * 10f * kf
                flat.color = if (j % 2 == 0) FIRE_YELLOW else FIRE_ORANGE
                flat.alpha = (255 * life * (0.5f + 0.5f * kotlin.math.sin(windTime * 20f + j))).toInt().coerceIn(0, 255)
                c.drawRect(Math.round(sx / kf) * kf, Math.round(sy / kf) * kf, Math.round(sx / kf) * kf + kf, Math.round(sy / kf) * kf + kf, flat)
            }
            flat.alpha = 255
        }
        c.restore()
    }

    /**
     * Ateş Dalgası: kılıçtan çıkıp genişleyerek ilerleyen alev yayı; nihai hâlde yerden fışkıran alev sütunları;
     * tutuşmuş yaratıkların üstünde titreyen küçük alevler.
     */
    private fun drawFlames(c: Canvas) {
        val w = world
        if (w.power[World.FLAME] <= 0) return
        val kf = k.toFloat()
        c.save(); c.scale(1f / ws, 1f / ws)
        // Ateş Sütunu: önce yer kızarır, sonra alev fışkırıp yükselir; sönerken dipten kopup yukarı çekilir
        for (q in 0 until World.MAX_PILLARS) {
            val age = w.plAge[q]
            if (age >= World.PILLAR_TIME) continue
            val sx = (w.plX[q] - left) * ws; val sy = (w.plY[q] - top) * ws
            if (sx < -300f || sx > width + 300f || sy < -100f || sy > height + 400f) continue
            heatUse(fireBmp, fireCv, firePx, FIRE_SZ / 2f, FIRE_SZ / 2f)
            if (age < 0f) {
                // Yer kızarır: fışkıracağı yeri gösterir
                val g = 1f + age / World.PILLAR_DELAY
                flat.color = SCORCH; flat.alpha = (150 * g).toInt()
                c.drawOval(sx - 13f * kf, sy - 6f * kf, sx + 13f * kf, sy + 6f * kf, flat); flat.alpha = 255
                for (j in 0 until 5) heatBlob((Terrain.rand(q, j, 501) - 0.5f) * 16f * g, (Terrain.rand(j, q, 503) - 0.5f) * 6f * g, 3.2f + 2f * g, (24f + 44f * g).toInt())
            } else {
                val t = age / World.PILLAR_TIME
                val rise = ease(minOf(1f, age / 0.11f))
                val out = ((t - 0.42f) / 0.58f).coerceIn(0f, 1f)
                val fade = 1f - out * out
                flat.color = SCORCH; flat.alpha = (170 * fade).toInt()
                c.drawOval(sx - 15f * kf, sy - 7f * kf, sx + 15f * kf, sy + 7f * kf, flat); flat.alpha = 255
                val hgt = PILLAR_H * rise * (1f + 0.12f * out)
                // Dipteki patlama halkası
                val ring = minOf(1f, age / 0.16f)
                val ringHeat = 46f * (1f - (t * 2.2f).coerceAtMost(1f))
                for (j in 0 until 9) {
                    val a = j * 0.698f + q
                    heatBlob(cos(a) * 15f * ring, sin(a) * 6.5f * ring - 1f, 4.6f, ringHeat.toInt())
                }
                // Gövde: dipte kalın ve en sıcak, yukarı doğru incelir ve dalgalanır
                for (j in 0 until 26) {
                    val v = j / 25f
                    if (v < out * 0.85f) continue
                    val wob = kotlin.math.sin(windTime * 13f + v * 6.5f + q * 2f) * 2.6f * v
                    val wd = (10.5f - 6.5f * v) * (0.75f + 0.25f * fade) * (0.9f + 0.2f * Terrain.rand(j, q + (windTime * 12f).toInt(), 507))
                    heatBlob(wob, -v * hgt - 2f, wd, ((40f - 17f * v) * fade * (0.5f + 0.5f * rise)).toInt())
                }
                // Gövdeden kopan alev dilleri
                for (j in 0 until 7) {
                    val ph = (windTime * (2.2f + Terrain.rand(q, j, 509)) + Terrain.rand(j, q, 511)) % 1f
                    val side = if (j % 2 == 0) 1f else -1f
                    val v = Terrain.rand(j, q, 513)
                    heatBlob(side * (4f + ph * 9f), -v * hgt - ph * 12f, 3f * (1f - ph) + 1f, (52f * (1f - ph) * fade).toInt())
                }
            }
            heatDraw(c, sx, sy)
            if (age >= 0f) {
                // Savrulan kıvılcımlar
                val t = age / World.PILLAR_TIME
                for (j in 0 until 12) {
                    val a = Terrain.rand(q, j, 517) * 6.283f; val sp = 30f + 50f * Terrain.rand(j, q, 519)
                    val px = sx + cos(a) * sp * t * kf * 0.6f
                    val py = sy - (PILLAR_H * 0.5f * Terrain.rand(j, q, 521) + sp * t * 1.3f - 46f * t * t) * kf
                    flat.color = if (j % 2 == 0) FIRE_YELLOW else FIRE_ORANGE
                    flat.alpha = (255 * (1f - t)).toInt()
                    c.drawRect(Math.round(px / kf) * kf, Math.round(py / kf) * kf, Math.round(px / kf) * kf + kf, Math.round(py / kf) * kf + kf, flat)
                }
                flat.alpha = 255
            }
        }
        // Yanan yaratıkların üstündeki alevler
        for (i in 0 until w.enemyCount) {
            if (w.eburn[i] <= 0f || w.edying[i] > 0f) continue
            val ex = (w.ex[i] - left) * ws; val ey = (w.ey[i] - top) * ws
            if (ex < -100f || ex > viewW * us + 100f) continue
            for (j in 0 until 6) {
                val ph = (windTime * 2.6f + Terrain.rand(i, j, 411)) % 1f
                val px = ex + (Terrain.rand(j, i, 413) - 0.5f) * 14f * kf
                val py = ey - (8f + Terrain.rand(i, j, 417) * 18f + ph * 12f) * kf
                flat.color = if (ph < 0.3f) FIRE_YELLOW else if (ph < 0.65f) FIRE_ORANGE else FIRE_RED
                flat.alpha = (235 * (1f - ph)).toInt()
                val z = if (ph < 0.5f) 2f * kf else kf
                c.drawRect(Math.round(px / kf) * kf, Math.round(py / kf) * kf, Math.round(px / kf) * kf + z, Math.round(py / kf) * kf + z, flat)
            }
        }
        flat.alpha = 255
        c.restore()
    }

    private fun drawPowers(c: Canvas) {
        val w = world
        val h = w.hero
        val l = left; val tp = top
        pixel.colorFilter = null
        pixel.alpha = 255
        drawMotes(c)
        drawPlague(c)
        drawFlames(c)
        drawSpears(c)
        // Seken yıldırım: gökten ilk düşmana, oradan düşmandan düşmana kırık çizgiler; her çarptığı yerde kıvılcım patlar
        for (z in 0 until World.MAX_ZAPS) {
            val age = w.zapAge[z]
            // Yaşı eksi olan halkaya yıldırım henüz varmamıştır
            if (age < 0f || age >= World.ZAP_LIFE) continue
            val x1 = w.zapX1[z] - l; val y1 = w.zapY1[z] - tp
            val x2 = w.zapX2[z] - l; val y2 = w.zapY2[z] - tp
            c.save(); c.scale(1f / ws, 1f / ws)
            if (age < BOLT_SHOW) {
                val p = age / BOLT_SHOW
                // Önce ucu hedefe doğru uzar, sonra bir süre titrer, sonunda incelip söner
                val grow = (age / ZAP_GROW).coerceAtMost(1f)
                val alpha = if (p < 0.5f) 255 else ((1f - p) / 0.5f * 255f).toInt()
                // Gökten inen (uzun, dik) yıldırım sekmelerden kalındır
                val sky = y2 - y1 > World.SKY_HEIGHT * 0.8f
                arc(c, x1 * ws, y1 * ws, x2 * ws, y2 * ws, z * 131 + (age * 30f).toInt() * 17, alpha, (if (p < 0.5f) 2f else 1f) + (if (sky) 1f else 0f), grow)
            }
            if (age >= ZAP_GROW) impact(c, x2 * ws, y2 * ws, age - ZAP_GROW, z)
            c.restore()
        }
        for (b in 0 until World.MAX_BLASTS) {
            val age = w.blastAge[b]
            if (age < 0f || age >= World.BLAST_LIFE) continue
            c.save(); c.scale(1f / ws, 1f / ws)
            blast(c, (w.blastX[b] - l) * ws, (w.blastY[b] - tp) * ws, age, b + 1)
            c.restore()
        }
        pixel.alpha = 255
    }

    /**
     * Nihai yıldırımın patlaması (ekran pikseli, merkezi yerde), [a] saniyeye göre: büyük bir parlama, yerde dışarı
     * yayılan kırık bir şok halkası, merkezden fırlayan uzun kollar, savrulan kıvılcımlar ve yavaşça sönen yanık izi.
     */
    private fun blast(c: Canvas, x: Float, y: Float, a: Float, seed: Int) {
        val kf = k.toFloat()
        val rr = World.BLAST_R * ws
        // Yanık izi: yerde koyu bir leke, sona doğru solar
        flat.color = 0xFF0A1024.toInt(); flat.alpha = ((1f - a / World.BLAST_LIFE) * 90f).toInt()
        val sr = rr * 0.55f
        c.drawRect(x - sr, y - sr * 0.35f, x + sr, y + sr * 0.35f, flat)
        c.drawRect(x - sr * 0.7f, y - sr * 0.55f, x + sr * 0.7f, y + sr * 0.55f, flat)
        // Parlama
        if (a < 0.1f) {
            val p = a / 0.1f
            val r = Math.round(26f - 14f * p) * kf
            flat.color = ARC_GLOW; flat.alpha = ((1f - p) * 120f).toInt()
            c.drawRect(x - r * 1.6f, y - r * 0.7f, x + r * 1.6f, y + r * 0.7f, flat)
            c.drawRect(x - r * 0.8f, y - r * 1.4f, x + r * 0.8f, y + r * 1.4f, flat)
            flat.color = ARC_BLUE; flat.alpha = 255
            c.drawRect(x - r, y - r * 0.45f, x + r, y + r * 0.45f, flat)
            c.drawRect(x - r * 0.5f, y - r * 0.9f, x + r * 0.5f, y + r * 0.9f, flat)
            flat.color = ARC_CORE
            c.drawRect(x - r * 0.6f, y - r * 0.25f, x + r * 0.6f, y + r * 0.25f, flat)
            c.drawRect(x - r * 0.3f, y - r * 0.55f, x + r * 0.3f, y + r * 0.55f, flat)
        }
        val tick = (a * 30f).toInt()
        // Şok halkası: yerde (basık) dışarı yayılır, kırık kırık titrer, incelerek söner
        if (a < 0.45f) {
            val p = a / 0.45f
            val e = 1f - (1f - p) * (1f - p)
            val ring = rr * (0.15f + 0.85f * e)
            val alpha = ((1f - p * p) * 255f).toInt()
            var px = 0f; var py = 0f
            for (j in 0..BLAST_SEGS) {
                val ang = j * (6.2832f / BLAST_SEGS)
                val wob = 1f + (Terrain.rand(seed * 5 + tick, j % BLAST_SEGS, 81) - 0.5f) * 0.14f
                val qx = x + cos(ang) * ring * wob; val qy = y + sin(ang) * ring * wob * 0.78f
                // Halkanın bazı parçaları eksiktir: düz bir çember değil, çatırdayan bir yay
                if (j > 0 && Terrain.rand(seed + tick, j, 83) > 0.18f + 0.3f * p)
                    arc(c, px, py, qx, qy, seed * 37 + j * 11 + tick * 7, alpha, if (p < 0.5f) 2f else 1f)
                px = qx; py = qy
            }
        }
        // Kollar: merkezden fırlayan uzun yıldırımlar
        if (a < 0.34f) {
            val p = a / 0.34f
            val alpha = ((1f - p * p) * 255f).toInt()
            for (j in 0 until BLAST_ARMS) {
                if (Terrain.rand(seed * 7 + j, tick, 85) < 0.2f + 0.4f * p) continue
                val ang = (j + Terrain.rand(seed, j, 87) * 0.7f + tick * 0.11f) * (6.2832f / BLAST_ARMS)
                val len = rr * (0.45f + 0.5f * Terrain.rand(seed + tick, j, 89)) * (0.5f + 0.5f * minOf(1f, a / 0.08f))
                arc(c, x, y - 6f * kf, x + cos(ang) * len, y + sin(ang) * len * 0.78f, seed * 41 + j * 5 + tick * 13, alpha, if (p < 0.35f) 2f else 1f)
            }
        }
        // Kıvılcımlar
        for (j in 0 until BLAST_SPARKS) {
            val own = World.BLAST_LIFE * (0.5f + 0.5f * Terrain.rand(seed, j, 101))
            if (a >= own) continue
            val p = a / own
            val ang = Terrain.rand(seed, j, 103) * 6.2832f
            val reach = rr * (0.5f + 0.75f * Terrain.rand(seed, j, 107))
            val e = 1f - (1f - p) * (1f - p)
            // Havaya sıçrayıp yere düşer
            val hop = sin(p * 3.1416f) * (10f + 22f * Terrain.rand(seed, j, 109)) * kf
            val sx = Math.round((x + cos(ang) * reach * e) / kf) * kf
            val sy = Math.round((y + sin(ang) * reach * e * 0.78f - hop) / kf) * kf
            if (Terrain.rand(seed + j, (a * 40f).toInt(), 111) < 0.2f) continue
            val big = p < 0.45f
            flat.color = if (p < 0.3f) ARC_CORE else if (p < 0.7f) ARC_BLUE else ARC_GLOW
            flat.alpha = if (p < 0.6f) 255 else ((1f - p) / 0.4f * 255f).toInt()
            c.drawRect(sx, sy, sx + (if (big) 2f else 1f) * kf, sy + (if (big) 2f else 1f) * kf, flat)
        }
        flat.alpha = 255
    }

    /**
     * Yıldırımın çarptığı yer (ekran pikseli), çarpmadan beri geçen [a] saniyeye göre: önce beyaz bir parlama, sonra dört
     * yana saçılan ve her an yeniden kırılan kısa kollar, en son dışarı savrulup yavaşlayarak sönen kıvılcımlar.
     * Hepsi yaştan hesaplanır (durum tutulmaz), kareler arasında kesintisiz akar.
     */
    private fun impact(c: Canvas, x: Float, y: Float, a: Float, seed: Int) {
        val kf = k.toFloat()
        // Parlama: artı biçimli beyaz çekirdek, çevresinde mavi hale; hızla küçülür
        if (a < FLASH_TIME) {
            val p = a / FLASH_TIME
            val r = Math.round((9f - 6f * p)) * kf
            flat.color = ARC_GLOW; flat.alpha = ((1f - p) * 110f).toInt()
            c.drawRect(x - r * 1.6f, y - r * 0.8f, x + r * 1.6f, y + r * 0.8f, flat)
            c.drawRect(x - r * 0.8f, y - r * 1.6f, x + r * 0.8f, y + r * 1.6f, flat)
            flat.color = ARC_BLUE; flat.alpha = 255
            c.drawRect(x - r, y - r * 0.5f, x + r, y + r * 0.5f, flat)
            c.drawRect(x - r * 0.5f, y - r, x + r * 0.5f, y + r, flat)
            flat.color = ARC_CORE
            c.drawRect(x - r * 0.6f, y - r * 0.3f, x + r * 0.6f, y + r * 0.3f, flat)
            c.drawRect(x - r * 0.3f, y - r * 0.6f, x + r * 0.3f, y + r * 0.6f, flat)
        }
        // Kollar: çarpma noktasından saçılan kısa yıldırımlar; saniyede 30 kez yeniden kırılır, giderek kısalıp solar
        if (a < BURST_TIME) {
            val p = a / BURST_TIME
            val tick = (a * 30f).toInt()
            val alpha = ((1f - p * p) * 255f).toInt()
            for (j in 0 until BURST_ARMS) {
                // Her tikte kolların bir kısmı görünmez: çatırdama
                if (Terrain.rand(seed * 7 + j, tick, 61) < 0.25f + 0.4f * p) continue
                val ang = (j + Terrain.rand(seed, j, 63) * 0.8f + tick * 0.13f) * (6.2832f / BURST_ARMS)
                val len = (9f + 14f * Terrain.rand(seed + tick, j, 67)) * (1f - 0.45f * p) * kf
                arc(c, x, y, x + cos(ang) * len, y + sin(ang) * len * 0.8f, seed * 31 + j * 7 + tick * 13, alpha, 1f)
            }
        }
        // Kıvılcımlar: dışarı fırlar, yavaşlar, hafifçe düşer; beyazdan maviye dönüp küçülerek söner
        if (a < World.ZAP_LIFE - ZAP_GROW) {
            val life = World.ZAP_LIFE - ZAP_GROW
            for (j in 0 until SPARKS) {
                val own = life * (0.55f + 0.45f * Terrain.rand(seed, j, 71))
                if (a >= own) continue
                val p = a / own
                val ang = Terrain.rand(seed, j, 73) * 6.2832f
                val reach = (14f + 26f * Terrain.rand(seed, j, 77)) * kf
                // Yavaşlayarak gider: yolun çoğunu başta alır
                val e = 1f - (1f - p) * (1f - p)
                val sx = Math.round((x + cos(ang) * reach * e) / kf) * kf
                val sy = Math.round((y + sin(ang) * reach * e * 0.8f + 10f * kf * p * p) / kf) * kf
                val big = p < 0.45f
                flat.color = if (p < 0.3f) ARC_CORE else if (p < 0.7f) ARC_BLUE else ARC_GLOW
                flat.alpha = if (p < 0.6f) 255 else ((1f - p) / 0.4f * 255f).toInt()
                // Arada bir kırpışır
                if (Terrain.rand(seed + j, (a * 40f).toInt(), 79) < 0.2f) continue
                c.drawRect(sx, sy, sx + (if (big) 2f else 1f) * kf, sy + (if (big) 2f else 1f) * kf, flat)
            }
        }
        flat.alpha = 255
    }

    /**
     * Yıldırım çizgisi (ekran pikseli): iki nokta arasında kırık bir çizgi. Kırıklar ortada geniş, uçlarda dardır (çizgi
     * iki ucunda hedefe oturur); beyaz bir öz, çevresinde açık mavi ve dışta geniş, saydam bir parıltı; ara sıra kısa çatal.
     * [seed] değiştikçe kırıklar değişir: çizgi titrer. [thick] özün kalınlığıdır (sanat pikseli). [grow] 0..1: çizginin
     * baştan ne kadarı çizilir (yıldırımın ucu hedefe doğru uzar). Kenarlar yumuşatılmaz.
     */
    private fun arc(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, seed: Int, alpha: Int, thick: Float, grow: Float = 1f) {
        val dx = x2 - x1; val dy = y2 - y1
        val len = hypot(dx, dy)
        if (len < 1f) return
        val n = (len / (6f * k)).toInt().coerceIn(3, ARC_MAX)
        val show = Math.round(n * grow).coerceIn(1, n)
        val nx = -dy / len; val ny = dx / len
        var px = x1; var py = y1
        var m = 0
        var forks = 0
        // Bütün çizgiyi hafifçe yaya çevirir: dümdüz değil, kavisli atlar
        val bow = (Terrain.rand(seed / 17, 3, 53) - 0.5f) * len * 0.18f
        for (i in 1..show) {
            val t = i / n.toFloat()
            var qx = x1 + dx * t; var qy = y1 + dy * t
            if (i < n) {
                val env = kotlin.math.sin(t * 3.1416f)
                val off = (Terrain.rand(seed, i, 41) - 0.5f) * 2f * ARC_JITTER * k * (0.35f + 0.65f * env) + bow * env
                qx += nx * off; qy += ny * off
                // Sanat pikseline oturt
                qx = Math.round(qx / k) * k.toFloat(); qy = Math.round(qy / k) * k.toFloat()
            }
            arcPts[m++] = px; arcPts[m++] = py; arcPts[m++] = qx; arcPts[m++] = qy
            // Ara sıra kısa, ince bir çatal
            if (i < n && forks < 3 && Terrain.rand(seed, i, 43) < 0.16f) {
                forks++
                val f = (if (Terrain.rand(seed, i, 47) < 0.5f) -1f else 1f) * (6f + 8f * Terrain.rand(seed, i, 49)) * k
                forkPts[(forks - 1) * 4] = qx; forkPts[(forks - 1) * 4 + 1] = qy
                forkPts[(forks - 1) * 4 + 2] = Math.round((qx + nx * f + dx / len * 7f * k) / k) * k.toFloat()
                forkPts[(forks - 1) * 4 + 3] = Math.round((qy + ny * f + dy / len * 7f * k) / k) * k.toFloat()
            }
            px = qx; py = qy
        }
        // Dıştan içe: geniş saydam parıltı, mavi, beyaz öz
        bolt.color = ARC_GLOW; bolt.alpha = alpha * 70 / 255; bolt.strokeWidth = (thick + 6f) * k
        c.drawLines(arcPts, 0, m, bolt)
        bolt.alpha = alpha * 150 / 255; bolt.strokeWidth = (thick + 3f) * k
        c.drawLines(arcPts, 0, m, bolt)
        bolt.color = ARC_BLUE; bolt.alpha = alpha; bolt.strokeWidth = (thick + 1f) * k
        c.drawLines(arcPts, 0, m, bolt)
        if (forks > 0) { bolt.strokeWidth = 1f * k; c.drawLines(forkPts, 0, forks * 4, bolt) }
        bolt.color = ARC_CORE; bolt.alpha = alpha; bolt.strokeWidth = thick * k
        c.drawLines(arcPts, 0, m, bolt)
        // Uzarken ucunda parlak bir baş
        if (grow < 1f) {
            flat.color = ARC_CORE
            c.drawRect(px - 3f * k, py - 3f * k, px + 3f * k, py + 3f * k, flat)
        }
    }

    // ---------------------------------------------------------------- oyun arayüzü

    private fun drawHud(c: Canvas) {
        val w = world
        val pl = padL

        // Sol üst: taş ve demir gösterge. Yuvarlak çerçevede kahramanın yüzü, sağında can ve ruh (tecrübe) çubukları.
        refreshStats()
        val gy = 34f
        pixel.colorFilter = null; pixel.alpha = 255
        val av = HUD_AV
        // Çubuklar çerçevenin arkasından çıkar: önce çubuklar, üstüne portre
        val bl = pl + uiAvatar.width * av - 22f
        val hpT = gy + 44f; val xpT = gy + 122f
        nine(c, uiBar1, bl, hpT, bl + HUD_HP_W, hpT + 62f, 9, 2.6f)
        nine(c, uiBar2, bl, xpT, bl + HUD_XP_W, xpT + 50f, 8, 2.5f)
        // Can azalınca kaybedilen kısım açık renkli bir şerit olarak kalır ve yavaşça erir; ruh çubuğu yumuşak dolar
        val hpF = (w.hero.hp / w.maxHp).coerceIn(0f, 1f)
        hpGhost = if (hpGhost < hpF) hpF else maxOf(hpF, hpGhost - uiDt * 0.28f)
        if (hpGhost > hpF) hudFill(c, bl + 26f, hpT + 20f, HUD_HP_W - 48f, 22f, hpGhost, CREAM, HP_LIGHT, HP_RED)
        // Can azken dolgu nabız gibi atar
        val low = hpF < 0.3f && ((uiTime * 3.2f).toInt() and 1) == 0
        hudFill(c, bl + 26f, hpT + 20f, HUD_HP_W - 48f, 22f, hpF, HP_LIGHT, if (low) HP_LIGHT else HP_RED, HP_DEEP)
        val xpF = w.xp / w.xpNeed().toFloat()
        xpShown = if (xpF < xpShown) xpF else xpShown + (xpF - xpShown) * minOf(1f, uiDt * 9f)
        hudFill(c, bl + 26f, xpT + 17f, HUD_XP_W - 46f, 16f, xpShown, SOUL_LIGHT, SOUL, SOUL_DEEP)
        dst.set(pl, gy, pl + uiAvatar.width * av, gy + uiAvatar.height * av)
        c.drawBitmap(uiAvatar, null, dst, pixel)
        font(pxMed, 26f, CREAM, Paint.Align.RIGHT)
        shadowText(c, hpText, bl + HUD_HP_W - 8f, hpT - 8f, 2f)
        font(pxMed, 24f, SOUL, Paint.Align.LEFT)
        shadowText(c, levelText, bl + HUD_XP_W + 14f, xpT + 34f, 2f)
        if (showFps) {
            font(pxReg, 24f, MUTED, Paint.Align.LEFT)
            shadowText(c, fpsText, pl + 8f, gy + uiAvatar.height * av + 34f, 2f)
        }

        // Süre (üst orta): taş bir levhanın içinde
        pixel.alpha = 255
        nine(c, uiTitle, viewW / 2f - 150f, 44f, viewW / 2f + 150f, 148f, 14, 2.6f)
        font(pxBold, 56f, CREAM, Paint.Align.CENTER, spacing = 0.04f)
        c.drawText(timeText, viewW / 2f, 116f, text)

        // Duraklat düğmesi (sağ üst)
        pauseBtn.set(viewW - padR - 108f, 50f, viewW - padR, 158f)
        pixel.alpha = 255
        nine(c, uiClose, pauseBtn.left, pauseBtn.top, pauseBtn.right, pauseBtn.bottom, 12, UI_S)
        flat.color = CREAM
        val bx = pauseBtn.centerX(); val by = pauseBtn.centerY()
        c.drawRect(bx - 21f, by - 21f, bx - 6f, by + 21f, flat)
        c.drawRect(bx + 6f, by - 21f, bx + 21f, by + 21f, flat)

        // Öldürme ve sikke sayısı (duraklat düğmesinin solunda): tek bir taş levhada yan yana
        font(pxMed, 40f, CREAM, Paint.Align.RIGHT)
        val kw = text.measureText(killsText); val cw = text.measureText(coinsText)
        val plateR = pauseBtn.left - 22f
        val plateL = plateR - (34f + 48f + 10f + cw + 34f + 46f + 10f + kw + 34f)
        pixel.alpha = 255
        nine(c, uiBtn2, plateL, pauseBtn.top + 6f, plateR, pauseBtn.bottom - 6f, 12, 2.4f)
        var cx = plateR - 34f
        c.drawText(killsText, cx, by + 14f, text)
        cx -= kw + 10f
        // Sayı artınca simge kısa bir an büyür
        val kb = 48f * (1f + 0.32f * killBump)
        icon(c, skull, cx - 16f - kb / 2f, by - kb / 2f, kb)
        cx -= 46f + 34f
        c.drawText(coinsText, cx, by + 14f, text)
        cx -= cw + 10f
        val cb = 48f * (1f + 0.32f * coinBump)
        icon(c, coin, cx - 24f - cb / 2f, by - cb / 2f, cb)

        if (Updater.state is UpdateState.Available) {
            font(pxMed, 28f, GOLD, Paint.Align.RIGHT)
            shadowText(c, "Güncelleme var", pauseBtn.right, 202f, 2f)
        }

        // Joystick: yeri sabit, topuz parmağı izler
        val ox = stick.centerX; val oy = stick.centerY
        val kx = ox + stick.x * STICK_TRAVEL
        val ky = oy + stick.y * STICK_TRAVEL
        // Taban: yarı saydam demir halka (arkası görünsün), topuz: aynı halkanın küçüğü, ortası altın
        pixel.colorFilter = null; pixel.alpha = (150 + 70 * stickT).toInt()
        val br = STICK_BASE + 14f
        dst.set(ox - br, oy - br * uiRing.height / uiRing.width, ox + br, oy + br * uiRing.height / uiRing.width)
        c.drawBitmap(uiRing, null, dst, pixel)
        fill.color = SHADOW
        c.drawCircle(kx, ky + 8f, STICK_KNOB, fill)
        pixel.alpha = 255
        // Topuz tutulunca hafifçe büyür
        val kr = STICK_KNOB + 12f + 9f * stickT
        dst.set(kx - kr, ky - kr * uiRing.height / uiRing.width, kx + kr, ky + kr * uiRing.height / uiRing.width)
        c.drawBitmap(uiRing, null, dst, pixel)
        // Topuzun göbeği: basılıyken parlar
        val on = stickPointer != -1
        flat.color = if (on) GOLD_LIGHT else GOLD
        c.drawRect(kx - 15f, ky - 9f, kx + 15f, ky + 9f, flat); c.drawRect(kx - 9f, ky - 15f, kx + 9f, ky + 15f, flat)
        flat.color = GOLD_DARK
        c.drawRect(kx - 9f, ky + 9f, kx + 9f, ky + 15f, flat)
    }

    /** Can, süre ve öldürme yazıları: yalnız değer değişince yeniden üretilir. */
    private fun refreshStats() {
        val w = world
        val hp = ceil(w.hero.hp).toInt()
        val max = w.maxHp.toInt()
        if (hp != hpShown || max != maxShown) { hpShown = hp; maxShown = max; hpText = "$hp / $max" }
        val sec = w.time.toInt()
        if (sec != secShown) { secShown = sec; timeText = clock(sec) }
        if (w.kills != killsShown) { if (killsShown >= 0) killBump = 1f; killsShown = w.kills; killsText = w.kills.toString() }
        if (w.coins != coinsShown) { if (coinsShown >= 0) coinBump = 1f; coinsShown = w.coins; coinsText = w.coins.toString() }
        if (w.level != levelShown) { levelShown = w.level; levelText = "Sv ${w.level}" }
    }

    private fun clock(sec: Int): String {
        val m = sec / 60; val s = sec % 60
        return (if (m < 10) "0$m" else "$m") + ":" + (if (s < 10) "0$s" else "$s")
    }

    // ---------------------------------------------------------------- pencereler

    /**
     * Piksel tarzı kutu: köşeleri bir basamak kırık dikdörtgen, [edge] verilirse o renkte [P] kalınlığında çerçeveli.
     * Kenarlar yumuşatılmaz.
     */
    /**
     * Dokuz dilim: görselin köşeleri olduğu gibi, kenarları tek yönde, ortası iki yönde uzatılarak (l, t, r, b) dikdörtgenine
     * çizilir. [m] görseldeki kenar payı (piksel), [sc] bir görsel pikselinin arayüz birimi. Çerçeveler her boyda bozulmaz.
     */
    private fun nine(c: Canvas, b: Bitmap, l: Float, t: Float, r: Float, bt: Float, m: Int, sc: Float) {
        val w = b.width; val h = b.height
        val e = minOf(m * sc, (r - l) / 2f, (bt - t) / 2f)
        pixel.colorFilter = uiTint
        val sx = intArrayOf(0, m, w - m, w); val sy = intArrayOf(0, m, h - m, h)
        val dx = floatArrayOf(l, l + e, r - e, r); val dy = floatArrayOf(t, t + e, bt - e, bt)
        for (j in 0..2) for (i in 0..2) {
            if (dx[i + 1] <= dx[i] || dy[j + 1] <= dy[j]) continue
            src.set(sx[i], sy[j], sx[i + 1], sy[j + 1])
            dst.set(dx[i], dy[j], dx[i + 1], dy[j + 1])
            c.drawBitmap(b, src, dst, pixel)
        }
    }

    /** Görseli olduğu gibi (uzatarak) dikdörtgene çizer. */
    private fun stretch(c: Canvas, b: Bitmap, l: Float, t: Float, r: Float, bt: Float) {
        pixel.colorFilter = uiTint
        dst.set(l, t, r, bt)
        c.drawBitmap(b, null, dst, pixel)
    }

    /** Metni en çok iki satıra böler (kelime aralarından) ve ortalı çizer; yazı ayarı önceden yapılmış olmalıdır. */
    private fun wrapped(c: Canvas, s: String, cx: Float, y: Float, maxW: Float, lineH: Float) {
        if (text.measureText(s) <= maxW) { c.drawText(s, cx, y + lineH / 2f, text); return }
        // Ortaya en yakın boşluktan böl
        var cut = -1; var best = Int.MAX_VALUE
        for (i in s.indices) if (s[i] == ' ' && kotlin.math.abs(i - s.length / 2) < best) { best = kotlin.math.abs(i - s.length / 2); cut = i }
        if (cut < 0) { c.drawText(s, cx, y + lineH / 2f, text); return }
        c.drawText(s.substring(0, cut), cx, y, text)
        c.drawText(s.substring(cut + 1), cx, y + lineH, text)
    }

    /** Kapat düğmesi: taş çerçeve içinde çarpı. */
    private fun closeButton(c: Canvas, r: RectF) = pressable(c, r) {
        pixel.alpha = 255
        nine(c, uiClose, r.left, r.top, r.right, r.bottom, 12, UI_S)
        flat.color = CREAM
        val cx = r.centerX(); val cy = r.centerY()
        for (n in -3..3) {
            c.drawRect(cx + n * P - P / 2f, cy + n * P - P / 2f, cx + n * P + P / 2f, cy + n * P + P / 2f, flat)
            c.drawRect(cx + n * P - P / 2f, cy - n * P - P / 2f, cx + n * P + P / 2f, cy - n * P + P / 2f, flat)
        }
    }

    private fun box(c: Canvas, l: Float, t: Float, r: Float, b: Float, color: Int, edge: Int = 0) {
        if (edge != 0) {
            flat.color = edge
            c.drawRect(l + P, t, r - P, b, flat)
            c.drawRect(l, t + P, r, b - P, flat)
            flat.color = color
            c.drawRect(l + P, t + P, r - P, b - P, flat)
        } else {
            flat.color = color
            c.drawRect(l + P, t, r - P, b, flat)
            c.drawRect(l, t + P, r, b - P, flat)
        }
    }

    /**
     * Çubuğun dolgusu: [frac] kadarı dolu, tam sanat pikseli adımlarıyla ilerler. Piksel art gölgelendirme: üstte parlak
     * bir ışık satırı, ortada asıl renk, altta gölge; belirli aralıklarla ince bölme çizgileri ve dolgunun ucunda
     * parlak bir çizgi. [x0] göstergenin sol kenarı, [top] dolgunun üstü, [l]..[r] iç boşluğun sütunları.
     */
    /** Gösterge çubuğunun dolgusu: üstte açık, altta koyu şerit; ucunda parlak çizgi. */
    private fun hudFill(c: Canvas, x: Float, top: Float, w: Float, h: Float, frac: Float, light: Int, base: Int, deep: Int) {
        val f = frac.coerceIn(0f, 1f)
        if (f <= 0f) return
        val e = x + Math.round(w * f / 3f) * 3f
        flat.color = base
        c.drawRect(x, top, e, top + h, flat)
        flat.color = light
        c.drawRect(x, top + 3f, e, top + 7f, flat)
        flat.color = deep
        c.drawRect(x, top + h - 4f, e, top + h, flat)
        flat.color = BAR_GLINT
        c.drawRect(maxOf(x, e - 3f), top, e, top + h, flat)
    }

    private fun barFill(c: Canvas, x0: Float, top: Float, l: Int, r: Int, frac: Float, light: Int, base: Int, deep: Int) {
        val n = Math.round((r - l) * frac.coerceIn(0f, 1f))
        if (n <= 0) return
        val x = x0 + l * BAR
        val e = x + n * BAR
        val h = BAR_ROWS * BAR
        flat.color = base
        c.drawRect(x, top, e, top + h, flat)
        flat.color = light
        c.drawRect(x, top + BAR, e, top + 2f * BAR, flat)
        flat.color = deep
        c.drawRect(x, top + (BAR_ROWS - 1) * BAR, e, top + h, flat)
        // Bölme çizgileri: çubuğu eşit parçalara ayırır
        flat.color = BAR_SHADE
        var s = BAR_SEGMENT
        while (s < n) { c.drawRect(x + s * BAR, top, x + (s + 1) * BAR, top + h, flat); s += BAR_SEGMENT }
        // Uçtaki parlak çizgi: dolgunun nerede bittiği bir bakışta görülür
        flat.color = BAR_GLINT
        c.drawRect(e - BAR, top, e, top + h, flat)
    }

    /** Piksel simge: [h] birim yüksekliğinde, yumuşatmadan (sol üst köşesi x, y). */
    private fun icon(c: Canvas, b: Bitmap, x: Float, y: Float, h: Float) {
        val w = h * b.width / b.height
        pixel.colorFilter = null; pixel.alpha = 255
        dst.set(x, y, x + w, y + h)
        c.drawBitmap(b, null, dst, pixel)
    }

    private fun panel(c: Canvas, w: Float, h: Float): RectF {
        val l = (viewW - w) / 2f; val t = (UI_H - h) / 2f
        rect.set(l, t, l + w, t + h)
        pixel.alpha = 255
        nine(c, uiWindow, l, t, l + w, t + h, 26, UI_S)
        return rect
    }

    private fun title(c: Canvas, label: String, cx: Float, baseline: Float, size: Float = 68f) {
        font(pxBold, size, CREAM, Paint.Align.CENTER, spacing = 0.06f)
        c.drawText(label, cx, baseline, text)
    }

    /** Düğme: altın çerçeveli; [primary] ise altın dolgulu ve altı gölgeli. */
    private fun button(c: Canvas, r: RectF, label: String, primary: Boolean = false, size: Float = 42f) = pressable(c, r) {
        // Ana düğme altın kakmalı taş, ikincil düğme demir çerçeveli taş
        pixel.alpha = 255
        nine(c, if (primary) uiBtn1 else uiBtn2, r.left, r.top, r.right, r.bottom, 12, UI_S)
        if (primary) shine(c, r)
        font(pxBold, size, if (primary) GOLD_LIGHT else CREAM, Paint.Align.CENTER, spacing = 0.08f)
        c.drawText(label, r.centerX(), r.centerY() + size * 0.34f, text)
    }

    /** Ana düğmenin üstünden arada bir geçen ışık: eğik, basamaklı ince bir parıltı (piksel tarzı). */
    private fun shine(c: Canvas, r: RectF) {
        val t = (uiTime % SHINE_EVERY) / SHINE_TIME
        if (t >= 1f) return
        c.save()
        c.clipRect(r.left + 15f, r.top + 15f, r.right - 15f, r.bottom - 15f)
        val x = r.left - 120f + (r.width() + 240f) * t
        flat.color = GOLD_LIGHT
        val h = r.height(); val rows = 8
        for (j in 0 until rows) {
            val y0 = r.top + h * j / rows
            val sx = x - (j - rows / 2) * P
            flat.alpha = 46
            c.drawRect(sx, y0, sx + 54f, y0 + h / rows, flat)
            flat.alpha = 34
            c.drawRect(sx + 72f, y0, sx + 84f, y0 + h / rows, flat)
        }
        flat.alpha = 255
        c.restore()
    }

    /**
     * Seviye atlama: üç yetenek kartından biri seçilir (dokunarak). Kartta simge, ad, ne yaptığı ve kademe noktaları vardır;
     * dolu noktalar eldeki kademeyi, yanıp sönmeyen açık renkli nokta bu seçimle gelecek olanı gösterir.
     */
    private fun drawLevelUp(c: Canvas) {
        val w = world
        val age = offerAge
        // Seviye atlanınca kısa bir altın parlama
        if (age < 0.35f) {
            flat.color = GOLD_LIGHT; flat.alpha = (96 * (1f - age / 0.35f)).toInt()
            c.drawRect(0f, 0f, viewW, UI_H, flat)
            flat.alpha = 255
        }
        // Başlık büyükten küçülerek yerine oturur; iki yanında açılan altın çizgiler
        val te = back(age / 0.32f)
        val ts = 1.7f - 0.7f * te
        c.save()
        c.scale(ts, ts, viewW / 2f, 168f)
        font(pxBold, 72f, GOLD, Paint.Align.CENTER, spacing = 0.06f)
        text.alpha = (255 * minOf(1f, age / 0.12f)).toInt()
        shadowText(c, "SEVİYE ${w.level}", viewW / 2f, 190f, 4f)
        val tw = text.measureText("SEVİYE ${w.level}") / 2f + 36f
        c.restore()
        val le = ease((age - 0.18f) / 0.4f)
        if (le > 0f) {
            flat.color = GOLD
            c.drawRect(viewW / 2f - tw - 260f * le, 162f, viewW / 2f - tw, 162f + P, flat)
            c.drawRect(viewW / 2f + tw, 162f, viewW / 2f + tw + 260f * le, 162f + P, flat)
            flat.color = GOLD_LIGHT
            c.drawRect(viewW / 2f - tw - 260f * le - P, 162f - P, viewW / 2f - tw - 260f * le + P, 162f + 2f * P, flat)
            c.drawRect(viewW / 2f + tw + 260f * le - P, 162f - P, viewW / 2f + tw + 260f * le + P, 162f + 2f * P, flat)
        }
        font(pxMed, 32f, CREAM, Paint.Align.CENTER)
        text.alpha = (255 * ease((age - 0.3f) / 0.3f)).toInt()
        if (text.alpha > 0) shadowText(c, "Bir yetenek seç", viewW / 2f, 246f, 2f)

        val n = w.offerCount
        val total = n * CARD_W + (n - 1) * CARD_GAP
        var x = (viewW - total) / 2f
        val top = 310f
        val pk = if (pickJ >= 0) pickT / PICK_TIME else 0f
        for (j in 0 until n) {
            val r = cards[j]
            r.set(x, top, x + CARD_W, top + CARD_H)
            // Kartlar sırayla, aşağıdan yükselip hafifçe aşarak yerine oturur
            val t = (age - CARD_DELAY - j * CARD_STAGGER) / CARD_IN
            if (t > 0f) {
                val e = back(t)
                var dy = (1f - e) * 190f
                var sc = 0.86f + 0.14f * ease(t)
                var alpha = minOf(1f, t * 2.6f)
                // Yerine oturunca hafifçe süzülür
                if (t >= 1f) dy += kotlin.math.sin(uiTime * 1.9f + j * 1.7f) * 5f
                var glow = 0f
                if (pickJ >= 0) {
                    if (j == pickJ) {
                        // Seçilen kart büyür ve parlar
                        sc *= 1f + 0.09f * back(pk / 0.6f)
                        dy -= 16f * ease(pk / 0.6f)
                        glow = kotlin.math.sin(minOf(1f, pk) * Math.PI.toFloat())
                    } else {
                        // Diğerleri solup aşağı düşer
                        alpha *= 1f - ease(pk / 0.7f)
                        dy += 110f * pk * pk
                        sc *= 1f - 0.08f * pk
                    }
                } else {
                    val pr = pressOf(r)
                    sc *= 1f - 0.04f * pr
                }
                if (alpha > 0.01f) {
                    if (alpha < 1f) c.saveLayerAlpha(x - 60f, top - 80f, x + CARD_W + 60f, UI_H, (255 * alpha).toInt()) else c.save()
                    c.translate(0f, dy)
                    c.scale(sc, sc, x + CARD_W / 2f, top + CARD_H / 2f)
                    drawCard(c, j, x, top, t, glow)
                    c.restore()
                }
            }
            x += CARD_W + CARD_GAP
        }
    }

    /** Tek yetenek kartı (x, top) köşesine; [t] kartın geliş ilerlemesi, [glow] seçilince parlama (0..1). */
    private fun drawCard(c: Canvas, j: Int, x: Float, top: Float, t: Float, glow: Float) {
        val w = world
        val k = w.offer[j]
        val lv = w.power[k]
        val final = lv + 1 == World.MAX_POWER
        val beat = 0.5f + 0.5f * kotlin.math.sin(uiTime * 4.2f)
        // Nihai hâle dönüşecek kartın çevresi ruh renginde nabız gibi atar; seçilen kartın çevresi altınla parlar
        if (final) { val g = 8f + 5f * beat; box(c, x - g, top - g, x + CARD_W + g, top + CARD_H + g, SOUL) }
        if (glow > 0f) { val g = 6f + 14f * glow; box(c, x - g, top - g, x + CARD_W + g, top + CARD_H + g, GOLD_LIGHT) }
        pixel.alpha = 255
        nine(c, uiWindow, x, top, x + CARD_W, top + CARD_H, 26, UI_S)
        // Simge: taş bir yuvanın içinde; yerine otururken büyüyerek belirir, sonra hafifçe süzülür
        val ic = 160f
        val ix = x + (CARD_W - ic) / 2f; val iy = top + 62f
        nine(c, uiSlot, ix - 34f, iy - 34f, ix + ic + 34f, iy + ic + 34f, 14, UI_S)
        pixel.colorFilter = null; pixel.alpha = 255
        val pop = back((t - 0.55f) / 0.7f)
        if (pop > 0f) {
            val hs = ic / 2f * pop * (1f + 0.12f * glow)
            val fy = if (t >= 1f) Math.round(kotlin.math.sin(uiTime * 2.6f + j * 2.1f) * 1.4f) * 3f else 0f
            dst.set(ix + ic / 2f - hs, iy + ic / 2f - hs + fy, ix + ic / 2f + hs, iy + ic / 2f + hs + fy)
            c.drawBitmap(skillIcons[k], null, dst, pixel)
        }
        font(pxBold, 40f, if (final) SOUL else CREAM, Paint.Align.CENTER)
        c.drawText(if (final) POWER_FINAL[k] else POWER_NAME[k], x + CARD_W / 2f, top + 312f, text)
        font(pxReg, 25f, MUTED, Paint.Align.CENTER)
        wrapped(c, if (final) POWER_FINAL_TEXT[k] else if (lv == 0) POWER_TEXT[k] else POWER_UP_TEXT[k], x + CARD_W / 2f, top + 352f, CARD_W - 84f, 30f)
        font(pxMed, 24f, if (final) SOUL else GOLD, Paint.Align.CENTER, spacing = 0.1f)
        c.drawText(if (final) "NİHAİ HÂL" else if (lv == 0) "YENİ" else "KADEME ${lv + 1}", x + CARD_W / 2f, top + 418f, text)
        // Kademe noktaları: dolular eldeki kademe; bu seçimle gelecek olan yanıp söner; sonuncusu nihai hâldir
        val dot = 22f; val gap = 12f
        var dx = x + (CARD_W - (World.MAX_POWER * dot + (World.MAX_POWER - 1) * gap)) / 2f
        for (m in 0 until World.MAX_POWER) {
            val last = m == World.MAX_POWER - 1
            flat.color = if (m < lv) GOLD else if (m == lv) (if (last) SOUL else GOLD_LIGHT) else INK
            if (m == lv) flat.alpha = (120 + 135 * beat).toInt()
            c.drawRect(dx, top + 434f, dx + dot, top + 434f + dot, flat)
            flat.alpha = 255
            if (m > lv) { flat.color = if (last) SOUL_DEEP else GOLD_DARK; c.drawRect(dx, top + 434f + dot - 4f, dx + dot, top + 434f + dot, flat) }
            dx += dot + gap
        }
        // Seçilince kartın üstünden geçen altın ışık
        if (glow > 0f) {
            flat.color = GOLD_LIGHT; flat.alpha = (90 * glow).toInt()
            c.drawRect(x + 18f, top + 18f, x + CARD_W - 18f, top + CARD_H - 18f, flat)
            flat.alpha = 255
        }
    }

    /** Tablonun üstündeki canlı katmanlar için bir kez hazırlanan görseller ve yıldızların yerleri. */
    private var fogBmp: Bitmap? = null
    private var fireGlow: Bitmap? = null
    private var moonGlow: Bitmap? = null
    private val starX = IntArray(STARS)
    private val starY = IntArray(STARS)
    private var starCount = 0

    /** Ortası parlak, kenara doğru basamak basamak solan yuvarlak ışık (piksel tarzı: yumuşak geçiş yerine halkalar). */
    private fun glow(size: Int, color: Int, steps: Int, peak: Int): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val p = Paint().apply { isAntiAlias = false }
        for (j in 0 until steps) {
            p.color = color; p.alpha = peak / steps
            cv.drawCircle(size / 2f, size / 2f, size / 2f * (1f - j / steps.toFloat()), p)
        }
        return b
    }

    /** Menü katmanlarını hazırlar: sis dokusu (yatayda kusursuz tekrar eder), ateş ve ay ışığı, gökteki yıldız yerleri. */
    private fun prepareMenu() {
        // Sis: iki ölçekli gürültüden üç yoğunluk basamağı; üstte ve altta incelir
        val fw = FOG_W; val fh = FOG_H
        val px = IntArray(fw * fh)
        fun noise(x: Float, y: Float, cell: Int, salt: Int): Float {
            val nx = fw / cell
            val gx = x / cell; val gy = y / (cell / 3f)
            val x0 = floor(gx).toInt(); val y0 = floor(gy).toInt()
            val fx = gx - x0; val fy = gy - y0
            val sx = fx * fx * (3f - 2f * fx); val sy = fy * fy * (3f - 2f * fy)
            fun v(ix: Int, iy: Int) = Terrain.rand(((ix % nx) + nx) % nx, iy, salt)
            val top = v(x0, y0) + (v(x0 + 1, y0) - v(x0, y0)) * sx
            val bot = v(x0, y0 + 1) + (v(x0 + 1, y0 + 1) - v(x0, y0 + 1)) * sx
            return top + (bot - top) * sy
        }
        for (y in 0 until fh) {
            val edge = sin(3.1416f * (y + 0.5f) / fh)
            for (x in 0 until fw) {
                val n = (noise(x.toFloat(), y.toFloat(), 64, 201) * 0.65f + noise(x.toFloat(), y.toFloat(), 16, 203) * 0.35f) * (0.55f + 0.45f * edge)
                val a = if (n > 0.6f) 78 else if (n > 0.52f) 48 else if (n > 0.45f) 22 else 0
                px[y * fw + x] = (a shl 24) or (MENU_FOG and 0x00FFFFFF)
            }
        }
        fogBmp = Bitmap.createBitmap(px, fw, fh, Bitmap.Config.ARGB_8888)
        fireGlow = glow(96, FIRE_GLOW, 5, 120)
        moonGlow = glow(128, MOON_GLOW, 6, 90)
        // Yıldızlar: göğün açık kalan (ağaç ya da bulut olmayan) noktalarından seçilir
        starCount = 0
        var k2 = 0
        while (starCount < STARS && k2 < 4000) {
            val x = (Terrain.rand(k2, 1, 211) * menuBg.width).toInt().coerceIn(0, menuBg.width - 1)
            val y = (Terrain.rand(k2, 2, 213) * menuBg.height * 0.42f).toInt()
            k2++
            val c0 = menuBg.getPixel(x, y)
            val r = (c0 shr 16) and 255; val g = (c0 shr 8) and 255; val bl = c0 and 255
            if (r + g + bl !in 140..215 || bl < r + 50) continue
            // Ayın çevresine konmaz
            if (hypot(x - MOON_X, y - MOON_Y) < 70f) continue
            starX[starCount] = x; starY[starCount] = y; starCount++
        }
    }

    /**
     * Ana menünün tablosu: ekranı kaplar (oran farkı kenarlardan kırpılır, pikseller yumuşatılmaz). Üstünde canlı katmanlar:
     * göz kırpan yıldızlar, nabız gibi atan ay halesi, geçen yarasalar, iki katman hâlinde kayan sis, ormanda ateş böcekleri,
     * kamp ateşinin titreyen ışığı ve alevi, yükselen duman ve kıvılcımlar. Hepsi tablonun piksel ızgarasında çizilir.
     */
    private fun drawMenuScene(c: Canvas) {
        if (fogBmp == null) prepareMenu()
        val bw = menuBg.width; val bh = menuBg.height
        // Bir tablo pikseli ekranda kaç piksel: ekranı kaplayacak en küçük oran
        val sc = maxOf(viewPxW / bw.toFloat(), viewPxH / bh.toFloat())
        val ox = (viewPxW - bw * sc) / 2f; val oy = (viewPxH - bh * sc) / 2f
        pixel.colorFilter = null; pixel.alpha = 255
        dst.set(ox, oy, ox + bw * sc, oy + bh * sc)
        c.drawBitmap(menuBg, null, dst, pixel)
        val t = windTime
        c.save()
        c.translate(ox, oy); c.scale(sc, sc)
        val tick = (t * 12f).toInt()

        // Yıldızlar: her biri kendi temposunda parlayıp söner
        for (j in 0 until starCount) {
            val tw = 0.5f + 0.5f * sin(t * (0.6f + 0.9f * Terrain.rand(j, 3, 215)) + j * 1.7f)
            flat.color = STAR; flat.alpha = (40f + 200f * tw * tw).toInt()
            c.drawRect(starX[j].toFloat(), starY[j].toFloat(), starX[j] + 1f, starY[j] + 1f, flat)
            // En parlak anında artı biçiminde ışıldar
            if (tw > 0.93f && j % 3 == 0) {
                flat.alpha = 110
                c.drawRect(starX[j] - 1f, starY[j].toFloat(), starX[j] + 2f, starY[j] + 1f, flat)
                c.drawRect(starX[j].toFloat(), starY[j] - 1f, starX[j] + 1f, starY[j] + 2f, flat)
            }
        }
        // Ay halesi: ağır ağır genişleyip daralır
        val mp = 0.5f + 0.5f * sin(t * 0.5f)
        val mr = 58f + 10f * mp
        pixel.alpha = (120f + 100f * mp).toInt()
        dst.set(MOON_X - mr, MOON_Y - mr, MOON_X + mr, MOON_Y + mr)
        c.drawBitmap(moonGlow!!, null, dst, pixel)

        // Yarasalar: gökte ağır ağır geçer, kanat çırpar
        flat.color = MENU_DIM; flat.alpha = 255
        for (j in 0 until 3) {
            val sp = 9f + 4f * j
            val x = Math.round(((j * 291f + t * sp) % (bw + 60f)) - 30f).toFloat()
            val y = Math.round(34f + j * 26f + sin(t * 0.7f + j * 2f) * 8f).toFloat()
            val up = ((t * 5f + j * 0.4f).toInt() % 2 == 0)
            c.drawRect(x - 2f, y, x + 2f, y + 2f, flat)
            if (up) { c.drawRect(x - 6f, y - 2f, x - 2f, y, flat); c.drawRect(x + 2f, y - 2f, x + 6f, y, flat); c.drawRect(x - 8f, y - 1f, x - 6f, y + 1f, flat); c.drawRect(x + 6f, y - 1f, x + 8f, y + 1f, flat) }
            else { c.drawRect(x - 6f, y + 1f, x - 2f, y + 3f, flat); c.drawRect(x + 2f, y + 1f, x + 6f, y + 3f, flat); c.drawRect(x - 8f, y + 3f, x - 6f, y + 5f, flat); c.drawRect(x + 6f, y + 3f, x + 8f, y + 5f, flat) }
        }

        // Sis: arkadaki katman vadide (ateşin solunda kalır), öndeki katman en altta; farklı hızlarda kayar
        val fog = fogBmp!!
        for (layer in 0..1) {
            val sp = if (layer == 0) 5f else 11f
            val fy = if (layer == 0) 214f else 292f
            // Tam sayı genişlik: yan yana gelen dokular arasında boşluk ya da çizgi kalmaz
            val zoomF = if (layer == 0) 1.5f else 2f
            val fwz = FOG_W * zoomF; val fhz = FOG_H * zoomF
            pixel.alpha = if (layer == 0) 200 else 150
            c.save()
            if (layer == 0) c.clipRect(0f, 0f, FIRE_X - 60f, bh.toFloat())
            var x = -Math.round((t * sp) % fwz).toFloat()
            while (x < bw) {
                dst.set(x, fy, x + fwz, fy + fhz)
                c.drawBitmap(fog, null, dst, pixel)
                x += fwz
            }
            c.restore()
        }

        // Ateş böcekleri: soldaki karanlık ormanda gezinir, yanıp söner
        for (j in 0 until FIREFLIES) {
            val bx = 250f + Terrain.rand(j, 5, 217) * 230f + sin(t * (0.21f + 0.05f * j) + j) * 26f
            val by = 196f + Terrain.rand(j, 6, 219) * 90f + sin(t * (0.33f + 0.04f * j) + j * 2.3f) * 12f
            val bl = 0.5f + 0.5f * sin(t * (1.1f + 0.3f * (j % 4)) + j * 1.3f)
            if (bl < 0.35f) continue
            val fx = Math.round(bx).toFloat(); val fy2 = Math.round(by).toFloat()
            flat.color = FIREFLY; flat.alpha = (bl * 70f).toInt()
            c.drawRect(fx - 1f, fy2 - 1f, fx + 2f, fy2 + 2f, flat)
            flat.alpha = (bl * 255f).toInt()
            c.drawRect(fx, fy2, fx + 1f, fy2 + 1f, flat)
        }

        // Ateşin ışığı: çevresini ısıtan, titreyen hale
        val fl = 0.72f + 0.28f * Terrain.rand(tick, 3, 151)
        val gr = 44f * (0.94f + 0.06f * fl)
        pixel.alpha = (255f * fl).toInt()
        dst.set(FIRE_X - gr * 1.3f, FIRE_Y - 14f - gr * 0.8f, FIRE_X + gr * 1.3f, FIRE_Y - 14f + gr * 0.8f)
        c.drawBitmap(fireGlow!!, null, dst, pixel)
        pixel.alpha = 255

        // Duman: alevin üstünden kıvrılarak yükselir, genişleyip dağılır
        for (j in 0 until 7) {
            val sp = 0.09f + 0.012f * (j % 3)
            val ph = (t * sp + j * 0.143f) % 1f
            val x = FIRE_X + 2f + sin(ph * 5.5f + j) * (3f + 9f * ph) + 14f * ph * ph
            val y = FIRE_Y - 30f - ph * 96f
            val r = Math.round(2f + 4f * ph).toFloat()
            flat.color = SMOKE; flat.alpha = ((if (ph < 0.15f) ph / 0.15f else 1f - ph) * 70f).toInt()
            val sx = Math.round(x).toFloat(); val sy = Math.round(y).toFloat()
            c.drawRect(sx - r, sy - r / 2f, sx + r, sy + r / 2f, flat)
            c.drawRect(sx - r / 2f, sy - r, sx + r / 2f, sy + r, flat)
        }
        // Alev: tabandan yukarı daralan, her tikte değişen diller (tablodaki alevin üstüne biner)
        for (row in 0 until 22) {
            val f = row / 22f
            val wide = (11f * (1f - f) * (1f - f * 0.3f)) * (0.65f + 0.55f * Terrain.rand(tick, row, 153))
            val sway = (Terrain.rand(tick / 2, row / 3, 155) - 0.5f) * row * 0.45f
            flat.color = if (f < 0.3f) FIRE_CORE else if (f < 0.62f) FIRE_MID else FIRE_TIP
            flat.alpha = (255f - f * 120f).toInt()
            val y = Math.round(FIRE_Y - row).toFloat()
            val l0 = Math.round(FIRE_X + sway - wide / 2f).toFloat()
            c.drawRect(l0, y - 1f, maxOf(l0 + 1f, Math.round(FIRE_X + sway + wide / 2f).toFloat()), y, flat)
        }
        // Kıvılcımlar: alevden kopup savrularak yükselir, soğuyup söner
        for (j in 0 until 16) {
            val sp = 0.2f + 0.05f * (j % 4)
            val ph = (t * sp + j * 0.31f) % 1f
            val lap = (t * sp + j * 0.31f).toInt()
            val x = FIRE_X + (Terrain.rand(j, lap, 157) - 0.5f) * 14f + sin(ph * 7f + j) * (3f + 10f * ph)
            val y = FIRE_Y - 12f - ph * (50f + 46f * Terrain.rand(j, lap, 159))
            flat.color = if (ph < 0.35f) FIRE_CORE else if (ph < 0.7f) FIRE_MID else FIRE_TIP
            flat.alpha = if (ph > 0.6f) ((1f - ph) / 0.4f * 255f).toInt() else 255
            val sz = if (ph < 0.3f && j % 3 == 0) 2f else 1f
            c.drawRect(Math.round(x).toFloat(), Math.round(y).toFloat(), Math.round(x) + sz, Math.round(y) + sz, flat)
        }
        c.restore()
        flat.alpha = 255
    }

    /**
     * Ana menü: solda başlık ve düğmeler, sağda canlı sahnedeki kahraman. Sol taraf yazılar okunsun diye basamak basamak
     * kararır (yumuşak geçiş yerine piksel tarzı şeritler).
     */
    private fun drawMenu(c: Canvas) {
        // Soldan sağa açılan karartma
        if (menuShadeW != viewW) {
            menuShadeW = viewW
            menuShade.shader = android.graphics.LinearGradient(0f, 0f, viewW * 0.5f, 0f,
                (MENU_DIM and 0x00FFFFFF) or (170 shl 24), MENU_DIM and 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, viewW * 0.5f, UI_H, menuShade)
        val l = padL + 72f
        // Başlık
        slideIn(c, 0, 0f, -50f) {
            font(pxBold, 196f, GOLD, Paint.Align.LEFT, spacing = 0.08f)
            shadowText(c, "AKIN", l - 6f, 318f, 8f)
        }
        // Başlığın altındaki çizgi soldan sağa açılır
        val ln = 560f * ease((screenAge - 0.2f) / 0.45f)
        flat.color = GOLD
        c.drawRect(l, 356f, l + ln, 356f + P, flat)
        flat.color = GOLD_DARK
        c.drawRect(l, 356f + P, l + ln, 356f + P + 3f, flat)

        btnPlay.set(l, 400f, l + 560f, 514f)
        btnStory.set(l, 534f, l + 560f, 636f)
        btnUpgrades.set(l, 656f, l + 560f, 758f)
        btnMenuSettings.set(l, 778f, l + 560f, 880f)
        slideIn(c, 2, -110f, 0f) { button(c, btnPlay, "OYNA", primary = true, size = 48f) }
        slideIn(c, 3, -110f, 0f) { button(c, btnStory, "HİKÂYE", size = 40f) }
        // Yükseltmeler: sağında cüzdandaki sikke
        slideIn(c, 4, -110f, 0f) { pressable(c, btnUpgrades) {
            pixel.alpha = 255
            nine(c, uiBtn2, btnUpgrades.left, btnUpgrades.top, btnUpgrades.right, btnUpgrades.bottom, 12, UI_S)
            font(pxBold, 40f, CREAM, Paint.Align.LEFT, spacing = 0.08f)
            c.drawText("YÜKSELTMELER", btnUpgrades.left + 36f, btnUpgrades.centerY() + 14f, text)
            font(pxBold, 32f, GOLD, Paint.Align.RIGHT)
            c.drawText("$wallet", btnUpgrades.right - 30f, btnUpgrades.centerY() + 12f, text)
            icon(c, coin, btnUpgrades.right - 30f - text.measureText("$wallet") - 10f - 40f, btnUpgrades.centerY() - 20f, 40f)
        } }
        slideIn(c, 5, -110f, 0f) { button(c, btnMenuSettings, "AYARLAR", size = 40f) }

        // Rekor
        slideIn(c, 6, 0f, 30f) {
            font(pxMed, 24f, MUTED, Paint.Align.LEFT, spacing = 0.14f)
            shadowText(c, "EN İYİ SÜRE", l, 940f, 2f)
            font(pxBold, 40f, CREAM, Paint.Align.LEFT)
            shadowText(c, recordText, l, 990f, 3f)
        }
        // Sürüm
        font(pxReg, 24f, MUTED, Paint.Align.RIGHT)
        shadowText(c, "Sürüm ${BuildConfig.VERSION_NAME}", viewW - padR, UI_H - 40f, 2f)
    }

    /** Bir yükseltmenin [lv]. kademedeki değeri, kartta gösterilecek biçimde. */
    private fun upValue(k: Int, lv: Int): String = when (k) {
        World.UP_HP -> "${(World.HERO_HP + World.UP_HP_STEP * lv).toInt()} can"
        World.UP_ARMOR -> "%${Math.round(World.UP_ARMOR_STEP * lv * 100f)} az hasar"
        World.UP_SPEED -> "%${Math.round(World.UP_SPEED_STEP * lv * 100f)} hız"
        else -> "%${Math.round(World.UP_ATTACK_STEP * lv * 100f)} kılıç hasarı"
    }

    /**
     * Kalıcı yükseltmeler, kuşam ekranı gibi: ortada kahraman, iki yanında dört yuva (solda saldırı ve hız, sağda zırh
     * ve can). Yuvaya dokununca seçilir; sağdaki panelde seçilenin adı, şimdiki ve sonraki değeri, kademe noktaları ve
     * fiyat düğmesi görünür. Sikke yetmiyorsa düğme soluk durur, son kademede "TAM" yazar. Üstte cüzdan.
     */
    private fun drawUpgrades(c: Canvas) {
        val sheetW = 860f; val infoW = 560f; val gapW = 40f
        val l = (viewW - sheetW - gapW - infoW) / 2f
        val top = 210f; val bottom = 960f
        font(pxBold, 64f, GOLD, Paint.Align.LEFT, spacing = 0.06f)
        shadowText(c, "YÜKSELTMELER", l, 156f, 4f)
        // Cüzdan ve kapat: sağ üstte
        val r = l + sheetW + gapW + infoW
        btnClose.set(r - 96f, 80f, r, 176f)
        closeButton(c, btnClose)
        font(pxBold, 48f, CREAM, Paint.Align.RIGHT)
        shadowText(c, "$wallet", btnClose.left - 36f, 146f, 3f)
        icon(c, coin, btnClose.left - 36f - text.measureText("$wallet") - 14f - 56f, 100f, 56f)

        // Kuşam paneli
        pixel.alpha = 255
        nine(c, uiWindow, l, top, l + sheetW, bottom, 26, UI_S)
        val cx = l + sheetW / 2f
        // Kahramanın durduğu niş: taş oyuk, ayak altında gölge
        nine(c, uiSlot, cx - 190f, top + 60f, cx + 190f, bottom - 60f, 14, UI_S)
        fill.color = SHADOW
        c.drawOval(cx - 120f, bottom - 196f, cx + 120f, bottom - 150f, fill)
        // Kahraman: bekleme animasyonu, öne dönük, büyütülmüş
        val col = (windTime / IDLE_FRAME).toInt() % IDLE_FRAMES
        src.set(col * CELL, 2 * CELL, (col + 1) * CELL, 3 * CELL)
        val hs = UP_HERO * CELL
        pixel.colorFilter = null; pixel.alpha = 255
        dst.set(cx - hs / 2f, bottom - 172f - FOOT_Y * UP_HERO, cx + hs / 2f, bottom - 172f - FOOT_Y * UP_HERO + hs)
        c.drawBitmap(heroIdle, src, dst, pixel)

        // Yuvalar: solda saldırı (üst) ve hız (alt), sağda zırh (üst) ve can (alt)
        for (j in 0 until World.UP_COUNT) {
            val k = UP_SLOT[j]
            val left = j < 2
            val sx = if (left) l + 56f else l + sheetW - 56f - UP_SLOT_W
            val sy = if (j % 2 == 0) top + 130f else top + 430f
            val s = upCards[k]
            s.set(sx, sy, sx + UP_SLOT_W, sy + UP_SLOT_W)
            val sel = k == upSel
            val lv = upLevel[k]
            // Yuvayı nişe bağlayan çizgi
            flat.color = if (sel) GOLD else GOLD_DARK
            if (left) c.drawRect(s.right, s.centerY() - 3f, cx - 190f, s.centerY() + 3f, flat)
            else c.drawRect(cx + 190f, s.centerY() - 3f, s.left, s.centerY() + 3f, flat)
            // Seçili yuvanın çevresinde altın çerçeve
            c.save()
            val ps = 1f - 0.05f * pressOf(s) + (if (sel) 0.1f * buyT else 0f)
            c.scale(ps, ps, s.centerX(), s.centerY())
            // Seçili yuvanın çevresindeki altın çerçeve nabız gibi atar; satın alınınca genişleyip söner
            if (sel) { val g = 8f + Math.round(kotlin.math.sin(uiTime * 4f) * 1.2f) * 3f + 18f * buyT; box(c, s.left - g, s.top - g, s.right + g, s.bottom + g, GOLD_LIGHT) }
            pixel.alpha = 255
            nine(c, uiSlot, s.left, s.top, s.right, s.bottom, 14, 2.4f)
            pixel.colorFilter = null
            dst.set(s.left + 30f, s.top + 30f, s.right - 30f, s.bottom - 30f)
            c.drawBitmap(upIcons[k], null, dst, pixel)
            c.restore()
            // Kademe rozeti: yuvanın sağ alt köşesinde
            stretch(c, uiDot, s.right - 64f, s.bottom - 48f, s.right + 14f, s.bottom + 14f)
            font(pxBold, 30f, if (lv >= World.UP_MAX) GOLD_LIGHT else CREAM, Paint.Align.CENTER)
            c.drawText("$lv", s.right - 26f, s.bottom - 5f, text)
            font(pxMed, 26f, if (sel) GOLD else MUTED, Paint.Align.CENTER, spacing = 0.08f)
            c.drawText(UP_NAME[k], s.centerX(), s.bottom + 48f, text)
        }

        // Bilgi paneli: seçili yükseltme
        val k = upSel
        val il = l + sheetW + gapW
        pixel.alpha = 255
        nine(c, uiWindow, il, top, il + infoW, bottom, 26, UI_S)
        val lv = upLevel[k]
        val maxed = lv >= World.UP_MAX
        val cost = if (maxed) 0 else World.UP_COST[lv]
        val can = !maxed && wallet >= cost
        val icx = il + infoW / 2f
        nine(c, uiSlot, icx - 100f, top + 54f, icx + 100f, top + 250f, 14, 2.6f)
        // Satın alınınca simge büyüyüp geri oturur
        val ig = 68f * (1f + 0.3f * buyT)
        pixel.colorFilter = null
        dst.set(icx - ig, top + 152f - ig, icx + ig, top + 152f + ig)
        c.drawBitmap(upIcons[k], null, dst, pixel)
        font(pxBold, 52f, CREAM, Paint.Align.CENTER, spacing = 0.06f)
        c.drawText(UP_NAME[k], icx, top + 316f, text)
        font(pxReg, 28f, MUTED, Paint.Align.CENTER)
        c.drawText(UP_TEXT[k], icx, top + 360f, text)
        // Şimdiki ve sonraki değer
        fill.color = LINE
        c.drawRect(il + 48f, top + 392f, il + infoW - 48f, top + 394f, fill)
        font(pxMed, 26f, MUTED, Paint.Align.LEFT, spacing = 0.1f)
        c.drawText("ŞİMDİ", il + 48f, top + 440f, text)
        font(pxBold, 34f, CREAM, Paint.Align.RIGHT)
        c.drawText(upValue(k, lv), il + infoW - 48f, top + 442f, text)
        if (!maxed) {
            font(pxMed, 26f, MUTED, Paint.Align.LEFT, spacing = 0.1f)
            c.drawText("SONRAKİ", il + 48f, top + 494f, text)
            font(pxBold, 34f, GOLD_LIGHT, Paint.Align.RIGHT)
            c.drawText(upValue(k, lv + 1), il + infoW - 48f, top + 496f, text)
        }
        // Kademe noktaları
        val dot = 30f; val gap = 12f
        var dx = icx - (World.UP_MAX * dot + (World.UP_MAX - 1) * gap) / 2f
        for (m in 0 until World.UP_MAX) {
            // Yeni dolan nokta büyüyerek gelir
            val nd = if (m == lv - 1) 9f * buyT else 0f
            flat.color = if (m < lv) (if (nd > 0.5f) GOLD_LIGHT else GOLD) else INK
            c.drawRect(dx - nd, top + 540f - nd, dx + dot + nd, top + 540f + dot + nd, flat)
            if (m >= lv) { flat.color = GOLD_DARK; c.drawRect(dx, top + 540f + dot - 5f, dx + dot, top + 540f + dot, flat) }
            dx += dot + gap
        }
        // Fiyat düğmesi
        val b = upBuy[0]
        b.set(il + 48f, bottom - 150f, il + infoW - 48f, bottom - 44f)
        // Sikke yetmeyince düğme iki yana sallanır
        c.save()
        c.translate(kotlin.math.sin(denyT * 22f) * 16f * denyT, 0f)
        pressable(c, b) {
        if (maxed) {
            pixel.alpha = 255
            nine(c, uiBtn2, b.left, b.top, b.right, b.bottom, 12, UI_S)
            font(pxBold, 40f, GOLD_LIGHT, Paint.Align.CENTER, spacing = 0.1f)
            c.drawText("TAM", b.centerX(), b.centerY() + 14f, text)
        } else {
            pixel.alpha = if (can) 255 else 150
            nine(c, if (can) uiBtn1 else uiBtn2, b.left, b.top, b.right, b.bottom, 12, UI_S)
            pixel.alpha = 255
            val label = if (can) "YÜKSELT" else "SİKKE YETMİYOR"
            font(pxBold, if (can) 40f else 30f, if (can) GOLD_LIGHT else MUTED, Paint.Align.LEFT, spacing = 0.06f)
            val lw = text.measureText(label)
            font(pxBold, 40f, if (can) GOLD_LIGHT else MUTED, Paint.Align.LEFT)
            val tw = text.measureText("$cost")
            var sx = b.centerX() - (lw + 30f + 44f + 10f + tw) / 2f
            font(pxBold, if (can) 40f else 30f, if (can) GOLD_LIGHT else MUTED, Paint.Align.LEFT, spacing = 0.06f)
            c.drawText(label, sx, b.centerY() + (if (can) 14f else 11f), text)
            sx += lw + 30f
            pixel.alpha = if (can) 255 else 130
            icon2(c, coin, sx, b.centerY() - 22f, 44f)
            pixel.alpha = 255
            font(pxBold, 40f, if (can) GOLD_LIGHT else MUTED, Paint.Align.LEFT)
            c.drawText("$cost", sx + 54f, b.centerY() + 14f, text)
        }
        }
        c.restore()
    }

    /** [icon] gibi, ama çizim boyasının saydamlığına dokunmaz (soluk çizilebilsin). */
    private fun icon2(c: Canvas, b: Bitmap, x: Float, y: Float, h: Float) {
        val w = h * b.width / b.height
        dst.set(x, y, x + w, y + h)
        c.drawBitmap(b, null, dst, pixel)
    }

    /** Sahnenin resmi: bellekte yalnızca gösterilen resim tutulur (film uzun, resimler büyük). */
    private fun sceneBitmap(id: Int): Bitmap {
        sceneBmp[id]?.let { return it }
        sceneBmp.clear()
        return raw(id).also { sceneBmp[id] = it }
    }

    /**
     * İzlenen sahne. Resim ekranı doldurur ve çok yavaş yana kayar (piksel piksel, yumuşatılmadan); üstünde sahneye göre
     * kül, yağmur, kıvılcım, kar ya da lanetin yeşil tozu uçuşur; altta yazılar harf harf açılır.
     */
    private fun drawScene(c: Canvas) {
        val sl = slides[slideI]
        if (sl.image != 0) {
            val b = sceneBitmap(sl.image)
            // Resim ekrandan biraz geniş tutulur ve o payda yavaşça kayar (her sahne öbürünün tersine)
            val sc = maxOf(viewW / b.width, (UI_H - 2f * SCENE_BAR) / b.height) * SCENE_ZOOM
            val w = b.width * sc; val h = b.height * sc
            val room = (w - viewW) / 2f
            val dir = if (slideI % 2 == 0) 1f else -1f
            // Kayma tam ekran pikseline oturtulur: piksel art titremez
            val pan = Math.round(dir * room * (minOf(1f, slideAge / SCENE_PAN) * 2f - 1f) * us) / us
            dst.set((viewW - w) / 2f + pan, (UI_H - h) / 2f, (viewW + w) / 2f + pan, (UI_H + h) / 2f)
            pixel.colorFilter = null; pixel.alpha = 255
            c.drawBitmap(b, null, dst, pixel)
            drawSceneFx(c, sl.fx)
        }
        // Sinema şeritleri ve yazının arkasındaki karartma
        flat.color = 0xFF000000.toInt()
        c.drawRect(0f, 0f, viewW, SCENE_BAR, flat)
        c.drawRect(0f, UI_H - SCENE_BAR, viewW, UI_H, flat)
        if (sl.image == 0) {
            // Perde başlığı: siyah üstünde numara, ad ve açılan altın çizgi
            val a = ease((slideAge - SCENE_FADE * 0.5f) / 0.8f)
            font(pxMed, 34f, GOLD, Paint.Align.CENTER, spacing = 0.3f)
            text.alpha = (255 * a).toInt()
            c.drawText(sl.sub, viewW / 2f, UI_H / 2f - 70f, text)
            font(pxBold, 96f, CREAM, Paint.Align.CENTER, spacing = 0.1f)
            text.alpha = (255 * a).toInt()
            c.drawText(sl.title, viewW / 2f, UI_H / 2f + 40f, text)
            flat.color = GOLD
            val ln = 260f * ease((slideAge - 0.9f) / 0.9f)
            c.drawRect(viewW / 2f - ln, UI_H / 2f + 84f, viewW / 2f + ln, UI_H / 2f + 84f + P, flat)
        } else {
            if (sceneShadeH != UI_H) {
                sceneShadeH = UI_H
                sceneShade.shader = android.graphics.LinearGradient(0f, UI_H - 440f, 0f, UI_H - SCENE_BAR, 0x00000000, 0xEE000000.toInt(), android.graphics.Shader.TileMode.CLAMP)
            }
            c.drawRect(0f, UI_H - 440f, viewW, UI_H - SCENE_BAR, sceneShade)
            // Yazılar: önceki satırlar soluk, yazılan satır açık; harfler sırayla belirir
            val n = lineI + 1
            var y = UI_H - SCENE_BAR - 64f - (n - 1) * 66f
            for (j in 0 until n) {
                val full = sl.lines[j]
                val shown = if (j < lineI) full else full.substring(0, lineChars.toInt().coerceIn(0, full.length))
                font(pxMed, 42f, if (j < lineI) MUTED else CREAM, Paint.Align.LEFT)
                // Satır ortalanır ama harfler açılırken yerinden oynamaz
                val x0 = viewW / 2f - text.measureText(full) / 2f
                shadowText(c, shown, x0, y, 3f)
                y += 66f
            }
        }
        // Filmin neresinde olunduğu: altta ince altın çizgi
        flat.color = GOLD_DARK
        c.drawRect(0f, UI_H - 6f, viewW * (slideI + minOf(1f, slideAge / 10f)) / slides.size, UI_H, flat)
        // Çıkış düğmesi (kalınan yer saklanır)
        btnSkip.set(viewW - padR - 200f, SCENE_BAR + 24f, viewW - padR, SCENE_BAR + 104f)
        pixel.alpha = 170
        button(c, btnSkip, "ÇIK", size = 30f)
        pixel.alpha = 255
        // Sahneler arasında kararma; şimşekli sahnelerde ara ara beyaz parlama
        val f = if (slideLeave >= 0f) slideLeave / SCENE_FADE else 1f - minOf(1f, slideAge / SCENE_FADE)
        if (f > 0f) { flat.color = 0xFF000000.toInt(); flat.alpha = (255 * f.coerceIn(0f, 1f)).toInt(); c.drawRect(0f, 0f, viewW, UI_H, flat); flat.alpha = 255 }
    }
    private val sceneShade = Paint()
    private var sceneShadeH = 0f

    /** Sahnenin havası: [fx] türüne göre uçuşan parçacıklar (hepsi piksel ızgarasına oturur). */
    private fun drawSceneFx(c: Canvas, fx: Int) {
        if (fx == Story.FX_NONE) return
        val t = uiTime
        val n = when (fx) { Story.FX_RAIN, Story.FX_STORM -> 70; Story.FX_SNOW -> 46; else -> 30 }
        for (k in 0 until n) {
            val r1 = Terrain.rand(k, 1, 91); val r2 = Terrain.rand(k, 2, 93); val r3 = Terrain.rand(k, 3, 97); val r4 = Terrain.rand(k, 4, 99)
            var x: Float; var y: Float; var z = if (k % 3 == 0) 6f else 3f; var zh = z
            when (fx) {
                Story.FX_RAIN, Story.FX_STORM -> {
                    // Yağmur: eğik, hızlı çizgiler
                    val sp = 900f + r3 * 500f
                    y = (r2 * UI_H + t * sp) % UI_H
                    x = ((r1 * (viewW + 300f) - y * 0.25f) % (viewW + 300f) + viewW + 300f) % (viewW + 300f) - 150f
                    z = 3f; zh = 24f + r4 * 24f
                    flat.color = RAIN; flat.alpha = (50 + 70 * r4).toInt()
                }
                Story.FX_SNOW -> {
                    val sp = 40f + r3 * 60f
                    y = (r2 * UI_H + t * sp) % UI_H
                    x = ((r1 * viewW + kotlin.math.sin(t * 0.8f + k) * 30f + t * 14f) % viewW + viewW) % viewW
                    flat.color = CREAM; flat.alpha = (90 + 110 * r4).toInt()
                }
                else -> {
                    // Kül, kıvılcım, toz: yavaşça yükselip yana süzülür
                    val sp = (if (fx == Story.FX_EMBER) 46f else 16f) + r3 * 26f
                    y = ((r2 * UI_H - t * sp + kotlin.math.sin(t * 0.7f + k) * 18f) % UI_H + UI_H) % UI_H
                    x = ((r1 * viewW + t * sp * 0.8f) % (viewW + 40f)) - 20f
                    flat.color = when (fx) { Story.FX_EMBER -> EMBER; Story.FX_GREEN -> CURSE; Story.FX_DUST -> GOLD_LIGHT; else -> CREAM }
                    val tw = 0.6f + 0.4f * kotlin.math.sin(t * 3f + k * 1.7f)
                    flat.alpha = ((if (fx == Story.FX_ASH) 40 + 70 * r4 else 90 + 130 * r4) * tw).toInt()
                }
            }
            val gx = Math.round(x / 3f) * 3f; val gy = Math.round(y / 3f) * 3f
            c.drawRect(gx, gy, gx + z, gy + zh, flat)
        }
        flat.alpha = 255
        if (fx == Story.FX_STORM) {
            // Şimşek: birkaç saniyede bir kısa, çift parlama
            val ph = (t + slideI * 1.3f) % 5.5f
            val a = if (ph < 0.08f) 0.5f else if (ph in 0.16f..0.3f) 0.3f * (1f - (ph - 0.16f) / 0.14f) else 0f
            if (a > 0f) { flat.color = 0xFFDCE8FF.toInt(); flat.alpha = (255 * a).toInt(); c.drawRect(0f, SCENE_BAR, viewW, UI_H - SCENE_BAR, flat); flat.alpha = 255 }
        }
    }

    /** Yarıda kalan film: kaldığın yerden mi, baştan mı. */
    private fun drawStoryAsk(c: Canvas) {
        val p = panel(c, 760f, 520f)
        val l = p.left; val t = p.top
        title(c, "HİKÂYE", p.centerX(), t + 64f + 56f)
        btnStoryClose.set(p.right - 64f - 96f, t + 50f, p.right - 64f, t + 146f)
        closeButton(c, btnStoryClose)
        btnStoryGo.set(l + 64f, t + 190f, l + 696f, t + 310f)
        btnStoryNew.set(l + 64f, t + 334f, l + 696f, t + 454f)
        button(c, btnStoryGo, "KALDIĞIN YERDEN", primary = true, size = 38f)
        button(c, btnStoryNew, "BAŞTAN İZLE", size = 38f)
    }

    private fun drawPause(c: Canvas) {
        val p = panel(c, 760f, 646f)
        val l = p.left; val t = p.top
        title(c, "DURAKLATILDI", p.centerX(), t + 64f + 56f)
        btnResume.set(l + 64f, t + 174f, l + 696f, t + 294f)
        btnSettings.set(l + 64f, t + 318f, l + 696f, t + 438f)
        btnToMenu.set(l + 64f, t + 462f, l + 696f, t + 582f)
        button(c, btnResume, "DEVAM ET", primary = true)
        button(c, btnSettings, "AYARLAR")
        button(c, btnToMenu, "ANA MENÜ")
    }

    private fun drawOver(c: Canvas) {
        refreshStats()
        val p = panel(c, 1240f, 630f)
        val l = p.left + 64f; val r = p.right - 64f; val t = p.top
        title(c, "OYUN BİTTİ", p.centerX(), t + 64f + 66f, 76f)

        // Sonuçlar: iki çizgi arasında süre ve öldürme
        val y = t + 200f
        fill.color = LINE
        c.drawRect(l, y, r, y + 2f, fill)
        c.drawRect(l, y + 192f, r, y + 194f, fill)
        val c1 = l + (r - l) / 6f; val c2 = l + (r - l) / 2f; val c3 = l + (r - l) * 5f / 6f
        font(pxMed, 28f, MUTED, Paint.Align.CENTER, spacing = 0.14f)
        c.drawText("SÜRE", c1, y + 64f, text)
        c.drawText("ÖLDÜRME", c2, y + 64f, text)
        c.drawText("SİKKE", c3, y + 64f, text)
        font(pxBold, 76f, CREAM, Paint.Align.CENTER)
        val cf = ease((screenAge - 0.45f) / 0.9f)
        val tt = if (cf < 1f) clock((world.time.toInt() * cf).toInt()) else timeText
        val kt = if (cf < 1f) (world.kills * cf).toInt().toString() else killsText
        val ct = if (cf < 1f) (world.coins * cf).toInt().toString() else coinsText
        c.drawText(tt, c1, y + 142f, text)
        c.drawText(kt, c2 + 32f, y + 142f, text)
        icon(c, skull, c2 + 32f - text.measureText(kt) / 2f - 14f - 48f, y + 142f - 58f, 58f)
        c.drawText(ct, c3 + 36f, y + 142f, text)
        icon(c, coin, c3 + 36f - text.measureText(ct) / 2f - 14f - 58f, y + 142f - 58f, 58f)

        btnAgain.set(p.centerX() - 20f - 480f, t + 446f, p.centerX() - 20f, t + 566f)
        btnToMenu.set(p.centerX() + 20f, t + 446f, p.centerX() + 20f + 480f, t + 566f)
        button(c, btnAgain, "TEKRAR OYNA", primary = true)
        button(c, btnToMenu, "ANA MENÜ")
    }

    private fun drawSettings(c: Canvas) {
        val p = panel(c, 1240f, 924f)
        val l = p.left + 72f; val r = p.right - 72f; val t = p.top
        title(c, "AYARLAR", p.centerX(), t + 56f + 78f)

        // Kapat
        btnClose.set(r - 112f, t + 56f, r, t + 168f)
        closeButton(c, btnClose)

        // FPS göstergesi
        val y1 = t + 192f
        rowFps.set(l, y1, r, y1 + 124f)
        font(pxMed, 36f, CREAM, Paint.Align.LEFT)
        c.drawText("FPS göstergesi", l, y1 + 75f, text)
        toggle(c, r - 136f, y1 + 26f, knobFps)
        fill.color = LINE
        c.drawRect(l, y1 + 122f, r, y1 + 124f, fill)

        // Müzik
        val ym = y1 + 136f
        rowMusic.set(l, ym, r, ym + 124f)
        font(pxMed, 36f, CREAM, Paint.Align.LEFT)
        c.drawText("Müzik", l, ym + 75f, text)
        toggle(c, r - 136f, ym + 26f, knobMusic)
        fill.color = LINE
        c.drawRect(l, ym + 122f, r, ym + 124f, fill)

        // Müzik düzeyi: kaydırıcı (müzik kapalıyken soluk). Parmakla sürüklenir ya da ray üstünde bir yere dokunulur.
        val yv = ym + 136f
        font(pxMed, 36f, if (musicOn) CREAM else MUTED, Paint.Align.LEFT)
        c.drawText("Müzik düzeyi", l, yv + 75f, text)
        volBar.set(r - VOL_W, yv + 52f, r, yv + 72f)
        val kx = volBar.left + volBar.width() * musicVol / 100f
        pixel.alpha = 255
        nine(c, uiBar2, volBar.left - 14f, volBar.top - 14f, volBar.right + 14f, volBar.bottom + 14f, 8, 2.4f)
        if (musicVol > 0) { flat.color = if (musicOn) GOLD else GOLD_DARK; c.drawRect(volBar.left, volBar.top + 3f, kx, volBar.bottom - 3f, flat) }
        // Topuz
        pixel.alpha = if (musicOn) 255 else 170
        val kg = if (volPointer != -1 && volWhich == 0) 1.18f else 1f
        stretch(c, uiKnob, kx - 26f * kg, yv + 62f - 36f * kg, kx + 26f * kg, yv + 62f + 36f * kg)
        pixel.alpha = 255
        font(pxMed, 30f, if (musicOn) CREAM else MUTED, Paint.Align.RIGHT)
        c.drawText("$musicVol", volBar.left - 36f, yv + 73f, text)
        fill.color = LINE
        c.drawRect(l, yv + 122f, r, yv + 124f, fill)

        // Efekt düzeyi: ikinci kaydırıcı (ses efektleri ve ortam sesleri)
        val ye = yv + 136f
        font(pxMed, 36f, CREAM, Paint.Align.LEFT)
        c.drawText("Efekt düzeyi", l, ye + 75f, text)
        sfxBar.set(r - VOL_W, ye + 52f, r, ye + 72f)
        val ex = sfxBar.left + sfxBar.width() * sfxVol / 100f
        pixel.alpha = 255
        nine(c, uiBar2, sfxBar.left - 14f, sfxBar.top - 14f, sfxBar.right + 14f, sfxBar.bottom + 14f, 8, 2.4f)
        if (sfxVol > 0) { flat.color = GOLD; c.drawRect(sfxBar.left, sfxBar.top + 3f, ex, sfxBar.bottom - 3f, flat) }
        val eg = if (volPointer != -1 && volWhich == 1) 1.18f else 1f
        stretch(c, uiKnob, ex - 26f * eg, ye + 62f - 36f * eg, ex + 26f * eg, ye + 62f + 36f * eg)
        font(pxMed, 30f, CREAM, Paint.Align.RIGHT)
        c.drawText("$sfxVol", sfxBar.left - 36f, ye + 73f, text)
        fill.color = LINE
        c.drawRect(l, ye + 122f, r, ye + 124f, fill)

        // Güncelleme denetimi
        val y2 = ye + 136f
        val st = Updater.state
        font(pxMed, 36f, CREAM, Paint.Align.LEFT)
        c.drawText("Güncelleme denetimi", l, y2 + 58f, text)
        font(pxReg, 26f, MUTED, Paint.Align.LEFT)
        c.drawText(when (st) {
            is UpdateState.Available -> "Sürüm ${BuildConfig.VERSION_NAME} · yeni sürüm ${st.info.name}"
            is UpdateState.Downloading -> "Sürüm ${BuildConfig.VERSION_NAME} · indiriliyor %${st.percent}"
            is UpdateState.UpToDate -> "Sürüm ${BuildConfig.VERSION_NAME} · güncel"
            is UpdateState.Failed -> "Sürüm ${BuildConfig.VERSION_NAME} · denetlenemedi"
            else -> "Sürüm ${BuildConfig.VERSION_NAME}"
        }, l, y2 + 96f, text)
        val label = when (st) {
            is UpdateState.Available -> "GÜNCELLE"
            is UpdateState.Checking -> "BEKLE"
            is UpdateState.Downloading -> "İNİYOR"
            is UpdateState.Installing -> "KURULUYOR"
            else -> "DENETLE"
        }
        btnUpdate.set(r - 300f, y2 + 14f, r, y2 + 110f)
        button(c, btnUpdate, label, primary = st is UpdateState.Available, size = 30f)
    }

    /** Anahtar: [t] 0 kapalı .. 1 açık; topuz arada yumuşakça kayar, yuvası açıldıkça altınla dolar. */
    private fun toggle(c: Canvas, x: Float, y: Float, t: Float) {
        val on = t > 0.5f
        pixel.alpha = 255
        stretch(c, uiToggle, x - 10f, y - 4f, x + 146f, y + 76f)
        val kx = x + 14f + Math.round(64f * t / 3f) * 3f
        if (t > 0.02f) { flat.color = GOLD_DARK; flat.alpha = 200; c.drawRect(x + 22f, y + 22f, kx + 25f, y + 50f, flat); flat.alpha = 255 }
        stretch(c, uiDot, kx, y + 10f, kx + 50f, y + 62f)
        flat.color = if (on) GOLD_LIGHT else MUTED
        c.drawRect(kx + 17f, y + 28f, kx + 33f, y + 44f, flat)
    }

    private fun font(face: Typeface, size: Float, color: Int, align: Paint.Align, spacing: Float = 0f) {
        text.typeface = face
        text.textSize = size * FONT_SCALE
        text.color = color
        text.textAlign = align
        text.letterSpacing = spacing
    }

    /** Oyun üstündeki yazılar: tasarımdaki gibi altında koyu gölge. */
    private fun shadowText(c: Canvas, s: String, x: Float, y: Float, off: Float) {
        val col = text.color
        val a = col ushr 24
        text.color = TEXT_SHADOW
        // Solarak beliren yazının gölgesi de onunla solar
        if (a < 255) text.alpha = text.alpha * a / 255
        c.drawText(s, x, y + off, text)
        text.color = col
        c.drawText(s, x, y, text)
    }

    private companion object {
        // Tasarımdaki ölçüler (2340x1080 ekran)
        const val STICK_BASE = 170f
        const val STICK_KNOB = 70f
        const val STICK_TRAVEL = 100f
        /** Joystick'in tutulabildiği alan: taban yarıçapının katı. */
        const val STICK_REACH = 1.5f
        /** Arayüzün birim yüksekliği (tasarımdaki ekran). */
        const val UI_H = 1080f
        /** Arayüz takımında bir görsel pikselinin arayüz birimi; gösterge portresinin büyütmesi ve çubuk genişlikleri. */
        const val UI_S = 3f
        const val HUD_AV = 2.7f
        const val HUD_HP_W = 470f
        const val HUD_XP_W = 380f
        /** Yükseltme kartlarının boyutu, aralığı ve adları (World'deki sırayla). */
        const val UP_SLOT_W = 170f
        /** Yükseltme ekranında kahramanın büyütmesi (bir sanat pikseli kaç arayüz birimi). */
        const val UP_HERO = 7f
        val UP_NAME = arrayOf("CAN", "ZIRH", "HIZ", "SALDIRI")
        val UP_TEXT = arrayOf("Azami canı artırır", "Alınan hasarı azaltır", "Yürüme hızını artırır", "Kılıcın hasarını artırır")
        /** Yuvaların dizilişi: sol üst, sol alt, sağ üst, sağ alt. */
        val UP_SLOT = intArrayOf(World.UP_ATTACK, World.UP_SPEED, World.UP_ARMOR, World.UP_HP)
        /** Müzik düzeyleri: menü, oyun ve pencere açıkken oyunun kısılma oranı. */
        /** Müzik kaydırıcısının ray uzunluğu (arayüz birimi). */
        const val VOL_W = 460f
        // Hikâye: sahnelerde harf hızı (harf/sn), satır bitince bekleme, sahneler arası kararma, sinema şeridi
        const val MUSIC_STORY = 1f
        const val SCENE_CPS = 28f
        const val SCENE_HOLD = 2.2f
        const val SCENE_FADE = 0.8f
        const val SCENE_BAR = 40f
        /** Resim ekrandan bu kadar geniş tutulur; fazlası yavaş kayma payıdır. */
        const val SCENE_ZOOM = 1.05f
        /** Kaymanın bir uçtan öbür uca süresi (sn). */
        const val SCENE_PAN = 16f
        /** Perde başlığının ekranda kalma süresi (sn). */
        const val CARD_TIME = 3.6f
        const val RAIN = 0xFFAFC4DC.toInt()
        const val EMBER = 0xFFFFA040.toInt()
        const val CURSE = 0xFF7CFF6A.toInt()
        // Ortam seslerinin düzeyi (efekt düzeyiyle çarpılır)
        const val AMBIENT_MENU = 0.55f
        const val AMBIENT_GAME = 0.4f
        const val MUSIC_MENU = 1f
        const val MUSIC_GAME = 0.8f
        const val MUSIC_DUCK = 0.4f
        /** Ana menü tablosunda kamp ateşinin yeri (tablonun pikseli): alevin tabanı. */
        const val MENU_DIM = 0xFF05080E.toInt()
        const val FIRE_CORE = 0xFFFFF2B0.toInt()
        const val FIRE_MID = 0xFFFFA63A.toInt()
        const val FIRE_TIP = 0xFFE0481E.toInt()
        const val FIRE_X = 540f
        const val FIRE_Y = 286f
        /** Tablodaki ayın merkezi; sis dokusunun boyutu; yıldız ve ateş böceği sayıları; katmanların renkleri. */
        const val MOON_X = 527f
        const val MOON_Y = 78f
        const val FOG_W = 256
        const val FOG_H = 40
        const val STARS = 46
        const val FIREFLIES = 9
        const val MENU_FOG = 0xFFA9C2E6.toInt()
        const val FIRE_GLOW = 0xFFFF8A2E.toInt()
        const val MOON_GLOW = 0xFFBFDCFF.toInt()
        const val STAR = 0xFFE4F0FF.toInt()
        const val FIREFLY = 0xFFD8F27A.toInt()
        const val SMOKE = 0xFF8FA3C0.toInt()

        // Atlaslar: hücre boyutu, ayakların hücredeki yeri (sanat pikseli) ve kare sayıları
        const val CELL = 80
        const val FOOT_X = 40
        const val FOOT_Y = 62
        const val IDLE_FRAMES = 4
        const val HURT_FRAMES = 4
        const val WALK_FRAMES = 6
        const val ATTACK_FRAMES = 6
        const val DEATH_FRAMES = 7
        const val IDLE_FRAME = 0.22f
        const val WALK_FRAME = 0.1f
        const val DEATH_FRAME = 0.12f
        /** Zemin karosunun kenarı (sanat pikseli). */
        const val GROUND_PX = 32
        const val ENEMY_DEATH_FRAME = 0.08f
        /** Canavarın yürüyüş karesi sayısı, kare süresi, atlas hücresi ve ayak satırı; türe göre (World'deki sırayla). */
        val ENEMY_FRAMES = intArrayOf(6, 8, 6, 6, 6, 6, 4, 6, 8)
        val ENEMY_FRAME = floatArrayOf(0.11f, 0.14f, 0.13f, 0.11f, 0.14f, 0.15f, 0.07f, 0.07f, 0.15f)
        val ENEMY_CELL = intArrayOf(80, 80, 80, 80, 80, 144, 0, 80, 100)
        val ENEMY_FOOT_Y = intArrayOf(62, 62, 62, 62, 62, 118, 0, 64, 85)
        /** Saldırı atlasındaki kare sayısı, türe göre (yakın dövüşçülerin yok). */
        val ENEMY_ATTACK_FRAMES = intArrayOf(9, 9, 9, 9, 9, 8, 0, 9, 9)
        /** Ölüm atlasındaki kare sayısı, türe göre (hayaletin ve yarasanın yok). */
        val ENEMY_DEATH_FRAMES = intArrayOf(7, 7, 9, 7, 7, 7, 0, 9, 9)
        const val BAT_FRAMES = 4
        /** Yarasanın yerden yüksekliği (sanat pikseli). */
        const val BAT_LIFT = 22
        const val SOUL_FRAMES = 4
        const val CROW_FRAMES = 8
        const val DEER_FRAMES = 6
        /** Kargaların yerden yüksekliği (dünya birimi). */
        const val CROW_HEIGHT = 170f
        /** Sıralı çizimde pasif yaratıkların kimliği buradan başlar (canavar numaralarının üstünde). */
        const val CRIT_ID = 1_000_000
        /** Piksel tarzı arayüzün basamağı (arayüz birimi): çerçeve kalınlığı ve köşe kırığı. */
        const val P = 6f
        const val SOUL = 0xFF8FE9F0.toInt()
        const val SOUL_LIGHT = 0xFFD2FBFD.toInt()
        const val SOUL_DEEP = 0xFF4FAFC2.toInt()
        const val HP_LIGHT = 0xFFE8695C.toInt()
        const val HP_DEEP = 0xFF8C2824.toInt()
        const val BAR_GLINT = 0x66FFFFFF
        const val CARD_W = 440f
        const val CARD_H = 540f
        const val CARD_GAP = 48f
        /** Yazı tipi dar olduğu için bütün yazılar bu oranda büyütülür. */
        const val FONT_SCALE = 1.25f
        // Kartların gelişi: ilk kartın gecikmesi, kartlar arası gecikme, bir kartın oturma süresi; seçim animasyonu
        const val CARD_DELAY = 0.16f
        const val CARD_STAGGER = 0.11f
        const val CARD_IN = 0.42f
        /** Kartlar bu yaştan sonra dokunmaya açılır (yanlışlıkla seçilmesin). */
        const val CARDS_READY = 0.6f
        const val PICK_TIME = 0.42f
        // Ana düğmenin parıltısı: kaç saniyede bir, ne kadar sürede geçer
        const val SHINE_EVERY = 3.6f
        const val SHINE_TIME = 0.7f
        /** Saldırı yeteneklerinin adı, nihai hâlinin adı ve kartta yazanlar; World'deki yetenek sırasıyla. */
        val POWER_NAME = arrayOf("Seken Yıldırım", "Aura", "Veba", "Kan Mızrağı", "Ateş Dalgası")
        val POWER_FINAL = arrayOf("Gök Gazabı", "Kan Halesi", "Kara Veba", "Kan Avcısı", "Ateş Sütunu")
        /** Isı resminin kenarı (sanat pikseli): en uzun dalga ortadan her yöne sığmalı. */
        const val FIRE_SZ = 460
        /** Bir dalgadaki en çok alev topağı; alevin dalganın arkasında kalan boyu (sanat pikseli). */
        const val FLAME_N = 300
        const val FLAME_TRAIL = 18f
        /** Ateş sütununun boyu (sanat pikseli). */
        const val PILLAR_H = 62f
        const val FIRE_WHITE = 0xFFFFF4C8.toInt()
        const val FIRE_YELLOW = 0xFFFFC83C.toInt()
        const val FIRE_ORANGE = 0xFFFF7A1E.toInt()
        const val FIRE_RED = 0xFFD2361A.toInt()
        const val FIRE_DEEP = 0xF09A1E12.toInt()
        const val FIRE_SOOT = 0x903A2420.toInt()
        const val SCORCH = 0xFF100808.toInt()
        val POWER_TEXT = arrayOf("Gökten iner, düşmanlar arasında seker", "Çevrendekilere hasar verir, can çeker", "Zehirler; ölen, çevresine bulaştırır", "Kalabalığı delip geçer, sana geri döner", "Kılıcın her üç vuruşta bir ateş salar")
        val POWER_UP_TEXT = arrayOf("Daha çok sekme, daha uzağa, daha sert", "Daha geniş, daha sert, daha çok can", "Daha sert, daha uzun, daha çok bulaşır", "Daha sert, daha uzağa, daha sık", "Daha geniş, daha sert, daha uzun yanar")
        val POWER_FINAL_TEXT = arrayOf("Son halkada patlar", "İçindekiler yavaşlar", "Zehirliler ölmeden de bulaştırır", "Düşmanları kovalar, tek tek deler", "Vurulanların altından alev sütunu fışkırır")
        const val SPEAR_LIGHT = 0xFFFF4A4A.toInt()
        const val SPEAR_DARK = 0xFFC01428.toInt()

        /** Auranın dikeydeki basıklığı (kuşbakışı zemine yatık görünsün). */
        const val AURA_SQUASH = 0.78f
        /** Aura tuvalinin kenarı (sanat pikseli): en büyük yarıçap (76) sığar. */
        const val AURA_ART = 168
        /** Sis kolu sayısı, kol başına sis öbeği, kenardaki köz sayısı. */
        const val AURA_ARMS = 3
        const val AURA_PUFFS = 30
        const val AURA_EMBERS = 28
        /** Sisin dönüş hızı (radyan/sn), içeri akış hızı (tur/sn) ve kolların sarılması (radyan). */
        const val AURA_SPIN = 0.8f
        const val AURA_FLOW = 0.16f
        const val AURA_TWIST = 3.4f
        /** Zehir birikintisi tuvalinin boyutu (sanat pikseli), zehrin renkleri ve ölüm bulutunun öbek sayısı. */
        const val PUD_W = 56
        const val PUD_H = 36
        const val POISON_DARK = 0xFF1E3A16.toInt()
        const val POISON = 0xFF5FA82E.toInt()
        const val POISON_HOT = 0xFFC2F25A.toInt()
        const val CLOUD_PUFFS = 11
        const val AURA_DARK = 0xFF3A060C.toInt()
        const val AURA_RED = 0xFFB0141E.toInt()
        const val AURA_HOT = 0xFFFF5A4E.toInt()
        const val MAX_MOTES = 96
        /** Halenin içindeki bir yaratıktan saniyede kopan zerre sayısı. */
        const val MOTE_RATE = 9f
        const val MOTE_CORE = 0xFFFF7A66.toInt()
        const val MOTE_TRAIL = 0xFFD21E28.toInt()
        /** Çarpılan düşmanın parladığı süre; çizginin göründüğü süre; çarpma parlaması, kolları ve kıvılcım sayıları. */
        const val SHOCK_GLOW = 0.14f
        const val BOLT_SHOW = 0.26f
        const val FLASH_TIME = 0.07f
        const val BURST_TIME = 0.26f
        const val BURST_ARMS = 6
        const val SPARKS = 11
        /** Nihai yıldırımın patlaması: halkanın parça sayısı, kollar ve kıvılcımlar. */
        const val BLAST_SEGS = 18
        const val BLAST_ARMS = 9
        const val BLAST_SPARKS = 34
        /** Yıldırım çizgisinin en çok kırık sayısı ve kırıkların yana sapması (sanat pikseli). */
        const val ARC_MAX = 64
        const val ARC_JITTER = 5f
        /** Yıldırım ucunun bir düşmandan ötekine uzanma süresi. */
        const val ZAP_GROW = 0.05f
        const val ARC_GLOW = 0xFF2F7BFF.toInt()
        const val ARC_BLUE = 0xFF8FD0FF.toInt()
        const val ARC_CORE = 0xFFFFFFFF.toInt()
        const val BAR_SHADE = 0x40000000
        /** Göstergede bir sanat pikselinin arayüz birimi (1440p ekranda tam 3 ekran pikseli). */
        const val BAR = 2.25f
        /** Çubukların iç boşluğu, gösterge görselinde (sanat pikseli): can ve ruh çubuğunun sütunları, üst satırı, satır sayısı. */
        const val HP_L = 73; const val HP_R = 186; const val HP_ROW = 25
        const val XP_L = 70; const val XP_R = 198; const val XP_ROW = 45
        const val BAR_ROWS = 5
        /** Dolgudaki bölme çizgilerinin aralığı (sanat pikseli). */
        const val BAR_SEGMENT = 13
        const val HP_IN_L = 9; const val HP_IN_R = 149; const val HP_IN_T = 9; const val HP_IN_B = 18
        const val XP_IN_L = 4; const val XP_IN_R = 156; const val XP_IN_T = 4; const val XP_IN_B = 10
        /** Rüzgârda sallanma şeridindeki kare sayısı ve oynatma hızı (kare/saniye). */
        const val WIND_FRAMES = 8
        const val WIND_FPS = 7f
        /** Ölen canavarın solmaya başladığı kalan süre. */
        const val FADE_TIME = 0.35f
        /** Ekranın dışına taşan görseller için pay. */
        const val CULL = 120f
        const val MAX_PROPS = 420
        /** propKind'de ağaçların başladığı değer. */
        const val TREE_KIND = 100
        const val HERO_ID = Int.MAX_VALUE
        const val PROP_ID = -1

        // Tasarımdaki renkler
        const val BG = 0xFF12201A.toInt()
        const val INK = 0xFF0B120E.toInt()
        const val PANEL = 0xFF17281F.toInt()
        const val LINE = 0xFF2A4034.toInt()
        const val GOLD = 0xFFE2B04A.toInt()
        const val GOLD_LIGHT = 0xFFEBC987.toInt()
        const val GOLD_DARK = 0xFF9A6E1E.toInt()
        const val CREAM = 0xFFEFE3C8.toInt()
        const val MUTED = 0xFFA9B39E.toInt()
        const val TOGGLE_EDGE = 0xFF5C665C.toInt()
        const val HP_RED = 0xFFC23B32.toInt()
        const val HP_SHINE = 0x38FFFFFF
        const val GLASS = 0xB30B120E.toInt()
        const val DIM = 0xBD0B120E.toInt()
        const val DIM_OVER = 0xD10B120E.toInt()
        const val PANEL_SHADOW = 0x4D000000
        const val SHADOW = 0x4D000000
        const val TEXT_SHADOW = 0xB30B120E.toInt()
        const val STICK_FILL = 0x610B120E
        const val STICK_RING = 0x61EFE3C8
    }
}
