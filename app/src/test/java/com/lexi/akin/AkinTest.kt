package com.lexi.akin

import com.lexi.akin.game.Joystick
import com.lexi.akin.game.Terrain
import com.lexi.akin.game.World
import com.lexi.akin.update.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class AkinTest {
    @Test fun kahramanJoystickYonundeYurur() {
        val w = World()
        w.moveX = 1f
        repeat(60) { w.update(1f / 60f) }
        assertEquals(World.HERO_SPEED, w.hero.x, 1f)
        assertEquals(0f, w.hero.y, 0.001f)
        assertTrue(w.hero.moving)
        assertEquals(1f, w.hero.faceX, 0.001f)
    }

    @Test fun caprazHareketDahaHizliDegil() {
        val w = World()
        w.moveX = 1f; w.moveY = 1f
        repeat(120) { w.update(1f / 120f) }
        assertEquals(World.HERO_SPEED, hypot(w.hero.x, w.hero.y), 1f)
    }

    @Test fun hizKareHizindanBagimsiz() {
        val a = World().apply { moveX = 0.6f; moveY = -0.3f }
        val b = World().apply { moveX = 0.6f; moveY = -0.3f }
        repeat(60) { a.update(1f / 60f) }
        repeat(120) { b.update(1f / 120f) }
        assertEquals(a.hero.x, b.hero.x, 0.5f)
        assertEquals(a.hero.y, b.hero.y, 0.5f)
    }

    @Test fun takilmadaKahramanIsinlanmaz() {
        val w = World().apply { moveX = 1f }
        w.update(5f) // 5 saniyelik donma
        assertEquals(World.HERO_SPEED * World.MAX_DT, w.hero.x, 0.01f)
    }

    @Test fun durancaSonYonKorunur() {
        val w = World().apply { moveY = -1f }
        w.update(0.016f)
        w.moveY = 0f
        w.update(0.016f)
        assertFalse(w.hero.moving)
        assertEquals(-1f, w.hero.faceY, 0.001f)
    }

    @Test fun kameraKahramaniYakalar() {
        val w = World().apply { moveX = 1f }
        repeat(120) { w.update(1f / 60f) }
        w.moveX = 0f
        repeat(120) { w.update(1f / 60f) }
        assertEquals(w.hero.x, w.camX, 0.5f)
    }

    @Test fun joystickOluBolgeVeSinir() {
        val j = Joystick(radius = 100f, deadZone = 0.1f)
        j.down(500f, 500f)
        j.move(505f, 500f) // ölü bölge
        assertEquals(0f, j.x, 0f)
        j.move(600f, 500f) // tam sağ
        assertEquals(1f, j.x, 0.001f)
        assertEquals(0f, j.y, 0.001f)
        j.move(900f, 500f) // dairenin dışı: yine en fazla 1, merkez parmağı izler
        assertEquals(1f, j.x, 0.001f)
        assertEquals(800f, j.originX, 0.001f)
        j.move(700f, 500f) // geri gelince hemen sola döner
        assertEquals(-1f, j.x, 0.001f)
        j.up()
        assertEquals(0f, j.x, 0f)
        assertFalse(j.active)
    }

    @Test fun joystickUzunlukBiriGecmez() {
        val j = Joystick(radius = 100f)
        j.down(0f, 0f)
        j.move(300f, 300f)
        assertEquals(1f, hypot(j.x, j.y), 0.001f)
    }

    @Test fun araziRastgeleligiSabitVeAralikta() {
        for (ix in -50..50) for (iy in -50..50) {
            val r = Terrain.rand(ix, iy, 1)
            assertTrue(r >= 0f && r < 1f)
            assertEquals(r, Terrain.rand(ix, iy, 1), 0f)
        }
        // Dağılım tek değere yığılmasın
        val avg = (0 until 1000).map { Terrain.rand(it, it * 7 - 3, 2) }.average()
        assertTrue(avg > 0.4 && avg < 0.6)
    }

    @Test fun suslerSabitVeBaslangicBos() {
        for (ix in -1..0) for (iy in -1..0) assertEquals(Terrain.NONE, Terrain.prop(ix, iy))
        var count = 0
        for (ix in -40..40) for (iy in -40..40) {
            val k = Terrain.prop(ix, iy)
            assertEquals(k, Terrain.prop(ix, iy))
            if (k != Terrain.NONE) {
                count++
                // Süs kendi karosunun içinde kalır
                assertTrue(Terrain.propX(ix, iy) in ix * Terrain.TILE..(ix + 1) * Terrain.TILE)
                assertTrue(Terrain.propY(ix, iy) in iy * Terrain.TILE..(iy + 1) * Terrain.TILE)
            }
        }
        // Yaklaşık her beş karoda bir süs: ne boş ne kalabalık
        val ratio = count / (81f * 81f)
        assertTrue(ratio > 0.15f && ratio < 0.25f)
    }

    @Test fun guncellemeYalnizDahaYeniSurumuGorur() {
        val json = """{"tag_name":"build-7","name":"Akın 0.1.7","body":"Yenilik","assets":[{"name":"akin-7.apk","browser_download_url":"https://example.com/akin-7.apk","size":123}]}"""
        val info = Updater.parseRelease(json, 6)
        assertNotNull(info)
        assertEquals(7, info!!.code)
        assertEquals("0.1.7", info.name)
        assertEquals("https://example.com/akin-7.apk", info.apkUrl)
        assertNull(Updater.parseRelease(json, 7))
    }
}
