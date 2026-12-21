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
    /** Savurmayı kılıcın değdiği ana kadar ilerletir. */
    private fun swing(w: World) = repeat(12) { w.update(0.02f) }

    @Test fun kahramanJoystickYonundeYurur() {
        val w = World(1)
        w.moveX = 1f
        repeat(60) { w.update(1f / 60f) }
        assertEquals(World.HERO_SPEED, w.hero.x, 1f)
        assertEquals(0f, w.hero.y, 0.001f)
        assertTrue(w.hero.moving)
        assertEquals(1f, w.hero.faceX, 0.001f)
    }

    @Test fun caprazHareketDahaHizliDegil() {
        val w = World(1)
        w.moveX = 1f; w.moveY = 1f
        repeat(120) { w.update(1f / 120f) }
        assertEquals(World.HERO_SPEED, hypot(w.hero.x, w.hero.y), 1f)
    }

    @Test fun hizKareHizindanBagimsiz() {
        val a = World(1).apply { moveX = 0.6f; moveY = -0.3f }
        val b = World(1).apply { moveX = 0.6f; moveY = -0.3f }
        repeat(60) { a.update(1f / 60f) }
        repeat(120) { b.update(1f / 120f) }
        assertEquals(a.hero.x, b.hero.x, 0.5f)
        assertEquals(a.hero.y, b.hero.y, 0.5f)
    }

    @Test fun takilmadaKahramanIsinlanmaz() {
        val w = World(1).apply { moveX = 1f }
        w.update(5f) // 5 saniyelik donma
        assertEquals(World.HERO_SPEED * World.MAX_DT, w.hero.x, 0.01f)
    }

    @Test fun durancaSonYonKorunur() {
        val w = World(1).apply { moveY = -1f }
        w.update(0.016f)
        w.moveY = 0f
        w.update(0.016f)
        assertFalse(w.hero.moving)
        assertEquals(-1f, w.hero.faceY, 0.001f)
    }

    @Test fun kameraKahramaniYakalar() {
        val w = World(1).apply { moveX = 1f }
        repeat(60) { w.update(1f / 60f) }
        w.moveX = 0f
        repeat(60) { w.update(1f / 60f) }
        assertEquals(w.hero.x, w.camX, 0.5f)
    }

    @Test fun joystickSabitMerkezOluBolgeVeSinir() {
        val j = Joystick(radius = 100f, deadZone = 0.1f)
        j.setCenter(500f, 500f)
        j.touch(505f, 500f) // ölü bölge
        assertTrue(j.active)
        assertEquals(0f, j.x, 0f)
        j.touch(600f, 500f) // tam sağ
        assertEquals(1f, j.x, 0.001f)
        assertEquals(0f, j.y, 0.001f)
        j.touch(900f, 500f) // dairenin dışı: yine en fazla 1, merkez yerinden oynamaz
        assertEquals(1f, j.x, 0.001f)
        assertEquals(500f, j.centerX, 0f)
        j.touch(400f, 500f) // merkezin solu
        assertEquals(-1f, j.x, 0.001f)
        j.touch(800f, 800f)
        assertEquals(1f, hypot(j.x, j.y), 0.001f)
        j.up()
        assertEquals(0f, j.x, 0f)
        assertFalse(j.active)
    }

    @Test fun canavarlarEkraninDisindaDogupYaklasir() {
        val w = World(7)
        repeat(240) { w.update(1f / 60f) } // 4 saniye
        assertTrue(w.enemyCount in 1..6)
        // Hepsi ekranın dışında doğdu ve kahramana doğru yürüyor
        val far = hypot(w.viewW, w.viewH) / 2f + World.SPAWN_MARGIN
        for (i in 0 until w.enemyCount) {
            val d = hypot(w.ex[i] - w.hero.x, w.ey[i] - w.hero.y)
            assertTrue(d <= far + 1f)
        }
        val i0x = w.ex[0]; val i0y = w.ey[0]
        val before = hypot(i0x - w.hero.x, i0y - w.hero.y)
        w.update(1f / 60f)
        assertTrue(hypot(w.ex[0] - w.hero.x, w.ey[0] - w.hero.y) < before)
    }

    @Test fun otomatikVurusMenzildekiniOldurur() {
        val w = World(1)
        val near = w.addEnemy(World.SKELETON, 120f, 0f)
        w.addEnemy(World.SKELETON, -120f, 0f) // arkada: yayın dışında
        w.addEnemy(World.SKELETON, 900f, 0f)  // menzil dışında
        assertEquals(0, near)
        w.hero.cooldown = 0f
        w.update(0.001f)
        // Kılıç savruldu ama henüz değmedi
        assertEquals(0, w.kills)
        assertTrue(w.hero.hitPending)
        assertEquals(0, w.hero.dir)
        swing(w)
        assertEquals(1, w.kills)
        assertFalse(w.hero.hitPending)
        assertTrue(w.edying[0] > 0f)
        assertEquals(0f, w.edying[1], 0f)
        assertEquals(0f, w.edying[2], 0f)
        assertEquals(1f, w.hero.attackX, 0.01f)
        // Ölüm animasyonu bitince diziden çıkar
        w.hero.cooldown = 1e9f // bir daha vurmasın
        w.hero.invuln = 1e9f
        repeat(60) { w.update(World.DYING_TIME / 50f) }
        assertEquals(2, w.enemyCount)
        assertTrue(w.edying.take(w.enemyCount).all { it == 0f })
    }

    @Test fun hortlakUcVurustaOlurVeGeriSavrulur() {
        val w = World(1)
        w.addEnemy(World.GHOUL, 100f, 0f)
        w.hero.invuln = 1e9f
        w.hero.cooldown = 0f
        w.update(0.001f)
        // Değme anına kadar tek tek ilerlet: geri savrulma o karede olur
        var guard = 0
        while (w.hero.hitPending && guard++ < 100) { val x = w.ex[0]; w.update(0.01f); if (!w.hero.hitPending) assertTrue(w.ex[0] > x + World.KNOCKBACK - 5f) }
        assertEquals(0, w.kills)
        assertEquals(20f, w.ehp[0], 0.001f)
        w.hero.cooldown = 0f
        swing(w)
        assertEquals(0, w.kills)
        w.hero.cooldown = 0f
        swing(w)
        assertEquals(1, w.kills)
    }

    @Test fun dortYon() {
        assertEquals(0, World.dir4(1f, 0.5f))
        assertEquals(1, World.dir4(0.3f, 1f))
        assertEquals(2, World.dir4(-1f, -0.9f))
        assertEquals(3, World.dir4(0f, -1f))
    }

    @Test fun degenCanavarHasarVerirVeKahramanOlur() {
        val w = World(1)
        w.hero.cooldown = 1e9f // vurmasın: yalnız hasarı deniyoruz
        w.addEnemy(World.SKELETON, 10f, 0f)
        w.update(0.016f)
        assertEquals(World.HERO_HP - 8f, w.hero.hp, 0.001f)
        // Korunma süresinde yeniden hasar almaz
        w.update(0.016f)
        assertEquals(World.HERO_HP - 8f, w.hero.hp, 0.001f)
        var guard = 0
        while (!w.over && guard++ < 5000) w.update(0.05f)
        assertTrue(w.hero.dead)
        assertTrue(w.over)
        assertEquals(0f, w.hero.hp, 0f)
        // Ölünce süre durur
        val t = w.time
        w.update(0.05f)
        assertEquals(t, w.time, 0f)
    }

    @Test fun sekizYon() {
        assertEquals(0, World.dir8(1f, 0f))
        assertEquals(1, World.dir8(1f, 1f))
        assertEquals(2, World.dir8(0f, 1f))
        assertEquals(3, World.dir8(-1f, 1f))
        assertEquals(4, World.dir8(-1f, 0f))
        assertEquals(5, World.dir8(-1f, -1f))
        assertEquals(6, World.dir8(0f, -1f))
        assertEquals(7, World.dir8(1f, -1f))
        // Sınıra yakın açılar en yakın yöne yuvarlanır
        assertEquals(0, World.dir8(1f, 0.3f))
        assertEquals(4, World.dir8(-1f, -0.2f))
        // Yürürken görsel yürüdüğü yöne döner
        val w = World(1).apply { moveX = -1f; moveY = -1f }
        w.update(0.016f)
        assertEquals(5, w.hero.dir)
    }

    @Test fun canavarlarUstUsteBinmez() {
        val w = World(1)
        w.hero.cooldown = 1e9f
        repeat(30) { w.addEnemy(World.SKELETON, 400f + it * 0.5f, 300f) }
        repeat(180) { w.update(1f / 60f) }
        var tooClose = 0
        for (i in 0 until w.enemyCount) for (j in i + 1 until w.enemyCount)
            if (hypot(w.ex[i] - w.ex[j], w.ey[i] - w.ey[j]) < 20f) tooClose++
        assertEquals(0, tooClose)
    }

    @Test fun canavarSayisiSiniriAsmaz() {
        val w = World(1)
        repeat(World.MAX_ENEMIES + 50) { w.addEnemy(World.SKELETON, 5000f + it * 60f, 5000f) }
        assertEquals(World.MAX_ENEMIES, w.enemyCount)
        assertEquals(-1, w.addEnemy(World.SKELETON, 0f, 0f))
        assertTrue(w.spawnInterval() > World.SPAWN_FAST)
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
                // Süs kendi hücresinin içinde kalır
                assertTrue(Terrain.propX(ix, iy) in ix * Terrain.TILE..(ix + 1) * Terrain.TILE)
                assertTrue(Terrain.propY(ix, iy) in iy * Terrain.TILE..(iy + 1) * Terrain.TILE)
            }
        }
        val ratio = count / (81f * 81f)
        assertTrue(ratio > 0.15f && ratio < 0.25f)
    }

    @Test fun ormanlarKumeHalindeVeDengeli() {
        var trees = 0; var withNeighbour = 0
        val n = 200
        for (cx in -n..n) for (cy in -n..n) {
            val t = Terrain.tree(cx, cy)
            assertEquals(t, Terrain.tree(cx, cy))
            assertTrue(t in -1..4)
            if (t >= 0) {
                trees++
                if (Terrain.tree(cx + 1, cy) >= 0 || Terrain.tree(cx, cy + 1) >= 0) withNeighbour++
            }
        }
        // Dengeli: arazinin ne çoğu ne azı ağaçlık
        val share = trees / ((2 * n + 1f) * (2 * n + 1f))
        assertTrue("ağaç oranı $share", share > 0.06f && share < 0.2f)
        // Ağaçlar rastgele dağılmış olsaydı komşusu olanların oranı 2 x pay kadar olurdu; kümeler hâlinde olduğu için çok daha fazla
        assertTrue("komşulu ${withNeighbour.toFloat() / trees}", withNeighbour > trees * 0.4f)
        // Başlangıç noktasının çevresi açık
        for (cx in -2..1) for (cy in -2..1) assertEquals(-1, Terrain.tree(cx, cy))
    }

    /** Verilen türde engeli olan ilk hücreyi bulur. */
    private fun findTree(): Pair<Int, Int> {
        for (cx in 3..400) for (cy in 3..40) if (Terrain.tree(cx, cy) >= 0) return cx to cy
        error("ağaç bulunamadı")
    }

    @Test fun kahramanGovdeninIcindenGecemez() {
        val (cx, cy) = findTree()
        val tx = Terrain.treeX(cx, cy); val ty = Terrain.treeY(cx, cy) - Terrain.TRUNK_UP
        val w = World(1)
        w.hero.cooldown = 1e9f
        // Gövdenin solundan sağa doğru, tam üstüne yürü
        w.hero.x = tx - 60f; w.hero.y = ty + 2f
        w.moveX = 1f
        var closest = Float.MAX_VALUE
        repeat(120) { w.update(1f / 120f); closest = minOf(closest, hypot(w.hero.x - tx, w.hero.y - ty)) }
        assertTrue("en yakın $closest", closest >= Terrain.TRUNK_R + World.HERO_FOOT - 0.5f)
        // Takılıp kalmaz: gövdenin çevresinden dolanıp öbür tarafa geçer
        assertTrue(w.hero.x > tx + 20f)
    }

    @Test fun iskeletDolanirHayaletIcindenGecer() {
        val (cx, cy) = findTree()
        val tx = Terrain.treeX(cx, cy); val ty = Terrain.treeY(cx, cy) - Terrain.TRUNK_UP
        for (type in intArrayOf(World.SKELETON, World.WRAITH)) {
            val w = World(1)
            w.hero.cooldown = 1e9f; w.hero.invuln = 1e9f
            w.hero.x = tx + 300f; w.hero.y = ty + 1f
            w.addEnemy(type, tx - 80f, ty + 1f)
            var closest = Float.MAX_VALUE
            repeat(300) { w.update(1f / 120f); closest = minOf(closest, hypot(w.ex[0] - tx, w.ey[0] - ty)) }
            if (type == World.SKELETON) assertTrue("iskelet $closest", closest >= Terrain.TRUNK_R + World.ENEMY_FOOT - 0.5f)
            else assertTrue("hayalet $closest", closest < 5f)
            // İkisi de kahramana ulaşır
            assertTrue(w.ex[0] > tx + 150f)
        }
    }

    @Test fun kucukBitkilerYalnizCimende() {
        var count = 0
        for (x in -100..100) for (y in -100..100) {
            val code = Terrain.groundCode(x, y)
            val d = Terrain.decal(x, y, code)
            assertTrue(d in 0..4)
            if (code != 15) assertEquals(0, d)
            if (d != 0) {
                count++
                assertTrue(Terrain.decalX(x, y) in x * Terrain.GROUND..(x + 1) * Terrain.GROUND)
            }
            // Düz karolar dört çeşitten biri, geçişler kendi kodu
            val t = Terrain.groundTile(x, y, code)
            if (code in 1..14) assertEquals(code, t) else assertTrue(t in 0..21)
        }
        val share = count / (201f * 201f)
        assertTrue("bitki oranı $share", share > 0.05f && share < 0.3f)
    }

    @Test fun zeminYollariSabitVeSeyrek() {
        var dirt = 0
        for (x in -150..150) for (y in -150..150) {
            val d = Terrain.isDirt(x, y)
            assertEquals(d, Terrain.isDirt(x, y))
            if (d) dirt++
        }
        // Yollar arazinin küçük bir kısmını kaplar ama vardır
        val share = dirt / (301f * 301f)
        assertTrue("toprak oranı $share", share > 0.05f && share < 0.3f)
        // Köşe kodu komşu karolarla uyuşur: bir karonun sağ köşeleri, sağındaki karonun sol köşeleridir
        for (x in -40..40) for (y in -40..40) {
            val a = Terrain.groundCode(x, y); val b = Terrain.groundCode(x + 1, y)
            assertEquals((a shr 2) and 1, (b shr 3) and 1) // KD = sağdakinin KB'si
            assertEquals(a and 1, (b shr 1) and 1)          // GD = sağdakinin GB'si
            val c = Terrain.groundCode(x, y + 1)
            assertEquals((a shr 1) and 1, (c shr 3) and 1) // GB = alttakinin KB'si
            assertEquals(a and 1, (c shr 2) and 1)          // GD = alttakinin KD'si
        }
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

    @Test fun okcuMenzildeDururVeOkAtar() {
        val w = World(1)
        w.hero.cooldown = 1e9f
        w.addEnemy(World.ARCHER, 900f, 0f)
        val range = World.TYPES[World.ARCHER].range
        // (ilk iskeletler kahramana varmadan biter)
        repeat(390) { w.update(1f / 60f) }
        // Kahramana değecek kadar yaklaşmaz, menzilde bekler
        assertEquals(range, hypot(w.ex[0] - w.hero.x, w.ey[0] - w.hero.y), 2f)
        assertFalse(w.emove[0])
        // Okları kahramana değip hasar verir
        assertTrue("can ${w.hero.hp}", w.hero.hp < World.HERO_HP)
        assertEquals(0f, (World.HERO_HP - w.hero.hp) % World.TYPES[World.ARCHER].damage, 0.001f)
    }

    @Test fun mermiIskalarsaHasarVermez() {
        val w = World(1)
        w.hero.cooldown = 1e9f
        w.addEnemy(World.MAGE, 430f, 0f)
        w.etimer[0] = 0f
        w.update(1f / 60f)
        // Önce asasını kaldırır: büyü animasyonun ortasında çıkar
        assertEquals(0, (0 until World.MAX_SHOTS).count { w.shotLife[it] > 0f })
        repeat(30) { w.update(1f / 60f) }
        assertEquals(1, (0 until World.MAX_SHOTS).count { w.shotLife[it] > 0f })
        // Kahraman yana kaçar: büyü boşa gider ve ömrü bitince kaybolur
        w.etimer[0] = 1e9f
        w.hero.y = 600f
        repeat(60 * 4) { w.update(1f / 60f) }
        assertEquals(World.HERO_HP, w.hero.hp, 0f)
        assertEquals(0, (0 until World.MAX_SHOTS).count { w.shotLife[it] > 0f })
    }

    @Test fun bossSavururVeAgirHasarVerir() {
        val w = World(1)
        w.hero.cooldown = 1e9f
        w.addEnemy(World.BOSS, 200f, 0f)
        var swung = false
        repeat(60 * 4) { w.update(1f / 60f); if (w.eattack[0] < World.BOSS_ATTACK_ANIM) swung = true }
        assertTrue(swung)
        assertTrue("can ${w.hero.hp}", w.hero.hp <= World.HERO_HP - World.TYPES[World.BOSS].damage)
        // Savurma başladıktan sonra uzaklaşan kahraman hasar almaz
        val v = World(1)
        v.hero.cooldown = 1e9f
        v.addEnemy(World.BOSS, 100f, 0f)
        v.update(1f / 60f)
        assertTrue(v.eattack[0] < World.BOSS_ATTACK_ANIM)
        v.hero.x = -600f
        repeat(60) { v.update(1f / 60f) }
        assertEquals(World.HERO_HP, v.hero.hp, 0f)
    }

    @Test fun bossGeriSavrulmazVeBelirliAraliklaGelir() {
        val w = World(1)
        w.hero.invuln = 1e9f
        w.addEnemy(World.BOSS, 55f, 0f)
        val x0 = w.ex[0]
        w.hero.cooldown = 0f
        repeat(30) { w.update(1f / 60f) }
        assertTrue(w.ehp[0] < World.TYPES[World.BOSS].hp)
        assertEquals(x0, w.ex[0], 0.001f)
        val v = World(2)
        v.hero.invuln = 1e9f; v.hero.cooldown = 1e9f
        var t = 0f
        while (t < World.BOSS_EVERY + 1f) { v.update(1f / 30f); t += 1f / 30f }
        assertEquals(1, (0 until v.enemyCount).count { v.etype[it] == World.BOSS })
    }

    @Test fun olenCanavarRuhBirakirKahramanToplar() {
        val w = World(4)
        w.hero.invuln = 1e9f
        w.addEnemy(World.SKELETON, 100f, 0f)
        w.hero.cooldown = 0f
        repeat(20) { w.update(1f / 60f) }
        assertEquals(1, w.kills)
        // Ruh yere düştü (ya da çoktan toplandı); menzilde olduğu için kahramana çekilir ve toplanır
        repeat(60) { w.update(1f / 60f) }
        assertEquals(1, w.xp)
        assertFalse((0 until World.MAX_LOOT).any { w.lootLive[it] && w.lootKind[it] == World.SOUL })
    }

    @Test fun ruhlarSeviyeAtlatirSikkeSayilirIksirIyilestirir() {
        val w = World(4)
        w.hero.cooldown = 1e9f; w.hero.invuln = 1e9f
        repeat(World.XP_BASE) { w.addLoot(World.SOUL, 10f, 0f) }
        w.addLoot(World.COIN, 0f, 10f); w.addLoot(World.COIN, 0f, 12f)
        w.update(1f / 60f)
        assertEquals(2, w.level)
        assertEquals(0, w.xp)
        assertEquals(World.XP_BASE + World.XP_STEP, w.xpNeed())
        assertEquals(2, w.coins)
        // Uzaktaki ganimet yerinde kalır
        w.addLoot(World.COIN, 900f, 0f)
        repeat(30) { w.update(1f / 60f) }
        assertEquals(2, w.coins)
        // İksir: can doluyken alınmaz, eksikken iyileştirir (en fazla tam cana kadar)
        w.addLoot(World.POTION, 5f, 0f)
        w.update(1f / 60f)
        assertTrue((0 until World.MAX_LOOT).any { w.lootLive[it] && w.lootKind[it] == World.POTION })
        w.hero.hp = 90f
        w.update(1f / 60f)
        assertEquals(World.HERO_HP, w.hero.hp, 0f)
        assertFalse((0 until World.MAX_LOOT).any { w.lootLive[it] && w.lootKind[it] == World.POTION })
    }

    @Test fun surulerEkraninDisindanGelipGecer() {
        val w = World(6)
        w.hero.cooldown = 1e9f
        for (kind in intArrayOf(World.CROW, World.DEER)) w.addFlock(kind)
        val n = (0 until World.MAX_CRITTERS).count { w.critLife[it] > 0f }
        assertTrue("sürü $n", n in 8..14)
        // Hepsi ekranın dışında başlar
        for (i in 0 until World.MAX_CRITTERS) if (w.critLife[i] > 0f) assertTrue(kotlin.math.abs(w.critX[i] - w.hero.x) > w.viewW / 2f)
        // Ekrandan geçerler: bir ara kahramanın hizasına gelirler
        var crossed = false
        repeat(60 * 7) {
            w.update(1f / 60f)
            for (i in 0 until World.MAX_CRITTERS) if (w.critLife[i] > 0f && kotlin.math.abs(w.critX[i] - w.hero.x) < 60f) crossed = true
        }
        assertTrue(crossed)
    }

    @Test fun yarasalarPasifGecerVurulursaRuhBirakir() {
        val w = World(8)
        w.hero.cooldown = 1e9f
        w.addBats()
        val n = (0 until w.enemyCount).count { w.etype[it] == World.BAT }
        assertTrue("yarasa $n", n in 8..12)
        // Kahramanın üstünden geçseler de hasar vermezler
        for (i in 0 until w.enemyCount) { w.ex[i] = -40f + i * 6f; w.ey[i] = 0f; w.evx[i] = 300f; w.evy[i] = 0f }
        repeat(20) { w.update(1f / 60f) }
        assertEquals(World.HERO_HP, w.hero.hp, 0f)
        // Kılıç değerse tek vuruşta ölür ve ruh bırakır
        w.hero.cooldown = 0f
        repeat(15) { w.update(1f / 60f) }
        assertTrue(w.kills > 0)
        assertTrue(w.xp > 0 || (0 until World.MAX_LOOT).any { w.lootLive[it] && w.lootKind[it] == World.SOUL })
        // Kalanlar uçup gider ve kaybolur
        w.hero.cooldown = 1e9f
        repeat(60 * 14) { w.update(1f / 60f) }
        assertEquals(0, (0 until w.enemyCount).count { w.etype[it] == World.BAT && w.edying[it] <= 0f && kotlin.math.abs(w.ex[it] - w.hero.x) < 3000f && w.evx[it] == 300f })
    }

    @Test fun kurtDolanarakGelirIsirir() {
        val w = World(9)
        w.hero.cooldown = 1e9f
        w.addEnemy(World.WOLF, 700f, 0f)
        w.ephase[0] = 0.2f
        var maxSide = 0f
        repeat(150) { w.update(1f / 60f); maxSide = maxOf(maxSide, kotlin.math.abs(w.ey[0])) }
        // Dümdüz gelmedi: yoldan belirgin biçimde saptı
        assertTrue("sapma $maxSide", maxSide > 80f)
        repeat(200) { w.update(1f / 60f) }
        assertTrue("can ${w.hero.hp}", w.hero.hp < World.HERO_HP)
    }

    @Test fun devAgirVururGeriSavrulmazBolGanimetBirakir() {
        val w = World(10)
        w.hero.invuln = 1e9f
        w.addEnemy(World.GIANT, 50f, 0f)
        val x0 = w.ex[0]
        w.hero.cooldown = 0f
        repeat(30) { w.update(1f / 60f) }
        assertTrue(w.ehp[0] < World.TYPES[World.GIANT].hp)
        assertEquals(x0, w.ex[0], 0.001f)
        w.ehp[0] = 5f
        w.hero.x = -2000f   // ganimet toplanmasın diye vuruştan hemen sonra uzaklaş
        w.hero.x = 0f
        repeat(60) { w.update(1f / 60f); if (w.kills > 0 && w.hero.x == 0f) { w.hero.x = -3000f; w.camX = -3000f } }
        assertEquals(1, w.kills)
        assertEquals(World.GIANT_SOULS, w.xp + (0 until World.MAX_LOOT).count { w.lootLive[it] && w.lootKind[it] == World.SOUL } + (w.level - 1) * 100)
        // Yumruğu ağırdır
        val v = World(11)
        v.hero.cooldown = 1e9f
        v.addEnemy(World.GIANT, 60f, 0f)
        repeat(70) { v.update(1f / 60f) }
        assertEquals(World.HERO_HP - World.TYPES[World.GIANT].damage, v.hero.hp, 0f)
    }

    private fun levelUp(w: World) {
        val before = w.level
        var guard = 0
        while (w.level == before && guard++ < 200) { w.addLoot(World.SOUL, w.hero.x + 5f, w.hero.y); w.update(1f / 60f) }
    }

    @Test fun seviyeAtlayincaUcFarkliYetenekSunulur() {
        val w = World(12)
        w.hero.cooldown = 1e9f; w.hero.invuln = 1e9f
        assertEquals(0, w.pendingChoices)
        levelUp(w)
        assertEquals(1, w.pendingChoices)
        assertEquals(3, w.offerCount)
        assertEquals(3, setOf(w.offer[0], w.offer[1], w.offer[2]).size)
        for (j in 0..2) assertTrue(w.offer[j] in 0 until World.POWER_COUNT)
        val k = w.offer[1]
        w.pick(1)
        assertEquals(1, w.power[k])
        assertEquals(0, w.pendingChoices)
        assertEquals(0, w.offerCount)
        // Bekleyen seçim yokken seçim yapılamaz
        w.pick(0)
        assertEquals(1, w.power.sum())
    }

    @Test fun yeteneklerAltiKademedeBiterSonraSunulmaz() {
        val w = World(13)
        w.hero.cooldown = 1e9f; w.hero.invuln = 1e9f
        var guard = 0
        while (w.power.sum() < World.POWER_COUNT * World.MAX_POWER && guard++ < 200) {
            w.hero.hp = w.maxHp
            for (i in 0 until w.enemyCount) w.ex[i] = 1e7f   // yetenekler denemeyi etkilemesin: canavarlar uzakta
            levelUp(w)
            while (w.pendingChoices > 0) w.pick(0)
        }
        for (k in 0 until World.POWER_COUNT) assertEquals(World.MAX_POWER, w.power[k])
        // Hepsi nihai hâlde: seviye atlansa da seçim açılmaz
        levelUp(w)
        assertEquals(0, w.pendingChoices)
        assertEquals(0, w.offerCount)
        assertEquals(8, w.orbitCount())
    }

    /** Tek yetenekle, vuruşu kapalı bir dünya; canavarlar yerinde dursun diye sersemletilir. */
    private fun powerWorld(k: Int, level: Int): World {
        val w = World(20L + k)
        w.hero.cooldown = 1e9f; w.hero.invuln = 1e9f
        w.power[k] = level
        return w
    }
    private fun still(w: World, type: Int, x: Float, y: Float): Int { val i = w.addEnemy(type, x, y); w.estun[i] = 1e9f; return i }

    @Test fun donenKiliclarDegdigineVurur() {
        val w = powerWorld(World.ORBIT, 1)
        assertEquals(1, w.orbitCount())
        still(w, World.GHOUL, World.ORBIT_R, 0f)
        val far = still(w, World.GHOUL, 600f, 0f)
        repeat(130) { w.update(1f / 60f) }   // bir turdan fazla
        assertTrue(w.ehp[0] < World.TYPES[World.GHOUL].hp)
        assertEquals(World.TYPES[World.GHOUL].hp, w.ehp[far], 0f)
        w.power[World.ORBIT] = 4
        assertEquals(4, w.orbitCount())
    }

    @Test fun ruhKuresiEnYakinaGiderNihaiHaldePatlar() {
        val w = powerWorld(World.ORB, 1)
        still(w, World.SKELETON, 300f, 0f)
        repeat(60) { w.update(1f / 60f) }
        assertEquals(1, w.kills)
        // Menzilde düşman yokken küre atılmaz
        repeat(120) { w.update(1f / 60f) }
        assertEquals(0, (0 until World.MAX_BOLTS).count { w.boltLife[it] > 0f })
        // Nihai hâl: vurduğunun yanındaki de patlamadan hasar alır
        val v = powerWorld(World.ORB, World.MAX_POWER)
        still(v, World.GHOUL, 300f, 0f)
        val side = still(v, World.BOSS, 300f, 90f)
        var guard = 0
        while (v.ehp[side] == World.TYPES[World.BOSS].hp && guard++ < 240) v.update(1f / 60f)
        assertTrue(v.ehp[side] < World.TYPES[World.BOSS].hp)
        assertTrue((0 until World.MAX_BOOMS).any { v.boomAge[it] < World.BOOM_LIFE })
    }

    @Test fun simsekMenzildekineDuserNihaiHaldeSicrar() {
        val w = powerWorld(World.BOLT, 1)
        still(w, World.BOSS, 200f, 0f)
        still(w, World.BOSS, 2000f, 0f)
        w.update(1f / 60f)
        assertTrue((0 until World.MAX_ZAPS).any { w.zapAge[it] < World.ZAP_LIFE })
        repeat(20) { w.update(1f / 60f) }
        assertEquals(World.TYPES[World.BOSS].hp - (World.BOLT_DAMAGE + World.BOLT_DAMAGE_STEP), w.ehp[0], 0.001f)
        assertEquals(World.TYPES[World.BOSS].hp, w.ehp[1], 0f)
        val v = powerWorld(World.BOLT, World.MAX_POWER)
        for (j in 0..3) still(v, World.BOSS, 200f + j * 70f, 0f)
        v.update(1f / 60f)
        // Zincir: dördü de birbirine sıçrama menzilinde, hepsi vurulur
        for (j in 0..3) assertTrue("halka $j", v.ehp[j] < World.TYPES[World.BOSS].hp)
        assertEquals(3, (0 until World.MAX_ZAPS).count { v.zapAge[it] < World.ZAP_LIFE && v.zapChain[it] })
    }

    @Test fun sarsintiCevreyeVururIterNihaiHaldeSersemletir() {
        val w = powerWorld(World.QUAKE, 1)
        val near = w.addEnemy(World.GHOUL, 120f, 0f)
        val far = still(w, World.GHOUL, 900f, 0f)
        w.update(1f / 60f)
        assertTrue(w.ehp[near] < World.TYPES[World.GHOUL].hp)
        assertTrue(w.ex[near] > 150f)
        assertEquals(World.TYPES[World.GHOUL].hp, w.ehp[far], 0f)
        val v = powerWorld(World.QUAKE, World.MAX_POWER)
        val b = v.addEnemy(World.BOSS, 200f, 0f)
        repeat(60) { v.update(1f / 60f) }
        // Üç halka: üç kez hasar; sersemlediği için yerinden kıpırdamadı
        val dmg = World.QUAKE_DAMAGE + World.QUAKE_DAMAGE_STEP * World.MAX_POWER
        assertEquals(World.TYPES[World.BOSS].hp - 3 * dmg, v.ehp[b], 0.001f)
        assertEquals(200f, v.ex[b], 3f)
    }

    @Test fun haleIcindekilereHasarVerirNihaiHaldeYavaslatir() {
        val w = powerWorld(World.AURA, 2)
        still(w, World.BOSS, w.auraRadius() - 10f, 0f)
        still(w, World.BOSS, w.auraRadius() + 120f, 0f)
        repeat(61) { w.update(1f / 60f) }
        assertTrue(w.ehp[0] < World.TYPES[World.BOSS].hp)
        assertEquals(World.TYPES[World.BOSS].hp, w.ehp[1], 0f)
        // Nihai hâl: alandaki düşman daha yavaş yürür
        fun walked(level: Int): Float {
            val v = powerWorld(World.AURA, level)
            v.addEnemy(World.GIANT, 260f, 0f)
            repeat(30) { v.update(1f / 60f) }
            return 260f - v.ex[0]
        }
        assertTrue(walked(World.MAX_POWER) < walked(0) * 0.7f)
    }

    @Test fun baltaGidipDonerNihaiHaldeSurekliDoner() {
        val w = powerWorld(World.AXE, 1)
        w.hero.faceX = 1f; w.hero.faceY = 0f
        still(w, World.GHOUL, 200f, 0f)
        still(w, World.GHOUL, -200f, 0f)
        w.update(1f / 60f)
        assertEquals(1, (0 until World.MAX_BOLTS).count { w.boltLife[it] > 0f && w.boltKind[it] == World.AXE })
        var maxX = 0f
        repeat(110) { w.update(1f / 60f); for (b in 0 until World.MAX_BOLTS) if (w.boltLife[b] > 0f) maxX = maxOf(maxX, w.boltX[b]) }
        // Menzili kadar gitti, döndü ve yakalandı; yalnız önündekine vurdu
        assertEquals(World.AXE_REACH + World.AXE_REACH_STEP, maxX, 14f)
        assertEquals(0, (0 until World.MAX_BOLTS).count { w.boltLife[it] > 0f })
        assertTrue(w.ehp[0] < World.TYPES[World.GHOUL].hp)
        assertEquals(World.TYPES[World.GHOUL].hp, w.ehp[1], 0f)
        val v = powerWorld(World.AXE, World.MAX_POWER)
        still(v, World.BOSS, 175f, 0f)
        repeat(240) { v.update(1f / 60f) }
        assertEquals(0, (0 until World.MAX_BOLTS).count { v.boltLife[it] > 0f })
        assertTrue(v.ehp[0] < World.TYPES[World.BOSS].hp)
    }

    @Test fun yenilenmeVeCanCalmaIyilestirir() {
        val w = World(14)
        w.hero.cooldown = 1e9f; w.hero.invuln = 1e9f
        w.skill[World.SKILL_REGEN] = 2
        w.hero.hp = 50f
        repeat(60) { w.update(1f / 60f) }
        assertEquals(50f + 2 * World.REGEN_STEP, w.hero.hp, 0.05f)
        w.skill[World.SKILL_REGEN] = 0
        w.skill[World.SKILL_LIFESTEAL] = 3
        val hp = w.hero.hp
        w.addEnemy(World.SKELETON, 90f, 0f)
        w.hero.cooldown = 0f
        repeat(15) { w.update(1f / 60f) }
        assertEquals(1, w.kills)
        assertEquals(hp + 3f, w.hero.hp, 0.001f)
    }
}
