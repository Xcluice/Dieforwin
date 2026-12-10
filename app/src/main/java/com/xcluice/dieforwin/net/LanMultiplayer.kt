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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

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
        const val UDP_GAME_PORT = 41903
        const val MAGIC_BEACON = "DFW2"
        const val PKT_JOIN = 1
        const val PKT_CLIENT_STATE = 2
        const val PKT_SNAPSHOT = 3
        const val PKT_LEAVE = 4
        const val PKT_ACCEPT = 5
        const val PKT_FULL = 6
        const val PKT_UDP_STATE = 7
        const val PKT_UDP_SNAPSHOT = 8
        const val PKT_PING = 9
        const val PKT_PONG = 10
        const val MAX_REMOTE_CLIENTS = 5
        private const val TICK_NS = 20_000_000L // 50 Hz real-time sync
        private const val UDP_MAX_PAYLOAD = 1400
        private val RESERVED_BOT_NAMES = setOf("GHOST", "VIPER", "ROOK", "KILO", "NOMAD")
    }

    /**
     * Low-latency framed TCP connection:
     * - `reliableQ` carries control packets (JOIN/ACCEPT/FULL/LEAVE) and one-shot actions (fire/reload/grenade/strike).
     * - `latestDroppable` is a single-slot overwrite buffer for TCP-fallback state/snapshots so stale frames never pile up.
     */
    private class LanConn(val sock: Socket) {
        private val out = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 8192))
        val inp = DataInputStream(BufferedInputStream(sock.getInputStream(), 8192))
        private val reliableQ = LinkedBlockingQueue<ByteArray>(32)
        private val latestDroppable = AtomicReference<ByteArray?>(null)
        private val signal = Semaphore(0)
        private val writeLock = Any()
        @Volatile var alive = true
        @Volatile var soldierId = -1
        @Volatile var name = "SOLDIER"
        @Volatile var udpAddr: InetAddress? = null
        @Volatile var udpPort: Int = 0
        @Volatile var udpLastSeenMs: Long = 0L
        @Volatile var lastUdpStateSeq: Int = 0

        init {
            Thread({
                try {
                    while (alive) {
                        signal.tryAcquire(250, TimeUnit.MILLISECONDS)
                        if (!alive) break
                        while (alive) {
                            val frame = reliableQ.poll() ?: latestDroppable.getAndSet(null) ?: break
                            synchronized(writeLock) {
                                out.writeInt(frame.size)
                                out.write(frame)
                                out.flush()
                            }
                        }
                    }
                } catch (_: Throwable) {
                    alive = false
                }
            }, "dfw-tcp-writer").also { it.isDaemon = true; it.start() }
        }

        fun send(frame: ByteArray, droppable: Boolean) {
            if (!alive) return
            if (droppable) {
                latestDroppable.set(frame)
            } else {
                if (!reliableQ.offer(frame)) {
                    reliableQ.poll()
                    reliableQ.offer(frame)
                }
            }
            if (signal.availablePermits() == 0) signal.release()
        }

        fun sendSyncAndClose(frame: ByteArray) {
            alive = false
            signal.release()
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
            signal.release()
            try { sock.close() } catch (_: Throwable) {}
        }
    }

    private inline fun frame(type: Int, initialCap: Int = 256, build: (DataOutputStream) -> Unit): ByteArray {
        val bo = ByteArrayOutputStream(initialCap)
        val o = DataOutputStream(bo)
        o.writeByte(type)
        build(o)
        o.flush()
        return bo.toByteArray()
    }

    @Volatile private var sessionToken = 0
    @Volatile private var clientToken = 0
    private val sessionGen = AtomicInteger(0)
    private val udpSendSeq = AtomicInteger(0)
    @Volatile private var lastRecvSnapSeq = 0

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
    private var hostUdpSocket: DatagramSocket? = null
    private var clientUdpSocket: DatagramSocket? = null
    private var toHost: LanConn? = null
    private var discoverySocket: DatagramSocket? = null
    private var mcLock: WifiManager.MulticastLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private val clients = CopyOnWriteArrayList<LanConn>()
    private val hostRooms = ConcurrentHashMap<String, LanRoomInfo>()
    private var nextClientId = 1

    fun activeHumanCount(): Int = if (role == NetRole.HOST) 1 + clients.count { it.alive } else world.lanLobbyHumans

    private fun acquireLowLatencyWifiLock() {
        val ctx = context ?: return
        try {
            if (wifiLock?.isHeld == true) return
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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

    private fun releaseLowLatencyWifiLock() {
        try { wifiLock?.takeIf { it.isHeld }?.release() } catch (_: Throwable) {}
        wifiLock = null
    }

    fun getLocalIpAddress(): String {
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                for (ia in nif.interfaceAddresses) {
                    val addr = ia.address
                    if (addr is Inet4Address && addr.isSiteLocalAddress) {
                        return addr.hostAddress ?: continue
                    }
                }
            }
        } catch (_: Throwable) {}
        return "127.0.0.1"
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
        udpSendSeq.set(0)
        role = NetRole.HOST
        localAssignedId = 0
        pingMs = 0
        clients.clear()
        nextClientId = 1
        running.set(true)
        statusText = "HOST @ ${getLocalIpAddress()}"
        acquireLowLatencyWifiLock()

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
            releaseLowLatencyWifiLock()
            return
        }
        serverSocket = ss

        // Dedicated UDP gameplay socket for zero-HoL-blocking snapshots & movement state.
        val udp = try {
            DatagramSocket(null).apply {
                reuseAddress = true
                trafficClass = 0x10 // IPTOS_LOWDELAY
                soTimeout = 500
                bind(InetSocketAddress(UDP_GAME_PORT))
            }
        } catch (_: Throwable) {
            null
        }
        hostUdpSocket = udp

        if (udp != null) {
            Thread({
                val buf = ByteArray(2048)
                val pkt = DatagramPacket(buf, buf.size)
                while (running.get() && sessionGen.get() == gen && role == NetRole.HOST) {
                    try {
                        pkt.length = buf.size
                        udp.receive(pkt)
                        if (pkt.length < 13) continue
                        val d = DataInputStream(ByteArrayInputStream(buf, 0, pkt.length))
                        val type = d.readUnsignedByte()
                        val tok = d.readInt()
                        if (tok != sessionToken) continue
                        val soldierId = d.readInt()
                        val client = clients.firstOrNull { it.alive && it.soldierId == soldierId } ?: continue
                        client.udpAddr = pkt.address
                        client.udpPort = pkt.port
                        client.udpLastSeenMs = System.currentTimeMillis()
                        when (type) {
                            PKT_UDP_STATE -> {
                                val seq = d.readInt()
                                if (seq <= client.lastUdpStateSeq) continue
                                client.lastUdpStateSeq = seq
                                readAndApplyClientState(client.soldierId, d)
                            }
                            PKT_PING -> {
                                val sentNs = d.readLong()
                                val pong = frame(PKT_PONG, 16) { it.writeLong(sentNs) }
                                try {
                                    udp.send(DatagramPacket(pong, pong.size, pkt.address, pkt.port))
                                } catch (_: Throwable) {}
                            }
                        }
                    } catch (_: SocketTimeoutException) {
                    } catch (_: Throwable) {
                        if (!running.get() || sessionGen.get() != gen) break
                    }
                }
            }, "dfw-udp-host-$gen").also { it.isDaemon = true; it.start() }
        }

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
            try {
                var nextTick = System.nanoTime()
                while (running.get() && sessionGen.get() == gen && role == NetRole.HOST) {
                    if (clients.isNotEmpty()) {
                        val snapBody = encodeSnapshotBody()
                        val seq = udpSendSeq.incrementAndGet()
                        val nowMs = System.currentTimeMillis()
                        var tcpSnap: ByteArray? = null
                        var udpSnap: ByteArray? = null
                        for (c in clients) {
                            if (!c.alive) continue
                            val addr = c.udpAddr
                            val useUdp = udp != null && addr != null && c.udpPort > 0 &&
                                (nowMs - c.udpLastSeenMs) < 3000L &&
                                (snapBody.size + 5) <= UDP_MAX_PAYLOAD
                            if (useUdp) {
                                val u = udpSnap ?: frame(PKT_UDP_SNAPSHOT, snapBody.size + 8) {
                                    it.writeInt(seq)
                                    it.write(snapBody)
                                }.also { udpSnap = it }
                                try {
                                    udp!!.send(DatagramPacket(u, u.size, addr, c.udpPort))
                                } catch (_: Throwable) {
                                    val t = tcpSnap ?: wrapTcpSnapshot(snapBody).also { tcpSnap = it }
                                    c.send(t, droppable = true)
                                }
                            } else {
                                val t = tcpSnap ?: wrapTcpSnapshot(snapBody).also { tcpSnap = it }
                                c.send(t, droppable = true)
                            }
                        }
                    }
                    nextTick += TICK_NS
                    val waitNs = nextTick - System.nanoTime()
                    if (waitNs > 1_000_000L) {
                        Thread.sleep(waitNs / 1_000_000L, (waitNs % 1_000_000L).toInt())
                    } else if (waitNs < -TICK_NS * 3) {
                        nextTick = System.nanoTime()
                    }
                }
            } catch (_: Throwable) {}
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

    private fun readAndApplyClientState(soldierId: Int, d: DataInputStream) {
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
            soldierId, x, y, z, yaw, pitch,
            crouching, aiming, weaponId, firing, melee, grenade, reload, pickup, slot, strike
        )
    }

    private fun handleHostClient(s: Socket, gen: Int) {
        val c = try {
            s.tcpNoDelay = true
            try { s.trafficClass = 0x10 } catch (_: Throwable) {}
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
                        if (d.readInt() != sessionToken) break
                        readAndApplyClientState(c.soldierId, d)
                    }
                    PKT_PING -> {
                        if (b.size >= 13 && d.readInt() == sessionToken) {
                            val sentNs = d.readLong()
                            c.send(frame(PKT_PONG, 16) { it.writeLong(sentNs) }, droppable = false)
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
        udpSendSeq.set(0)
        lastRecvSnapSeq = 0
        connectedHostIp = hostIp.trim()
        role = NetRole.CLIENT
        localAssignedId = -1
        pingMs = -1
        running.set(true)
        statusText = "CONNECTING TO $connectedHostIp..."
        acquireLowLatencyWifiLock()

        if (waitInLobby) {
            world.startLanClientLobby(localPlayerName)
        } else {
            world.startLanClientMatch(localPlayerName)
        }

        Thread({
            var conn: LanConn? = null
            var udp: DatagramSocket? = null
            var rejectedFull = false
            try {
                val hostAddr = InetAddress.getByName(connectedHostIp)
                val s = Socket()
                s.connect(InetSocketAddress(hostAddr, GAME_PORT), 3500)
                s.tcpNoDelay = true
                try { s.trafficClass = 0x10 } catch (_: Throwable) {}
                s.soTimeout = 8000
                val c = LanConn(s)
                conn = c
                toHost = c

                udp = try {
                    DatagramSocket().apply {
                        trafficClass = 0x10 // IPTOS_LOWDELAY
                        soTimeout = 500
                    }
                } catch (_: Throwable) {
                    null
                }
                clientUdpSocket = udp

                if (udp != null) {
                    val uSock = udp
                    Thread({
                        val buf = ByteArray(2048)
                        val pkt = DatagramPacket(buf, buf.size)
                        while (running.get() && sessionGen.get() == gen && role == NetRole.CLIENT && c.alive) {
                            try {
                                pkt.length = buf.size
                                uSock.receive(pkt)
                                if (pkt.length < 5) continue
                                val type = buf[0].toInt() and 0xFF
                                when (type) {
                                    PKT_UDP_SNAPSHOT -> {
                                        val d = DataInputStream(ByteArrayInputStream(buf, 1, pkt.length - 1))
                                        val seq = d.readInt()
                                        if (seq <= lastRecvSnapSeq) continue
                                        lastRecvSnapSeq = seq
                                        applySnapshotData(d)
                                    }
                                    PKT_PONG -> {
                                        val d = DataInputStream(ByteArrayInputStream(buf, 1, pkt.length - 1))
                                        recordPong(d.readLong())
                                    }
                                }
                            } catch (_: SocketTimeoutException) {
                            } catch (_: Throwable) {
                                if (!running.get() || sessionGen.get() != gen) break
                            }
                        }
                    }, "dfw-udp-client-$gen").also { it.isDaemon = true; it.start() }
                }

                c.send(frame(PKT_JOIN) {
                    it.writeUTF(MAGIC_BEACON)
                    it.writeUTF(localPlayerName)
                    it.writeByte(primaryWeaponId)
                }, droppable = false)

                Thread({
                    try {
                        var nextTick = System.nanoTime()
                        var lastPingNs = 0L
                        while (running.get() && sessionGen.get() == gen && role == NetRole.CLIENT && c.alive) {
                            val myId = localAssignedId
                            val tok = clientToken
                            if (myId >= 0 && tok != 0) {
                                val flags = collectClientFlags()
                                val hasOneShotAction = (flags and 0xFC) != 0
                                if (hasOneShotAction || udp == null) {
                                    // Reliable TCP for shots, reloads, grenades, pickups, melee, airstrikes
                                    c.send(encodeTcpClientState(tok, flags), droppable = !hasOneShotAction)
                                } else {
                                    // Fast UDP for continuous movement/look (zero HoL blocking)
                                    val seq = udpSendSeq.incrementAndGet()
                                    val pktBytes = encodeUdpClientState(tok, myId, seq, flags)
                                    try {
                                        udp.send(DatagramPacket(pktBytes, pktBytes.size, hostAddr, UDP_GAME_PORT))
                                    } catch (_: Throwable) {
                                        c.send(encodeTcpClientState(tok, flags), droppable = true)
                                    }
                                }
                                val nowNs = System.nanoTime()
                                if (nowNs - lastPingNs >= 1_000_000_000L) {
                                    lastPingNs = nowNs
                                    if (udp != null) {
                                        val pingBytes = frame(PKT_PING, 20) {
                                            it.writeInt(tok)
                                            it.writeInt(myId)
                                            it.writeLong(nowNs)
                                        }
                                        try {
                                            udp.send(DatagramPacket(pingBytes, pingBytes.size, hostAddr, UDP_GAME_PORT))
                                        } catch (_: Throwable) {}
                                    } else {
                                        c.send(frame(PKT_PING, 16) {
                                            it.writeInt(tok)
                                            it.writeLong(nowNs)
                                        }, droppable = false)
                                    }
                                }
                            }
                            nextTick += TICK_NS
                            val waitNs = nextTick - System.nanoTime()
                            if (waitNs > 1_000_000L) {
                                Thread.sleep(waitNs / 1_000_000L, (waitNs % 1_000_000L).toInt())
                            } else if (waitNs < -TICK_NS * 3) {
                                nextTick = System.nanoTime()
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
                try { udp?.close() } catch (_: Throwable) {}
                if (sessionGen.get() == gen) clientUdpSocket = null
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

    private fun recordPong(sentNs: Long) {
        val rttMs = ((System.nanoTime() - sentNs) / 1_000_000L).toInt().coerceIn(0, 999)
        pingMs = if (pingMs < 0) rttMs else ((pingMs * 3 + rttMs) / 4)
        if (role == NetRole.CLIENT && localAssignedId >= 0) {
            statusText = "LAN @ $connectedHostIp · ${pingMs}ms"
        }
    }

    fun stop() {
        val prevHost = toHost
        val tok = clientToken
        sessionGen.incrementAndGet()
        running.set(false)
        role = NetRole.OFFLINE
        pingMs = -1
        statusText = "OFFLINE"
        try { serverSocket?.close() } catch (_: Throwable) {}
        serverSocket = null
        try { hostUdpSocket?.close() } catch (_: Throwable) {}
        hostUdpSocket = null
        try { clientUdpSocket?.close() } catch (_: Throwable) {}
        clientUdpSocket = null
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
        releaseLowLatencyWifiLock()
    }

    private fun collectClientFlags(): Int {
        val p = world.playerOrNull ?: return 0
        var flags = 0
        if (p.crouching) flags = flags or 1
        if (p.aiming) flags = flags or 2
        if (world.consumeNetFireFlag()) flags = flags or 4
        if (world.consumeNetMeleeFlag()) flags = flags or 8
        if (world.consumeNetGrenadeFlag()) flags = flags or 16
        if (world.consumeNetReloadFlag()) flags = flags or 32
        if (world.consumeNetPickupFlag()) flags = flags or 64
        if (world.consumeNetStrikeFlag()) flags = flags or 128
        return flags
    }

    private fun writeClientStateFields(dos: DataOutputStream, flags: Int) {
        val p = world.playerOrNull ?: return
        dos.writeFloat(p.pos.x)
        dos.writeFloat(p.pos.y)
        dos.writeFloat(p.pos.z)
        dos.writeFloat(p.yaw)
        dos.writeFloat(p.pitch)
        dos.writeByte(flags)
        dos.writeByte(p.activeWeapon.type.id)
        dos.writeByte(p.activeSlot)
    }

    private fun encodeTcpClientState(tok: Int, flags: Int): ByteArray = frame(PKT_CLIENT_STATE, 40) { dos ->
        dos.writeInt(tok)
        writeClientStateFields(dos, flags)
    }

    private fun encodeUdpClientState(tok: Int, soldierId: Int, seq: Int, flags: Int): ByteArray =
        frame(PKT_UDP_STATE, 48) { dos ->
            dos.writeInt(tok)
            dos.writeInt(soldierId)
            dos.writeInt(seq)
            writeClientStateFields(dos, flags)
        }

    private fun wrapTcpSnapshot(body: ByteArray): ByteArray {
        val out = ByteArray(body.size + 1)
        out[0] = PKT_SNAPSHOT.toByte()
        System.arraycopy(body, 0, out, 1, body.size)
        return out
    }

    private fun encodeSnapshotBody(): ByteArray {
        val bo = ByteArrayOutputStream(1536)
        val dos = DataOutputStream(bo)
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
        val pickups = world.map.pickups
        dos.writeByte(pickups.size.coerceAtMost(16))
        for (pk in pickups.take(16)) dos.writeByte(if (pk.cooldown > 0f) 1 else 0)
        dos.flush()
        return bo.toByteArray()
    }

    private fun handleClientIncoming(data: ByteArray, length: Int) {
        val dis = DataInputStream(ByteArrayInputStream(data, 0, length))
        val type = dis.readUnsignedByte()
        if (type == PKT_ACCEPT) {
            val id = dis.readInt()
            clientToken = dis.readInt()
            val arenaOrd = if (dis.available() >= 1) dis.readUnsignedByte() else 0
            val hostPhaseOrd = if (dis.available() >= 1) dis.readUnsignedByte() else MatchPhase.PLAYING.ordinal
            val modeOrd = if (dis.available() >= 1) dis.readUnsignedByte() else GameMode.TDM.ordinal
            localAssignedId = id
            statusText = "LAN @ $connectedHostIp"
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
        if (type == PKT_PONG) {
            if (dis.available() >= 8) recordPong(dis.readLong())
            return
        }
        if (type != PKT_SNAPSHOT || localAssignedId < 0) return
        applySnapshotData(dis)
    }

    private fun applySnapshotData(dis: DataInputStream) {
        if (localAssignedId < 0) return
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
