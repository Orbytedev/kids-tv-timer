package com.orbytedev.tvtimer.server

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlin.random.Random

private const val MDNS_PORT = 5353
private const val MDNS_GROUP = "224.0.0.251"
private const val PROBES = 3
private const val PROBE_WAIT_MS = 250L
private const val ANNOUNCE_AGAIN_MS = 1_000L
private const val RETRY_MS = 60_000L
private const val RETRY_SPREAD_MS = 5_000L
private const val MAX_PACKET = 9_000

/**
 * Answers mDNS questions for [TV_HOSTNAME] with the TV's address. Android 9 has no way to ask the system for a
 * host name (NsdManager only registers services), so the app answers itself.
 *
 * The name is left alone while another machine holds it, also one that turns up later, and tried again every
 * minute or so.
 *
 * @param log receives what went wrong; the phone page keeps working by address either way.
 */
class LocalName(
    private val port: Int = MDNS_PORT,
    private val log: (String, Exception?) -> Unit = { _, _ -> },
) {
    private val mutableHeld = MutableStateFlow(false)

    /** True while this TV answers to [TV_HOSTNAME]. Nothing on screen shows it; only the tests watch it. */
    internal val held: StateFlow<Boolean> = mutableHeld.asStateFlow()

    private var session: Session? = null

    /** Answers with [address] from now on; null gives the name up. Blocks briefly. */
    @Synchronized
    fun publish(address: Inet4Address?) {
        if (session?.address == address) return
        session?.close()
        session = null
        mutableHeld.value = false
        if (address != null) session = Session(address).also { it.thread.start() }
    }

    private inner class Session(val address: Inet4Address) {
        private val lock = Object()
        private var closed = false
        private var socket: MulticastSocket? = null
        private val group = InetSocketAddress(InetAddress.getByName(MDNS_GROUP), port)

        val thread = Thread(::run, "tv-local-name").apply { isDaemon = true }

        fun close() {
            synchronized(lock) {
                closed = true
                // Tell phones to forget the address before going.
                if (mutableHeld.value) socket?.let { send(it, answer(TV_HOSTNAME, address.address, ttl = 0)) }
                socket?.close()
                lock.notifyAll()
            }
            thread.join(2_000)
        }

        private fun isClosed() = synchronized(lock) { closed }

        private fun setHeld(value: Boolean) = synchronized(lock) { if (!closed) mutableHeld.value = value }

        private fun run() {
            while (!isClosed()) {
                try {
                    open().use(::serve)
                } catch (e: Exception) {
                    if (!isClosed()) log("Không trả lời được tên $TV_HOSTNAME", e)
                }
                setHeld(false)
                // Spread out, so two TVs that collided do not collide again.
                synchronized(lock) { if (!closed) lock.wait(RETRY_MS + Random.nextLong(RETRY_SPREAD_MS)) }
            }
        }

        private fun open(): MulticastSocket {
            val network = NetworkInterface.getByInetAddress(address) ?: throw IOException("Không còn địa chỉ $address")
            val opened = MulticastSocket(null)
            try {
                // Shared with whatever else on the TV speaks mDNS, such as the cast receiver.
                opened.reuseAddress = true
                opened.bind(InetSocketAddress(port))
                opened.networkInterface = network
                opened.timeToLive = 255
                opened.joinGroup(group, network)
            } catch (e: Exception) {
                opened.close()
                throw e
            }
            synchronized(lock) {
                if (closed) opened.close() else socket = opened
            }
            return opened
        }

        /** Returns when another machine turns out to hold the name. */
        private fun serve(socket: MulticastSocket) {
            val buffer = ByteArray(MAX_PACKET)
            repeat(PROBES) {
                send(socket, probeQuery(TV_HOSTNAME))
                val deadline = System.nanoTime() + PROBE_WAIT_MS * 1_000_000
                while (true) {
                    val left = (deadline - System.nanoTime()) / 1_000_000
                    if (left <= 0) break
                    socket.soTimeout = left.toInt().coerceAtLeast(1)
                    val (message, _) = receive(socket, buffer) ?: continue
                    if (message != null && takenElsewhere(message)) return
                }
            }
            val announcement = answer(TV_HOSTNAME, address.address)
            send(socket, announcement)
            setHeld(true)
            var again: Long? = System.nanoTime() + ANNOUNCE_AGAIN_MS * 1_000_000
            socket.soTimeout = ANNOUNCE_AGAIN_MS.toInt()
            while (!isClosed()) {
                if (again != null && System.nanoTime() >= again) {
                    send(socket, announcement)
                    again = null
                    socket.soTimeout = 0
                }
                val (message, from) = receive(socket, buffer) ?: continue
                if (message == null) continue
                if (takenElsewhere(message)) return
                val legacy = from.port != port
                val reply = replyTo(message, TV_HOSTNAME, address.address, legacy) ?: continue
                send(socket, reply, if (legacy) from else group)
            }
        }

        private fun takenElsewhere(message: Message): Boolean =
            claimsName(message, TV_HOSTNAME, address.address).also {
                if (it) log("Máy khác trong nhà đang dùng tên $TV_HOSTNAME", null)
            }

        private fun receive(socket: MulticastSocket, buffer: ByteArray): Pair<Message?, InetSocketAddress>? {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(packet)
            } catch (_: SocketTimeoutException) {
                return null
            }
            return parseMessage(buffer, packet.length) to packet.socketAddress as InetSocketAddress
        }

        private fun send(socket: MulticastSocket, bytes: ByteArray, to: InetSocketAddress = group) {
            try {
                socket.send(DatagramPacket(bytes, bytes.size, to))
            } catch (e: IOException) {
                log("Không gửi được gói mDNS", e)
            }
        }
    }
}
