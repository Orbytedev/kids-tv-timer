package com.orbytedev.tvtimer.server

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface

/** Over a real socket, on a port of its own so a computer's own mDNS service stays out of it. */
class LocalNameTest {
    private val address: Inet4Address? = NetworkInterface.getNetworkInterfaces().asSequence()
        .filter { it.isUp && !it.isLoopback && it.supportsMulticast() }
        .flatMap { it.inetAddresses.asSequence() }
        .filterIsInstance<Inet4Address>()
        .firstOrNull()

    private val port = DatagramSocket(0).use { it.localPort }

    @Test
    fun `gives the name up when another machine turns out to hold it`() = runBlocking<Unit> {
        assumeNotNull(address)
        val name = LocalName(port)
        try {
            name.publish(address)
            withTimeout(10_000) { name.held.first { it } }
            DatagramSocket().use { other ->
                val claim = answer(TV_HOSTNAME, byteArrayOf(10, 0, 0, 2))
                other.send(DatagramPacket(claim, claim.size, InetSocketAddress(address, port)))
            }
            withTimeout(10_000) { name.held.first { !it } }
        } finally {
            name.publish(null)
        }
    }

    @Test
    fun `takes the name, answers a question, and gives it up`() = runBlocking<Unit> {
        assumeNotNull(address)
        val name = LocalName(port)
        try {
            name.publish(address)
            withTimeout(10_000) { name.held.first { it } }
            DatagramSocket().use { asker ->
                asker.soTimeout = 5_000
                val query = probeQuery(TV_HOSTNAME)
                asker.send(DatagramPacket(query, query.size, InetSocketAddress(address, port)))
                val packet = DatagramPacket(ByteArray(512), 512)
                asker.receive(packet)
                val reply = parseMessage(packet.data, packet.length)!!
                assertArrayEquals(address!!.address, reply.records.first { it.type == 1 }.data)
            }
        } finally {
            name.publish(null)
        }
        assertFalse(name.held.value)
    }
}
