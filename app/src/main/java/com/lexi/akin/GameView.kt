package com.lexi.akin

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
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
import kotlin.math.sin

/**
 * Oyun ekranı: her karede dünyayı ilerletir ve çizer (donanım hızlandırmalı Canvas).
 * Görseller şimdilik basit şekiller; Claude Design varlıkları gelince çizim kısmı değişecek.
 */
@SuppressLint("ViewConstructor")
class GameView(ctx: Context) : View(ctx) {
    private val world = World()
    private val stick = Joystick()
    private val prefs = ctx.getSharedPreferences("akin", Context.MODE_PRIVATE)

    private var running = false
    private var lastNanos = 0L
    private var menuOpen = false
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

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val rect = RectF()

    private val menuBtn = RectF()
    private val rowResume = RectF()
    private val rowFps = RectF()
    private val rowUpdate = RectF()

    fun resume() {
        running = true
        lastNanos = 0L
        invalidate()
    }

    fun pause() {
        running = false
        releaseStick()
    }

    /** Geri tuşu: ayarlar penceresini açar ya da kapatır. */
    fun onBack(): Boolean {
        menuOpen = !menuOpen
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
                if (menuOpen) { menuTap(x, y); return true }
                if (menuBtn.contains(x, y)) { menuOpen = true; releaseStick(); return true }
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
        when {
            rowResume.contains(x, y) -> menuOpen = false
            rowFps.contains(x, y) -> {
                showFps = !showFps
                prefs.edit().putBoolean("fps", showFps).apply()
            }
            rowUpdate.contains(x, y) -> when (Updater.state) {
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
        if (!menuOpen) world.update(dt)

        fpsFrames++; fpsTime += dt
        if (fpsTime >= 0.5f) { fps = Math.round(fpsFrames / fpsTime); fpsFrames = 0; fpsTime = 0f }

        c.save()
        c.scale(scale, scale)
        drawTerrain(c)
        drawHero(c)
        drawHud(c)
        if (menuOpen) drawMenu(c)
        c.restore()

        if (running) postInvalidateOnAnimation()
    }

    /** Sonsuz çimen: görünen karolar konuma bağlı sabit tonlarla ve küçük süslerle çizilir. */
    private fun drawTerrain(c: Canvas) {
        val t = Terrain.TILE
        val left = world.camX - viewW / 2f
        val top = world.camY - World.VIEW_H / 2f
        val ix0 = floor(left / t).toInt()
        val iy0 = floor(top / t).toInt()
        val ix1 = floor((left + viewW) / t).toInt()
        val iy1 = floor((top + World.VIEW_H) / t).toInt()

        c.drawColor(GRASS[0])
        for (iy in iy0..iy1) for (ix in ix0..ix1) {
            val x = ix * t - left
            val y = iy * t - top
            val shade = (Terrain.rand(ix, iy, 1) * GRASS.size).toInt().coerceAtMost(GRASS.size - 1)
            if (shade != 0) {
                fill.color = GRASS[shade]
                c.drawRect(x, y, x + t + 1f, y + t + 1f, fill)
            }
            // Süs: ot öbeği ya da taş (karonun içinde sabit bir yerde)
            val kind = Terrain.rand(ix, iy, 2)
            if (kind < 0.45f) {
                val px = x + 30f + Terrain.rand(ix, iy, 3) * (t - 60f)
                val py = y + 30f + Terrain.rand(ix, iy, 4) * (t - 60f)
                if (kind < 0.33f) {
                    line.color = TUFT; line.strokeWidth = 5f
                    c.drawLine(px - 10f, py, px - 15f, py - 18f, line)
                    c.drawLine(px, py, px, py - 24f, line)
                    c.drawLine(px + 10f, py, px + 15f, py - 18f, line)
                } else {
                    fill.color = STONE_DARK
                    c.drawOval(px - 20f, py - 10f, px + 20f, py + 14f, fill)
                    fill.color = STONE
                    c.drawOval(px - 18f, py - 13f, px + 18f, py + 9f, fill)
                }
            }
        }
    }

    private fun drawHero(c: Canvas) {
        val h = world.hero
        val x = h.x - (world.camX - viewW / 2f)
        val y = h.y - (world.camY - World.VIEW_H / 2f)
        val r = World.HERO_RADIUS
        // Yürürken hafif zıplama
        val bob = if (h.moving) sin(h.walkTime * 14f) * 4f else 0f

        fill.color = SHADOW
        c.drawOval(x - r, y + r * 0.55f, x + r, y + r * 1.15f, fill)

        // Kılıç: baktığı yöne doğru
        val sx = x + h.faceX * r * 0.7f
        val sy = y + bob + h.faceY * r * 0.7f
        line.color = BLADE; line.strokeWidth = 9f
        c.drawLine(sx, sy, sx + h.faceX * r * 1.5f, sy + h.faceY * r * 1.5f, line)
        line.color = GOLD; line.strokeWidth = 11f
        c.drawLine(sx - h.faceY * 12f, sy + h.faceX * 12f, sx + h.faceY * 12f, sy - h.faceX * 12f, line)

        // Gövde (zırh) ve miğfer
        fill.color = ARMOR_DARK
        c.drawCircle(x, y + bob, r, fill)
        fill.color = ARMOR
        c.drawCircle(x, y + bob - 2f, r - 5f, fill)
        fill.color = HELMET
        c.drawCircle(x + h.faceX * 6f, y + bob + h.faceY * 6f - 2f, r * 0.5f, fill)
    }

    private fun drawHud(c: Canvas) {
        val padL = insetL / scale + 36f
        val padR = insetR / scale + 36f

        // Ayarlar düğmesi (sağ üst)
        val s = 84f
        menuBtn.set(viewW - padR - s, 30f, viewW - padR, 30f + s)
        fill.color = PANEL_SOFT
        c.drawRoundRect(menuBtn, 22f, 22f, fill)
        fill.color = CREAM
        val bx = menuBtn.centerX(); val by = menuBtn.centerY()
        c.drawRoundRect(bx - 13f, by - 16f, bx - 4f, by + 16f, 3f, 3f, fill)
        c.drawRoundRect(bx + 4f, by - 16f, bx + 13f, by + 16f, 3f, 3f, fill)

        if (showFps) {
            text.color = CREAM; text.textSize = 34f; text.textAlign = Paint.Align.LEFT
            c.drawText("$fps FPS", padL, 68f, text)
        }

        // Güncelleme varsa düğmenin yanında küçük not
        if (Updater.state is UpdateState.Available) {
            text.color = GOLD; text.textSize = 32f; text.textAlign = Paint.Align.RIGHT
            c.drawText("Güncelleme var", menuBtn.left - 24f, menuBtn.centerY() + 11f, text)
        }

        // Joystick: dokunulmuyorken sol altta soluk, dokununca parmağın altında
        val r = stick.radius
        val ox = if (stick.active) stick.originX else padL + r + 40f
        val oy = if (stick.active) stick.originY else World.VIEW_H - r - 70f
        val kx = if (stick.active) ox + stick.x * r else ox
        val ky = if (stick.active) oy + stick.y * r else oy
        fill.color = if (stick.active) STICK_BASE_ON else STICK_BASE
        c.drawCircle(ox, oy, r, fill)
        line.color = STICK_RING; line.strokeWidth = 4f
        c.drawCircle(ox, oy, r, line)
        fill.color = if (stick.active) STICK_KNOB_ON else STICK_KNOB
        c.drawCircle(kx, ky, r * 0.42f, fill)
    }

    private fun drawMenu(c: Canvas) {
        fill.color = DIM
        c.drawRect(0f, 0f, viewW, World.VIEW_H, fill)

        val w = 860f; val h = 700f
        val l = (viewW - w) / 2f; val t = (World.VIEW_H - h) / 2f
        rect.set(l, t, l + w, t + h)
        fill.color = PANEL
        c.drawRoundRect(rect, 40f, 40f, fill)
        line.color = PANEL_EDGE; line.strokeWidth = 3f
        c.drawRoundRect(rect, 40f, 40f, line)

        text.textAlign = Paint.Align.CENTER
        text.color = GOLD; text.textSize = 70f
        c.drawText("Akın", viewW / 2f, t + 110f, text)
        text.color = MUTED; text.textSize = 32f
        c.drawText("Sürüm ${BuildConfig.VERSION_NAME}", viewW / 2f, t + 160f, text)

        val rl = l + 60f; val rr = l + w - 60f
        rowResume.set(rl, t + 210f, rr, t + 330f)
        rowFps.set(rl, t + 360f, rr, t + 480f)
        rowUpdate.set(rl, t + 510f, rr, t + 630f)

        row(c, rowResume, "Devam et", primary = true)
        row(c, rowFps, "FPS göstergesi: " + if (showFps) "Açık" else "Kapalı")
        val st = Updater.state
        row(c, rowUpdate, when (st) {
            is UpdateState.Idle -> "Güncellemeyi denetle"
            is UpdateState.Checking -> "Denetleniyor…"
            is UpdateState.UpToDate -> "Güncel"
            is UpdateState.Failed -> "Denetlenemedi, tekrar dene"
            is UpdateState.Available -> "Güncelle: ${st.info.name}"
            is UpdateState.Downloading -> "İndiriliyor %${st.percent}"
            is UpdateState.Installing -> "Kuruluyor…"
        }, primary = st is UpdateState.Available)
    }

    private fun row(c: Canvas, r: RectF, label: String, primary: Boolean = false) {
        fill.color = if (primary) GOLD else ROW
        c.drawRoundRect(r, 28f, 28f, fill)
        text.textAlign = Paint.Align.CENTER
        text.color = if (primary) INK else CREAM
        text.textSize = 42f
        c.drawText(label, r.centerX(), r.centerY() + 15f, text)
    }

    private companion object {
        val GRASS = intArrayOf(0xFF2F5233.toInt(), 0xFF335837.toInt(), 0xFF2B4D30.toInt(), 0xFF315535.toInt())
        const val TUFT = 0xFF4C7A45.toInt()
        const val STONE = 0xFF7D8478.toInt()
        const val STONE_DARK = 0xFF545A52.toInt()
        const val SHADOW = 0x55000000
        const val ARMOR = 0xFF8FA3B8.toInt()
        const val ARMOR_DARK = 0xFF4E5E70.toInt()
        const val HELMET = 0xFFC9D3DE.toInt()
        const val BLADE = 0xFFE8EDF2.toInt()
        const val GOLD = 0xFFD9A441.toInt()
        const val CREAM = 0xFFF2EAD8.toInt()
        const val MUTED = 0xFF9DA89B.toInt()
        const val INK = 0xFF16241A.toInt()
        const val DIM = 0xB30A120C.toInt()
        const val PANEL = 0xFF1B2B20.toInt()
        const val PANEL_EDGE = 0x66D9A441
        const val PANEL_SOFT = 0x99101A13.toInt()
        const val ROW = 0xFF27392C.toInt()
        const val STICK_BASE = 0x22FFFFFF
        const val STICK_BASE_ON = 0x33FFFFFF
        const val STICK_RING = 0x55FFFFFF
        const val STICK_KNOB = 0x55F2EAD8
        const val STICK_KNOB_ON = 0xCCF2EAD8.toInt()
    }
}
