package com.orbytedev.tvtimer.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress

class LanAddressTest {
    private fun url(vararg addresses: String) = phoneUrl(addresses.map { InetAddress.getByName(it) })

    @Test
    fun theFirstUsableIpv4BecomesTheAddress() {
        assertEquals("http://192.168.0.103:8080", url("fe80::1", "127.0.0.1", "169.254.3.4", "192.168.0.103", "10.0.0.2"))
    }

    @Test
    fun withoutOneThereIsNoAddress() {
        assertNull(url())
        assertNull(url("fe80::1", "2001:db8::1", "127.0.0.1", "0.0.0.0"))
    }
}
