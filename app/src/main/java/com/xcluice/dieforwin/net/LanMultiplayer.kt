package com.xcluice.dieforwin.net

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import com.xcluice.dieforwin.engine.Vec3
import com.xcluice.dieforwin.game.*
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.*
import java.security.SecureRandom
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class LanRoomInfo(
    val hostIp: String,
    val hostName: String,
    val playerCount: Int,
    val maxPlayers: Int,
    val lastSeenMs: Long,
    val arenaOrd: Int = 0,
    val gameModeOrd: Int = 0
)

enum class NetRole {
    OFFLINE, HOST, CLIENT
}

class LanMultiplayer(
    private val world: GameWorld,
    private val context: Context? = null
) {
    companion object {
        const val DISCOVERY_PORT = 41901
        const val GAME_PORT = 41902
        const val MAGIC_BEACON = "DFW2"
        const val PKT_JOIN = 1
        const val PKT_CLIENT_STATE = 2
        const val PKT_SNAPSHOT = 3
        const val PKT_LEAVE = 4
        const val PKT_ACCEPT = 5
        const val PKT_FULL = 6
        const val PKT_PING = 7
        const val PKT_PONG = 8
        const val MAX_REMOTE_CLIENTS = 5
        private val RESERVED_BOT_NAMES = setOf("GHOST", "VIPER", "ROOK", "KILO", "NOMAD")
    }

    private class LanConn(val sock: Socket) {
        private val out = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 8192))
        val inp = DataInputStream(BufferedInputStream(sock.getInputStream(), 8192))
        private val reliableQ = ArrayDeque<ByteArray>()
        private var latestDroppable: ByteArray? = null
        private val qLock = ReentrantLock()
        private val qCond = qLock.newCondition()
        private val writeLock = Any()
        @Volatile var alive = true
        @Volatile var soldierId = -1
        @Volatile var name = "SOLDIER"

        init {
            Thread({
                try {
                    while (alive) {
                        val f: ByteArray? = qLock.withLock {
                            while (alive && reliableQ.isEmpty() && latestDroppable == null) {
                                qCond.await(250, TimeUnit.MILLISECONDS)
                            }
                            if (!alive) null
                            else if (reliableQ.isNotEmpty()) reliableQ.removeFirst()
                            else {
                                val d = latestDroppable
                                latestDroppable = null
                                d
                            }
                        }
                        if (f == null) continue
                        synchronized(writeLock) {
                            out.writeInt(f.size)
                            out.write(f)
                            out.flush()
                        }
                    }
                } catch (_: Throwable) {
                    alive = false
                }
            }, "dfw-tcp-writer").also { it.isDaemon = true; it.start() }
        }

        fun send(frame: ByteArray, droppable: Boolean) {
            if (!alive) return
            qLock.withLock {
                if (droppable) {
                    // Always overwrite with the freshest snapshot/state so queue latency stays 0-1 frames.
                    latestDroppable = frame
                } else {
                    // Cap queued combat actions so Wi-Fi hiccups never build head-of-line ping lag.
                    if (frame.isNotEmpty() && (frame[0].toInt() and 0xFF) == PKT_CLIENT_STATE) {
                        var stateCount = 0
                        for (q in reliableQ) if (q.isNotEmpty() && (q[0].toInt() and 0xFF) == PKT_CLIENT_STATE) stateCount++
                        if (stateCount >= 2) {
                            val it = reliableQ.iterator()
                            while (it.hasNext()) {
                                val q = it.next()
                                if (q.isNotEmpty() && (q[0].toInt() and 0xFF) == PKT_CLIENT_STATE) {
                                    it.remove()
                                    break
                                }
                            }
                        }
                    }
                    if (reliableQ.size < 32) reliableQ.addLast(frame)
                }
                qCond.signalAll()
            }
        }

        fun sendSyncAndClose(frame: ByteArray) {
            alive = false
            qLock.withLock { qCond.signalAll() }
            try {
                synchronized(writeLock) {
                    out.writeInt(frame.size)
                    out.write(frame)
                    out.flush()
                }
            } catch (_: Throwable) {}
            try { sock.close() } catch (_: Throwable) {}
        }

        fun close() {
            alive = false
            qLock.withLock { qCond.signalAll() }
            try { sock.close() } catch (_: Throwable) {}
        }
    }

    private fun tuneSocket(s: Socket) {
        try { s.tcpNoDelay = true } catch (_: Throwable) {}
        try { s.trafficClass = 0x10 } catch (_: Throwable) {}
        try { s.sendBufferSize = 16384 } catch (_: Throwable) {}
        try { s.receiveBufferSize = 16384 } catch (_: Throwable) {}
    }

    private inline fun frame(type: Int, build: (DataOutputStream) -> Unit): ByteArray {
        val bo = ByteArrayOutputStream(256)
        val o = DataOutputStream(bo)
        o.writeByte(type)
        build(o)
        o.flush()
        return bo.toByteArray()
    }

    @Volatile private var sessionToken = 0
    @Volatile private var clientToken = 0
    private val sessionGen = AtomicInteger(0)
    private val clientWakeLock = ReentrantLock()
    private val clientWakeCond = clientWakeLock.newCondition()

    private fun sanitizeName(raw: String, fallback: String): String {
        val clean = raw.uppercase().filter { it.isLetterOrDigit() || it == ' ' || it == '_' || it == '-' }.trim().take(10)
        return clean.ifBlank { fallback }
    }

    private fun uniqueName(base: String): String {
        val taken = HashSet<String>(RESERVED_BOT_NAMES)
        taken.add(localPlayerName)
        for (c in clients) if (c.alive) taken.add(c.name)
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
    @Volatile var pingMs: Int = -1
    @Volatile var onHostDisconnected: (() -> Unit)? = null

    val discoveredRooms = CopyOnWriteArrayList<LanRoomInfo>()

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var toHost: LanConn? = null
    private var discoverySocket: DatagramSocket? = null
    private var mcLock: WifiManager.MulticastLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private val clients = CopyOnWriteArrayList<LanConn>()
    private val hostRooms = ConcurrentHashMap<String, LanRoomInfo>()
    private var nextClientId = 1

    private fun acquireWifiLock() {
        try {
            val wm = context?.applicationContext?.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            val mode = if (Build.VERSION.SDK_INT >= 29) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "dieforwin-lan-lowlat")?.also {
                it.setReferenceCounted(false)
                it.acquire()
            }
        } catch (_: Throwable) {}
    }

    private fun releaseWifiLock() {
        try { wifiLock?.release() } catch (_: Throwable) {}
        wifiLock = null
    }

    fun activeHumanCount(): Int = if (role == NetRole.HOST) 1 + clients.count { it.alive } else world.lanLobbyHumans

    fun getLocalIpAddress(): String {
        var fallback: String? = null
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val n = nif.name.lowercase()
                val isWifiOrAp = n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("wifi")
                val isVpnOrCell = n.startsWith("tun") || n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("pdp")
                for (ia in nif.interfaceAddresses) {
                    val addr = ia.address
                    if (addr is Inet4Address && addr.isSiteLocalAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (isWifiOrAp) return ip
                        if (fallback == null && !isVpnOrCell) fallback = ip
                    }
                }
            }
        } catch (_: Throwable) {}
        return fallback ?: "127.0.0.1"
    }

    private fun broadcastTargets(): List<InetAddress> {
        val out = ArrayList<InetAddress>()
        try {
            val en = NetworkInterface.getNetworkInterfaces()
            while (en != null && en.hasMoreElements()) {
                val ni = en.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                for (ia in ni.interfaceAddresses) {
                    val b = ia.broadcast
                    if (b != null) out.add(b)
                }
            }
        } catch (_: Throwable) {}
        try { out.add(InetAddress.getByName("255.255.255.255")) } catch (_: Throwable) {}
        return out
    }

    fun startDiscoveryListener() {
        stop()
        val gen = sessionGen.incrementAndGet()
        running.set(true)
        discoveredRooms.clear()
        hostRooms.clear()
        try {
            val wm = context?.applicationContext?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            mcLock = wm?.createMulticastLock("dieforwin-lan")?.also {
                it.setReferenceCounted(false)
                it.acquire()
            }
        } catch (_: Throwable) {}

        Thread({
            var sock: DatagramSocket? = null
            try {
                sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 700
                    bind(InetSocketAddress(DISCOVERY_PORT))
                }
                discoverySocket = sock
                val buf = ByteArray(256)
                while (running.get() && sessionGen.get() == gen && role == NetRole.OFFLINE) {
                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        sock.receive(pkt)
                        val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                        val parts = msg.split("|")
                        if (parts.size >= 4 && parts[0] == MAGIC_BEACON) {
                            val ip = pkt.address.hostAddress ?: continue
                            val aOrd = if (parts.size >= 5) parts[4].toIntOrNull() ?: 0 else 0
                            val mOrd = if (parts.size >= 6) parts[5].toIntOrNull() ?: 0 else 0
                            hostRooms[ip] = LanRoomInfo(
                                hostIp = ip,
                                hostName = parts[1].take(12),
                                playerCount = parts[2].toIntOrNull() ?: 1,
                                maxPlayers = parts[3].toIntOrNull() ?: (MAX_REMOTE_CLIENTS + 1),
                                lastSeenMs = System.currentTimeMillis(),
                                arenaOrd = aOrd,
                                gameModeOrd = mOrd
                            )
                        }
                    } catch (_: SocketTimeoutException) {}
                    val now = System.currentTimeMillis()
                    hostRooms.entries.removeIf { now - it.value.lastSeenMs > 4500L }
                    val sorted = hostRooms.values.sortedBy { it.hostIp }
                    discoveredRooms.clear()
                    discoveredRooms.addAll(sorted)
                }
            } catch (_: Throwable) {
            } finally {
                try { sock?.close() } catch (_: Throwable) {}
                if (sessionGen.get() == gen) discoverySocket = null
            }
        }, "dfw-discovery-$gen").also { it.isDaemon = true; it.start() }
    }

    fun openHostLobby(hostName: String, botCount: Int, difficulty: Difficulty, durationSec: Int = 180) {
        beginHosting(hostName, botCount, difficulty, durationSec, startImmediately = false)
    }

    fun startHost(hostName: String, botCount: Int, difficulty: Difficulty, durationSec: Int = 180) {
        beginHosting(hostName, botCount, difficulty, durationSec, startImmediately = true)
    }

    private fun beginHosting(
        hostName: String,
        botCount: Int,
        difficulty: Difficulty,
        durationSec: Int,
        startImmediately: Boolean
    ) {
        stop()
        val gen = sessionGen.incrementAndGet()
        localPlayerName = sanitizeName(hostName, "HOST")
        sessionToken = SecureRandom().nextInt().let { if (it == 0) 1 else it }
        role = NetRole.HOST
        localAssignedId = 0
        clients.clear()
        nextClientId = 1
        running.set(true)
        acquireWifiLock()
        statusText = "HOST @ ${getLocalIpAddress()}"

        if (startImmediately) {
            world.startLanHostMatch(localPlayerName, botCount, difficulty, durationSec)
        } else {
            world.startLanHostLobby(localPlayerName, botCount, difficulty, durationSec)
        }

        val ss = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(GAME_PORT))
            }
        } catch (_: Throwable) {
            statusText = "HOST BIND FAILED"
            role = NetRole.OFFLINE
            running.set(false)
            releaseWifiLock()
            return
        }
        serverSocket = ss

        Thread({
            while (running.get() && sessionGen.get() == gen && role == NetRole.HOST) {
                val s = try { ss.accept() } catch (_: Throwable) { break }
                Thread({ handleHostClient(s, gen) }, "dfw-tcp-client").also { it.isDaemon = true; it.start() }
            }
        }, "dfw-tcp-accept-$gen").also { it.isDaemon = true; it.start() }

        Thread({
            var bSock: DatagramSocket? = null
            try {
                bSock = DatagramSocket().apply { broadcast = true }
                while (running.get() && sessionGen.get() == gen && role == NetRole.HOST) {
                    val humanCount = 1 + clients.count { it.alive }
                    val payload = "$MAGIC_BEACON|$localPlayerName|$humanCount|${MAX_REMOTE_CLIENTS + 1}|${world.map.arenaType.ordinal}|${world.gameMode.ordinal}".toByteArray(Charsets.UTF_8)
                    for (addr in broadcastTargets()) {
                        try { bSock.send(DatagramPacket(payload, payload.size, addr, DISCOVERY_PORT)) } catch (_: Throwable) {}
                    }
                    Thread.sleep(850)
                }
            } catch (_: Throwable) {
            } finally {
                try { bSock?.close() } catch (_: Throwable) {}
            }
        }, "dfw-beacon-$gen").also { it.isDaemon = true; it.start() }

        Thread({
            while (running.get() && sessionGen.get() == gen && role == NetRole.HOST) {
                var inCombat = false
                try {
                    inCombat = world.phase == MatchPhase.PLAYING || world.phase == MatchPhase.PAUSED
                    if (clients.isNotEmpty()) {
                        val snap = encodeSnapshot()
                        for (c in clients) {
                            if (c.alive) c.send(snap, droppable = true)
                        }
                    }
                } catch (_: Throwable) {
                    // Never allow a single snapshot glitch to kill the host broadcast loop.
                }
                try {
                    Thread.sleep(if (inCombat) 25 else 160)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "dfw-snap-loop-$gen").also { it.isDaemon = true; it.start() }
    }

    /** The host can still edit their name in the lobby; apply it before the match starts. */
    fun setHostName(name: String) {
        localPlayerName = sanitizeName(name, "HOST")
    }

    fun restartHostMatch(botCount: Int, difficulty: Difficulty, durationSec: Int = 180) {
        if (role != NetRole.HOST || !running.get()) {
            startHost(localPlayerName, botCount, difficulty, durationSec)
            return
        }
        world.restartLanHostMatch(localPlayerName, botCount, difficulty, durationSec)
    }

    private fun handleHostClient(s: Socket, gen: Int) {
        val c = try {
            tuneSocket(s)
            s.soTimeout = 4000
            LanConn(s)
        } catch (_: Throwable) {
            try { s.close() } catch (_: Throwable) {}
            return
        }

        try {
            val len = c.inp.readInt()
            if (len < 1 || len > 4096) { c.close(); return }
            val buf = ByteArray(len)
            c.inp.readFully(buf)
            if ((buf[0].toInt() and 0xFF) != PKT_JOIN) { c.close(); return }

            val dis = DataInputStream(ByteArrayInputStream(buf, 1, buf.size - 1))
            if (dis.readUTF() != MAGIC_BEACON) { c.close(); return }
            val rawName = dis.readUTF()
            val requestedWeaponId = if (dis.available() >= 1) dis.readUnsignedByte() else WeaponType.RIFLE.id
            val chosenPrimary = WeaponType.values().firstOrNull { it.id == requestedWeaponId && it != WeaponType.PISTOL }
                ?: WeaponType.RIFLE

            val accepted = synchronized(this) {
                if (clients.count { it.alive } >= MAX_REMOTE_CLIENTS) {
                    false
                } else {
                    c.name = uniqueName(sanitizeName(rawName, "SOLDIER"))
                    c.soldierId = 100 + (nextClientId++)
                    clients.add(c)
                    true
                }
            }

            if (!accepted) {
                c.sendSyncAndClose(frame(PKT_FULL) {})
                return
            }

            s.soTimeout = 8000
            world.addRemotePlayer(c.soldierId, c.name, chosenPrimary)
            c.send(frame(PKT_ACCEPT) {
                it.writeInt(c.soldierId)
                it.writeInt(sessionToken)
                it.writeByte(world.map.arenaType.ordinal)
                it.writeByte(world.phase.ordinal)
                it.writeByte(world.gameMode.ordinal)
            }, droppable = false)

            while (running.get() && sessionGen.get() == gen && role == NetRole.HOST && c.alive) {
                val n = c.inp.readInt()
                if (n < 1 || n > 4096) break
                val b = ByteArray(n)
                c.inp.readFully(b)
                val type = b[0].toInt() and 0xFF
                val d = DataInputStream(ByteArrayInputStream(b, 1, b.size - 1))
                when (type) {
                    PKT_CLIENT_STATE -> {
                        if (b.size < 27) continue
                        if (d.readInt() != sessionToken) break
                        val x = d.readFloat()
                        val y = d.readFloat()
                        val z = d.readFloat()
                        val yaw = d.readFloat()
                        val pitch = d.readFloat()
                        val flags = d.readUnsignedByte()
                        val weaponId = d.readUnsignedByte()
                        val crouching = (flags and 1) != 0
                        val aiming = (flags and 2) != 0
                        val firing = (flags and 4) != 0
                        val melee = (flags and 8) != 0
                        val grenade = (flags and 16) != 0
                        val reload = (flags and 32) != 0
                        val pickup = (flags and 64) != 0
                        val slot = if (d.available() >= 1) d.readUnsignedByte() else -1
                        val strike = (flags and 128) != 0
                        world.applyRemoteClientState(
                            c.soldierId, x, y, z, yaw, pitch,
                            crouching, aiming, weaponId, firing, melee, grenade, reload, pickup, slot, strike
                        )
                    }
                    PKT_PING -> {
                        if (b.size >= 9) {
                            val ts = d.readLong()
                            c.send(frame(PKT_PONG) { it.writeLong(ts) }, droppable = false)
                        }
                    }
                    PKT_LEAVE -> {
                        if (b.size >= 5 && d.readInt() == sessionToken) break
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            c.close()
            clients.remove(c)
            if (c.soldierId >= 0) world.removeRemotePlayer(c.soldierId)
        }
    }

    fun joinHostLobby(hostIp: String, playerName: String, primaryWeaponId: Int = world.preferredPrimary.id) {
        beginJoin(hostIp, playerName, primaryWeaponId, waitInLobby = true)
    }

    fun joinHost(hostIp: String, playerName: String, primaryWeaponId: Int = world.preferredPrimary.id) {
        beginJoin(hostIp, playerName, primaryWeaponId, waitInLobby = false)
    }

    private fun beginJoin(hostIp: String, playerName: String, primaryWeaponId: Int, waitInLobby: Boolean) {
        stop()
        val gen = sessionGen.incrementAndGet()
        localPlayerName = sanitizeName(playerName, "SOLDIER")
        clientToken = 0
        pingMs = -1
        connectedHostIp = hostIp.trim()
        role = NetRole.CLIENT
        localAssignedId = -1
        running.set(true)
        acquireWifiLock()
        statusText = "CONNECTING TO $connectedHostIp..."

        if (waitInLobby) {
            world.startLanClientLobby(localPlayerName)
        } else {
            world.startLanClientMatch(localPlayerName)
        }

        world.onClientNetAction = {
            clientWakeLock.withLock { clientWakeCond.signalAll() }
        }

        Thread({
            var conn: LanConn? = null
            var rejectedFull = false
            try {
                val s = Socket()
                s.connect(InetSocketAddress(connectedHostIp, GAME_PORT), 3500)
                tuneSocket(s)
                s.soTimeout = 8000
                val c = LanConn(s)
                conn = c
                toHost = c

                c.send(frame(PKT_JOIN) {
                    it.writeUTF(MAGIC_BEACON)
                    it.writeUTF(localPlayerName)
                    it.writeByte(primaryWeaponId)
                }, droppable = false)

                Thread({
                    var lastPingNs = 0L
                    try {
                        while (running.get() && sessionGen.get() == gen && role == NetRole.CLIENT && c.alive) {
                            if (localAssignedId >= 0 && clientToken != 0) {
                                val encoded = encodeClientState()
                                if (encoded != null) {
                                    val (pkt, hasAction) = encoded
                                    // Combat actions go on the reliable lane so shots/grenades/reloads are never dropped.
                                    c.send(pkt, droppable = !hasAction)
                                }
                                val nowNs = System.nanoTime()
                                if (nowNs - lastPingNs >= 1_000_000_000L) {
                                    lastPingNs = nowNs
                                    c.send(frame(PKT_PING) { it.writeLong(nowNs) }, droppable = false)
                                }
                            }
                            clientWakeLock.withLock {
                                if (running.get() && sessionGen.get() == gen && !world.hasPendingNetAction()) {
                                    clientWakeCond.await(25, TimeUnit.MILLISECONDS)
                                }
                            }
                        }
                    } catch (_: Throwable) {}
                }, "dfw-client-send-$gen").also { it.isDaemon = true; it.start() }

                while (running.get() && sessionGen.get() == gen && role == NetRole.CLIENT && c.alive) {
                    val n = c.inp.readInt()
                    if (n < 1 || n > 65536) break
                    val b = ByteArray(n)
                    c.inp.readFully(b)
                    handleClientIncoming(b, b.size)
                    if (statusText == "ROOM FULL") {
                        rejectedFull = true
                        break
                    }
                }
            } catch (_: Throwable) {
                if (statusText != "ROOM FULL") {
                    statusText = if (localAssignedId >= 0) "HOST DISCONNECTED" else "CONNECTION FAILED"
                }
            } finally {
                val unexpectedDrop = running.get() && sessionGen.get() == gen && role == NetRole.CLIENT && !rejectedFull
                if (conn != null && clientToken != 0) {
                    conn.sendSyncAndClose(frame(PKT_LEAVE) { it.writeInt(clientToken) })
                } else {
                    conn?.close()
                }
                if (sessionGen.get() == gen) toHost = null
                if (unexpectedDrop) {
                    if (statusText != "CONNECTION FAILED") statusText = "HOST DISCONNECTED"
                    onHostDisconnected?.invoke()
                }
            }
        }, "dfw-tcp-connect-$gen").also { it.isDaemon = true; it.start() }
    }

    fun stop() {
        val prevHost = toHost
        val tok = clientToken
        sessionGen.incrementAndGet()
        running.set(false)
        role = NetRole.OFFLINE
        pingMs = -1
        statusText = "OFFLINE"
        world.onClientNetAction = null
        clientWakeLock.withLock { clientWakeCond.signalAll() }
        try { serverSocket?.close() } catch (_: Throwable) {}
        serverSocket = null
        for (c in clients) c.close()
        clients.clear()
        toHost = null
        if (prevHost != null) {
            if (tok != 0) {
                Thread({
                    prevHost.sendSyncAndClose(frame(PKT_LEAVE) { it.writeInt(tok) })
                }, "dfw-leave-flush").also { it.isDaemon = true; it.start() }
            } else {
                prevHost.close()
            }
        }
        try { discoverySocket?.close() } catch (_: Throwable) {}
        discoverySocket = null
        try { mcLock?.release() } catch (_: Throwable) {}
        mcLock = null
        releaseWifiLock()
    }

    private fun encodeClientState(): Pair<ByteArray, Boolean>? {
        val p = world.playerOrNull ?: return null
        var hasAction = false
        val fired = world.consumeNetFireFlag()
        val sendYaw = if (fired) world.netFireYaw else p.yaw
        val sendPitch = if (fired) world.netFirePitch else p.pitch
        val bytes = frame(PKT_CLIENT_STATE) { dos ->
            dos.writeInt(clientToken)
            dos.writeFloat(p.pos.x)
            dos.writeFloat(p.pos.y)
            dos.writeFloat(p.pos.z)
            dos.writeFloat(sendYaw)
            dos.writeFloat(sendPitch)
            var flags = 0
            if (p.crouching) flags = flags or 1
            if (p.aiming) flags = flags or 2
            if (fired) { flags = flags or 4; hasAction = true }
            if (world.consumeNetMeleeFlag()) { flags = flags or 8; hasAction = true }
            if (world.consumeNetGrenadeFlag()) { flags = flags or 16; hasAction = true }
            if (world.consumeNetReloadFlag()) { flags = flags or 32; hasAction = true }
            if (world.consumeNetPickupFlag()) { flags = flags or 64; hasAction = true }
            if (world.consumeNetStrikeFlag()) { flags = flags or 128; hasAction = true }
            dos.writeByte(flags)
            dos.writeByte(p.activeWeapon.type.id)
            dos.writeByte(p.activeSlot)
        }
        return Pair(bytes, hasAction)
    }

    private fun encodeSnapshot(): ByteArray = frame(PKT_SNAPSHOT) { dos ->
        dos.writeByte(world.map.arenaType.ordinal)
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
            dos.writeShort(s.activeWeapon.ammoInMag)
            dos.writeShort(s.activeWeapon.ammoReserve)
            dos.writeByte(s.grenades.coerceIn(0, 10))
            dos.writeInt(s.hitSeq)
            dos.writeInt(s.killSeq)
        }

        val feed = world.snapshotKillFeed()
        dos.writeByte(feed.size.coerceAtMost(4))
        for (f in feed.take(4)) {
            dos.writeUTF(f.text)
        }

        val gList = ArrayList(world.grenades).take(8)
        dos.writeByte(gList.size)
        for (g in gList) {
            dos.writeFloat(g.pos.x)
            dos.writeFloat(g.pos.y)
            dos.writeFloat(g.pos.z)
        }

        val exList = ArrayList(world.explosions).take(8)
        dos.writeByte(exList.size)
        for (ex in exList) {
            dos.writeFloat(ex.pos.x)
            dos.writeFloat(ex.pos.y)
            dos.writeFloat(ex.pos.z)
            dos.writeFloat(ex.life)
            dos.writeFloat(ex.radius)
        }

        // Extended TDM + live LAN gunfire tracers (backwards-compatible tail)
        dos.writeByte(world.gameMode.ordinal)
        dos.writeShort(world.teamAlphaScore)
        dos.writeShort(world.teamBravoScore)
        val soldiersOut = list.take(12)
        dos.writeByte(soldiersOut.size)
        for (s in soldiersOut) {
            dos.writeByte(s.team)
        }
        val netTracers = world.snapshotRecentTracers().takeLast(10)
        dos.writeByte(netTracers.size)
        for (t in netTracers) {
            dos.writeInt(t.seq)
            dos.writeInt(t.shooterId)
            dos.writeByte(t.weaponId)
            dos.writeFloat(t.sx)
            dos.writeFloat(t.sy)
            dos.writeFloat(t.sz)
            dos.writeFloat(t.ex)
            dos.writeFloat(t.ey)
            dos.writeFloat(t.ez)
        }
        // Airstrike readiness, one byte per soldier in the same order as above.
        dos.writeByte(soldiersOut.size)
        for (s in soldiersOut) dos.writeByte(if (s.strikeReady) 1 else 0)
        // Which weapon pickups are on cooldown, in map order.
        val pickups = ArrayList(world.map.pickups)
        dos.writeByte(pickups.size.coerceAtMost(16))
        for (pk in pickups.take(16)) dos.writeByte(if (pk.cooldown > 0f) 1 else 0)
    }

    private fun handleClientIncoming(data: ByteArray, length: Int) {
        val dis = DataInputStream(ByteArrayInputStream(data, 0, length))
        val type = dis.readUnsignedByte()
        if (type == PKT_PONG) {
            if (dis.available() >= 8) {
                val sentNs = dis.readLong()
                val rtt = ((System.nanoTime() - sentNs) / 1_000_000L).toInt().coerceIn(0, 999)
                pingMs = if (pingMs < 0) rtt else ((pingMs * 3 + rtt) / 4)
                statusText = "LAN · ${pingMs}ms"
            }
            return
        }
        if (type == PKT_ACCEPT) {
            val id = dis.readInt()
            clientToken = dis.readInt()
            val arenaOrd = if (dis.available() >= 1) dis.readUnsignedByte() else 0
            val hostPhaseOrd = if (dis.available() >= 1) dis.readUnsignedByte() else MatchPhase.PLAYING.ordinal
            val modeOrd = if (dis.available() >= 1) dis.readUnsignedByte() else GameMode.TDM.ordinal
            localAssignedId = id
            statusText = "LAN @ $connectedHostIp"
            clientWakeLock.withLock { clientWakeCond.signalAll() }
            world.applyHostSnapshot(
                id, arenaOrd, world.matchTimeRemaining, hostPhaseOrd, "", emptyList(), emptyList(),
                gameModeOrd = modeOrd
            )
            return
        }
        if (type == PKT_FULL) {
            statusText = "ROOM FULL"
            toHost?.close()
            return
        }
        if (type != PKT_SNAPSHOT || localAssignedId < 0) return

        val arenaOrd = dis.readUnsignedByte()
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
            val ammoMag = dis.readShort().toInt()
            val ammoRes = dis.readShort().toInt()
            val grens = dis.readUnsignedByte()
            val hitSeq = dis.readInt()
            val killSeq = dis.readInt()
            remoteStates.add(
                RemoteSoldierSnapshot(
                    id, name, Vec3(x, y, z), yaw, pitch, hp, alive, crouching, weaponId,
                    kills, deaths, hitFlash, muzzleFlash, ammoMag, ammoRes, grens, hitSeq, killSeq
                )
            )
        }
        val feedCount = dis.readUnsignedByte()
        val feedList = ArrayList<String>(feedCount)
        for (i in 0 until feedCount) {
            feedList.add(dis.readUTF())
        }
        val gCount = if (dis.available() >= 1) dis.readUnsignedByte() else 0
        val gList = ArrayList<Vec3>(gCount)
        for (i in 0 until gCount) {
            gList.add(Vec3(dis.readFloat(), dis.readFloat(), dis.readFloat()))
        }
        val exCount = if (dis.available() >= 1) dis.readUnsignedByte() else 0
        val exList = ArrayList<ExplosionFx>(exCount)
        for (i in 0 until exCount) {
            exList.add(ExplosionFx(Vec3(dis.readFloat(), dis.readFloat(), dis.readFloat()), dis.readFloat(), 0.45f, dis.readFloat()))
        }
        var modeOrd = world.gameMode.ordinal
        var alphaScore = world.teamAlphaScore
        var bravoScore = world.teamBravoScore
        val remoteTracers = ArrayList<NetTracerEvent>()
        val pickupsOnCooldown = ArrayList<Boolean>()
        if (dis.available() >= 5) {
            modeOrd = dis.readUnsignedByte()
            alphaScore = dis.readShort().toInt()
            bravoScore = dis.readShort().toInt()
            if (dis.available() >= 1) {
                val teamCount = dis.readUnsignedByte()
                for (i in 0 until teamCount) {
                    val tm = dis.readUnsignedByte()
                    if (i < remoteStates.size) {
                        remoteStates[i] = remoteStates[i].copy(team = tm)
                    }
                }
            }
            if (dis.available() >= 1) {
                val tCount = dis.readUnsignedByte()
                for (i in 0 until tCount) {
                    if (dis.available() < 33) break
                    val seq = dis.readInt()
                    val shooterId = dis.readInt()
                    val wid = dis.readUnsignedByte()
                    val sx = dis.readFloat()
                    val sy = dis.readFloat()
                    val sz = dis.readFloat()
                    val ex = dis.readFloat()
                    val ey = dis.readFloat()
                    val ez = dis.readFloat()
                    remoteTracers.add(NetTracerEvent(seq, shooterId, wid, sx, sy, sz, ex, ey, ez))
                }
            }
            if (dis.available() >= 1) {
                val strikeCount = dis.readUnsignedByte()
                for (i in 0 until strikeCount) {
                    val ready = dis.readUnsignedByte() != 0
                    if (i < remoteStates.size) remoteStates[i] = remoteStates[i].copy(strikeReady = ready)
                }
            }
            if (dis.available() >= 1) {
                val n = dis.readUnsignedByte()
                for (i in 0 until n) {
                    if (dis.available() < 1) break
                    pickupsOnCooldown.add(dis.readUnsignedByte() != 0)
                }
            }
        }
        world.applyHostSnapshot(
            localAssignedId, arenaOrd, timeRem, phaseOrd, winner, remoteStates, feedList, gList, exList,
            modeOrd, alphaScore, bravoScore, remoteTracers, pickupsOnCooldown
        )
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
    val muzzleFlash: Float,
    val ammoInMag: Int = -1,
    val ammoReserve: Int = 0,
    val grenades: Int = 3,
    val hitSeq: Int = 0,
    val killSeq: Int = 0,
    val team: Int = 0,
    val strikeReady: Boolean = false
)

data class NetTracerEvent(
    val seq: Int,
    val shooterId: Int,
    val weaponId: Int,
    val sx: Float, val sy: Float, val sz: Float,
    val ex: Float, val ey: Float, val ez: Float
)
