package com.orbytedev.tvtimer.server

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MdnsTest {
    private val address = byteArrayOf(192.toByte(), 168.toByte(), 0, 103)

    private fun query(name: String, type: Int = 1, id: Int = 0): Message {
        val labels = name.split('.').flatMap { listOf(it.length.toByte()) + it.toByteArray().toList() }
        val header = byteArrayOf(0, id.toByte(), 0, 0, 0, 1, 0, 0, 0, 0, 0, 0)
        return parseMessage(header + labels.toByteArray() + byteArrayOf(0, 0, type.toByte(), 0, 1))!!
    }

    private fun reply(message: Message, legacy: Boolean = false) =
        replyTo(message, TV_HOSTNAME, address, legacy)?.let { parseMessage(it)!! }

    @Test
    fun `answers its own name in any case, and no other`() {
        val reply = reply(query("TV.local"))!!
        assertTrue(reply.isResponse)
        assertEquals(listOf(1, 47), reply.records.map { it.type })
        assertArrayEquals(address, reply.records.first().data)
        assertNull(reply(query("printer.local")))
        assertNull(reply(query("tv.local.example")))
    }

    @Test
    fun `an IPv6 question is told there is only an IPv4 address`() {
        val reply = reply(query(TV_HOSTNAME, type = 28))!!
        assertEquals(listOf(47, 1), reply.records.map { it.type })
    }

    @Test
    fun `a plain DNS asker gets its id and question back with a short lifetime`() {
        val reply = reply(query(TV_HOSTNAME, id = 7), legacy = true)!!
        assertEquals(7, reply.id)
        assertEquals(TV_HOSTNAME, reply.questions.single().name)
        assertEquals(10L, reply.records.first().ttl)
    }

    @Test
    fun `answers are never answered`() {
        assertNull(replyTo(parseMessage(answer(TV_HOSTNAME, address))!!, TV_HOSTNAME, address, false))
    }

    @Test
    fun `another machine holding the name is noticed`() {
        val other = parseMessage(answer(TV_HOSTNAME, byteArrayOf(10, 0, 0, 2)))!!
        assertTrue(claimsName(other, TV_HOSTNAME, address))
        assertFalse(claimsName(parseMessage(answer(TV_HOSTNAME, address))!!, TV_HOSTNAME, address))
        val goodbye = parseMessage(answer(TV_HOSTNAME, byteArrayOf(10, 0, 0, 2), ttl = 0))!!
        assertFalse(claimsName(goodbye, TV_HOSTNAME, address))
    }

    @Test
    fun `broken packets are dropped`() {
        val good = probeQuery(TV_HOSTNAME)
        assertNotNull(parseMessage(good))
        for (length in 0 until good.size) assertNull(parseMessage(good, length))
        // A name that points at itself.
        assertNull(parseMessage(byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0xc0.toByte(), 12, 0, 1, 0, 1)))
    }
}
