package com.lexi.akin

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot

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

    private enum class Screen { GAME, PAUSE, SETTINGS, OVER }

    private var running = false
    private var lastNanos = 0L
    private var screen = Screen.GAME
    private var showFps = prefs.getBoolean("fps", true)

    /** Bir dünya birimi kaç piksel (ekran yüksekliği = World.VIEW_H birim). */
    private var scale = 0f
    private var viewW = World.VIEW_H * 2f
    private var insetL = 0f
    private var insetR = 0f

    private var stickPointer = -1
    private var fpsFrames = 0
    private var fpsTime = 0f

    // Arayüz yazıları: yalnız değer değişince yeniden üretilir
    private var fpsShown = -1
    private var fpsText = ""
    private var hpShown = -1
    private var hpText = ""
    private var secShown = -1
    private var timeText = ""
    private var killsShown = -1
    private var killsText = ""

    // ---------------------------------------------------------------- varlıklar

    private lateinit var grass: Array<Bitmap>
    private lateinit var heroIdle: Bitmap
    private lateinit var heroWalk: Array<Bitmap>
    private lateinit var heroAttack: Array<Bitmap>
    private lateinit var heroHurt: Bitmap
    private lateinit var heroDeath: Bitmap
    private lateinit var slash: Bitmap
    private lateinit var spark: Bitmap
    private lateinit var tree: Bitmap
    private lateinit var rock: Bitmap
    private lateinit var bush: Bitmap
    private lateinit var skull: Bitmap
    /** [tür][kare] */
    private lateinit var enemyWalk: Array<Array<Bitmap>>
    private lateinit var enemyDeath: Array<Bitmap>

    /** Görseli ekranda kaplayacağı boyuta (dünya birimi [units] genişlik) bir kez ölçekler: bellek ve çizim hafifler. */
    private fun bmp(id: Int, units: Float): Bitmap {
        val b = BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false })
        val w = ceil(units * scale).toInt()
        if (w >= b.width) return b
        val s = Bitmap.createScaledBitmap(b, w, Math.round(w * b.height / b.width.toFloat()), true)
        b.recycle()
        return s
    }

    private fun loadSprites() {
        grass = arrayOf(bmp(R.drawable.tile_grass_a, 256f), bmp(R.drawable.tile_grass_b, 256f))
        heroIdle = bmp(R.drawable.hero_knight_idle, 96f)
        heroWalk = arrayOf(bmp(R.drawable.hero_knight_walk_1, 96f), bmp(R.drawable.hero_knight_walk_2, 96f))
        heroAttack = arrayOf(bmp(R.drawable.hero_knight_attack_1, 96f), bmp(R.drawable.hero_knight_attack_2, 96f))
        heroHurt = bmp(R.drawable.hero_knight_hurt, 96f)
        heroDeath = bmp(R.drawable.hero_knight_death, 96f)
        slash = bmp(R.drawable.fx_slash_arc, SLASH_SIZE)
        spark = bmp(R.drawable.fx_hit_spark, 96f)
        tree = bmp(R.drawable.prop_tree, 192f)
        rock = bmp(R.drawable.prop_rock, 100f)
        bush = bmp(R.drawable.prop_bush, 96f)
        skull = bmp(R.drawable.ui_skull, 56f)
        enemyWalk = arrayOf(
            arrayOf(bmp(R.drawable.enemy_skeleton_walk_1, 96f), bmp(R.drawable.enemy_skeleton_walk_2, 96f)),
            arrayOf(bmp(R.drawable.enemy_goblin_walk_1, 72f), bmp(R.drawable.enemy_goblin_walk_2, 72f)),
        )
        enemyDeath = arrayOf(bmp(R.drawable.enemy_skeleton_death, 96f), bmp(R.drawable.enemy_goblin_death, 72f))
    }

    // Cinzel değişken yazı tipidir: kullanılan iki kalınlık bir kez hazırlanır
    private val cinzelBold: Typeface = Typeface.Builder(context.assets, "cinzel.ttf").setFontVariationSettings("'wght' 700").build()
    private val cinzelSemi: Typeface = Typeface.Builder(context.assets, "cinzel.ttf").setFontVariationSettings("'wght' 600").build()
    private val barlow: Typeface = resources.getFont(R.font.barlow_semibold)
    private val barlowMedium: Typeface = resources.getFont(R.font.barlow_medium)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sprite = Paint(Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val dst = RectF()
    private val tileDst = Rect()
    private val knobClip = Path()

    private val pauseBtn = RectF()
    private val btnResume = RectF()
    private val btnSettings = RectF()
    private val btnClose = RectF()
    private val rowFps = RectF()
    private val btnUpdate = RectF()
    private val btnAgain = RectF()

    // Derinlik sırası: kahraman, canavarlar ve süsler y'ye göre sıralanıp çizilir (aşağıdaki öndedir)
    private val drawKey = FloatArray(World.MAX_ENEMIES + MAX_PROPS + 1)
    private val drawId = IntArray(World.MAX_ENEMIES + MAX_PROPS + 1)
    private val propX = FloatArray(MAX_PROPS)
    private val propY = FloatArray(MAX_PROPS)
    private val propKind = IntArray(MAX_PROPS)

    fun resume() {
        running = true
        lastNanos = 0L
        invalidate()
    }

    fun pause() {
        running = false
        releaseStick()
        // Uygulamadan çıkılınca oyun duraklar
        if (screen == Screen.GAME) screen = Screen.PAUSE
    }

    /** Geri tuşu: ayarlar -> duraklatma -> oyun; oyundayken duraklatır. */
    fun onBack(): Boolean {
        screen = when (screen) {
            Screen.GAME -> Screen.PAUSE
            Screen.PAUSE -> Screen.GAME
            Screen.SETTINGS -> Screen.PAUSE
            Screen.OVER -> Screen.OVER
        }
        releaseStick()
        return true
    }

    private fun releaseStick() {
        stickPointer = -1
        stick.up()
        world.moveX = 0f; world.moveY = 0f
    }

    private fun newGame() {
        world = World()
        world.viewW = viewW
        hpShown = -1; secShown = -1; killsShown = -1
        screen = Screen.GAME
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w == 0 || h == 0) return
        val s = h / World.VIEW_H
        val reload = s != scale
        scale = s
        viewW = w / scale
        world.viewW = viewW
        if (reload) loadSprites()
        placeStick()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        // Kamera deliği/çentik tarafında arayüzü içeri al
        val c = insets.displayCutout
        insetL = (c?.safeInsetLeft ?: 0).toFloat()
        insetR = (c?.safeInsetRight ?: 0).toFloat()
        if (scale > 0f) placeStick()
        return super.onApplyWindowInsets(insets)
    }

    private val padL get() = insetL / scale + 64f
    private val padR get() = insetR / scale + 64f

    /** Joystick'in yeri sabittir: tasarımdaki gibi sol altta. */
    private fun placeStick() = stick.setCenter(padL + 32f + STICK_BASE, World.VIEW_H - 88f - STICK_BASE)

    // ---------------------------------------------------------------- dokunma

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (scale == 0f) return true
        val i = e.actionIndex
        // Dokunma konumları dünya ölçeğine çevrilir (çizimle aynı birim)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = e.getX(i) / scale
                val y = e.getY(i) / scale
                if (screen != Screen.GAME) { menuTap(x, y); return true }
                if (pauseBtn.contains(x, y)) { screen = Screen.PAUSE; releaseStick(); return true }
                // Joystick'e ya da yakın çevresine basılınca tutulur
                if (stickPointer == -1 && hypot(x - stick.centerX, y - stick.centerY) < STICK_BASE * STICK_REACH) {
                    stickPointer = e.getPointerId(i)
                    stick.touch(x, y)
                    world.moveX = stick.x; world.moveY = stick.y
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val idx = e.findPointerIndex(stickPointer)
                if (stickPointer != -1 && idx >= 0) {
                    stick.touch(e.getX(idx) / scale, e.getY(idx) / scale)
                    world.moveX = stick.x; world.moveY = stick.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                if (e.getPointerId(i) == stickPointer) releaseStick()
            MotionEvent.ACTION_CANCEL -> releaseStick()
        }
        return true
    }

    private fun menuTap(x: Float, y: Float) {
        when (screen) {
            Screen.PAUSE -> when {
                btnResume.contains(x, y) -> screen = Screen.GAME
                btnSettings.contains(x, y) -> screen = Screen.SETTINGS
            }
            Screen.OVER -> if (btnAgain.contains(x, y)) newGame()
            Screen.SETTINGS -> when {
                btnClose.contains(x, y) -> screen = Screen.PAUSE
                rowFps.contains(x, y) -> {
                    showFps = !showFps
                    prefs.edit().putBoolean("fps", showFps).apply()
                }
                btnUpdate.contains(x, y) -> when (Updater.state) {
                    is UpdateState.Available -> Updater.install(context)
                    is UpdateState.Downloading, is UpdateState.Installing, is UpdateState.Checking -> {}
                    else -> Updater.check(force = true)
                }
            }
            Screen.GAME -> {}
        }
    }

    // ---------------------------------------------------------------- kare

    override fun onDraw(c: Canvas) {
        if (scale == 0f) return
        val now = System.nanoTime()
        val dt = if (lastNanos == 0L) 0f else (now - lastNanos) / 1e9f
        lastNanos = now
        if (screen == Screen.GAME) {
            world.update(dt)
            if (world.over) { screen = Screen.OVER; releaseStick() }
        }

        fpsFrames++; fpsTime += dt
        if (fpsTime >= 0.5f) {
            val f = Math.round(fpsFrames / fpsTime)
            if (f != fpsShown) { fpsShown = f; fpsText = "$f FPS" }
            fpsFrames = 0; fpsTime = 0f
        }

        drawGround(c)
        c.save()
        c.scale(scale, scale)
        drawFallen(c)
        drawSorted(c)
        drawEffects(c)
        // Pencere açıkken oyun arayüzü gizlenir (tasarımdaki gibi)
        if (screen == Screen.GAME) drawHud(c)
        when (screen) {
            Screen.PAUSE -> drawPause(c)
            Screen.SETTINGS -> drawSettings(c)
            Screen.OVER -> drawOver(c)
            Screen.GAME -> {}
        }
        c.restore()

        if (running) postInvalidateOnAnimation()
    }

    private val left get() = world.camX - viewW / 2f
    private val top get() = world.camY - World.VIEW_H / 2f

    /** Çimen karoları. Tam piksele oturtulur ki karolar arasında çizgi görünmesin. */
    private fun drawGround(c: Canvas) {
        val t = Terrain.TILE
        val l = left; val tp = top
        val ix0 = floor(l / t).toInt()
        val iy0 = floor(tp / t).toInt()
        val ix1 = floor((l + viewW) / t).toInt()
        val iy1 = floor((tp + World.VIEW_H) / t).toInt()
        for (iy in iy0..iy1) for (ix in ix0..ix1) {
            tileDst.set(
                Math.round((ix * t - l) * scale), Math.round((iy * t - tp) * scale),
                Math.round(((ix + 1) * t - l) * scale), Math.round(((iy + 1) * t - tp) * scale),
            )
            c.drawBitmap(grass[Terrain.grass(ix, iy)], null, tileDst, sprite)
        }
    }

    /** Yerde yatanlar (ölen canavarlar, ölü kahraman): herkesin altında çizilir, canavarlar solarak kaybolur. */
    private fun drawFallen(c: Canvas) {
        val w = world
        val l = left; val tp = top
        for (i in 0 until w.enemyCount) {
            val d = w.edying[i]
            if (d <= 0f) continue
            val x = w.ex[i] - l; val y = w.ey[i] - tp
            if (x < -CULL || x > viewW + CULL || y < -CULL || y > World.VIEW_H + CULL) continue
            val half = ENEMY_SIZE[w.etype[i]] / 2f
            sprite.alpha = (d / FADE_TIME * 255f).toInt().coerceIn(0, 255)
            dst.set(x - half, y - half * 1.66f, x + half, y + half * 0.34f)
            c.drawBitmap(enemyDeath[w.etype[i]], null, dst, sprite)
        }
        sprite.alpha = 255
        if (w.hero.dead) {
            val x = w.hero.x - l; val y = w.hero.y - tp
            dst.set(x - 48f, y - 80f, x + 48f, y + 16f)
            c.drawBitmap(heroDeath, null, dst, sprite)
        }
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
            if (x < -CULL || x > viewW + CULL || y < -CULL || y > World.VIEW_H + CULL) continue
            drawKey[n] = w.ey[i]; drawId[n] = i; n++
        }

        // Görünen süsler (taşan görseller için bir karo pay)
        val t = Terrain.TILE
        val ix0 = floor(l / t).toInt() - 1
        val iy0 = floor(tp / t).toInt() - 1
        val ix1 = floor((l + viewW) / t).toInt() + 1
        val iy1 = floor((tp + World.VIEW_H) / t).toInt() + 1
        var p = 0
        for (iy in iy0..iy1) for (ix in ix0..ix1) {
            val kind = Terrain.prop(ix, iy)
            if (kind == Terrain.NONE || p >= MAX_PROPS) continue
            propX[p] = Terrain.propX(ix, iy); propY[p] = Terrain.propY(ix, iy); propKind[p] = kind
            drawKey[n] = propY[p]; drawId[n] = PROP_ID - p; n++
            p++
        }

        // Araya sokarak sıralama: eleman sayısı az, bellek ayırmaz
        for (a in 1 until n) {
            val k = drawKey[a]; val id = drawId[a]
            var b = a - 1
            while (b >= 0 && drawKey[b] > k) { drawKey[b + 1] = drawKey[b]; drawId[b + 1] = drawId[b]; b-- }
            drawKey[b + 1] = k; drawId[b + 1] = id
        }

        for (a in 0 until n) {
            val id = drawId[a]
            when {
                id == HERO_ID -> drawHero(c)
                id >= 0 -> drawEnemy(c, id)
                else -> {
                    val q = PROP_ID - id
                    val x = propX[q] - l; val y = propY[q] - tp
                    // Konum süsün tabanının ortasıdır
                    when (propKind[q]) {
                        Terrain.TREE -> { dst.set(x - 96f, y - 140f, x + 96f, y + 52f); c.drawBitmap(tree, null, dst, sprite) }
                        Terrain.ROCK -> { dst.set(x - 50f, y - 56f, x + 50f, y + 24f); c.drawBitmap(rock, null, dst, sprite) }
                        else -> { dst.set(x - 48f, y - 70f, x + 48f, y + 26f); c.drawBitmap(bush, null, dst, sprite) }
                    }
                }
            }
        }
    }

    private fun drawEnemy(c: Canvas, i: Int) {
        val w = world
        val x = w.ex[i] - left
        val y = w.ey[i] - top
        val type = w.etype[i]
        val half = ENEMY_SIZE[type] / 2f
        val frame = enemyWalk[type][((w.time / ENEMY_FRAME + w.ephase[i] * 2f).toInt()) and 1]
        // Konum ayakların ortasıdır
        dst.set(x - half, y - half * 1.66f, x + half, y + half * 0.34f)
        mirrored(c, frame, w.hero.x < w.ex[i], x, y)
    }

    private fun drawHero(c: Canvas) {
        val h = world.hero
        val x = h.x - left
        val y = h.y - top
        val frame = when {
            h.hurtTime > 0f -> heroHurt
            h.attackTime < World.ATTACK_ANIM -> heroAttack[if (h.attackTime < 0.09f) 0 else 1]
            h.moving -> heroWalk[(h.walkTime / WALK_FRAME).toInt() and 1]
            else -> heroIdle
        }
        // Hasardan sonraki korunma süresinde yanıp söner
        if (h.invuln > 0f && h.hurtTime <= 0f && ((h.invuln * 14f).toInt() and 1) == 0) sprite.alpha = 120
        // Konum ayakların ortasıdır (96'lık karede yaklaşık y = 80)
        dst.set(x - 48f, y - 80f, x + 48f, y + 16f)
        mirrored(c, frame, h.lookLeft, x, y)
        sprite.alpha = 255
    }

    /** Görseli [dst]'ye çizer; [flip] ise (x, y) çevresinde yatay aynalar. */
    private fun mirrored(c: Canvas, b: Bitmap, flip: Boolean, x: Float, y: Float) {
        if (flip) {
            c.save()
            c.scale(-1f, 1f, x, y)
            c.drawBitmap(b, null, dst, sprite)
            c.restore()
        } else c.drawBitmap(b, null, dst, sprite)
    }

    /** Kılıç izi ve vuruş kıvılcımları: her şeyin üstünde. */
    private fun drawEffects(c: Canvas) {
        val w = world
        val h = w.hero
        val l = left; val tp = top
        if (!h.dead && h.attackTime < SLASH_LIFE) {
            val p = h.attackTime / SLASH_LIFE
            // Kahramanın gövdesinin önünde, vuruş yönüne dönük; ileri doğru hafifçe açılır
            val cx = h.x - l + h.attackX * (70f + 30f * p)
            val cy = h.y - tp - 34f + h.attackY * (70f + 30f * p)
            val half = SLASH_SIZE / 2f
            sprite.alpha = ((1f - p * p) * 255f).toInt()
            c.save()
            c.rotate(Math.toDegrees(atan2(h.attackY, h.attackX).toDouble()).toFloat(), cx, cy)
            dst.set(cx - half, cy - half, cx + half, cy + half)
            c.drawBitmap(slash, null, dst, sprite)
            c.restore()
        }
        for (i in 0 until World.MAX_SPARKS) {
            val age = w.sparkAge[i]
            if (age >= World.SPARK_LIFE) continue
            val p = age / World.SPARK_LIFE
            val half = 26f + 26f * p
            val x = w.sparkX[i] - l; val y = w.sparkY[i] - tp
            sprite.alpha = ((1f - p) * 255f).toInt()
            dst.set(x - half, y - half, x + half, y + half)
            c.drawBitmap(spark, null, dst, sprite)
        }
        sprite.alpha = 255
    }

    // ---------------------------------------------------------------- oyun arayüzü

    private fun drawHud(c: Canvas) {
        val w = world
        val pl = padL

        // Can çubuğu (sol üst)
        fill.color = INK
        c.drawRoundRect(pl, 68f, pl + 520f, 94f, 13f, 13f, fill)
        val frac = (w.hero.hp / World.HERO_HP).coerceIn(0f, 1f)
        if (frac > 0f) {
            val x1 = pl + 3f + 514f * frac
            fill.color = HP_RED
            c.drawRoundRect(pl + 3f, 71f, x1, 91f, 10f, 10f, fill)
            fill.color = HP_SHINE
            c.drawRoundRect(pl + 3f, 71f, x1, 76f, 3f, 3f, fill)
        }
        refreshStats()
        font(barlow, 26f, CREAM, Paint.Align.LEFT)
        shadowText(c, hpText, pl, 126f, 2f)
        if (showFps) {
            font(barlowMedium, 22f, MUTED, Paint.Align.LEFT)
            shadowText(c, fpsText, pl, 160f, 2f)
        }

        // Süre (üst orta)
        font(cinzelBold, 60f, CREAM, Paint.Align.CENTER, spacing = 0.06f)
        shadowText(c, timeText, viewW / 2f, 112f, 4f)

        // Duraklat düğmesi (sağ üst)
        pauseBtn.set(viewW - padR - 112f, 48f, viewW - padR, 160f)
        fill.color = GLASS
        c.drawRoundRect(pauseBtn, 28f, 28f, fill)
        line.color = GOLD; line.strokeWidth = 3f
        c.drawRoundRect(pauseBtn, 28f, 28f, line)
        fill.color = CREAM
        val bx = pauseBtn.centerX(); val by = pauseBtn.centerY()
        c.drawRoundRect(bx - 21f, by - 22f, bx - 7f, by + 22f, 4f, 4f, fill)
        c.drawRoundRect(bx + 7f, by - 22f, bx + 21f, by + 22f, 4f, 4f, fill)

        // Öldürme sayısı (duraklat düğmesinin solunda)
        font(barlow, 42f, CREAM, Paint.Align.RIGHT)
        val killsWidth = text.measureText(killsText)
        val kx0 = pauseBtn.left - 44f
        shadowText(c, killsText, kx0, by + 15f, 3f)
        dst.set(kx0 - killsWidth - 14f - 44f, by - 22f, kx0 - killsWidth - 14f, by + 22f)
        c.drawBitmap(skull, null, dst, sprite)

        if (Updater.state is UpdateState.Available) {
            font(barlow, 26f, GOLD, Paint.Align.RIGHT)
            shadowText(c, "Güncelleme var", pauseBtn.right, 202f, 2f)
        }

        // Joystick: yeri sabit, topuz parmağı izler
        val ox = stick.centerX; val oy = stick.centerY
        val kx = ox + stick.x * STICK_TRAVEL
        val ky = oy + stick.y * STICK_TRAVEL
        fill.color = STICK_FILL
        c.drawCircle(ox, oy, STICK_BASE, fill)
        line.color = STICK_RING; line.strokeWidth = 4f
        c.drawCircle(ox, oy, STICK_BASE - 2f, line)
        fill.color = SHADOW
        c.drawCircle(kx, ky + 8f, STICK_KNOB, fill)
        fill.color = INK
        c.drawCircle(kx, ky, STICK_KNOB, fill)
        // Üstten ışık: açık tonlu dairenin üstüne, aynı dairenin içinde kalan biraz aşağı kaymış asıl renk
        knobClip.rewind()
        knobClip.addCircle(kx, ky, STICK_KNOB - 4f, Path.Direction.CW)
        c.save()
        c.clipPath(knobClip)
        c.drawColor(GOLD_LIGHT)
        fill.color = GOLD
        c.drawCircle(kx, ky + 8f, STICK_KNOB - 4f, fill)
        c.restore()
    }

    /** Can, süre ve öldürme yazıları: yalnız değer değişince yeniden üretilir. */
    private fun refreshStats() {
        val w = world
        val hp = ceil(w.hero.hp).toInt()
        if (hp != hpShown) { hpShown = hp; hpText = "$hp / ${World.HERO_HP.toInt()}" }
        val sec = w.time.toInt()
        if (sec != secShown) { secShown = sec; timeText = clock(sec) }
        if (w.kills != killsShown) { killsShown = w.kills; killsText = w.kills.toString() }
    }

    private fun clock(sec: Int): String {
        val m = sec / 60; val s = sec % 60
        return (if (m < 10) "0$m" else "$m") + ":" + (if (s < 10) "0$s" else "$s")
    }

    // ---------------------------------------------------------------- pencereler

    private fun panel(c: Canvas, w: Float, h: Float, dim: Int = DIM): RectF {
        fill.color = dim
        c.drawRect(0f, 0f, viewW, World.VIEW_H, fill)
        val l = (viewW - w) / 2f; val t = (World.VIEW_H - h) / 2f
        fill.color = PANEL_SHADOW
        c.drawRoundRect(l, t + 24f, l + w, t + h + 24f, 32f, 32f, fill)
        rect.set(l, t, l + w, t + h)
        fill.color = PANEL
        c.drawRoundRect(rect, 32f, 32f, fill)
        line.color = GOLD; line.strokeWidth = 3f
        c.drawRoundRect(rect, 32f, 32f, line)
        return rect
    }

    private fun title(c: Canvas, label: String, cx: Float, baseline: Float, size: Float = 64f) {
        font(cinzelBold, size, CREAM, Paint.Align.CENTER, spacing = 0.08f)
        c.drawText(label, cx, baseline, text)
    }

    /** Tasarımdaki düğme: altın çerçeveli; [primary] ise altın dolgulu ve altı gölgeli. */
    private fun button(c: Canvas, r: RectF, label: String, primary: Boolean = false, size: Float = 38f) {
        if (primary) {
            fill.color = GOLD_DARK
            c.drawRoundRect(r.left, r.top + 8f, r.right, r.bottom + 8f, 24f, 24f, fill)
            fill.color = GOLD
            c.drawRoundRect(r, 24f, 24f, fill)
        } else {
            fill.color = PANEL
            c.drawRoundRect(r, 24f, 24f, fill)
            line.color = GOLD; line.strokeWidth = 3f
            c.drawRoundRect(r, 24f, 24f, line)
        }
        font(cinzelSemi, size, if (primary) BG else CREAM, Paint.Align.CENTER, spacing = 0.12f)
        c.drawText(label, r.centerX(), r.centerY() + size * 0.34f, text)
    }

    private fun drawPause(c: Canvas) {
        val p = panel(c, 760f, 502f)
        val l = p.left; val t = p.top
        title(c, "DURAKLATILDI", p.centerX(), t + 64f + 56f)
        btnResume.set(l + 64f, t + 174f, l + 696f, t + 294f)
        btnSettings.set(l + 64f, t + 318f, l + 696f, t + 438f)
        button(c, btnResume, "DEVAM ET", primary = true)
        button(c, btnSettings, "AYARLAR")
    }

    private fun drawOver(c: Canvas) {
        refreshStats()
        val p = panel(c, 1240f, 630f, DIM_OVER)
        val l = p.left + 64f; val r = p.right - 64f; val t = p.top
        title(c, "OYUN BİTTİ", p.centerX(), t + 64f + 66f, 76f)

        // Sonuçlar: iki çizgi arasında süre ve öldürme
        val y = t + 200f
        fill.color = LINE
        c.drawRect(l, y, r, y + 2f, fill)
        c.drawRect(l, y + 192f, r, y + 194f, fill)
        val c1 = l + (r - l) * 0.25f; val c2 = l + (r - l) * 0.75f
        font(barlow, 24f, MUTED, Paint.Align.CENTER, spacing = 0.18f)
        c.drawText("SÜRE", c1, y + 64f, text)
        c.drawText("ÖLDÜRME", c2, y + 64f, text)
        font(barlow, 76f, CREAM, Paint.Align.CENTER)
        c.drawText(timeText, c1, y + 142f, text)
        c.drawText(killsText, c2 + 35f, y + 142f, text)
        val kw = text.measureText(killsText)
        dst.set(c2 + 35f - kw / 2f - 14f - 56f, y + 142f - 58f, c2 + 35f - kw / 2f - 14f, y + 142f - 2f)
        c.drawBitmap(skull, null, dst, sprite)

        btnAgain.set(p.centerX() - 290f, t + 446f, p.centerX() + 290f, t + 566f)
        button(c, btnAgain, "TEKRAR OYNA", primary = true)
    }

    private fun drawSettings(c: Canvas) {
        val p = panel(c, 1240f, 516f)
        val l = p.left + 72f; val r = p.right - 72f; val t = p.top
        title(c, "AYARLAR", p.centerX(), t + 56f + 78f)

        // Kapat
        btnClose.set(r - 112f, t + 56f, r, t + 168f)
        fill.color = GLASS
        c.drawRoundRect(btnClose, 28f, 28f, fill)
        line.color = GOLD; line.strokeWidth = 3f
        c.drawRoundRect(btnClose, 28f, 28f, line)
        line.color = CREAM; line.strokeWidth = 5f
        val cx = btnClose.centerX(); val cy = btnClose.centerY()
        c.drawLine(cx - 14f, cy - 14f, cx + 14f, cy + 14f, line)
        c.drawLine(cx + 14f, cy - 14f, cx - 14f, cy + 14f, line)

        // FPS göstergesi
        val y1 = t + 192f
        rowFps.set(l, y1, r, y1 + 124f)
        font(barlow, 36f, CREAM, Paint.Align.LEFT)
        c.drawText("FPS göstergesi", l, y1 + 75f, text)
        toggle(c, r - 136f, y1 + 26f, showFps)
        fill.color = LINE
        c.drawRect(l, y1 + 122f, r, y1 + 124f, fill)

        // Güncelleme denetimi
        val y2 = y1 + 136f
        val st = Updater.state
        font(barlow, 36f, CREAM, Paint.Align.LEFT)
        c.drawText("Güncelleme denetimi", l, y2 + 58f, text)
        font(barlowMedium, 26f, MUTED, Paint.Align.LEFT)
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

    private fun toggle(c: Canvas, x: Float, y: Float, on: Boolean) {
        rect.set(x, y, x + 136f, y + 72f)
        fill.color = if (on) GOLD else INK
        c.drawRoundRect(rect, 36f, 36f, fill)
        line.color = if (on) GOLD else TOGGLE_EDGE; line.strokeWidth = 3f
        c.drawRoundRect(rect, 36f, 36f, line)
        fill.color = if (on) BG else MUTED
        c.drawCircle(x + (if (on) 97f else 33f), y + 36f, 27f, fill)
    }

    private fun font(face: Typeface, size: Float, color: Int, align: Paint.Align, spacing: Float = 0f) {
        text.typeface = face
        text.textSize = size
        text.color = color
        text.textAlign = align
        text.letterSpacing = spacing
    }

    /** Oyun üstündeki yazılar: tasarımdaki gibi altında koyu gölge. */
    private fun shadowText(c: Canvas, s: String, x: Float, y: Float, off: Float) {
        val col = text.color
        text.color = TEXT_SHADOW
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
        const val WALK_FRAME = 0.16f
        const val ENEMY_FRAME = 0.2f
        const val SLASH_SIZE = 150f
        const val SLASH_LIFE = 0.18f
        /** Ölen canavarın solmaya başladığı kalan süre. */
        const val FADE_TIME = 0.35f
        /** Ekranın dışına taşan görseller için pay. */
        const val CULL = 100f
        const val MAX_PROPS = 96
        const val HERO_ID = Int.MAX_VALUE
        const val PROP_ID = -1
        /** Canavar görselinin kenarı (dünya birimi), türe göre. */
        val ENEMY_SIZE = floatArrayOf(96f, 72f)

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
