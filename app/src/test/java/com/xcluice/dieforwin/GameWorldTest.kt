package com.xcluice.dieforwin

import com.xcluice.dieforwin.engine.SoundEngine
import com.xcluice.dieforwin.engine.Vec3
import com.xcluice.dieforwin.game.ArenaType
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

    @Test fun killFeedBufferBoundsAndExactHighlight() {
        val buf = KillFeedBuffer(4)
        buf.replaceAll(listOf("BOT [RIFLE] YOU", "YOUTUBE [RIFLE] GHOST"), "YOU")
        val snap = buf.snapshot()
        assertTrue("exact name match should highlight", snap[0].highlight)
        assertFalse("substring match must not highlight", snap[1].highlight)
        buf.update(5.0f)
        assertEquals(0, buf.snapshot().size)
    }

    @Test fun cylinderAndHeadHitboxDistinguishesHeadBodyAndMiss() {
        val w = newWorld()
        val target = SoldierEntity(99, "DUMMY", false, false, 1f, 1f, 1f, pos = Vec3(0f, 0f, -10f))
        val dir = Vec3(0f, 0f, -1f)

        val (hd, isHead) = w.testRayHitSoldier(Vec3(0f, 1.62f, 0f), dir, target, 50f)
        assertTrue("head shot should hit", hd in 9.5f..10.2f)
        assertTrue("head shot must flag headshot", isHead)

        val (bd, isBodyHead) = w.testRayHitSoldier(Vec3(0f, 0.90f, 0f), dir, target, 50f)
        assertTrue("torso shot should hit", bd in 9.5f..10.2f)
        assertFalse("torso shot must not flag headshot", isBodyHead)

        val (md, _) = w.testRayHitSoldier(Vec3(0.50f, 1.10f, 0f), dir, target, 50f)
        assertTrue("shot outside cylinder must miss", md < 0f)
    }

    @Test fun zeroZeroTimeoutResultsInDraw() {
        val w = newWorld()
        w.startLanHostMatch("HOST", 1, Difficulty.RECRUIT, 180)
        w.matchTimeRemaining = 0.01f
        w.update(0.02f)
        assertEquals(MatchPhase.MATCH_OVER, w.phase)
        assertEquals("DRAW", w.winnerName)
    }

    @Test fun manualWeaponPickupRequiresButtonTap() {
        val w = newWorld()
        w.startLanHostMatch("HOST", 0, Difficulty.RECRUIT, 180)
        val gunPk = w.map.pickups.first { it.weaponType != null && it.weaponType != WeaponType.RIFLE }
        w.player.pos.set(gunPk.x, gunPk.y - 0.5f, gunPk.z)
        w.update(0.016f)
        assertNotNull("standing over gun crate exposes nearbyWeaponPickup", w.nearbyWeaponPickup)
        assertEquals("must NOT auto-pickup gun without tap", WeaponType.RIFLE, w.player.activeWeapon.type)
        w.input.pickupRequested = true
        w.update(0.016f)
        assertEquals("tapping pickup equips weapon", gunPk.weaponType, w.player.activeWeapon.type)
    }

    @Test fun botMatchRunsToCompletionWithoutErrors() {
        val w = newWorld()
        w.startNewMatch(Difficulty.VETERAN, 180)
        step(w, 185f)
        assertEquals(MatchPhase.MATCH_OVER, w.phase)
        assertTrue("someone should have scored", w.soldiers.sumOf { it.kills } > 0)
        assertTrue(w.soldiers.all { it.pos.x.isFinite() && it.pos.z.isFinite() })
    }

    @Test fun remoteClientCannotTeleportOrShootAfterMatchOver() {
        val w = newWorld()
        w.startLanHostMatch("HOST", 0, Difficulty.VETERAN, 180)
        w.addRemotePlayer(101, "BOB")
        w.update(0.016f)
        val bob = w.soldiers.first { it.id == 101 }
        val startX = bob.pos.x
        val startZ = bob.pos.z
        w.applyRemoteClientState(101, 29f, 0f, 29f, 0f, 0f, false, false, 0, false, false, false)
        w.update(0.016f)
        val moved = Math.hypot((bob.pos.x - startX).toDouble(), (bob.pos.z - startZ).toDouble())
        assertTrue("moved $moved in one tick", moved < 1.5)

        // After MATCH_OVER, remote firing must not consume ammo or fire
        w.phase = MatchPhase.MATCH_OVER
        val ammoBefore = bob.activeWeapon.ammoInMag
        w.applyRemoteClientState(101, bob.pos.x, bob.pos.y, bob.pos.z, 0f, 0f, false, false, 0, true, false, false)
        w.update(0.016f)
        assertEquals(ammoBefore, bob.activeWeapon.ammoInMag)
    }

    @Test fun remoteClientCannotConjureWeapons() {
        val w = newWorld()
        w.startLanHostMatch("HOST", 0, Difficulty.VETERAN, 180)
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
        w.startLanHostMatch("HOST", 0, Difficulty.VETERAN, 180)
        w.addRemotePlayer(101, "BOB")
        w.update(0.016f)
        val bob = w.soldiers.first { it.id == 101 }
        w.applyRemoteClientState(101, Float.NaN, 0f, 0f, 0f, 0f, false, false, 0, false, false, false)
        w.update(0.016f)
        assertTrue(bob.pos.x.isFinite() && bob.pos.z.isFinite())
        assertNotNull(bob)
        assertFalse(bob.pos.x.isNaN())
    }

    @Test
    fun timedMatchDoesNotEndAtFifteenKillsAndMostKillsWinsAtTimeout() {
        val w = GameWorld(OutpostMap(), SoundEngine(null))
        w.startNewMatch(Difficulty.VETERAN, 180)
        w.player.kills = 16
        w.soldiers[1].kills = 9
        w.update(0.016f)
        assertEquals("Timed match must not end early at 15+ kills", MatchPhase.PLAYING, w.phase)

        w.matchTimeRemaining = 0.01f
        w.update(0.02f)
        assertEquals(MatchPhase.MATCH_OVER, w.phase)
        assertEquals("YOU", w.winnerName)
    }

    @Test
    fun threeKillStreakTriggersAdrenalineSurgeAndCallout() {
        val w = GameWorld(OutpostMap(), SoundEngine(null))
        w.startNewMatch(Difficulty.RECRUIT, 180)
        w.player.hp = 60f
        w.player.activeWeapon.ammoInMag = 2
        for (i in 1..3) {
            val bot = w.soldiers[i]
            bot.spawnProtectTimer = 0f
            bot.hp = 10f
            bot.pos.set(w.player.pos.x, w.player.pos.y, w.player.pos.z - 1.5f)
            w.player.yaw = 0f
            w.player.pitch = 0f
            w.player.meleeCooldown = 0f
            w.input.meleeRequested = true
            w.update(0.016f)
        }
        assertTrue("Expected streak >= 3", w.currentStreak >= 3)
        assertTrue("Expected adrenaline surge active", w.adrenalineTimer > 0f)
        assertTrue("Expected HP healed by +25 on 3-streak", w.player.hp >= 85f)
        assertEquals(w.player.activeWeapon.type.magSize, w.player.activeWeapon.ammoInMag)
        assertTrue("Expected callout banner text", w.calloutTitle.isNotEmpty())
    }
}
