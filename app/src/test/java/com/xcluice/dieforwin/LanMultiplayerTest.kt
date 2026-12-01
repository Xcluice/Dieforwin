package com.xcluice.dieforwin

import com.xcluice.dieforwin.engine.SoundEngine
import com.xcluice.dieforwin.game.Difficulty
import com.xcluice.dieforwin.game.GameWorld
import com.xcluice.dieforwin.game.OutpostMap
import com.xcluice.dieforwin.net.LanMultiplayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/** Real UDP over loopback: one host, several clients. */
class LanMultiplayerTest {
    private fun world() = GameWorld(OutpostMap(), SoundEngine().apply { muted = true })

    private fun waitUntil(ms: Long = 4000, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (cond()) return true
            Thread.sleep(20)
        }
        return cond()
    }

    @Test fun joinsGetUniqueNamesIdsAndRoomFillsUp() {
        val hostWorld = world()
        val host = LanMultiplayer(hostWorld)
        val clients = ArrayList<LanMultiplayer>()
        try {
            host.startHost("HOST", 0, Difficulty.VETERAN, 15)
            Thread.sleep(200)

            // Garbage first: a malformed packet must not take the host down.
            DatagramSocket().use { s ->
                val junk = byteArrayOf(1, 9, 9)
                s.send(DatagramPacket(junk, junk.size, InetAddress.getByName("127.0.0.1"), LanMultiplayer.GAME_PORT))
            }

            repeat(LanMultiplayer.MAX_REMOTE_CLIENTS) {
                val c = LanMultiplayer(world())
                clients.add(c)
                c.joinHost("127.0.0.1", "SAME")
            }
            assertTrue("all clients accepted", waitUntil { clients.all { it.localAssignedId >= 100 } })
            assertEquals("ids must be unique", clients.size, clients.map { it.localAssignedId }.toSet().size)

            val sixth = LanMultiplayer(world())
            clients.add(sixth)
            sixth.joinHost("127.0.0.1", "LATE")
            assertTrue("sixth client told the room is full", waitUntil { sixth.statusText == "ROOM FULL" })
            assertTrue(sixth.localAssignedId < 0)

            // Drain the queued joins on the "game thread" and check names were de-duplicated.
            hostWorld.update(0.016f)
            val names = hostWorld.soldiers.filter { it.isRemoteHuman }.map { it.name }
            assertEquals(LanMultiplayer.MAX_REMOTE_CLIENTS, names.size)
            assertEquals("names must be unique", names.size, names.toSet().size)
        } finally {
            clients.forEach { it.stop() }
            host.stop()
        }
    }
}
