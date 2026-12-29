package com.orbytedev.tvtimer.server

import com.orbytedev.tvtimer.core.AppUpdater
import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.core.Command
import com.orbytedev.tvtimer.core.CommandResult
import com.orbytedev.tvtimer.core.DailyLimit
import com.orbytedev.tvtimer.core.DayUsage
import com.orbytedev.tvtimer.core.RejectReason
import com.orbytedev.tvtimer.core.Session
import com.orbytedev.tvtimer.core.UpdatePhase
import com.orbytedev.tvtimer.core.UpdateStatus
import io.ktor.client.HttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import java.net.HttpURLConnection
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.net.ServerSocket
import java.net.URI
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiTest {
    private val controller = FakeController()
    private val pin = FakePinAuth()

    private val updater = object : AppUpdater {
        override val status = MutableStateFlow(UpdateStatus("0.1.5", latestVersion = "0.1.7"))
        var refreshes = 0
        var installs = 0

        override fun refresh() {
            refreshes++
        }

        override fun install() {
            installs++
            status.value = status.value.copy(phase = UpdatePhase.DOWNLOADING)
        }
    }

    private fun api(block: suspend (HttpClient) -> Unit) = testApplication {
        application { parentApi(controller, pin, FakeCodeAuth(), updater = updater) }
        block(createClient { install(HttpCookies) })
    }

    private suspend fun HttpClient.send(path: String, body: String, origin: String? = null): HttpResponse =
        post(path) {
            origin?.let { header(HttpHeaders.Origin, it) }
            setBody(body)
        }

    private suspend fun HttpClient.logIn() {
        assertEquals(HttpStatusCode.NoContent, send("/api/login", """{"pin":"2468"}""").status)
    }

    private suspend fun assertJson(expected: String, response: HttpResponse) =
        assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(response.bodyAsText()))

    @Test
    fun `protected paths need a session`() = api { client ->
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/state").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/totp").status)
        assertEquals(HttpStatusCode.Unauthorized, client.send("/api/command", """{"type":"APPROVE"}""").status)
        val forged = client.get("/api/state") { header(HttpHeaders.Cookie, "kt_session=forged") }
        assertEquals(HttpStatusCode.Unauthorized, forged.status)
        assertTrue(controller.commands.isEmpty())
    }

    @Test
    fun `updating needs a session`() = api { client ->
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/update").status)
        assertEquals(HttpStatusCode.Unauthorized, client.send("/api/update", "{}").status)
        assertEquals(0, updater.refreshes)
        assertEquals(0, updater.installs)
    }

    @Test
    fun `looking for and installing an update`() = api { client ->
        client.logIn()
        assertJson("""{"current":"0.1.5","latest":"0.1.7","phase":"IDLE","error":null}""", client.get("/api/update"))
        assertEquals(1, updater.refreshes)
        val response = client.send("/api/update", "{}")
        assertEquals(HttpStatusCode.Accepted, response.status)
        assertJson("""{"current":"0.1.5","latest":"0.1.7","phase":"DOWNLOADING","error":null}""", response)
        assertEquals(1, updater.installs)
    }

    @Test
    fun `state after logging in`() = api { client ->
        client.logIn()
        val response = client.get("/api/state")
        assertEquals(HttpStatusCode.OK, response.status)
        assertJson(
            """{"session":"WATCHING","viewers":["CHI"],"approvalRequired":false,"bedtimeMin":null,"bedtimeSkipped":false,"clockBehind":false,"kids":[
            {"id":"CHI","name":"Coca","remainingSec":2700,"limitTodayMin":60,"weekdayMin":60,"weekendMin":90},
            {"id":"EM","name":"Sóc","remainingSec":1800,"limitTodayMin":30,"weekdayMin":30,"weekendMin":45}],
            "history":[{"day":"2027-01-01","usedSec":{"CHI":900,"EM":0},"allowedSec":{"CHI":3600,"EM":1800}}]}""",
            response,
        )
    }

    @Test
    fun `history lists past days then today, with both kids on each`() = api { client ->
        client.logIn()
        controller.state.value = controller.state.value.copy(
            history = listOf(DayUsage("2026-12-31", mapOf(ChildId.EM to 120L))),
        )
        val body = client.get("/api/state").bodyAsText()
        assertTrue(
            body,
            body.endsWith(
                """"history":[{"day":"2026-12-31","usedSec":{"CHI":0,"EM":120}},""" +
                    """{"day":"2027-01-01","usedSec":{"CHI":900,"EM":0},"allowedSec":{"CHI":3600,"EM":1800}}]}""",
            ),
        )
    }

    @Test
    fun `the whole history is asked for apart from the state`() = api { client ->
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/history").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/history.csv").status)
        client.logIn()
        controller.state.value = controller.state.value.copy(
            history = listOf(DayUsage("2026-12-01", mapOf(ChildId.EM to 120L))),
        )
        assertJson(
            """{"days":[{"day":"2026-12-01","usedSec":{"CHI":0,"EM":120}},
            {"day":"2027-01-01","usedSec":{"CHI":900,"EM":0},"allowedSec":{"CHI":3600,"EM":1800},"bonusSec":{"CHI":0,"EM":0}}]}""",
            client.get("/api/history"),
        )
    }

    @Test
    fun `the history comes as a file with the hours`() = api { client ->
        client.logIn()
        controller.state.value = controller.state.value.copy(
            history = listOf(DayUsage("2026-12-01", mapOf(ChildId.EM to 120L))),
            budget = controller.state.value.budget.copy(hourSec = mapOf(ChildId.CHI to mapOf(7 to 900L))),
        )
        val response = client.get("/api/history.csv")
        assertEquals(
            "attachment; filename=\"lich-su-xem-2027-01-01.csv\"",
            response.headers[HttpHeaders.ContentDisposition],
        )
        val lines = response.bodyAsText().removePrefix("\uFEFF").trimEnd().split("\r\n")
        assertTrue(lines[0], lines[0].startsWith("Ngày,Bé,Đã xem (phút),") && lines[0].endsWith(",23h"))
        // Ngày lưu từ bản cũ: chỗ không ghi thì để trống, không phải 0.
        assertEquals("2026-12-01,Sóc,2,,," + ",".repeat(24), lines[2])
        assertEquals("2027-01-01,Coca,15,60,60,0," + (0..23).joinToString(",") { if (it == 7) "15" else "0" }, lines[3])
        assertEquals(5, lines.size)

        // Xem 15 phút nhưng chỉ 5 phút biết giờ nào (ví dụ xem trước khi cập nhật): để trống, không ghi 0.
        controller.state.value = controller.state.value.copy(
            budget = controller.state.value.budget.copy(hourSec = mapOf(ChildId.CHI to mapOf(7 to 300L))),
        )
        val partial = client.get("/api/history.csv").bodyAsText().trimEnd().split("\r\n")
        assertEquals("2027-01-01,Coca,15,60,60,0," + ",".repeat(23), partial[3])
    }

    @Test
    fun `every session has a name and its viewers`() = api { client ->
        client.logIn()
        val both = setOf(ChildId.CHI, ChildId.EM)
        val cases = listOf(
            Session.Choosing to ("CHOOSING" to "[]"),
            Session.WaitingApproval(both) to ("WAITING_APPROVAL" to """["CHI","EM"]"""),
            Session.Watching(setOf(ChildId.EM)) to ("WATCHING" to """["EM"]"""),
            Session.TimeUp(setOf(ChildId.EM), setOf(ChildId.CHI)) to ("TIME_UP" to """["EM"]"""),
            Session.Locked to ("LOCKED" to "[]"),
            Session.ParentMode() to ("PARENT_MODE" to "[]"),
        )
        for ((session, expected) in cases) {
            controller.state.value = controller.state.value.copy(session = session)
            val body = client.get("/api/state").bodyAsText()
            assertTrue(body, body.startsWith("""{"session":"${expected.first}","viewers":${expected.second},"""))
        }
    }

    @Test
    fun `each command type reaches the controller`() = api { client ->
        client.logIn()
        val cases = listOf(
            """{"type":"APPROVE"}""" to Command.Approve,
            """{"type":"DENY"}""" to Command.Deny,
            """{"type":"LOCK_NOW"}""" to Command.LockNow,
            """{"type":"UNLOCK"}""" to Command.Unlock,
            """{"type":"ENTER_PARENT_MODE"}""" to Command.EnterParentMode,
            """{"type":"EXIT_PARENT_MODE"}""" to Command.ExitParentMode,
            """{"type":"ADJUST_TIME","child":"CHI","deltaMin":15}""" to Command.AdjustTime(ChildId.CHI, 15),
            """{"type":"ADJUST_TIME","child":"EM","deltaMin":-240}""" to Command.AdjustTime(ChildId.EM, -240),
            """{"type":"ADJUST_TIME","child":"EM","deltaMin":240}""" to Command.AdjustTime(ChildId.EM, 240),
            """{"type":"TRANSFER_USED","from":"CHI","to":"EM","minutes":15}""" to
                Command.TransferUsed(ChildId.CHI, ChildId.EM, 15),
            """{"type":"SET_LIMIT","child":"EM","weekdayMin":0,"weekendMin":1440}""" to
                Command.SetLimit(ChildId.EM, DailyLimit(0, 1440)),
            """{"type":"SET_APPROVAL_REQUIRED","on":true}""" to Command.SetApprovalRequired(true),
            """{"type":"RESET_DAY"}""" to Command.ResetDay,
            """{"type":"SET_BEDTIME","on":true,"bedtimeMin":1260}""" to Command.SetBedtime(1260),
            """{"type":"SET_BEDTIME","on":false}""" to Command.SetBedtime(null),
        )
        for ((body, _) in cases) {
            val response = client.send("/api/command", body)
            assertEquals(body, HttpStatusCode.OK, response.status)
            assertTrue(response.bodyAsText().startsWith("""{"session":"WATCHING""""))
        }
        assertEquals(cases.map { it.second }, controller.commands)
    }

    @Test
    fun `bad commands are refused`() = api { client ->
        client.logIn()
        val bad = listOf(
            "", "nonsense", "[]", "{}",
            """{"type":"FORMAT_TV"}""",
            """{"type":"SELECT"}""",
            """{"type":"SWITCH_VIEWER"}""",
            """{"type":"RESTORE_TIME","child":"CHI"}""",
            """{"type":"RESTORE_TIME","child":"CHI","seconds":0}""",
            """{"type":"RESTORE_TIME","child":"CHI","seconds":14401}""",
            """{"type":"SWITCH_VIEWER","child":"BO"}""",
            """{"type":"SCREEN_OFF"}""",
            """{"type":"ADJUST_TIME","child":"CHI"}""",
            """{"type":"ADJUST_TIME","deltaMin":15}""",
            """{"type":"ADJUST_TIME","child":"BO","deltaMin":15}""",
            """{"type":"ADJUST_TIME","child":"CHI","deltaMin":241}""",
            """{"type":"ADJUST_TIME","child":"CHI","deltaMin":-241}""",
            """{"type":"SET_LIMIT","child":"CHI","weekdayMin":-1,"weekendMin":90}""",
            """{"type":"SET_LIMIT","child":"CHI","weekdayMin":60,"weekendMin":1441}""",
            """{"type":"SET_APPROVAL_REQUIRED"}""",
            """{"type":"SET_BEDTIME"}""",
            """{"type":"SET_BEDTIME","on":true}""",
            """{"type":"SET_BEDTIME","on":true,"bedtimeMin":719}""",
            """{"type":"TRANSFER_USED","from":"CHI","minutes":15}""",
            """{"type":"TRANSFER_USED","to":"EM","minutes":15}""",
            """{"type":"TRANSFER_USED","from":"CHI","to":"EM"}""",
            """{"type":"RESTORE_TIME","seconds":60}""",
            """{"type":"SET_LIMIT","weekdayMin":60,"weekendMin":90}""",
            """{"type":"SET_LIMIT","child":"CHI","weekdayMin":60}""",
            """{"type":"SET_BEDTIME","on":true,"bedtimeMin":1440}""",
        )
        for (body in bad) assertEquals(body, HttpStatusCode.BadRequest, client.send("/api/command", body).status)
        assertTrue(controller.commands.isEmpty())
    }

    @Test
    fun `rejected command returns its reason`() = api { client ->
        client.logIn()
        controller.result = CommandResult.Rejected(RejectReason.RECEIVER_NOT_ENOUGH)
        val response = client.send("/api/command", """{"type":"TRANSFER_USED","from":"CHI","to":"EM","minutes":15}""")
        assertEquals(HttpStatusCode.Conflict, response.status)
        assertJson("""{"reason":"RECEIVER_NOT_ENOUGH"}""", response)
    }

    @Test
    fun `status and first setup`() {
        pin.pinSet = false
        api { client ->
            assertJson("""{"pinSet":false}""", client.get("/api/status"))
            assertEquals(
                HttpStatusCode.Unauthorized,
                client.send("/api/setup", """{"code":"000000","pin":"2468"}""").status,
            )
            val response = client.send("/api/setup", """{"code":"123456","pin":"2468"}""")
            assertEquals(HttpStatusCode.NoContent, response.status)
            assertJson("""{"pinSet":true}""", client.get("/api/status"))
            assertEquals(HttpStatusCode.OK, client.get("/api/state").status)
        }
    }

    @Test
    fun `session cookie attributes`() = api { client ->
        val cookie = client.send("/api/login", """{"pin":"2468"}""").headers[HttpHeaders.SetCookie].orEmpty()
        val parts = cookie.split(";").map { it.trim() }
        for (expected in listOf("kt_session=${FakePinAuth.TOKEN}", "Max-Age=31536000", "Path=/", "HttpOnly", "SameSite=Strict")) {
            assertTrue("$expected missing in $cookie", expected in parts)
        }
        assertTrue(cookie, parts.none { it.equals("Secure", ignoreCase = true) })
    }

    @Test
    fun `wrong pin and lockout`() = api { client ->
        val wrong = client.send("/api/login", """{"pin":"0000"}""")
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)
        assertEquals(null, wrong.headers[HttpHeaders.SetCookie])
        assertEquals(HttpStatusCode.BadRequest, client.send("/api/login", "{}").status)
        pin.lockedSec = 300
        for ((path, body) in listOf("/api/login" to """{"pin":"2468"}""", "/api/setup" to """{"code":"123456","pin":"2468"}""")) {
            val response = client.send(path, body)
            assertEquals(HttpStatusCode.TooManyRequests, response.status)
            assertJson("""{"retryAfterSec":300}""", response)
        }
    }

    @Test
    fun `a body that is not a login or a setup is refused`() = api { client ->
        for (path in listOf("/api/login", "/api/setup")) {
            for (body in listOf("", "nonsense", "[]", """{"pin":2468""")) {
                assertEquals("$path $body", HttpStatusCode.BadRequest, client.send(path, body).status)
            }
        }
    }

    @Test
    fun `a locked phone can sign in with the authenticator code`() = api { client ->
        pin.lockedSec = 3600
        assertEquals(HttpStatusCode.TooManyRequests, client.send("/api/login", """{"pin":"2468"}""").status)
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.send("/api/login", """{"pin":"2468","code":"000000"}""").status,
        )
        val response = client.send("/api/login", """{"pin":"2468","code":"654321"}""")
        assertEquals(HttpStatusCode.NoContent, response.status)
        assertEquals(HttpStatusCode.OK, client.get("/api/state").status)
    }

    @Test
    fun `the caller's address reaches the pin check`() {
        val port = ServerSocket(0).use { it.localPort }
        val server = ParentServer(controller, pin, FakeCodeAuth(), port)
        server.start()
        try {
            val connection = URI("http://127.0.0.1:$port/api/login").toURL()
                .openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection
            connection.doOutput = true
            // Header do người gọi tự ghi không được đổi địa chỉ dùng để đếm lần sai.
            connection.setRequestProperty("X-Forwarded-For", "10.9.9.9")
            connection.outputStream.use { it.write("""{"pin":"0000"}""".toByteArray()) }
            assertEquals(401, connection.responseCode)
        } finally {
            server.stop()
        }
        assertEquals(listOf("127.0.0.1"), pin.clients)
    }

    @Test
    fun `logging out needs a session`() = api { client ->
        for (path in listOf("/api/logout", "/api/logout-all")) {
            assertEquals(HttpStatusCode.Unauthorized, client.send(path, """{"pin":"2468","newPin":"1357"}""").status)
        }
        assertTrue(pin.revokedTokens.isEmpty() && pin.pinChanges.isEmpty())
    }

    @Test
    fun `logout revokes only this phone's token and clears its cookie`() = api { client ->
        client.logIn()
        val response = client.send("/api/logout", "{}")
        assertEquals(HttpStatusCode.NoContent, response.status)
        assertEquals(listOf(FakePinAuth.TOKEN), pin.revokedTokens)
        assertTrue(!pin.revoked)
        val cookie = response.headers[HttpHeaders.SetCookie].orEmpty()
        assertTrue(cookie, cookie.startsWith("kt_session=;") && "Max-Age=0" in cookie)
    }

    @Test
    fun `logout all changes the pin and clears this phone's cookie`() = api { client ->
        client.logIn()
        val response = client.send("/api/logout-all", """{"pin":"2468","newPin":"1357"}""")
        assertEquals(HttpStatusCode.NoContent, response.status)
        assertEquals(listOf("2468" to "1357"), pin.pinChanges)
        val cookie = response.headers[HttpHeaders.SetCookie].orEmpty()
        assertTrue(cookie, cookie.startsWith("kt_session=;") && "Max-Age=0" in cookie)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/state").status)
    }

    @Test
    fun `logout all says what is wrong and keeps this phone signed in`() = api { client ->
        client.logIn()
        suspend fun change(body: String) = client.send("/api/logout-all", body)
        // 403, không phải 401: trang phải phân biệt sai PIN cũ với máy đã bị đăng xuất.
        assertEquals(HttpStatusCode.Forbidden, change("""{"pin":"0000","newPin":"1357"}""").status)
        assertEquals(HttpStatusCode.BadRequest, change("""{"pin":"2468","newPin":"12"}""").status)
        assertEquals(HttpStatusCode.BadRequest, change("{}").status)
        assertEquals(HttpStatusCode.OK, client.get("/api/state").status)
    }

    @Test
    fun `too many wrong old pins sign this phone out`() = api { client ->
        client.logIn()
        pin.signOutOnChange = true
        val response = client.send("/api/logout-all", """{"pin":"0000","newPin":"1357"}""")
        assertEquals(HttpStatusCode.TooManyRequests, response.status)
        val cookie = response.headers[HttpHeaders.SetCookie].orEmpty()
        assertTrue(cookie, cookie.startsWith("kt_session=;") && "Max-Age=0" in cookie)
    }

    @Test
    fun `posts from another origin are refused`() = api { client ->
        client.logIn()
        for (origin in listOf("http://evil.example", "http://localhost:9999", "null")) {
            for (path in listOf("/api/command", "/api/login", "/api/setup", "/api/logout", "/api/logout-all")) {
                val response = client.send(path, """{"type":"LOCK_NOW","pin":"2468"}""", origin)
                assertEquals("$origin $path", HttpStatusCode.Forbidden, response.status)
                assertEquals(null, response.headers[HttpHeaders.SetCookie])
            }
        }
        assertTrue(controller.commands.isEmpty())
        val same = client.post("/api/command") {
            header(HttpHeaders.Host, "192.168.1.20:8080")
            header(HttpHeaders.Origin, "http://192.168.1.20:8080")
            header(HttpHeaders.Cookie, "kt_session=${FakePinAuth.TOKEN}")
            setBody("""{"type":"LOCK_NOW"}""")
        }
        assertEquals(HttpStatusCode.OK, same.status)
    }

    @Test
    fun `only an address or localhost is accepted as Host`() = api { client ->
        suspend fun statusFor(host: String) =
            client.get("/api/status") { header(HttpHeaders.Host, host) }.status
        for (host in listOf("192.168.1.20:8080", "192.168.1.20", "localhost:8080", "LOCALHOST", "tv.local:8080", "TV.local", "[::1]:8080", "[fe80::1]")) {
            assertEquals(host, HttpStatusCode.OK, statusFor(host))
        }
        for (host in listOf("evil.example:8080", "evil.example", "192.168.1.20.evil.example", "localhost.evil.example", "tv.local.evil.example", "nottv.local", "")) {
            assertEquals(host, HttpStatusCode.Forbidden, statusFor(host))
        }
        // DNS rebinding: the page's own name points at the TV, so Origin and Host agree.
        val rebound = client.post("/api/login") {
            header(HttpHeaders.Host, "evil.example:8080")
            header(HttpHeaders.Origin, "http://evil.example:8080")
            setBody("""{"pin":"2468"}""")
        }
        assertEquals(HttpStatusCode.Forbidden, rebound.status)
        assertEquals(null, rebound.headers[HttpHeaders.SetCookie])
    }

    @Test
    fun `status lets no other origin read it`() = api { client ->
        val response = client.get("/api/status") { header(HttpHeaders.Origin, "http://192.168.1.20:8080") }
        assertEquals(null, response.headers[HttpHeaders.AccessControlAllowOrigin])
        assertJson("""{"pinSet":true}""", response)
    }

    @Test
    fun `oversized body is refused`() = api { client ->
        val response = client.send("/api/login", """{"pin":"${"1".repeat(10_000)}"}""")
        assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
    }

    @Test
    fun `authenticator enrollment`() = api { client ->
        client.logIn()
        assertJson(
            """{"uri":"${FakeCodeAuth().enrollmentUri()}","secret":"JBSWY3DPEHPK3PXP"}""",
            client.get("/api/totp"),
        )
    }

    @Test
    fun `the phone keeps the page and is told which version the TV serves`() = api { client ->
        client.logIn()
        val page = client.get("/")
        assertEquals("max-age=2592000", page.headers[HttpHeaders.CacheControl])
        val html = page.bodyAsText()
        val version = Regex("""name="app-version" content="([0-9a-f]{16})"""").find(html)!!.groupValues[1]
        assertEquals(html, client.get("/index.html").bodyAsText())
        // Mã bản là hash của đúng trang được phục vụ (lúc chưa ghi mã vào).
        val unstamped = html.replace("content=\"$version\"", "content=\"\"")
        val hash = MessageDigest.getInstance("SHA-256").digest(unstamped.encodeToByteArray())
        assertEquals(version, hash.take(8).joinToString("") { "%02x".format(it) })
        // Một file duy nhất: trang đang giữ không thể chạy cùng CSS hay script của bản khác.
        assertTrue("stylesheet", "<style>" in html && "href=\"style.css" !in html)
        assertTrue("script", "async function boot()" in html && "script.src" !in html)
        assertEquals("max-age=2592000", client.get("/fonts/baloo-2-latin.woff2").headers[HttpHeaders.CacheControl])
        for (file in listOf("style.css", "app.js", "icon-192.png", "manifest.webmanifest")) {
            assertEquals(file, null, client.get("/$file").headers[HttpHeaders.CacheControl])
        }
        for (path in listOf("/api/status", "/api/state")) {
            val response = client.get(path)
            assertEquals(path, version, response.headers["X-App-Version"])
            assertEquals(path, null, response.headers[HttpHeaders.CacheControl])
        }
    }

    @Test
    fun `static files are public`() = api { client ->
        assertEquals("ok", client.get("/static-probe.txt").bodyAsText().trim())
        assertEquals(HttpStatusCode.NotFound, client.get("/nothing-here").status)
    }

    @Test
    fun `the page can be added to a phone's home screen`() = api { client ->
        val page = client.get("/index.html").bodyAsText()
        for (tag in listOf("rel=\"manifest\" href=\"manifest.webmanifest\"", "rel=\"apple-touch-icon\" href=\"apple-touch-icon.png\"")) {
            assertTrue(tag, tag in page)
        }
        val manifest = client.get("/manifest.webmanifest")
        assertEquals("application/manifest+json", manifest.contentType()?.withoutParameters().toString())
        val icons = Regex(""""src": "([^"]+)"""").findAll(manifest.bodyAsText()).map { it.groupValues[1] }.toSet()
        assertTrue("no icon found in the manifest", icons.isNotEmpty())
        for (icon in icons + "apple-touch-icon.png") {
            assertEquals(icon, ContentType.Image.PNG, client.get("/$icon").contentType())
        }
    }

    @Test
    fun `every startup image for iPhone matches its screen size`() = api { client ->
        val page = client.get("/index.html").bodyAsText()
        val links = Regex(
            """apple-touch-startup-image" media="\(device-width: (\d+)px\) and \(device-height: (\d+)px\) and """ +
                """\(-webkit-device-pixel-ratio: (\d)\)[^"]*" href="([^"]+)"""",
        ).findAll(page).map { it.destructured }.toList()
        assertTrue("no startup image found", links.isNotEmpty())
        for ((width, height, ratio, href) in links) {
            val image = client.get("/$href")
            assertEquals(href, ContentType.Image.PNG, image.contentType())
            // Chiều rộng và cao nằm ở byte 16 đến 23 của file PNG. Sai cỡ thì iOS bỏ qua ảnh.
            val size = ByteBuffer.wrap(image.readRawBytes(), 16, 8)
            assertEquals(href, width.toInt() * ratio.toInt(), size.int)
            assertEquals(href, height.toInt() * ratio.toInt(), size.int)
        }
    }

    @Test
    fun `real server starts, answers and stops`() {
        val port = ServerSocket(0).use { it.localPort }
        val server = ParentServer(controller, pin, FakeCodeAuth(), port)
        fun status() = (URI("http://127.0.0.1:$port/api/status").toURL().openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection)
        repeat(2) { // tắt rồi bật lại được trên cùng cổng
            server.start()
            try {
                assertEquals("""{"pinSet":true}""", status().inputStream.reader().readText())
            } finally {
                server.stop()
            }
        }
    }
}
