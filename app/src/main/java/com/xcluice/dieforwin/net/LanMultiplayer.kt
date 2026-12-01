package com.xcluice.dieforwin.net

import com.xcluice.dieforwin.engine.Vec3
import com.xcluice.dieforwin.game.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.*
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

data class LanRoomInfo(
    val hostIp: String,
    val hostName: String,
    val playerCount: Int,
    val maxPlayers: Int,
    val lastSeenMs: Long
)

enum class NetRole {
    OFFLINE, HOST, CLIENT
}

class LanMultiplayer(private val world: GameWorld) {
    companion object {
        const val DISCOVERY_PORT = 41901
        const val GAME_PORT = 41902
        const val MAGIC_BEACON = "DFW1"
        const val PKT_JOIN = 1
        const val PKT_CLIENT_STATE = 2
        const val PKT_SNAPSHOT = 3
        const val PKT_LEAVE = 4
        const val PKT_ACCEPT = 5
        const val PKT_FULL = 6
        const val MAX_REMOTE_CLIENTS = 5
    }

    // Random per-room secret handed out in PKT_ACCEPT and required on every client packet.
    @Volatile private var sessionToken = 0
    @Volatile private var clientToken = 0

    private fun sanitizeName(raw: String, fallback: String): String {
        val clean = raw.uppercase().filter { it.isLetterOrDigit() || it == ' ' || it == '_' || it == '-' }.trim().take(10)
        return clean.ifBlank { fallback }
    }

    private fun uniqueName(base: String): String {
        val taken = HashSet<String>()
        taken.add(localPlayerName)
        for (c in clients.values) taken.add(c.name)
        if (base !in taken) return base
        var n = 2
        while (true) {
            val suffix = n.toString()
            val candidate = base.take(10 - suffix.length) + suffix
            if (candidate !in taken) return candidate
            n++
        }
    }

    @Volatile var role: NetRole = NetRole.OFFLINE
    @Volatile var localPlayerName: String = "PLAYER"
    @Volatile var localAssignedId: Int = 0
    @Volatile var connectedHostIp: String = ""
    @Volatile var statusText: String = "OFFLINE"

    val discoveredRooms = CopyOnWriteArrayList<LanRoomInfo>()

    private val running = AtomicBoolean(false)
    private var gameSocket: DatagramSocket? = null
    private var discoverySocket: DatagramSocket? = null

    private data class RemoteClient(
        val soldierId: Int,
        val address: InetAddress,
        val port: Int,
        var name: String,
        var lastSeenMs: Long
    )

    private val clients = ConcurrentHashMap<String, RemoteClient>()
    private var nextClientId = 1

    fun getLocalIpAddress(): String {
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return ip
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return "127.0.0.1"
    }

    fun startDiscoveryListener() {
        stop()
        running.set(true)
        discoveredRooms.clear()
        Thread {
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 500
                    bind(InetSocketAddress(DISCOVERY_PORT))
                }
                discoverySocket = sock
                val buf = ByteArray(256)
                while (running.get() && role == NetRole.OFFLINE) {
                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        sock.receive(pkt)
                        val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                        val parts = msg.split("|")
                        if (parts.size >= 4 && parts[0] == MAGIC_BEACON) {
                            val ip = pkt.address.hostAddress ?: continue
                            val room = LanRoomInfo(
                                hostIp = ip,
                                hostName = parts[1].take(12),
                                playerCount = parts[2].toIntOrNull() ?: 1,
                                maxPlayers = parts[3].toIntOrNull() ?: 6,
                                lastSeenMs = System.currentTimeMillis()
                            )
                            discoveredRooms.removeIf { it.hostIp == ip }
                            discoveredRooms.add(room)
                        }
                    } catch (_: SocketTimeoutException) {
                    }
                    val now = System.currentTimeMillis()
                    discoveredRooms.removeIf { now - it.lastSeenMs > 4500L }
                }
            } catch (_: Throwable) {
            } finally {
                discoverySocket?.close()
                discoverySocket = null
            }
        }.start()
    }

    fun startHost(hostName: String, botCount: Int, difficulty: Difficulty, killTarget: Int) {
        stop()
        localPlayerName = sanitizeName(hostName, "HOST")
        sessionToken = SecureRandom().nextInt()
        role = NetRole.HOST
        localAssignedId = 0
        clients.clear()
        nextClientId = 1
        running.set(true)
        statusText = "HOST @ ${getLocalIpAddress()}"

        world.startLanHostMatch(localPlayerName, botCount, difficulty, killTarget)

        Thread {
            var bSock: DatagramSocket? = null
            try {
                bSock = DatagramSocket().apply { broadcast = true }
                while (running.get() && role == NetRole.HOST) {
                    val humanCount = 1 + clients.size
                    val payload = "$MAGIC_BEACON|$localPlayerName|$humanCount|${MAX_REMOTE_CLIENTS + 1}".toByteArray(Charsets.UTF_8)
                    try {
                        val pkt = DatagramPacket(payload, payload.size, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT)
                        bSock.send(pkt)
                    } catch (_: Throwable) {
                    }
                    Thread.sleep(750)
                }
            } catch (_: Throwable) {
            } finally {
                bSock?.close()
            }
        }.start()

        Thread {
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    soTimeout = 20
                    bind(InetSocketAddress(GAME_PORT))
                }
                gameSocket = sock
                val buf = ByteArray(1024)
                var lastBroadcastMs = 0L

                while (running.get() && role == NetRole.HOST) {
                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        sock.receive(pkt)
                        handleHostIncoming(pkt, sock)
                    } catch (_: SocketTimeoutException) {
                    } catch (_: Exception) {
                        if (sock.isClosed) break
                    }

                    val now = System.currentTimeMillis()
                    val staleKeys = clients.entries.filter { now - it.value.lastSeenMs > 6000L }.map { it.key }
                    for (k in staleKeys) {
                        val rc = clients.remove(k)
                        if (rc != null) world.removeRemotePlayer(rc.soldierId)
                    }

                    if (now - lastBroadcastMs >= 33L) {
                        lastBroadcastMs = now
                        val snap = encodeSnapshot()
                        for (rc in clients.values) {
                            try {
                                sock.send(DatagramPacket(snap, snap.size, rc.address, rc.port))
                            } catch (_: Throwable) {
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
            } finally {
                gameSocket?.close()
                gameSocket = null
            }
        }.start()
    }

    fun joinHost(hostIp: String, playerName: String) {
        stop()
        localPlayerName = sanitizeName(playerName, "SOLDIER")
        clientToken = 0
        connectedHostIp = hostIp.trim()
        role = NetRole.CLIENT
        localAssignedId = -1
        running.set(true)
        statusText = "CONNECTING TO $connectedHostIp..."

        world.startLanClientMatch(localPlayerName)

        Thread {
            try {
                val targetAddr = InetAddress.getByName(connectedHostIp)
                val sock = DatagramSocket().apply { soTimeout = 25 }
                gameSocket = sock

                val joinBytes = encodeJoin(localPlayerName)
                sock.send(DatagramPacket(joinBytes, joinBytes.size, targetAddr, GAME_PORT))

                val buf = ByteArray(4096)
                var lastSendMs = 0L
                var lastRecvMs = System.currentTimeMillis()

                while (running.get() && role == NetRole.CLIENT) {
                    val now = System.currentTimeMillis()
                    if (now - lastSendMs >= 33L) {
                        lastSendMs = now
                        val out = if (localAssignedId < 0) encodeJoin(localPlayerName) else encodeClientState()
                        try {
                            sock.send(DatagramPacket(out, out.size, targetAddr, GAME_PORT))
                        } catch (_: Throwable) {
                        }
                    }

                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        sock.receive(pkt)
                        if (pkt.address == targetAddr) {
                            lastRecvMs = System.currentTimeMillis()
                            handleClientIncoming(pkt.data, pkt.length)
                        }
                    } catch (_: SocketTimeoutException) {
                    } catch (_: Exception) {
                        if (sock.isClosed) break
                    }

                    if (System.currentTimeMillis() - lastRecvMs > 7000L) {
                        statusText = "HOST TIMED OUT"
                    }
                }

                try {
                    val lb = ByteArrayOutputStream()
                    val ld = DataOutputStream(lb)
                    ld.writeByte(PKT_LEAVE)
                    ld.writeInt(clientToken)
                    val leave = lb.toByteArray()
                    sock.send(DatagramPacket(leave, leave.size, targetAddr, GAME_PORT))
                } catch (_: Throwable) {
                }
            } catch (_: Throwable) {
                statusText = "CONNECTION FAILED"
            } finally {
                gameSocket?.close()
                gameSocket = null
            }
        }.start()
    }

    fun stop() {
        running.set(false)
        role = NetRole.OFFLINE
        clients.clear()
        statusText = "OFFLINE"
        try { gameSocket?.close() } catch (_: Throwable) {}
        try { discoverySocket?.close() } catch (_: Throwable) {}
        gameSocket = null
        discoverySocket = null
    }

    private fun handleHostIncoming(pkt: DatagramPacket, sock: DatagramSocket) {
        val dis = DataInputStream(ByteArrayInputStream(pkt.data, 0, pkt.length))
        val type = dis.readUnsignedByte()
        val key = "${pkt.address.hostAddress}:${pkt.port}"

        when (type) {
            PKT_JOIN -> {
                if (dis.readUTF() != MAGIC_BEACON) return
                val existing = clients[key]
                if (existing != null) {
                    existing.lastSeenMs = System.currentTimeMillis()
                    sendTo(sock, pkt.address, pkt.port, encodeAccept(existing.soldierId))
                    return
                }
                if (clients.size >= MAX_REMOTE_CLIENTS) {
                    sendTo(sock, pkt.address, pkt.port, byteArrayOf(PKT_FULL.toByte()))
                    return
                }
                val name = uniqueName(sanitizeName(dis.readUTF(), "SOLDIER"))
                val assignedId = 100 + (nextClientId++)
                val rc = RemoteClient(assignedId, pkt.address, pkt.port, name, System.currentTimeMillis())
                clients[key] = rc
                world.addRemotePlayer(assignedId, name)
                sendTo(sock, pkt.address, pkt.port, encodeAccept(assignedId))
            }
            PKT_CLIENT_STATE -> {
                val rc = clients[key] ?: return
                if (dis.readInt() != sessionToken) return
                rc.lastSeenMs = System.currentTimeMillis()
                val x = dis.readFloat()
                val y = dis.readFloat()
                val z = dis.readFloat()
                val yaw = dis.readFloat()
                val pitch = dis.readFloat()
                val flags = dis.readUnsignedByte()
                val weaponId = dis.readUnsignedByte()
                val crouching = (flags and 1) != 0
                val aiming = (flags and 2) != 0
                val firing = (flags and 4) != 0
                val melee = (flags and 8) != 0
                val grenade = (flags and 16) != 0
                world.applyRemoteClientState(rc.soldierId, x, y, z, yaw, pitch, crouching, aiming, weaponId, firing, melee, grenade)
            }
            PKT_LEAVE -> {
                val rc = clients[key] ?: return
                if (pkt.length >= 5 && dis.readInt() != sessionToken) return
                clients.remove(key)
                world.removeRemotePlayer(rc.soldierId)
            }
        }
    }

    private fun sendTo(sock: DatagramSocket, addr: InetAddress, port: Int, data: ByteArray) {
        try {
            sock.send(DatagramPacket(data, data.size, addr, port))
        } catch (_: Throwable) {
        }
    }

    private fun encodeAccept(assignedId: Int): ByteArray {
        val bos = ByteArrayOutputStream()
        val dos = DataOutputStream(bos)
        dos.writeByte(PKT_ACCEPT)
        dos.writeInt(assignedId)
        dos.writeInt(sessionToken)
        return bos.toByteArray()
    }

    private fun encodeJoin(name: String): ByteArray {
        val bos = ByteArrayOutputStream()
        val dos = DataOutputStream(bos)
        dos.writeByte(PKT_JOIN)
        dos.writeUTF(MAGIC_BEACON)
        dos.writeUTF(name)
        return bos.toByteArray()
    }

    private fun encodeClientState(): ByteArray {
        val p = world.player
        val bos = ByteArrayOutputStream()
        val dos = DataOutputStream(bos)
        dos.writeByte(PKT_CLIENT_STATE)
        dos.writeInt(clientToken)
        dos.writeFloat(p.pos.x)
        dos.writeFloat(p.pos.y)
        dos.writeFloat(p.pos.z)
        dos.writeFloat(p.yaw)
        dos.writeFloat(p.pitch)
        var flags = 0
        if (p.crouching) flags = flags or 1
        if (p.aiming) flags = flags or 2
        if (world.consumeNetFireFlag()) flags = flags or 4
        if (world.consumeNetMeleeFlag()) flags = flags or 8
        if (world.consumeNetGrenadeFlag()) flags = flags or 16
        dos.writeByte(flags)
        dos.writeByte(p.activeWeapon.type.id)
        return bos.toByteArray()
    }

    private fun encodeSnapshot(): ByteArray {
        val bos = ByteArrayOutputStream()
        val dos = DataOutputStream(bos)
        dos.writeByte(PKT_SNAPSHOT)
        dos.writeFloat(world.matchTimeRemaining)
        dos.writeByte(world.phase.ordinal)
        dos.writeUTF(world.winnerName)

        val list = world.snapshotSoldiers()
        dos.writeByte(list.size.coerceAtMost(12))
        for (s in list.take(12)) {
            dos.writeInt(s.id)
            dos.writeUTF(s.name)
            dos.writeFloat(s.pos.x)
            dos.writeFloat(s.pos.y)
            dos.writeFloat(s.pos.z)
            dos.writeFloat(s.yaw)
            dos.writeFloat(s.pitch)
            dos.writeFloat(s.hp)
            dos.writeByte(if (s.alive) 1 else 0)
            dos.writeByte(if (s.crouching) 1 else 0)
            dos.writeByte(s.activeWeapon.type.id)
            dos.writeShort(s.kills)
            dos.writeShort(s.deaths)
            dos.writeFloat(s.hitFlash)
            dos.writeFloat(s.muzzleFlash)
        }

        val feed = world.snapshotKillFeed()
        dos.writeByte(feed.size.coerceAtMost(4))
        for (f in feed.take(4)) {
            dos.writeUTF(f.text)
        }
        return bos.toByteArray()
    }

    private fun handleClientIncoming(data: ByteArray, length: Int) {
        val dis = DataInputStream(ByteArrayInputStream(data, 0, length))
        val type = dis.readUnsignedByte()
        if (type == PKT_ACCEPT) {
            val id = dis.readInt()
            clientToken = dis.readInt()
            localAssignedId = id
            statusText = "LAN @ $connectedHostIp"
            return
        }
        if (type == PKT_FULL) {
            statusText = "ROOM FULL"
            return
        }
        if (type != PKT_SNAPSHOT || localAssignedId < 0) return

        val timeRem = dis.readFloat()
        val phaseOrd = dis.readUnsignedByte()
        val winner = dis.readUTF()
        val count = dis.readUnsignedByte()

        val remoteStates = ArrayList<RemoteSoldierSnapshot>(count)
        for (i in 0 until count) {
            val id = dis.readInt()
            val name = dis.readUTF()
            val x = dis.readFloat()
            val y = dis.readFloat()
            val z = dis.readFloat()
            val yaw = dis.readFloat()
            val pitch = dis.readFloat()
            val hp = dis.readFloat()
            val alive = dis.readUnsignedByte() != 0
            val crouching = dis.readUnsignedByte() != 0
            val weaponId = dis.readUnsignedByte()
            val kills = dis.readShort().toInt()
            val deaths = dis.readShort().toInt()
            val hitFlash = dis.readFloat()
            val muzzleFlash = dis.readFloat()
            remoteStates.add(
                RemoteSoldierSnapshot(
                    id, name, Vec3(x, y, z), yaw, pitch, hp, alive, crouching, weaponId, kills, deaths, hitFlash, muzzleFlash
                )
            )
        }
        val feedCount = dis.readUnsignedByte()
        val feedList = ArrayList<String>(feedCount)
        for (i in 0 until feedCount) {
            feedList.add(dis.readUTF())
        }
        world.applyHostSnapshot(localAssignedId, timeRem, phaseOrd, winner, remoteStates, feedList)
    }
}

data class RemoteSoldierSnapshot(
    val id: Int,
    val name: String,
    val pos: Vec3,
    val yaw: Float,
    val pitch: Float,
    val hp: Float,
    val alive: Boolean,
    val crouching: Boolean,
    val weaponId: Int,
    val kills: Int,
    val deaths: Int,
    val hitFlash: Float,
    val muzzleFlash: Float
)
