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
import kotlin.math.floor

/**
 * Oyun ekranı: her karede dünyayı ilerletir ve çizer (donanım hızlandırmalı Canvas).
 * Görseller Claude Design tasarımından gelir (tasarim/svg -> res/drawable-nodpi);
 * arayüz ölçüleri tasarımdaki 2340x1080 ekranlarla aynıdır (1 dünya birimi = tasarımda 1 px).
 */
@SuppressLint("ViewConstructor")
class GameView(ctx: Context) : View(ctx) {
    private val world = World()
    private val stick = Joystick(radius = STICK_TRAVEL)
    private val prefs = ctx.getSharedPreferences("akin", Context.MODE_PRIVATE)

    private enum class Screen { GAME, PAUSE, SETTINGS }

    private var running = false
    private var lastNanos = 0L
    private var screen = Screen.GAME
    private var showFps = prefs.getBoolean("fps", true)

    /** Bir dünya birimi kaç piksel (ekran yüksekliği = World.VIEW_H birim). */
    private var scale = 1f
    private var viewW = World.VIEW_H * 2f
    private var insetL = 0f
    private var insetR = 0f

    private var stickPointer = -1
    private var fpsFrames = 0
    private var fpsTime = 0f
    private var fps = 0

    // ---------------------------------------------------------------- varlıklar

    private fun bmp(id: Int): Bitmap =
        BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false })

    private val grass = arrayOf(bmp(R.drawable.tile_grass_a), bmp(R.drawable.tile_grass_b))
    private val heroIdle = bmp(R.drawable.hero_knight_idle)
    private val heroWalk = arrayOf(bmp(R.drawable.hero_knight_walk_1), bmp(R.drawable.hero_knight_walk_2))
    private val tree = bmp(R.drawable.prop_tree)
    private val rock = bmp(R.drawable.prop_rock)
    private val bush = bmp(R.drawable.prop_bush)

    private val cinzel: Typeface = resources.getFont(R.font.cinzel)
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
        }
        releaseStick()
        return true
    }

    private fun releaseStick() {
        stickPointer = -1
        stick.up()
        world.moveX = 0f; world.moveY = 0f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        scale = h / World.VIEW_H
        viewW = w / scale
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        // Kamera deliği/çentik tarafında arayüzü içeri al
        val c = insets.displayCutout
        insetL = (c?.safeInsetLeft ?: 0).toFloat()
        insetR = (c?.safeInsetRight ?: 0).toFloat()
        return super.onApplyWindowInsets(insets)
    }

    // ---------------------------------------------------------------- dokunma

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val i = e.actionIndex
        // Dokunma konumları dünya ölçeğine çevrilir (çizimle aynı birim)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = e.getX(i) / scale
                val y = e.getY(i) / scale
                if (screen != Screen.GAME) { menuTap(x, y); return true }
                if (pauseBtn.contains(x, y)) { screen = Screen.PAUSE; releaseStick(); return true }
                // Ekranın sol yarısı: joystick
                if (stickPointer == -1 && x < viewW * 0.5f) {
                    stickPointer = e.getPointerId(i)
                    stick.down(x, y)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val idx = e.findPointerIndex(stickPointer)
                if (stickPointer != -1 && idx >= 0) {
                    stick.move(e.getX(idx) / scale, e.getY(idx) / scale)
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
        if (screen == Screen.PAUSE) {
            when {
                btnResume.contains(x, y) -> screen = Screen.GAME
                btnSettings.contains(x, y) -> screen = Screen.SETTINGS
            }
            return
        }
        when {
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
    }

    // ---------------------------------------------------------------- kare

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        val dt = if (lastNanos == 0L) 0f else (now - lastNanos) / 1e9f
        lastNanos = now
        if (screen == Screen.GAME) world.update(dt)

        fpsFrames++; fpsTime += dt
        if (fpsTime >= 0.5f) { fps = Math.round(fpsFrames / fpsTime); fpsFrames = 0; fpsTime = 0f }

        drawGround(c)
        c.save()
        c.scale(scale, scale)
        drawProps(c, front = false)
        drawHero(c)
        drawProps(c, front = true)
        // Pencere açıkken oyun arayüzü gizlenir (tasarımdaki gibi)
        if (screen == Screen.GAME) drawHud(c)
        when (screen) {
            Screen.PAUSE -> drawPause(c)
            Screen.SETTINGS -> drawSettings(c)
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

    /**
     * Ağaç, kaya, çalı. Derinlik için iki geçiş: kahramanın arkasındakiler önce ([front] = false),
     * önündekiler kahramandan sonra çizilir.
     */
    private fun drawProps(c: Canvas, front: Boolean) {
        val t = Terrain.TILE
        val l = left; val tp = top
        // Taşan görseller için bir karo pay
        val ix0 = floor(l / t).toInt() - 1
        val iy0 = floor(tp / t).toInt() - 1
        val ix1 = floor((l + viewW) / t).toInt() + 1
        val iy1 = floor((tp + World.VIEW_H) / t).toInt() + 1
        val heroY = world.hero.y
        for (iy in iy0..iy1) for (ix in ix0..ix1) {
            val kind = Terrain.prop(ix, iy)
            if (kind == Terrain.NONE) continue
            val py = Terrain.propY(ix, iy)
            if ((py > heroY) != front) continue
            val x = Terrain.propX(ix, iy) - l
            val y = py - tp
            // Konum süsün tabanının ortasıdır
            when (kind) {
                Terrain.TREE -> { dst.set(x - 96f, y - 140f, x + 96f, y + 52f); c.drawBitmap(tree, null, dst, sprite) }
                Terrain.ROCK -> { dst.set(x - 50f, y - 56f, x + 50f, y + 24f); c.drawBitmap(rock, null, dst, sprite) }
                else -> { dst.set(x - 48f, y - 70f, x + 48f, y + 26f); c.drawBitmap(bush, null, dst, sprite) }
            }
        }
    }

    private fun drawHero(c: Canvas) {
        val h = world.hero
        val x = h.x - left
        val y = h.y - top
        val frame = if (h.moving) heroWalk[(h.walkTime / WALK_FRAME).toInt() % 2] else heroIdle
        // Konum ayakların ortasıdır (96'lık karede yaklaşık y = 80)
        dst.set(x - 48f, y - 80f, x + 48f, y + 16f)
        if (h.faceX < -0.01f) {
            // Sola yürürken görsel aynalanır
            c.save()
            c.scale(-1f, 1f, x, y)
            c.drawBitmap(frame, null, dst, sprite)
            c.restore()
        } else c.drawBitmap(frame, null, dst, sprite)
    }

    private fun drawHud(c: Canvas) {
        val padL = insetL / scale + 64f
        val padR = insetR / scale + 64f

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

        if (showFps) {
            font(barlow, 26f, CREAM, Paint.Align.LEFT)
            shadowText(c, "$fps FPS", padL, 84f, 2f)
        }

        if (Updater.state is UpdateState.Available) {
            font(barlow, 30f, GOLD, Paint.Align.RIGHT)
            shadowText(c, "Güncelleme var", pauseBtn.left - 32f, pauseBtn.centerY() + 10f, 2f)
        }

        // Joystick: dokunulmuyorken sol altta, dokununca parmağın altında
        val ox = if (stick.active) stick.originX else padL + 32f + STICK_BASE
        val oy = if (stick.active) stick.originY else World.VIEW_H - 88f - STICK_BASE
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

    // ---------------------------------------------------------------- pencereler

    private fun panel(c: Canvas, w: Float, h: Float): RectF {
        fill.color = DIM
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

    private fun title(c: Canvas, label: String, cx: Float, baseline: Float) {
        font(cinzel, 64f, CREAM, Paint.Align.CENTER, weight = 700, spacing = 0.08f)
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
        font(cinzel, size, if (primary) BG else CREAM, Paint.Align.CENTER, weight = 600, spacing = 0.12f)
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

    private fun font(face: Typeface, size: Float, color: Int, align: Paint.Align, weight: Int = 0, spacing: Float = 0f) {
        text.typeface = face
        // Cinzel değişken yazı tipidir: kalınlık eksenle seçilir
        text.fontVariationSettings = if (weight > 0) "'wght' $weight" else null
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
        const val WALK_FRAME = 0.16f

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
        const val GLASS = 0xB30B120E.toInt()
        const val DIM = 0xBD0B120E.toInt()
        const val PANEL_SHADOW = 0x4D000000
        const val SHADOW = 0x4D000000
        const val TEXT_SHADOW = 0xB30B120E.toInt()
        const val STICK_FILL = 0x610B120E
        const val STICK_RING = 0x61EFE3C8
    }
}
