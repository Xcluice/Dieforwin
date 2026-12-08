package com.xcluice.dieforwin

import com.xcluice.dieforwin.engine.SoldierRig
import com.xcluice.dieforwin.engine.SoundEngine
import com.xcluice.dieforwin.engine.Vec3
import com.xcluice.dieforwin.game.ArenaType
import com.xcluice.dieforwin.game.BotSkill
import com.xcluice.dieforwin.game.DailyChallenges
import com.xcluice.dieforwin.game.WeaponUnlocks
import com.xcluice.dieforwin.game.CoinEconomy
import com.xcluice.dieforwin.game.OperatorSkin
import com.xcluice.dieforwin.game.TacticalAbility
import com.xcluice.dieforwin.game.Difficulty
import com.xcluice.dieforwin.game.GameMode
import com.xcluice.dieforwin.game.TDM_SCORE_LIMIT
import com.xcluice.dieforwin.game.GameWorld
import com.xcluice.dieforwin.game.KillFeedBuffer
import com.xcluice.dieforwin.game.MatchPhase
import com.xcluice.dieforwin.game.OutpostMap
import com.xcluice.dieforwin.game.RankSystem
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

    @Test fun lanFriendLeavingIsReplacedByBotAndRestartKeepsTeamsEven() {
        val w = newWorld()
        w.gameMode = GameMode.TDM
        w.startLanHostMatch("HOST", 5, Difficulty.AUTO)
        w.addRemotePlayer(100, "FRIEND")
        step(w, 0.1f)
        assertEquals(3, w.snapshotSoldiers().count { it.team == 0 })
        w.removeRemotePlayer(100)
        step(w, 0.1f)
        val alpha = w.snapshotSoldiers().filter { it.team == 0 }
        assertEquals("a bot must take the empty seat", 3, alpha.size)
        assertEquals(alpha.size, alpha.map { it.id }.toSet().size)
        w.addRemotePlayer(100, "FRIEND")
        step(w, 0.1f)
        w.restartLanHostMatch("HOST", 5, Difficulty.AUTO)
        assertEquals(3, w.snapshotSoldiers().count { it.team == 0 })
        assertEquals(3, w.snapshotSoldiers().count { it.team == 1 })
    }

    @Test fun dailyChallengesAreStableDistinctAndAdvance() {
        val day = DailyChallenges.forDay(20_000)
        assertEquals(day, DailyChallenges.forDay(20_000))
        assertEquals(3, day.size)
        assertEquals(3, day.map { it.kind }.toSet().size)
        for (c in day) {
            assertEquals(c.target, DailyChallenges.advance(c, c.target - 1, 999, 999, true, 99))
            assertEquals(c.target, DailyChallenges.advance(c, c.target, 0, 0, false, 0))
        }
        assertTrue(WeaponUnlocks.isUnlocked(WeaponType.RIFLE, 1))
        assertFalse(WeaponUnlocks.isUnlocked(WeaponType.SNIPER, 2))
        assertTrue(WeaponUnlocks.isUnlocked(WeaponType.SNIPER, 3))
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
    fun threeKillStreakEarnsUavAndFiveEarnsAirstrike() {
        val w = GameWorld(OutpostMap(), SoundEngine(null))
        w.startNewMatch(Difficulty.RECRUIT, 180)
        for (i in 1..5) {
            val bot = w.soldiers[i]
            bot.spawnProtectTimer = 0f
            bot.hp = 10f
            bot.pos.set(w.player.pos.x, w.player.pos.y, w.player.pos.z - 1.5f)
            w.player.yaw = 0f
            w.player.pitch = 0f
            w.player.meleeCooldown = 0f
            w.input.meleeRequested = true
            w.update(0.016f)
            if (i == 3) {
                assertTrue("UAV after 3", w.uavReady)
                assertFalse(w.airstrikeReady)
            }
        }
        assertTrue("airstrike after 5", w.airstrikeReady)
        w.input.streakRequested = true
        w.update(0.016f)
        assertFalse(w.airstrikeReady)
        assertTrue("bombs on the way", w.grenades.any { it.isAirstrike } || w.soldiers.none { it.id != 0 && it.alive })
        w.input.streakRequested = true
        w.update(0.016f)
        assertTrue("UAV running", w.uavTimer > 0f)
    }

    @Test
    fun botsNeverThrowGrenadesOrUseMelee() {
        val w = newWorld()
        w.startLanHostMatch("HOST", 2, Difficulty.COMMANDO, 180)
        val closeBot = w.soldiers[1]
        val midBot = w.soldiers[2]
        assertEquals("Bots must spawn with 0 grenades", 0, closeBot.grenades)
        assertEquals("Bots must spawn with 0 grenades", 0, midBot.grenades)

        // Place closeBot at melee range (1.5m) and midBot at grenade range (12m)
        closeBot.pos.set(w.player.pos.x, w.player.pos.y, w.player.pos.z - 1.5f)
        midBot.pos.set(w.player.pos.x, w.player.pos.y, w.player.pos.z - 12f)
        closeBot.aiGrenadeCooldown = 0f
        midBot.aiGrenadeCooldown = 0f
        w.player.spawnProtectTimer = 0f
        w.player.hp = 10000f
        w.player.maxHp = 10000f

        step(w, 3.0f)
        assertEquals("Bots must never spawn grenades", 0, w.grenades.size)
        assertEquals("Bots must never trigger melee", 0f, closeBot.meleeAnim, 0.0001f)
        assertEquals(0, closeBot.grenades)
        assertEquals(0, midBot.grenades)
    }

    @Test
    fun da2RankSystemProgressionAndExpRules() {
        assertEquals(23, RankSystem.RANKS.size)
        assertEquals("PRIVATE", RankSystem.RANKS.first().title)
        assertEquals("COMMANDER IN CHIEF", RankSystem.RANKS.last().title)

        // DA2 formula: +1/kill, +10 match complete, +5 win bonus
        val res = RankSystem.calculateMatchExp(prevExp = 0, kills = 8, won = true)
        assertEquals(8, res.killExp)
        assertEquals(10, res.completionExp)
        assertEquals(5, res.winBonusExp)
        assertEquals(23, res.totalGained)
        assertEquals(1, res.previousRank.level)
        assertEquals(2, res.newRank.level)
        assertEquals("PRIVATE FIRST CLASS", res.newRank.title)
        assertTrue(res.promoted)

        val maxRank = RankSystem.rankForExp(99999)
        assertEquals(23, maxRank.level)
        assertEquals("COMMANDER IN CHIEF", maxRank.title)
        assertEquals(1f, RankSystem.progressFraction(99999), 0.0001f)
    }

    @Test fun chosenLoadoutSurvivesRespawn() {
        val w = newWorld()
        w.preferredPrimary = WeaponType.SNIPER
        w.startLanHostMatch("HOST", 0, Difficulty.VETERAN, 180)
        w.player.alive = false
        w.player.respawnTimer = 0f
        w.update(0.016f)
        assertTrue(w.player.alive)
        assertEquals(WeaponType.SNIPER, w.player.activeWeapon.type)
    }

    @Test fun remotePlayerReloadFinishesOnHost() {
        val w = newWorld()
        w.startLanHostMatch("HOST", 0, Difficulty.VETERAN, 180)
        w.addRemotePlayer(101, "BOB")
        w.update(0.016f)
        val bob = w.soldiers.first { it.id == 101 }
        bob.activeWeapon.ammoInMag = 3
        w.applyRemoteClientState(101, bob.pos.x, bob.pos.y, bob.pos.z, 0f, 0f, false, false, 0, false, false, false, reload = true, slot = 0)
        step(w, 2.0f)
        assertEquals(WeaponType.RIFLE.magSize, bob.activeWeapon.ammoInMag)
    }

    @Test fun remotePlayerCanPickUpWeaponOnHost() {
        val w = newWorld()
        w.startLanHostMatch("HOST", 0, Difficulty.VETERAN, 180)
        w.addRemotePlayer(101, "BOB")
        w.update(0.016f)
        val bob = w.soldiers.first { it.id == 101 }
        val gun = w.map.pickups.first { it.weaponType == WeaponType.SNIPER }
        bob.pos.set(gun.x, gun.y - 0.5f, gun.z)
        w.applyRemoteClientState(101, bob.pos.x, bob.pos.y, bob.pos.z, 0f, 0f, false, false, WeaponType.SNIPER.id, false, false, false, pickup = true, slot = 0)
        w.update(0.016f)
        assertEquals(WeaponType.SNIPER, bob.activeWeapon.type)
    }

    @Test fun pausedHostStillRespawns() {
        val w = newWorld()
        w.startLanHostMatch("HOST", 0, Difficulty.VETERAN, 180)
        w.player.alive = false
        w.player.respawnTimer = 0.1f
        w.phase = MatchPhase.PAUSED
        step(w, 0.3f)
        assertTrue(w.player.alive)
    }

    @Test fun pushingForwardSprintsAndCrouchingThenSlides() {
        val w = newWorld()
        w.startLanHostMatch("HOST", 0, Difficulty.VETERAN, 180)
        step(w, 0.3f)
        w.input.moveY = 1f
        step(w, 0.3f)
        assertTrue(w.player.sprinting)
        w.input.crouching = true
        w.update(0.016f)
        assertTrue("slide started", w.player.slideTimer > 0f)
        step(w, 1.0f)
        assertTrue(w.player.slideTimer <= 0f)
        assertFalse("stands up after sliding", w.input.crouching)
    }

    @Test fun damageFallsOffWithRangeExceptForSnipers() {
        val w = newWorld()
        assertEquals(1f, w.rangeDamageScale(WeaponType.RIFLE, 5f), 0.001f)
        assertEquals(0.65f, w.rangeDamageScale(WeaponType.RIFLE, WeaponType.RIFLE.range), 0.001f)
        assertEquals(1f, w.rangeDamageScale(WeaponType.SNIPER, 90f), 0.001f)
    }

    @Test fun rigPlantsFeetAndHandsReachTheRifle() {
        val parts = Array(SoldierRig.PART_COUNT) { FloatArray(16) }
        val joints = SoldierRig.Joints()
        SoldierRig.pose(SoldierRig.Input(), parts, joints)
        assertEquals(SoldierRig.ANKLE_Y, joints.footR.y, 0.02f)
        assertEquals(SoldierRig.ANKLE_Y, joints.footL.y, 0.02f)
        assertTrue("head matches the head hitbox", joints.head.y in 1.52f..1.68f)
        assertTrue("right hand on the grip", joints.handR.dist(SoldierRig.point(parts[SoldierRig.WEAPON], 0f, -0.075f, -0.17f)) < 0.03f)
        assertTrue("left hand on the fore-end", joints.handL.dist(SoldierRig.point(parts[SoldierRig.WEAPON], 0.015f, -0.05f, 0.15f)) < 0.05f)
        SoldierRig.pose(SoldierRig.Input().apply { crouch = 1f }, parts, joints)
        assertTrue("crouched head matches the crouch hitbox", joints.head.y in 0.95f..1.22f)
        assertTrue(parts.all { m -> m.all { it.isFinite() } })
    }

    @Test fun sprintLockKeepsSprintingUntilTheTriggerIsPulled() {
        val w = newWorld()
        w.startNewMatch(Difficulty.RECRUIT, 120)
        step(w, 0.2f)
        val p = w.player
        p.spawnProtectTimer = 60f
        w.input.sprintLock = true
        step(w, 0.2f)
        assertTrue("sprints with the thumb off the stick", p.sprinting)
        w.input.firing = true
        step(w, 0.05f)
        assertFalse(w.input.sprintLock)
        assertFalse(p.sprinting)
    }

    @Test fun botSkillRisesWithRankAndSettingsCanOverrideIt() {
        val levels = (1..RankSystem.RANKS.size).map { BotSkill.forRank(it) }
        for ((a, b) in levels.zipWithNext()) {
            assertTrue(b.accuracy < a.accuracy && b.reaction < a.reaction && b.fireRateScale < a.fireRateScale)
        }
        assertEquals(0f, levels.first().threat, 0.01f)
        assertEquals(1f, levels.last().threat, 0.01f)
        val w = newWorld()
        w.playerRankLevel = 10
        w.startNewMatch(Difficulty.AUTO, 120)
        assertEquals(BotSkill.forRank(10), w.botSkill)
        w.startNewMatch(Difficulty.COMMANDO, 120)
        assertEquals(Difficulty.COMMANDO.botAccuracy, w.botSkill.accuracy, 0f)
    }

    @Test fun teamDeathmatchEndsAtTheKillTarget() {
        val w = newWorld()
        w.gameMode = GameMode.TDM
        w.startNewMatch(Difficulty.RECRUIT, 180)
        step(w, 0.1f)
        w.teamBravoScore = TDM_SCORE_LIMIT - 1
        step(w, 0.05f)
        assertEquals(MatchPhase.PLAYING, w.phase)
        w.teamBravoScore = TDM_SCORE_LIMIT
        step(w, 0.05f)
        assertEquals(MatchPhase.MATCH_OVER, w.phase)
        assertEquals("BRAVO", w.winnerName)
    }

    @Test fun teamsStartAtOppositeEndsOnEveryMap() {
        for (arena in ArenaType.values()) {
            val w = newWorld()
            w.gameMode = GameMode.TDM
            w.map.loadArena(arena)
            repeat(20) {
                w.startNewMatch(Difficulty.RECRUIT, 180)
                for (s in w.soldiers) {
                    assertTrue("$arena ${s.name} spawns on its own side", w.teamSide(s.pos, s.team) >= 5f)
                }
                for (a in w.soldiers) for (b in w.soldiers) {
                    if (a.id < b.id) assertTrue("$arena: nobody spawns inside another", a.pos.dist(b.pos) > 2.4f)
                }
            }
        }
    }

    @Test fun coinEconomyRewardsKillsHeadshotsWinAndMvp() {
        val loss = CoinEconomy.calculateMatchReward(kills = 4, headshots = 1, won = false, isMvp = false)
        assertEquals(8, loss.killCoins)
        assertEquals(1, loss.headshotCoins)
        assertEquals(5, loss.completionCoins)
        assertEquals(0, loss.winBonusCoins)
        assertEquals(0, loss.mvpBonusCoins)
        assertEquals(14, loss.total)

        val winMvp = CoinEconomy.calculateMatchReward(kills = 10, headshots = 3, won = true, isMvp = true)
        assertEquals(20 + 3 + 5 + 10 + 8, winMvp.total)
    }

    @Test fun operatorCustomizationAppliesSkinAndCallsign() {
        val w = newWorld()
        w.applyLocalOperatorAppearance("GHOSTX", OperatorSkin.GOLD_VIPER)
        assertEquals("GHOSTX", w.playerCallsign)
        assertEquals("GHOSTX", w.player.name)
        assertEquals(OperatorSkin.GOLD_VIPER.tintR, w.player.tintR, 0.001f)
        w.startNewMatch(Difficulty.RECRUIT, 180)
        assertEquals("GHOSTX", w.player.name)
        assertEquals(OperatorSkin.GOLD_VIPER.tintR, w.player.tintR, 0.001f)
    }

    @Test fun tacticalAbilitiesChargePassivelyAndActivate() {
        val w = newWorld()
        w.equippedAbility = TacticalAbility.OVERDRIVE
        w.startLanHostMatch("HOST", 0, Difficulty.RECRUIT, 180)
        w.player.hp = 50f
        step(w, TacticalAbility.OVERDRIVE.chargeSec + 0.5f)
        assertTrue("ability charged passively over time", w.abilityCharge >= 1f)
        w.input.streakRequested = true
        w.update(0.016f)
        assertEquals(0f, w.abilityCharge, 0.01f)
        assertTrue("overdrive active", w.overdriveTimer > 0f)
        assertTrue("overdrive healed player", w.player.hp >= 90f)

        // Blink Dash reloads magazine and grants phase dodge
        w.equippedAbility = TacticalAbility.BLINK_DASH
        w.abilityCharge = 1f
        w.player.activeWeapon.ammoInMag = 2
        w.input.streakRequested = true
        w.update(0.016f)
        assertTrue("blink dodge timer active", w.blinkInvulnTimer > 0f)
        assertEquals(w.player.activeWeapon.type.magSize, w.player.activeWeapon.ammoInMag)
    }

    @Test
    fun graphicsAutoPresetAndPresetsBehave() {
        assertEquals(com.xcluice.dieforwin.engine.GfxPreset.LOW, com.xcluice.dieforwin.engine.GraphicsConfig.autoPreset(true, 512, 8))
        assertEquals(com.xcluice.dieforwin.engine.GfxPreset.LOW, com.xcluice.dieforwin.engine.GraphicsConfig.autoPreset(false, 128, 8))
        assertEquals(com.xcluice.dieforwin.engine.GfxPreset.BALANCED, com.xcluice.dieforwin.engine.GraphicsConfig.autoPreset(false, 256, 8))
        assertEquals(com.xcluice.dieforwin.engine.GfxPreset.HIGH, com.xcluice.dieforwin.engine.GraphicsConfig.autoPreset(false, 512, 8))
        val g = com.xcluice.dieforwin.engine.GraphicsConfig()
        g.apply(com.xcluice.dieforwin.engine.GfxPreset.LOW, com.xcluice.dieforwin.engine.GfxPreset.HIGH)
        assertEquals(false, g.shadows); assertEquals(30, g.fpsCap)
        g.apply(com.xcluice.dieforwin.engine.GfxPreset.AUTO, com.xcluice.dieforwin.engine.GfxPreset.HIGH)
        assertEquals(true, g.shadows); assertEquals(1.0f, g.resolution, 0.001f)
        assertEquals(0.6f, com.xcluice.dieforwin.engine.GraphicsConfig.nextResolution(0.5f), 0.001f)
        assertEquals(0.5f, com.xcluice.dieforwin.engine.GraphicsConfig.nextResolution(1.0f), 0.001f)
        assertEquals(0, com.xcluice.dieforwin.engine.GraphicsConfig.nextFpsCap(90))
        assertEquals(30, com.xcluice.dieforwin.engine.GraphicsConfig.nextFpsCap(0))
    }
}
