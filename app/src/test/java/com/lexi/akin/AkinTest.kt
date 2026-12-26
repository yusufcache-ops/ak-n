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
        // Geri savrulan hortlak kılıç menzilinin dışına düşer: her vuruştan önce yeniden yaklaştırılır
        w.ex[0] = 100f; w.hero.cooldown = 0f
        swing(w)
        assertEquals(0, w.kills)
        w.ex[0] = 100f; w.hero.cooldown = 0f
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
        // İskelet kılıcını savurur: hasar değdiği anda değil, vuruş anında gelir
        w.update(0.016f)
        assertEquals(World.HERO_HP, w.hero.hp, 0f)
        assertTrue(w.eattack[0] < World.ATTACK_TIME[World.SKELETON])
        repeat(20) { w.update(0.016f) }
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

    @Test fun seviyeAtlayincaYetenekSunulur() {
        val w = World(12)
        w.hero.cooldown = 1e9f; w.hero.invuln = 1e9f
        assertEquals(0, w.pendingChoices)
        levelUp(w)
        assertEquals(1, w.pendingChoices)
        // Sunulanlar birbirinden farklıdır ve en çok üç tanedir (şimdilik tek yetenek var)
        assertEquals(minOf(3, World.POWER_COUNT), w.offerCount)
        assertEquals(w.offerCount, (0 until w.offerCount).map { w.offer[it] }.toSet().size)
        for (j in 0 until w.offerCount) assertTrue(w.offer[j] in 0 until World.POWER_COUNT)
        val k = w.offer[0]
        w.pick(0)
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
            for (i in 0 until w.enemyCount) w.ex[i] = 1e7f   // canavarlar denemeyi etkilemesin
            levelUp(w)
            while (w.pendingChoices > 0) w.pick(0)
        }
        for (k in 0 until World.POWER_COUNT) assertEquals(World.MAX_POWER, w.power[k])
        // Hepsi nihai hâlde: seviye atlansa da seçim açılmaz
        levelUp(w)
        assertEquals(0, w.pendingChoices)
        assertEquals(0, w.offerCount)
    }

    /** Tek yetenekle, vuruşu kapalı bir dünya; canavarlar yerinde dursun diye sersemletilir. */
    private fun powerWorld(k: Int, level: Int): World {
        val w = World(20L + k)
        w.hero.cooldown = 1e9f; w.hero.invuln = 1e9f
        w.power[k] = level
        return w
    }
    private fun still(w: World, type: Int, x: Float, y: Float): Int { val i = w.addEnemy(type, x, y); w.estun[i] = 1e9f; return i }

    @Test fun yildirimKendiligindenCakipDusmanlarArasindaSeker() {
        val w = powerWorld(World.BOLT, 1)
        // Kahraman hiç vurmaz: yıldırım kılıçtan bağımsızdır
        w.hero.cooldown = 1e9f
        // Dört dev art arda dizili: ilki yıldırımın erişiminde, diğerleri sekme mesafesinde
        for (j in 0..3) still(w, World.BOSS, 300f + j * 150f, 0f)
        val far = still(w, World.BOSS, 300f, 900f)
        val hp = World.TYPES[World.BOSS].hp
        w.update(1f / 60f)
        // En yakındakine iner, 1. kademede 2 kez seker
        assertEquals(hp - w.chainDamage(), w.ehp[0], 0.001f)
        assertEquals(hp - w.chainDamage(), w.ehp[1], 0.001f)
        assertEquals(hp - w.chainDamage(), w.ehp[2], 0.001f)
        assertEquals(3, (0 until World.MAX_ZAPS).count { w.zapAge[it] < World.ZAP_LIFE })
        // Aralık dolmadan yeniden çakmaz, dolunca çakar
        repeat((w.boltEvery() * 60f).toInt() - 3) { w.update(1f / 60f) }
        assertEquals(hp - w.chainDamage(), w.ehp[0], 0.001f)
        repeat(6) { w.update(1f / 60f) }
        assertEquals(hp - 2 * w.chainDamage(), w.ehp[0], 0.001f)
        assertEquals(hp, w.ehp[3], 0f)       // sekme sayısı bitti
        assertEquals(hp, w.ehp[far], 0f)     // erişimin ve sekme mesafesinin dışında
        // Erişimde düşman yoksa bekler
        val e = powerWorld(World.BOLT, 1)
        val lone = still(e, World.BOSS, World.BOLT_REACH + 200f, 0f)
        repeat(30) { e.update(1f / 60f) }
        assertEquals(hp, e.ehp[lone], 0f)
        // Kademe: daha çok sekme, daha uzağa, daha sert
        val v = powerWorld(World.BOLT, 4)
        assertTrue(v.chainJumps() > w.chainJumps())
        assertTrue(v.chainRange() > w.chainRange())
        assertTrue(v.chainDamage() > w.chainDamage())
        assertTrue(v.boltEvery() < w.boltEvery())
    }

    @Test fun nihaiYildirimSonHalkadaPatlar() {
        val hp = World.TYPES[World.BOSS].hp
        for (lv in intArrayOf(5, World.MAX_POWER)) {
            val w = powerWorld(World.BOLT, lv)
            w.hero.cooldown = 1e9f
            // Tek hedef: zincir onda biter. Yanındaki, sekme sayılmadan yalnızca patlamadan etkilenebilsin diye
            // patlama yarıçapının içinde ama hedef olamayacak durumda değil; bu yüzden zinciri iki hedefle doldurmayız:
            // uzaktaki ikinci dev sekme mesafesinin dışında, patlama yarıçapının da dışında.
            val a = still(w, World.BOSS, 300f, 0f)
            val out = still(w, World.BOSS, 300f, 2000f)
            w.update(1f / 60f)
            val blasts = (0 until World.MAX_BLASTS).count { w.blastAge[it] < World.BLAST_LIFE }
            if (lv == World.MAX_POWER) {
                assertEquals(1, blasts)
                assertEquals(hp - w.chainDamage() - w.blastDamage(), w.ehp[a], 0.001f)
            } else {
                assertEquals(0, blasts)
                assertEquals(hp - w.chainDamage(), w.ehp[a], 0.001f)
            }
            assertEquals(hp, w.ehp[out], 0f)
        }
    }

    @Test fun nihaiAuraIcindekileriYavaslatir() {
        fun walked(lv: Int): Float {
            val w = powerWorld(World.AURA, lv)
            w.hero.invuln = 1e9f; w.hero.cooldown = 1e9f
            val i = w.addEnemy(World.GIANT, 70f, 0f)
            val x0 = w.ex[i]
            repeat(6) { w.update(1f / 60f) }
            return x0 - w.ex[i]
        }
        val normal = walked(5); val slow = walked(World.MAX_POWER)
        assertTrue(normal > 0f)
        assertEquals(normal * World.AURA_SLOW, slow, normal * 0.02f)
    }

    @Test fun vebaZehirlerOlunceBulasirBirikintiBirakir() {
        val w = powerWorld(World.POISON, 1)
        w.hero.cooldown = 1e9f; w.hero.invuln = 1e9f
        val hp = World.TYPES[World.BOSS].hp
        // Yakındaki zayıf kurban, yanında iki dev (biri bulaşma mesafesinde, biri dışında)
        val victim = still(w, World.BOSS, 300f, 0f); w.ehp[victim] = w.poisonDamage()
        val near = still(w, World.BOSS, 300f + w.poisonRange() - 20f, 0f)
        val far = still(w, World.BOSS, 300f, 1500f)
        w.update(1f / 60f)
        // En yakındaki zehirlenir ve aynı anda ilk zehir hasarını alır: ölür, yanındakine bulaştırır, birikinti bırakır
        assertTrue(w.edying[victim] > 0f)
        assertTrue(w.epoison[near] > 0f)
        assertEquals(0f, w.epoison[far], 0f)
        assertEquals(1, (0 until World.MAX_PUDDLES).count { w.pudAge[it] < World.PUDDLE_TIME })
        assertEquals(1, (0 until World.MAX_CLOUDS).count { w.cloudAge[it] < World.CLOUD_LIFE })
        // Zehir zamanla hasar verir, süresi dolunca geçer
        // (bulaştığı vuruşta bir, yarım saniye sonra bir kez daha)
        repeat(31) { w.update(1f / 60f) }
        assertEquals(hp - 2 * w.poisonDamage(), w.ehp[near], 0.001f)
        assertEquals(hp, w.ehp[far], 0f)
        // Birikintiye basan da zehirlenir
        val p = powerWorld(World.POISON, 1)
        p.hero.cooldown = 1e9f; p.hero.invuln = 1e9f
        val v2 = still(p, World.BOSS, 300f, 0f); p.ehp[v2] = p.poisonDamage()
        p.update(1f / 60f)
        repeat(20) { p.update(1f / 60f) }   // ölen kaldırılsın
        val walker = still(p, World.BOSS, 300f, 0f)
        p.epoison[walker] = 0f
        repeat(31) { p.update(1f / 60f) }
        assertTrue(p.ehp[walker] < hp)
        // Kademe: daha sert, daha uzun, daha uzağa, daha çok kişiye
        val v = powerWorld(World.POISON, 4)
        assertTrue(v.poisonDamage() > w.poisonDamage())
        assertTrue(v.poisonTime() > w.poisonTime())
        assertTrue(v.poisonRange() > w.poisonRange())
        assertTrue(v.poisonSpread() > w.poisonSpread())
    }

    @Test fun nihaiVebaOlmedenBulastirir() {
        for (lv in intArrayOf(5, World.MAX_POWER)) {
            val w = powerWorld(World.POISON, lv)
            w.hero.cooldown = 1e9f; w.hero.invuln = 1e9f
            // Yan yana üç dayanıklı dev: ilki zehirlenir, hiçbiri ölmez
            val a = still(w, World.BOSS, 300f, 0f); val b = still(w, World.BOSS, 400f, 0f); val c = still(w, World.BOSS, 500f, 0f)
            for (i in intArrayOf(a, b, c)) w.ehp[i] = 1e6f
            // Yeni kurban seçilmesin diye uzakta başka temiz yaratık yok; ilk zehirlenme a'ya gider
            w.update(1f / 60f)
            assertTrue(w.epoison[a] > 0f)
            assertEquals(0f, w.epoison[c], 0f)
            // Aynı vuruşta zincirleme yok: b ancak bir sonraki vuruşta, c ondan sonrakinde
            assertEquals(0f, w.epoison[b], 0f)
            w.power[World.POISON] = lv   // kendiliğinden zehirleme araya girmesin diye sayaç zaten uzun
            repeat(31) { w.update(1f / 60f) }
            if (lv == World.MAX_POWER) { assertTrue(w.epoison[b] > 0f); assertEquals(0f, w.epoison[c], 0f) }
            else assertEquals(0f, w.epoison[b], 0f)
        }
    }

    @Test fun oyunGittikceZorlasir() {
        val w = World(3L)
        w.viewW = 2000f; w.viewH = 1000f
        w.hero.invuln = 1e9f; w.hero.cooldown = 1e9f
        val early = w.spawnInterval()
        assertEquals(1f, w.hpScale(), 0f)
        // İlk akın gelene kadar oyna
        repeat((World.WAVE_EVERY * 60f).toInt() + 2) { w.update(1f / 60f) }
        assertEquals(1, w.wave)
        assertTrue(w.enemyCount >= World.WAVE_SIZE)
        // Zaman geçtikçe canavarlar sıklaşır, dayanıklılaşır, sert vurur
        assertTrue(w.spawnInterval() < early)
        assertTrue(w.hpScale() > 1.1f)
        assertTrue(w.damageScale() > 1.05f)
        val i = w.addEnemy(World.SKELETON, 5000f, 5000f)
        assertEquals(World.TYPES[World.SKELETON].hp * w.hpScale(), w.ehp[i], 0.001f)
        assertEquals(w.ehp[i], w.emax[i], 0f)
        // İlk tırmanıştan sonra da sıklaşmayı sürdürür, alt sınırın altına inmez
        val late = World(4L)
        val f = World::class.java.getDeclaredField("time").apply { isAccessible = true }
        f.setFloat(late, World.RAMP_TIME); val atRamp = late.spawnInterval()
        f.setFloat(late, World.RAMP_TIME + 300f); assertTrue(late.spawnInterval() < atRamp)
        f.setFloat(late, 1e6f); assertEquals(World.SPAWN_MIN, late.spawnInterval(), 0f)
    }

    @Test fun olenBaktigiYoneDuserDarbeYiyenSarsilir() {
        val w = World(5L)
        w.hero.invuln = 1e9f; w.hero.cooldown = 1e9f
        // Kahramanın doğusundaki iskelet batıya (kahramana) bakarak ölür; kuzeydoğusundaki güneybatıya
        val e = still(w, World.SKELETON, 80f, 0f); val ne = still(w, World.SKELETON, 60f, -60f)
        val giant = still(w, World.GIANT, -400f, 0f)
        w.hero.cooldown = 0f
        repeat(14) { w.update(1f / 60f) }
        assertTrue(w.edying[e] > 0f)
        assertEquals(World.dir8(-1f, 0f), w.edir[e])
        // Dev ölmez ama kılıç yiyince sarsılır; zehir ve aura gibi sürekli hasarlar sarsmaz
        w.ex[ne] = 5000f; w.ex[giant] = -90f
        w.hero.cooldown = 0f
        repeat(14) { w.update(1f / 60f) }
        assertTrue(w.ehurt[giant] > 0f)
        assertTrue(w.edying[giant] <= 0f)
    }

    @Test fun kaliciYukseltmelerCanZirhHizVeKiliciGuclendirir() {
        val base = World(6L)
        val w = World(6L)
        w.upgrade(hp = 3, armor = 5, speed = 4, attack = 2)
        assertEquals(World.HERO_HP + 30f, w.maxHp, 0f)
        assertEquals(w.maxHp, w.hero.hp, 0f)
        assertEquals(base.heroSpeed() * 1.12f, w.heroSpeed(), 0.01f)
        assertEquals(base.damage() * 1.2f, w.damage(), 0.001f)
        // Saldırı yalnızca kılıcı güçlendirir
        w.power[World.BOLT] = 1; base.power[World.BOLT] = 1
        assertEquals(base.chainDamage(), w.chainDamage(), 0f)
        // Zırh: iskeletin 8 hasarı %20 azalır (yıldırım iskeleti öldürmesin diye kapatılır)
        w.power[World.BOLT] = 0
        w.hero.cooldown = 1e9f
        w.addEnemy(World.SKELETON, 10f, 0f)
        repeat(24) { w.update(0.016f) }
        assertEquals(w.maxHp - 8f * 0.8f, w.hero.hp, 0.001f)
        // Fiyatlar kademeyle artar
        for (i in 1 until World.UP_MAX) assertTrue(World.UP_COST[i] > World.UP_COST[i - 1])
        assertEquals(World.UP_MAX, World.UP_COST.size)
    }

    @Test fun auraIcindekilereHasarVerirCanCeker() {
        val w = powerWorld(World.AURA, 1)
        w.hero.invuln = 0f   // can dolu değilken çekilen can görünür
        w.hero.hp = 50f
        val hp = World.TYPES[World.BOSS].hp
        val near = still(w, World.BOSS, w.auraRadius() - 10f, 0f)
        val far = still(w, World.BOSS, w.auraRadius() + 200f, 0f)
        w.update(1f / 60f)
        assertEquals(hp - w.auraDamage(), w.ehp[near], 0.001f)
        assertEquals(hp, w.ehp[far], 0f)
        assertEquals(50f + w.auraDamage() * w.auraDrain(), w.hero.hp, 0.001f)
        // Yarım saniyede bir yineler
        repeat(60) { w.update(1f / 60f) }
        assertEquals(hp - 3 * w.auraDamage(), w.ehp[near], 0.001f)
        // Çekilen can yaratığın kalan canını geçmez; dolu can taşmaz
        val v = powerWorld(World.AURA, 5)
        v.hero.hp = v.maxHp - 0.1f
        val weak = still(v, World.SKELETON, 60f, 0f); v.ehp[weak] = 2f
        v.update(1f / 60f)
        assertEquals(1, v.kills)
        assertEquals(v.maxHp, v.hero.hp, 0f)
        // Kademe: daha geniş, daha sert, daha çok can
        assertTrue(v.auraRadius() > w.auraRadius())
        assertTrue(v.auraDamage() > w.auraDamage())
        assertTrue(v.auraDrain() > w.auraDrain())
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

    @Test fun kanMizragiKalabalikYoneFirlarDelipGecerGeriDonerNihaideKovalar() {
        val w = World()
        w.viewW = 1000f; w.viewH = 500f
        w.hero.invuln = 1e9f; w.hero.cooldown = 1e9f
        w.power[World.SPEAR] = 2
        // Sağda arka arkaya üç dayanıklı yaratık (kalabalık yön), solda tek yaratık
        val a = w.addEnemy(World.SKELETON, 150f, 0f); val b = w.addEnemy(World.SKELETON, 230f, 6f); val c = w.addEnemy(World.SKELETON, 310f, -6f)
        val d = w.addEnemy(World.SKELETON, -200f, 0f)
        for (i in intArrayOf(a, b, c, d)) { w.ehp[i] = 1e6f; w.estun[i] = 1e9f }
        w.update(0.016f)
        var live = 0
        for (s in 0 until World.MAX_SPEARS) if (w.spLife[s] > 0f) { live++; assertTrue("mızrak kalabalık yöne (sağa) gitmeli", w.spDX[s] > 0.8f) }
        assertEquals("tek mızrak", 1, live)
        repeat(40) { w.update(0.016f) }
        // Delip geçer: sıradaki üç yaratığın üçü de hasar almıştır; soldaki almamıştır
        assertTrue(w.ehp[a] < 1e6f && w.ehp[b] < 1e6f && w.ehp[c] < 1e6f)
        assertEquals(1e6f, w.ehp[d], 0f)
        // Menzil sonunda döner, dönüşte bir daha vurur ve kahramana varınca biter
        val once = 1e6f - w.ehp[a]
        var back = false
        repeat(55) { w.update(0.016f); for (s in 0 until World.MAX_SPEARS) if (w.spLife[s] > 0f && w.spBack[s]) back = true }
        assertTrue("mızrak geri dönmeli", back)
        assertTrue("dönüşte bir daha vurmalı", 1e6f - w.ehp[a] > once)
        for (s in 0 until World.MAX_SPEARS) assertTrue("kahramana varınca bitmeli", w.spLife[s] <= 0f)

        // Nihai hâl: mızrak düz gitmez; dağınık duran yaratıkları tek tek kovalayıp deler
        val w2 = World()
        w2.viewW = 1000f; w2.viewH = 500f
        w2.hero.invuln = 1e9f; w2.hero.cooldown = 1e9f
        w2.power[World.SPEAR] = World.MAX_POWER
        val xs = floatArrayOf(200f, 320f, 260f, -150f, -260f, 40f); val ys = floatArrayOf(0f, 180f, -200f, 220f, -120f, -300f)
        val ids = IntArray(xs.size) { w2.addEnemy(World.SKELETON, xs[it], ys[it]).also { i -> w2.ehp[i] = 1e6f; w2.estun[i] = 1e9f } }
        w2.update(0.016f)
        // Düz giden tek mızrak dört bir yandaki altı yaratığın hepsine değemezdi; avcı hepsini kovalar
        var n = 0
        while (n++ < 400) {
            w2.update(0.016f)
            var live2 = 0
            for (s in 0 until World.MAX_SPEARS) if (w2.spLife[s] > 0f) live2++
            assertTrue("mızrak geri gelmeden yenisi atılmamalı", live2 <= 1)
        }
        var hit = 0
        for (i in ids) if (w2.ehp[i] < 1e6f) hit++
        assertEquals("dört bir yana dağılmış altı yaratığın hepsini kovalayıp delmeli", xs.size, hit)
    }

    @Test fun atesDalgasiHerUcVurustaCikarTutusturanNihaideToprakYanar() {
        val w = World()
        w.viewW = 1000f; w.viewH = 500f
        w.hero.invuln = 1e9f
        w.power[World.FLAME] = 1
        // Kılıcın yetişeceği bir yaratık (vuruşu başlatır), dalganın yolunda uzakta biri, arkada biri
        val near = w.addEnemy(World.SKELETON, 70f, 0f); val far = w.addEnemy(World.SKELETON, 210f, 10f); val behind = w.addEnemy(World.SKELETON, -210f, 0f)
        for (i in intArrayOf(near, far, behind)) { w.ehp[i] = 1e6f; w.estun[i] = 1e9f }
        fun waves(): Int { var n = 0; for (s in 0 until World.MAX_WAVES) if (w.wvLife[s] > 0f) n++; return n }
        // İlk iki vuruşta dalga yok, üçüncüde var
        var born = 0; var prev = 0; var steps = 0
        var swingsAtFirst = -1
        var hits = 0; var lastHp = w.ehp[near]
        while (born == 0 && steps++ < 2000) {
            w.update(0.016f)
            w.ex[near] = 70f; w.ey[near] = 0f
            if (w.ehp[near] < lastHp - 5f) { hits++; lastHp = w.ehp[near] }
            val n = waves(); if (n > prev) { born++; swingsAtFirst = hits }; prev = n
        }
        assertEquals("dalga üçüncü kılıç vuruşunda çıkmalı", 3, swingsAtFirst)
        repeat(40) { w.update(0.016f); w.ex[near] = 70f; w.ey[near] = 0f }
        // Dalga yolundaki uzaktaki yaratığa vurur ve onu tutuşturur; arkadakine değmez
        assertTrue("dalga uzaktakine vurmalı", w.ehp[far] < 1e6f)
        assertTrue("tutuşturmalı", w.eburn[far] > 0f)
        assertEquals(1e6f, w.ehp[behind], 0f)
        // Yanma: dalga geçtikten sonra da hasar alır, sonra söner
        val h1 = w.ehp[far]
        w.hero.cooldown = 1e9f
        repeat(60) { w.update(0.016f) }
        assertTrue("yanarken hasar almalı", w.ehp[far] < h1)
        repeat(200) { w.update(0.016f) }
        assertTrue("bir süre sonra sönmeli", w.eburn[far] <= 0f)
        // Dalga yaratıkların içinden geçer: arka arkaya dizilenlerin hepsine vurur ve hiçbirini itmez
        val w3 = World(7)
        w3.viewW = 1000f; w3.viewH = 500f
        w3.hero.invuln = 1e9f
        w3.power[World.FLAME] = 1
        val row = IntArray(5) { w3.addEnemy(World.SKELETON, 60f + it * 38f, 0f) }
        for (i in row) { w3.ehp[i] = 1e6f; w3.estun[i] = 1e9f }
        // Sıranın dışında, kılıcın ve itişen kalabalığın yetişmediği biri: dalga ona vurur ama yerinden oynatmaz
        val lone = w3.addEnemy(World.SKELETON, 160f, 70f); w3.ehp[lone] = 1e6f; w3.estun[lone] = 1e9f
        var g = 0; var seen = false; var gone = false
        while (!gone && g++ < 2000) {
            w3.update(0.016f)
            var live = false; for (s in 0 until World.MAX_WAVES) if (w3.wvLife[s] > 0f) live = true
            if (live) seen = true else if (seen) gone = true
        }
        assertTrue(gone)
        assertTrue("yandakine de vurmalı", w3.ehp[lone] < 1e6f)
        assertEquals("dalga itmemeli", 160f, w3.ex[lone], 0.5f); assertEquals(70f, w3.ey[lone], 0.5f)
        for ((n, i) in row.withIndex()) {
            assertTrue("sıradaki $n. yaratığa da vurmalı", 1e6f - w3.ehp[i] >= w3.waveDamage())
        }

        // Nihai hâl değilken sütun çıkmaz
        for (q in 0 until World.MAX_PILLARS) assertTrue(w.plAge[q] >= World.PILLAR_TIME)

        // Nihai hâl (Ateş Sütunu): vurulanlardan birinin altından sütun fışkırır, yanındakine ağır hasar verir
        val w2 = World()
        w2.viewW = 1000f; w2.viewH = 500f
        w2.hero.invuln = 1e9f
        w2.power[World.FLAME] = World.MAX_POWER
        val n2 = w2.addEnemy(World.SKELETON, 70f, 0f); w2.ehp[n2] = 1e6f; w2.estun[n2] = 1e9f
        var t = 0
        var pq = -1
        while (pq < 0 && t++ < 4000) { w2.update(0.016f); w2.ex[n2] = 70f; w2.ey[n2] = 0f; for (q in 0 until World.MAX_PILLARS) if (w2.plAge[q] < 0f) pq = q }
        assertTrue("sütun çıkmalı", pq >= 0)
        // Fışkırmadan önce yanına konan yaratık, sütunun hasarını yer ve tutuşur
        w2.hero.cooldown = 1e9f
        // (Araya doğup ölen yaratıklar sıra numaralarını kaydırabildiği için yaratık canından tanınır)
        val by0 = w2.addEnemy(World.SKELETON, w2.plX[pq] - 30f, w2.plY[pq] + 20f); w2.ehp[by0] = 2e6f; w2.estun[by0] = 1e9f
        repeat(30) { w2.update(0.016f) }
        var by = -1
        for (i in 0 until w2.enemyCount) if (w2.ehp[i] > 1.5e6f) by = i
        assertTrue(by >= 0)
        assertTrue("sütun ağır hasar vermeli", 2e6f - w2.ehp[by] >= w2.waveDamage() * World.PILLAR_POWER - 1f)
        assertTrue("sütun tutuşturmalı", w2.eburn[by] > 0f)
    }
}
