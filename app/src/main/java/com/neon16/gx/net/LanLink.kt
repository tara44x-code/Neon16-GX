package com.neon16.gx.net

import android.content.Context
import android.net.wifi.WifiManager
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/**
 * Wi-Fi "second controller" link. The phone running the game is the host; a second phone opens
 * "يد تحكم لاسلكية" and becomes player 2. Inputs travel as text lines over TCP:
 *   HELLO <name>   (client -> host, once)
 *   D <keyCode>    key down
 *   U <keyCode>    key up
 *   WELCOME <title> (host -> client)
 * Discovery: client broadcasts "NEON16?" on UDP 5517, hosts answer "NEON16 <title>".
 */
object LanLink {
    const val TCP_PORT = 5516
    const val UDP_PORT = 5517

    fun localIp(context: Context): String? {
        runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
                ?.let { return it.hostAddress }
        }
        @Suppress("DEPRECATION")
        val ip = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.connectionInfo?.ipAddress ?: 0
        if (ip == 0) return null
        return "%d.%d.%d.%d".format(ip and 0xff, ip shr 8 and 0xff, ip shr 16 and 0xff, ip shr 24 and 0xff)
    }
}

class LanHost(
    private val title: String,
    private val onInput: (action: Int, keyCode: Int) -> Unit,
    private val onStatus: (String) -> Unit,
) {
    @Volatile private var running = false
    private var server: ServerSocket? = null
    private var udp: DatagramSocket? = null
    private var client: Socket? = null

    fun start() {
        if (running) return
        running = true
        thread(name = "lan-host", isDaemon = true) {
            try {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress(LanLink.TCP_PORT))
                server = ss
                onStatus("بانتظار اللاعب الثاني…")
                while (running) {
                    val s = ss.accept()
                    client?.close()
                    client = s
                    s.tcpNoDelay = true
                    handle(s)
                }
            } catch (e: Exception) {
                if (running) onStatus("خطأ: ${e.message}")
            }
        }
        thread(name = "lan-discovery", isDaemon = true) {
            try {
                val sock = DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(LanLink.UDP_PORT)) }
                udp = sock
                val buf = ByteArray(256)
                while (running) {
                    val p = DatagramPacket(buf, buf.size)
                    sock.receive(p)
                    if (String(p.data, 0, p.length).startsWith("NEON16?")) {
                        val reply = "NEON16 $title".toByteArray()
                        sock.send(DatagramPacket(reply, reply.size, p.address, p.port))
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun handle(s: Socket) {
        thread(name = "lan-client", isDaemon = true) {
            val pressed = mutableSetOf<Int>()
            try {
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                val writer = PrintWriter(s.getOutputStream(), true)
                writer.println("WELCOME $title")
                while (running) {
                    val line = reader.readLine() ?: break
                    val parts = line.trim().split(' ', limit = 2)
                    when (parts[0]) {
                        "HELLO" -> onStatus("متصل: ${parts.getOrNull(1) ?: "لاعب 2"}")
                        "D" -> parts.getOrNull(1)?.toIntOrNull()?.let { pressed += it; onInput(android.view.KeyEvent.ACTION_DOWN, it) }
                        "U" -> parts.getOrNull(1)?.toIntOrNull()?.let { pressed -= it; onInput(android.view.KeyEvent.ACTION_UP, it) }
                    }
                }
            } catch (_: Exception) {
            } finally {
                pressed.forEach { onInput(android.view.KeyEvent.ACTION_UP, it) }
                runCatching { s.close() }
                if (running) onStatus("انقطع اللاعب الثاني — بانتظار اتصال جديد…")
            }
        }
    }

    fun stop() {
        running = false
        runCatching { client?.close() }
        runCatching { server?.close() }
        runCatching { udp?.close() }
    }
}

class LanClient(private val onStatus: (String) -> Unit) {
    @Volatile private var socket: Socket? = null
    @Volatile private var writer: PrintWriter? = null
    private val sender = java.util.concurrent.Executors.newSingleThreadExecutor()

    val connected: Boolean get() = socket?.isConnected == true && socket?.isClosed == false

    /** Blocking; call from a background thread. */
    fun connect(host: String, name: String) {
        disconnect()
        val s = Socket()
        s.connect(InetSocketAddress(host, LanLink.TCP_PORT), 5000)
        s.tcpNoDelay = true
        socket = s
        writer = PrintWriter(s.getOutputStream(), true)
        writer?.println("HELLO $name")
        thread(name = "lan-client-read", isDaemon = true) {
            try {
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.startsWith("WELCOME")) onStatus("متصل باللعبة: ${line.removePrefix("WELCOME").trim()}")
                }
            } catch (_: Exception) {
            }
            onStatus("انقطع الاتصال")
        }
    }

    fun send(action: Int, keyCode: Int) {
        val w = writer ?: return
        sender.execute {
            runCatching { w.println((if (action == android.view.KeyEvent.ACTION_DOWN) "D " else "U ") + keyCode) }
        }
    }

    fun disconnect() {
        runCatching { socket?.close() }
        socket = null
        writer = null
    }

    companion object {
        /** Broadcasts a discovery probe and returns (ip, title) of hosts that answered. Blocking. */
        fun discover(timeoutMs: Int = 1500): List<Pair<String, String>> {
            val found = linkedMapOf<String, String>()
            runCatching {
                DatagramSocket().use { sock ->
                    sock.broadcast = true
                    sock.soTimeout = 300
                    val probe = "NEON16?".toByteArray()
                    sock.send(DatagramPacket(probe, probe.size, InetAddress.getByName("255.255.255.255"), LanLink.UDP_PORT))
                    val end = System.currentTimeMillis() + timeoutMs
                    val buf = ByteArray(256)
                    while (System.currentTimeMillis() < end) {
                        try {
                            val p = DatagramPacket(buf, buf.size)
                            sock.receive(p)
                            val msg = String(p.data, 0, p.length)
                            if (msg.startsWith("NEON16 ")) found[p.address.hostAddress ?: continue] = msg.removePrefix("NEON16 ")
                        } catch (_: SocketTimeoutException) {
                        }
                    }
                }
            }
            return found.map { it.key to it.value }
        }
    }
}
