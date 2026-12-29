package com.orbytedev.tvtimer.app.update

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubReleasesTest {
    private val pages = mutableMapOf<String, String>()
    private val http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange ->
            exchange.use {
                val body = pages[it.requestURI.path]?.encodeToByteArray()
                it.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
                if (body != null) it.responseBody.write(body)
            }
        }
        start()
    }
    private val base = "http://${http.address.hostString}:${http.address.port}"
    private val releases = GitHubReleases(base)

    @After
    fun stop() = http.stop(0)

    @Test
    fun `reads the latest version`() {
        pages["/latest/download/version.json"] = """{"versionCode":12,"versionName":"0.1.12","extra":true}"""
        assertEquals(Release(12, "0.1.12"), releases.latest())
    }

    @Test
    fun `downloads the APK of that release`() {
        pages["/download/build-12/app.apk"] = "apk bytes"
        val file = File.createTempFile("update", ".apk")
        releases.download(Release(12, "0.1.12"), file) {}
        assertEquals("apk bytes", file.readText())
        file.delete()
    }

    @Test
    fun `tells how far the download is, once per percent`() {
        pages["/download/build-12/app.apk"] = "x".repeat(300_000)
        val file = File.createTempFile("update", ".apk")
        val percents = mutableListOf<Int>()
        releases.download(Release(12, "0.1.12"), file) { percents += it }
        assertEquals(300_000, file.length().toInt())
        assertEquals(percents.distinct().sorted(), percents)
        assertTrue(percents.size > 2)
        assertEquals(100, percents.last())
        file.delete()
    }

    @Test
    fun `a download that takes too long is given up`() {
        pages["/download/build-12/app.apk"] = "x".repeat(300_000)
        var clockMs = 0L
        val slow = GitHubReleases(base, downloadLimitMs = 1_000, clockMs = { clockMs.also { clockMs += 600 } })
        val file = File.createTempFile("update", ".apk")
        assertThrows(IOException::class.java) { slow.download(Release(12, "0.1.12"), file) {} }
        file.delete()
    }

    @Test
    fun `a missing release is an error`() {
        assertThrows(IOException::class.java) { releases.latest() }
    }
}
