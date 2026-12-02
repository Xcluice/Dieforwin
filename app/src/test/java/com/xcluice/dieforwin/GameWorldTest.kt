package com.xcluice.dieforwin

import com.xcluice.dieforwin.engine.SoundEngine
import com.xcluice.dieforwin.engine.Vec3
import com.xcluice.dieforwin.game.Difficulty
import com.xcluice.dieforwin.game.GameWorld
import com.xcluice.dieforwin.game.KillFeedBuffer
import com.xcluice.dieforwin.game.MatchPhase
import com.xcluice.dieforwin.game.OutpostMap
import com.xcluice.dieforwin.game.SoldierEntity
import com.xcluice.dieforwin.game.TracerPool
import com.xcluice.dieforwin.game.WeaponType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameWorldTest {
    private fun newWorld(): GameWorld {
        val sound = SoundEngine().apply { muted = true }
        return GameWorld(OutpostMap(), sound)
    }

    private fun step(w: GameWorld, seconds: Float, dt: Float = 0.016f) {
        var t = 0f
        while (t < seconds) { w.update(dt); t += dt }
    }

    @Test fun weaponStatsAreSane() {
        for (w in WeaponType.values()) {
            assertTrue(w.damage > 0f && w.magSize > 0 && w.fireInterval > 0f && w.range > 0f)
            assertTrue("ADS must not be less accurate than hip fire", w.adsSpreadRad <= w.spreadRad)
        }
        assertTrue(WeaponType.SNIPER.damage * 1.75f >= 100f)
    }

    @Test fun tracerPoolWrapsWithoutGrowing() {
        val pool = TracerPool(8)
        repeat(50) { pool.spawn(Vec3(), Vec3(1f, 0f, 0f), 0.1f, true) }
        assertEquals(8, pool.items.count { it.life > 0f })
        pool.update(0.2f)
        assertEquals(0, pool.items.count { it.life > 0f })
    }

    @Test fun killFeedBufferBoundsAndExpires() {
        val buf = KillFeedBuffer(4)
        repeat(10) { i -> buf.push("KILL $i", 1.0f, i % 2 == 0) }
        assertEquals(4, buf.snapshot().size)
        assertEquals("KILL 9", buf.snapshot()[0].text)
        buf.update(1.5f)
        assertEquals(0, buf.snapshot().size)
    }

    @Test fun cylinderAndHeadHitboxDistinguishesHeadBodyAndMiss() {
        val w = newWorld()
        val target = SoldierEntity(99, "DUMMY", false, false, 1f, 1f, 1f, pos = Vec3(0f, 0f, -10f))
        val dir = Vec3(0f, 0f, -1f)

        // Headshot right at head center (h = 1.80, headY = 1.62)
        val (hd, isHead) = w.testRayHitSoldier(Vec3(0f, 1.62f, 0f), dir, target, 50f)
        assertTrue("head shot should hit", hd in 9.5f..10.2f)
        assertTrue("head shot must flag headshot", isHead)

        // Torso shot (y = 0.90)
        val (bd, isBodyHead) = w.testRayHitSoldier(Vec3(0f, 0.90f, 0f), dir, target, 50f)
        assertTrue("torso shot should hit", bd in 9.5f..10.2f)
        assertFalse("torso shot must not flag headshot", isBodyHead)

        // Near-miss beside shoulder (x = 0.50 > cylinder radius 0.36)
        val (md, _) = w.testRayHitSoldier(Vec3(0.50f, 1.10f, 0f), dir, target, 50f)
        assertTrue("shot outside cylinder must miss", md < 0f)
    }

    @Test fun botMatchRunsToCompletionWithoutErrors() {
        val w = newWorld()
        w.startNewMatch(Difficulty.VETERAN, 15)
        step(w, 200f)
        assertEquals(MatchPhase.MATCH_OVER, w.phase)
        assertTrue("someone should have scored", w.soldiers.sumOf { it.kills } > 0)
        assertTrue(w.soldiers.all { it.pos.x.isFinite() && it.pos.z.isFinite() })
    }

    @Test fun remoteClientCannotTeleport() {
        val w = newWorld()
        w.startLanHostMatch("HOST", 0, Difficulty.VETERAN, 15)
        w.addRemotePlayer(101, "BOB")
        w.update(0.016f)
        val bob = w.soldiers.first { it.id == 101 }
        val startX = bob.pos.x
        val startZ = bob.pos.z
        w.applyRemoteClientState(101, 29f, 0f, 29f, 0f, 0f, false, false, 0, false, false, false)
        w.update(0.016f)
        val moved = Math.hypot((bob.pos.x - startX).toDouble(), (bob.pos.z - startZ).toDouble())
        assertTrue("moved $moved in one tick", moved < 1.5)
    }

    @Test fun remoteClientCannotConjureWeapons() {
        val w = newWorld()
        w.startLanHostMatch("HOST", 0, Difficulty.VETERAN, 15)
        w.addRemotePlayer(101, "BOB")
        w.update(0.016f)
        val bob = w.soldiers.first { it.id == 101 }
        w.applyRemoteClientState(101, bob.pos.x, bob.pos.y, bob.pos.z, 0f, 0f, false, false, WeaponType.SNIPER.id, false, false, false)
        w.update(0.016f)
        assertTrue(bob.slots.none { it.type == WeaponType.SNIPER })
        w.applyRemoteClientState(101, bob.pos.x, bob.pos.y, bob.pos.z, 0f, 0f, false, false, WeaponType.PISTOL.id, false, false, false)
        w.update(0.016f)
        assertEquals(WeaponType.PISTOL, bob.activeWeapon.type)
    }

    @Test fun nonFiniteRemoteStateIsIgnored() {
        val w = newWorld()
        w.startLanHostMatch("HOST", 0, Difficulty.VETERAN, 15)
        w.addRemotePlayer(101, "BOB")
        w.update(0.016f)
        val bob = w.soldiers.first { it.id == 101 }
        w.applyRemoteClientState(101, Float.NaN, 0f, 0f, 0f, 0f, false, false, 0, false, false, false)
        w.update(0.016f)
        assertTrue(bob.pos.x.isFinite() && bob.pos.z.isFinite())
        assertNotNull(bob)
        assertFalse(bob.pos.x.isNaN())
    }
}
