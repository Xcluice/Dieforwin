package com.xcluice.dieforwin

import com.xcluice.dieforwin.engine.SoundEngine
import com.xcluice.dieforwin.game.ArenaType
import com.xcluice.dieforwin.game.Difficulty
import com.xcluice.dieforwin.game.GameMode
import com.xcluice.dieforwin.game.GameWorld
import com.xcluice.dieforwin.game.OutpostMap
import com.xcluice.dieforwin.game.WeaponType
import com.xcluice.dieforwin.net.LanMultiplayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataOutputStream
import java.net.Socket

/** Real Jetstrike-style framed TCP over loopback: arena sync, bot-name de-dup, room fill, and host Play Again without kicking clients. */
class LanMultiplayerTest {
    private fun world() = GameWorld(OutpostMap(), SoundEngine().apply { muted = true })

    private fun waitUntil(ms: Long = 4500, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (cond()) return true
            Thread.sleep(20)
        }
        return cond()
    }

    @Test fun joinsSyncArenaAvoidBotNamesAndSurviveHostRestart() {
        val hostWorld = world()
        hostWorld.map.loadArena(ArenaType.SHIPMENT)
        val host = LanMultiplayer(hostWorld)
        val clients = ArrayList<LanMultiplayer>()
        val clientWorlds = ArrayList<GameWorld>()
        try {
            host.startHost("HOST", 0, Difficulty.VETERAN, 180)
            Thread.sleep(200)

            // Malformed TCP frame first: must be cleanly rejected without taking the host down.
            Socket("127.0.0.1", LanMultiplayer.GAME_PORT).use { s ->
                val out = DataOutputStream(s.getOutputStream())
                out.writeInt(3)
                out.write(byteArrayOf(99, 1, 2))
                out.flush()
            }

            repeat(LanMultiplayer.MAX_REMOTE_CLIENTS) {
                val cw = world() // starts on OUTPOST
                clientWorlds.add(cw)
                val c = LanMultiplayer(cw)
                clients.add(c)
                c.joinHost("127.0.0.1", "GHOST") // collides with bot name!
            }
            assertTrue("all clients accepted", waitUntil { clients.all { it.localAssignedId >= 100 } })
            assertEquals("ids must be unique", clients.size, clients.map { it.localAssignedId }.toSet().size)

            // Verify client switched to host's SHIPMENT arena
            assertTrue("client synced arena to SHIPMENT", waitUntil {
                clientWorlds[0].update(0.016f)
                clientWorlds[0].map.arenaType == ArenaType.SHIPMENT
            })

            val sixth = LanMultiplayer(world())
            clients.add(sixth)
            sixth.joinHost("127.0.0.1", "LATE")
            assertTrue("sixth client told the room is full", waitUntil { sixth.statusText == "ROOM FULL" })
            assertTrue(sixth.localAssignedId < 0)

            hostWorld.update(0.016f)
            val names = hostWorld.soldiers.filter { it.isRemoteHuman }.map { it.name }
            assertEquals(LanMultiplayer.MAX_REMOTE_CLIENTS, names.size)
            assertEquals("names must be unique", names.size, names.toSet().size)
            assertTrue("reserved bot name GHOST must not be assigned", "GHOST" !in names)

            // Host Play Again must keep all 5 connected clients in the match!
            host.restartHostMatch(0, Difficulty.VETERAN, 180)
            hostWorld.update(0.016f)
            assertEquals(LanMultiplayer.MAX_REMOTE_CLIENTS, hostWorld.soldiers.count { it.isRemoteHuman })
        } finally {
            clients.forEach { it.stop() }
            host.stop()
        }
    }

    @Test fun clientGetsAssignedNameLoadoutAndReloadsOverTcp() {
        val hostWorld = world()
        val clientWorld = world()
        clientWorld.preferredPrimary = WeaponType.SNIPER
        val host = LanMultiplayer(hostWorld)
        val client = LanMultiplayer(clientWorld)
        fun tick() { hostWorld.update(0.016f); clientWorld.update(0.016f) }
        try {
            host.startHost("SOLDIER", 0, Difficulty.VETERAN, 180)
            Thread.sleep(200)
            client.joinHost("127.0.0.1", "SOLDIER")
            assertTrue("client adopts the de-duplicated name", waitUntil { tick(); clientWorld.player.name == "SOLDIER2" })
            val remote = hostWorld.soldiers.first { it.isRemoteHuman }
            assertEquals(WeaponType.SNIPER, remote.activeWeapon.type)

            remote.activeWeapon.ammoInMag = 1
            assertTrue(waitUntil { tick(); clientWorld.player.activeWeapon.ammoInMag == 1 })
            clientWorld.input.reloadRequested = true
            assertTrue("manual reload reaches the host and syncs back", waitUntil {
                tick()
                remote.activeWeapon.ammoInMag == WeaponType.SNIPER.magSize &&
                    clientWorld.player.activeWeapon.ammoInMag == WeaponType.SNIPER.magSize
            })
        } finally {
            client.stop()
            host.stop()
        }
    }

    @Test fun joinedPlayerCanCallTheAirstrikeTheHostAwards() {
        val hostWorld = world().apply { gameMode = GameMode.TDM }
        val clientWorld = world()
        val host = LanMultiplayer(hostWorld)
        val client = LanMultiplayer(clientWorld)
        fun tick() { hostWorld.update(0.016f); clientWorld.update(0.016f) }
        try {
            host.startHost("HOST", 3, Difficulty.RECRUIT, 180)
            Thread.sleep(200)
            client.joinHost("127.0.0.1", "MATE")
            assertTrue(waitUntil { tick(); hostWorld.soldiers.any { it.isRemoteHuman } && clientWorld.player.alive })
            val remote = hostWorld.soldiers.first { it.isRemoteHuman }
            remote.spawnProtectTimer = 60f

            remote.strikeReady = true
            assertTrue("client learns the strike is ready", waitUntil { tick(); clientWorld.airstrikeReady })

            clientWorld.input.streakRequested = true
            assertTrue("host drops the bombs for the joined player", waitUntil {
                tick()
                !remote.strikeReady && hostWorld.grenades.any { it.isAirstrike && it.ownerId == remote.id }
            })
            assertFalse(clientWorld.airstrikeReady)
        } finally {
            client.stop()
            host.stop()
        }
    }
}
