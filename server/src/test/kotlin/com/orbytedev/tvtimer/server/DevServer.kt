package com.orbytedev.tvtimer.server

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.time.LocalDate

private const val PIN = "2468"
private const val SETUP_CODE = "123456"
private const val SECRET = "JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP"
private const val TOKEN = "dev-token"
private const val AUTH_CODE = "654321"
private const val STEP_SEC = 15 * 60

private class Kid(val id: String, val name: String, var weekdayMin: Int, val weekendMinStart: Int, var usedSec: Int) {
    var weekendMin = weekendMinStart
    var bonusSec = 0

    // Server giả luôn coi hôm nay là ngày thường.
    val allowedSec get() = weekdayMin * 60 + bonusSec
    val remainingSec get() = (allowedSec - usedSec).coerceAtLeast(0)

    fun json() = """{"id":"$id","name":"$name","remainingSec":$remainingSec,"limitTodayMin":$weekdayMin,""" +
        """"weekdayMin":$weekdayMin,"weekendMin":$weekendMin}"""
}

/**
 * Server giả cho trang điện thoại: trả đúng bảng API của Task 7, giữ dữ liệu trong bộ nhớ,
 * bắt đầu giống ảnh 10. Không trừ giờ theo thời gian.
 */
class DevServer(
    port: Int = 8080,
    private var pinSet: Boolean = true,
    private var clockBehind: Boolean = false,
    private val today: LocalDate = LocalDate.now(),
) : AutoCloseable {
    private var pin = PIN
    private var wrongLogins = 0
    private var tokenRevoked = false
    private var updatePhase = "IDLE"
    private var session = "WAITING_APPROVAL"
    private var viewers = listOf("CHI")
    private var approvalRequired = true
    private var bedtimeMin: Int? = null
    private val kids = listOf(
        Kid("CHI", "Coca", weekdayMin = 60, weekendMinStart = 90, usedSec = STEP_SEC),
        Kid("EM", "Sóc", weekdayMin = 30, weekendMinStart = 45, usedSec = STEP_SEC),
    )
    private val http = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0)

    val port: Int get() = http.address.port

    fun start() {
        http.createContext("/") { exchange -> exchange.use { synchronized(this) { handle(it) } } }
        http.start()
    }

    override fun close() = http.stop(0)

    private fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        if (!path.startsWith("/api/")) return serveFile(exchange, path)
        val post = exchange.requestMethod == "POST"
        val body = exchange.requestBody.readBytes().decodeToString()
        val origin = exchange.requestHeaders.getFirst("Origin")
        if (post && origin != null && origin.substringAfter("://") != exchange.requestHeaders.getFirst("Host")) {
            return exchange.reply(403)
        }
        when {
            path == "/api/status" && !post -> {
                exchange.reply(200, """{"pinSet":$pinSet}""")
            }
            path == "/api/setup" && post -> setUp(exchange, body)
            path == "/api/login" && post -> login(exchange, body)
            !loggedIn(exchange) -> exchange.reply(401)
            path == "/api/logout" && post -> signOut(exchange)
            path == "/api/logout-all" && post -> changePin(exchange, body)
            path == "/api/state" && !post -> exchange.reply(200, state())
            path == "/api/history" && !post -> exchange.reply(200, """{"days":[${longHistory()}]}""")
            path == "/api/history.csv" && !post -> exchange.reply(200, csv(), "text/csv")
            path == "/api/update" -> {
                if (post) updatePhase = "CONFIRM_ON_TV"
                exchange.reply(
                    if (post) 202 else 200,
                    """{"current":"0.1.5","latest":"0.1.7","phase":"$updatePhase","error":null}""",
                )
            }
            path == "/api/command" && post -> command(exchange, body)
            path == "/api/totp" && !post -> exchange.reply(
                200,
                """{"uri":"otpauth://totp/Kids%20TV%20Timer?secret=$SECRET&issuer=Kids%20TV%20Timer","secret":"$SECRET"}""",
            )
            else -> exchange.reply(404)
        }
    }

    private fun setUp(exchange: HttpExchange, body: String) {
        val newPin = body.field("pin").orEmpty()
        if (pinSet || body.field("code") != SETUP_CODE || !newPin.matches(Regex("\\d{4,6}"))) return exchange.reply(401)
        pinSet = true
        pin = newPin
        signIn(exchange)
    }

    private fun login(exchange: HttpExchange, body: String) {
        val code = body.field("code")
        if (code != null) {
            return if (body.field("pin") == pin && code == AUTH_CODE) signIn(exchange) else exchange.reply(401)
        }
        // Như server thật: lần sai thứ 5 vẫn trả 401, từ lần sau mới 429. Khoá tới khi chạy lại server.
        if (wrongLogins >= 5) return exchange.reply(429, """{"retryAfterSec":300}""")
        if (body.field("pin") == pin) {
            wrongLogins = 0
            return signIn(exchange)
        }
        wrongLogins++
        exchange.reply(401)
    }

    private fun signIn(exchange: HttpExchange) {
        tokenRevoked = false
        exchange.responseHeaders.add("Set-Cookie", "kt_session=$TOKEN; HttpOnly; SameSite=Strict; Path=/; Max-Age=31536000")
        exchange.reply(204)
    }

    private fun changePin(exchange: HttpExchange, body: String) {
        val newPin = body.field("newPin").orEmpty()
        if (body.field("pin") != pin) return exchange.reply(403)
        if (newPin == pin || !newPin.matches(Regex("\\d{4,6}"))) return exchange.reply(400)
        pin = newPin
        tokenRevoked = true
        signOut(exchange)
    }

    // Server giả chỉ có một token, nên đăng xuất một máy chỉ là xoá cookie của máy đó.
    private fun signOut(exchange: HttpExchange) {
        exchange.responseHeaders.add("Set-Cookie", "kt_session=; Path=/; Max-Age=0")
        exchange.reply(204)
    }

    private fun loggedIn(exchange: HttpExchange) = !tokenRevoked &&
        exchange.requestHeaders.getFirst("Cookie").orEmpty().split(';').any { it.trim() == "kt_session=$TOKEN" }

    private fun state(): String {
        val names = viewers.joinToString(",") { "\"$it\"" }
        return """{"session":"$session","viewers":[$names],"approvalRequired":$approvalRequired,""" +
            """"bedtimeMin":$bedtimeMin,"bedtimeSkipped":false,""" +
            """"clockBehind":$clockBehind,"kids":[${kids.joinToString(",") { it.json() }}],""" +
            """"history":[${history()}]}"""
    }

    /** Sáu ngày mẫu trước hôm nay, rồi hôm nay theo số đang giữ. Ngày thứ tư TV không bật. */
    private fun history(): String {
        val past = listOf(60 to 30, 45 to 30, 90 to 45, null, 30 to 15, 55 to 0)
        val days = past.mapIndexedNotNull { i, minutes ->
            val date = today.minusDays(past.size - i.toLong())
            val weekend = date.dayOfWeek.value >= 6
            minutes?.let { (chi, em) -> day(date, chi * 60, em * 60, if (weekend) 5400 else 3600, if (weekend) 2700 else 1800) }
        }
        val now = day(today, kids[0].usedSec, kids[1].usedSec, kids[0].allowedSec, kids[1].allowedSec)
        return (days + now).joinToString(",")
    }

    /** Hơn ba tháng ngày mẫu, rồi đúng tuần của [history]. */
    private fun longHistory(): String {
        val older = (100 downTo 7).map { i ->
            val date = today.minusDays(i.toLong())
            val weekend = date.dayOfWeek.value >= 6
            val chi = if (weekend) 5400 else 3600
            val em = chi / 2
            // Số giả nhưng lần nào chạy cũng như nhau; vài ngày được thêm 15 phút.
            val bonus = if (i % 9 == 0) 900 else 0
            val json = day(date, chi * (40 + i * 37 % 61) / 100, em * (i * 53 % 101) / 100, chi + bonus, em)
            json.dropLast(1) + ""","bonusSec":{"CHI":$bonus,"EM":0}}"""
        }
        return (older + history()).joinToString(",")
    }

    private fun csv() = "Ngày,Bé,Đã xem (phút)\r\n$today,Coca,${kids[0].usedSec / 60}\r\n"

    private fun day(date: LocalDate, chiSec: Int, emSec: Int, chiAllowed: Int, emAllowed: Int) =
        """{"day":"$date","usedSec":{"CHI":$chiSec,"EM":$emSec},"allowedSec":{"CHI":$chiAllowed,"EM":$emAllowed}}"""

    private fun command(exchange: HttpExchange, body: String) {
        fun kid(key: String) = kids.firstOrNull { it.id == body.field(key) }
        fun number(key: String) = body.field(key)?.toIntOrNull()
        var rejected: String? = null
        fun allowedWhen(allowed: Boolean, change: () -> Unit) {
            if (allowed) change() else rejected = "NOT_ALLOWED_NOW"
        }

        when (body.field("type")) {
            "SWITCH_VIEWER" -> {
                val kid = kid("child") ?: return exchange.reply(400)
                if (session != "LOCKED") session = if (kid.remainingSec > 0) "WATCHING" else "TIME_UP"
                viewers = listOf(kid.id)
            }
            "APPROVE" -> allowedWhen(session == "WAITING_APPROVAL") { session = "WATCHING" }
            "DENY" -> allowedWhen(session == "WAITING_APPROVAL") { enter("CHOOSING") }
            "LOCK_NOW" -> session = "LOCKED" // giữ người đang xem, như server thật
            "SET_BEDTIME" -> bedtimeMin = if (body.field("on") == "true") number("bedtimeMin") else null
            "UNLOCK" -> allowedWhen(session == "LOCKED") { enter("CHOOSING") }
            "ENTER_PARENT_MODE" -> enter("PARENT_MODE")
            "EXIT_PARENT_MODE" -> allowedWhen(session == "PARENT_MODE") { enter("CHOOSING") }
            "SET_APPROVAL_REQUIRED" -> approvalRequired = body.field("on") == "true"
            "RESET_DAY" -> allowedWhen(clockBehind) {
                clockBehind = false
                kids.forEach { it.usedSec = 0; it.bonusSec = 0 }
            }
            "ADJUST_TIME" -> {
                val kid = kid("child")
                val delta = number("deltaMin")
                if (kid == null || delta == null || delta !in -240..240) return exchange.reply(400)
                val wanted = (kid.remainingSec + delta * 60).coerceAtLeast(0)
                kid.bonusSec = wanted + kid.usedSec - kid.weekdayMin * 60
            }
            "RESTORE_TIME" -> {
                val kid = kid("child") ?: return exchange.reply(400)
                kid.bonusSec += number("seconds") ?: return exchange.reply(400)
            }
            "SET_LIMIT" -> {
                val kid = kid("child")
                val weekday = number("weekdayMin")
                val weekend = number("weekendMin")
                if (kid == null || weekday == null || weekend == null || weekday !in 0..1440 || weekend !in 0..1440) {
                    return exchange.reply(400)
                }
                kid.weekdayMin = weekday
                kid.weekendMin = weekend
            }
            "TRANSFER_USED" -> {
                val from = kid("from")
                val to = kid("to")
                val seconds = (number("minutes") ?: 0) * 60
                if (from == null || to == null) return exchange.reply(400)
                rejected = when {
                    from == to || seconds <= 0 -> "NOT_ALLOWED_NOW"
                    from.usedSec < seconds -> "NOT_ENOUGH_USED"
                    to.remainingSec < seconds -> "RECEIVER_NOT_ENOUGH"
                    else -> null
                }
                if (rejected == null) {
                    from.usedSec -= seconds
                    to.usedSec += seconds
                }
            }
            else -> return exchange.reply(400)
        }
        if (rejected != null) exchange.reply(409, """{"reason":"$rejected"}""") else exchange.reply(200, state())
    }

    private fun enter(next: String) {
        session = next
        viewers = emptyList()
    }

    private fun serveFile(exchange: HttpExchange, path: String) {
        val name = if (path == "/") "index.html" else path.removePrefix("/")
        val bytes = name.takeUnless { ".." in it }?.let { javaClass.getResourceAsStream("/web/$it") }?.readBytes()
            ?: return exchange.reply(404)
        val type = when (name.substringAfterLast('.')) {
            "html" -> "text/html; charset=utf-8"
            "js" -> "text/javascript; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "woff2" -> "font/woff2"
            "png" -> "image/png"
            "webmanifest" -> "application/manifest+json"
            else -> "text/plain; charset=utf-8"
        }
        exchange.responseHeaders.add("Content-Type", type)
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.write(bytes)
    }
}

/** Đọc một trường trong JSON phẳng của CommandDto. Đủ cho server giả, không dùng ở chỗ khác. */
private fun String.field(key: String): String? =
    Regex("\"$key\"\\s*:\\s*(?:\"([^\"]*)\"|(-?\\w+))").find(this)?.let { it.groups[1]?.value ?: it.groups[2]?.value }

private fun HttpExchange.reply(status: Int, json: String? = null, type: String = "application/json") {
    val bytes = json?.encodeToByteArray()
    if (bytes != null) responseHeaders.add("Content-Type", "$type; charset=utf-8")
    sendResponseHeaders(status, bytes?.size?.toLong() ?: -1)
    if (bytes != null) responseBody.write(bytes)
}

fun main(args: Array<String>) {
    val server = DevServer(pinSet = "setup" !in args, clockBehind = "clockBehind" in args)
    server.start()
    println("http://localhost:${server.port}  (PIN $PIN, mã cài đặt $SETUP_CODE, mã xác thực $AUTH_CODE). Ctrl+C để dừng.")
    Thread.currentThread().join()
}
