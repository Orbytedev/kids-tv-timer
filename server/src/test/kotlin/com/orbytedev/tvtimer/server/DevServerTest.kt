package com.orbytedev.tvtimer.server

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Server giả phải trả đúng bảng API ở Task 7, nếu không thì trang thử được ở máy tính mà hỏng trên TV. */
class DevServerTest {
    private data class Day(val day: String, val chi: Int, val em: Int, val chiAllowed: Int, val emAllowed: Int)

    private val client = HttpClient.newHttpClient()
    private var server: DevServer? = null
    private var cookie: String? = null

    @After fun stop() { server?.close() }

    private fun start(pinSet: Boolean = true, clockBehind: Boolean = false) {
        server = DevServer(port = 0, pinSet = pinSet, clockBehind = clockBehind, today = LocalDate.of(2027, 1, 7)).also { it.start() }
    }

    private fun request(path: String, body: String? = null): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://127.0.0.1:${server!!.port}$path"))
        cookie?.let { builder.header("Cookie", it) }
        if (body != null) builder.POST(HttpRequest.BodyPublishers.ofString(body))
        val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
        response.headers().firstValue("Set-Cookie").ifPresent { cookie = it.substringBefore(';') }
        return response
    }

    private fun command(json: String) = request("/api/command", json)
    private fun login() = assertEquals(204, request("/api/login", """{"pin":"2468"}""").statusCode())

    @Test fun `page files are served and load nothing from the internet`() {
        start()
        for (path in listOf("/", "/app.js", "/style.css")) {
            val response = request(path)
            assertEquals(path, 200, response.statusCode())
            assertFalse(path, Regex("https?://|url\\(\\s*//").containsMatchIn(response.body()))
        }
        for (subset in listOf("latin", "latin-ext", "vietnamese")) {
            assertEquals(200, request("/fonts/baloo-2-$subset.woff2").statusCode())
        }
        assertEquals(404, request("/../DevServer.kt").statusCode())
    }

    @Test fun `state needs a login and starts like mockup 10`() {
        start()
        assertEquals(401, request("/api/state").statusCode())
        login()
        assertEquals(
            """{"session":"WAITING_APPROVAL","viewers":["CHI"],"approvalRequired":true,"bedtimeMin":null,"bedtimeSkipped":false,"clockBehind":false,"kids":[""" +
                """{"id":"CHI","name":"Coca","remainingSec":2700,"limitTodayMin":60,"weekdayMin":60,"weekendMin":90},""" +
                """{"id":"EM","name":"Sóc","remainingSec":900,"limitTodayMin":30,"weekdayMin":30,"weekendMin":45}],"history":[""" +
                listOf(
                    Day("01", 3600, 1800, 3600, 1800),
                    Day("02", 2700, 1800, 5400, 2700),
                    Day("03", 5400, 2700, 5400, 2700),
                    Day("05", 1800, 900, 3600, 1800),
                    Day("06", 3300, 0, 3600, 1800),
                    Day("07", 900, 900, 3600, 1800),
                ).joinToString(",") {
                    """{"day":"2027-01-${it.day}","usedSec":{"CHI":${it.chi},"EM":${it.em}},""" +
                        """"allowedSec":{"CHI":${it.chiAllowed},"EM":${it.emAllowed}}}"""
                } + "]}",
            request("/api/state").body(),
        )
    }

    @Test fun `the long history and its file need a login`() {
        start()
        assertEquals(401, request("/api/history").statusCode())
        login()
        val days = request("/api/history").body()
        // Ngày xa nhất trong dữ liệu mẫu là 100 ngày trước hôm nay.
        assertTrue(days, days.startsWith("""{"days":[{"day":"2026-09-29",""") && "bonusSec" in days)
        assertTrue(request("/api/history.csv").body().startsWith("Ngày,Bé,"))
    }

    @Test fun `commands change the state`() {
        start()
        login()
        assertTrue(command("""{"type":"APPROVE"}""").body().contains(""""session":"WATCHING""""))
        assertEquals("""{"reason":"NOT_ALLOWED_NOW"}""", command("""{"type":"APPROVE"}""").body())
        assertTrue(command("""{"type":"ADJUST_TIME","child":"EM","deltaMin":15}""").body().contains(""""remainingSec":1800"""))
        assertTrue(command("""{"type":"LOCK_NOW"}""").body().contains(""""session":"LOCKED""""))
        assertTrue(command("""{"type":"UNLOCK"}""").body().contains(""""session":"CHOOSING""""))
        assertTrue(command("""{"type":"SWITCH_VIEWER","child":"EM"}""").body().contains(""""viewers":["EM"]"""))
        assertTrue(command("""{"type":"ENTER_PARENT_MODE"}""").body().contains(""""session":"PARENT_MODE""""))
        assertTrue(command("""{"type":"EXIT_PARENT_MODE"}""").body().contains(""""session":"CHOOSING""""))
        assertTrue(command("""{"type":"SET_APPROVAL_REQUIRED","on":false}""").body().contains(""""approvalRequired":false"""))
        assertTrue(command("""{"type":"SET_LIMIT","child":"CHI","weekdayMin":75,"weekendMin":90}""").body().contains(""""limitTodayMin":75"""))
        assertEquals(400, command("""{"type":"SELECT"}""").statusCode())
    }

    @Test fun `transfer is refused when either child has less than 15 minutes`() {
        start()
        login()
        val transfer = """{"type":"TRANSFER_USED","from":"CHI","to":"EM","minutes":15}"""
        assertEquals(200, command(transfer).statusCode())
        assertEquals("""{"reason":"NOT_ENOUGH_USED"}""", command(transfer).body())
        command("""{"type":"ADJUST_TIME","child":"CHI","deltaMin":-60}""")
        val back = command("""{"type":"TRANSFER_USED","from":"EM","to":"CHI","minutes":15}""")
        assertEquals(409, back.statusCode())
        assertEquals("""{"reason":"RECEIVER_NOT_ENOUGH"}""", back.body())
    }

    @Test fun `first run uses the setup code, then offers the authenticator`() {
        start(pinSet = false)
        assertEquals("""{"pinSet":false}""", request("/api/status").body())
        assertEquals(401, request("/api/setup", """{"code":"000000","pin":"2468"}""").statusCode())
        assertEquals(204, request("/api/setup", """{"code":"123456","pin":"9999"}""").statusCode())
        assertEquals("""{"pinSet":true}""", request("/api/status").body())
        assertTrue(request("/api/totp").body().contains("otpauth://totp/"))
    }

    @Test fun `the login locks after five wrong PINs, like the real server`() {
        start()
        repeat(5) { assertEquals(401, request("/api/login", """{"pin":"0000"}""").statusCode()) }
        val locked = request("/api/login", """{"pin":"2468"}""")
        assertEquals(429, locked.statusCode())
        assertEquals("""{"retryAfterSec":300}""", locked.body())
    }

    @Test fun `reset day works only while the TV clock is behind`() {
        start(clockBehind = true)
        login()
        val body = command("""{"type":"RESET_DAY"}""").body()
        assertTrue(body.contains(""""clockBehind":false"""))
        assertTrue(body.contains(""""remainingSec":3600"""))
    }

    @Test fun `logout signs this phone out and the pin still works`() {
        start()
        login()
        assertEquals(204, request("/api/logout", "{}").statusCode())
        assertEquals(401, request("/api/state").statusCode())
        login()
        assertEquals(200, request("/api/state").statusCode())
    }

    @Test fun `logout all asks for the old pin and switches to the new one`() {
        start()
        login()
        val old = cookie
        assertEquals(403, request("/api/logout-all", """{"pin":"0000","newPin":"1357"}""").statusCode())
        assertEquals(400, request("/api/logout-all", """{"pin":"2468","newPin":"2468"}""").statusCode())
        assertEquals(204, request("/api/logout-all", """{"pin":"2468","newPin":"1357"}""").statusCode())
        cookie = old
        assertEquals(401, request("/api/state").statusCode())
        assertEquals(401, request("/api/login", """{"pin":"2468"}""").statusCode())
        assertEquals(204, request("/api/login", """{"pin":"1357"}""").statusCode())
    }

    @Test fun `a locked pin login can still use the authenticator code`() {
        start()
        repeat(5) { request("/api/login", """{"pin":"0000"}""") }
        assertEquals(429, request("/api/login", """{"pin":"2468"}""").statusCode())
        assertEquals(401, request("/api/login", """{"pin":"2468","code":"000000"}""").statusCode())
        assertEquals(204, request("/api/login", """{"pin":"2468","code":"654321"}""").statusCode())
    }
}
