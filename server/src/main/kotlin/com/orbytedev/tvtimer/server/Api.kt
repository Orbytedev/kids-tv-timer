package com.orbytedev.tvtimer.server

import com.orbytedev.tvtimer.core.AppUpdater
import com.orbytedev.tvtimer.core.CodeAuth
import com.orbytedev.tvtimer.core.CommandResult
import com.orbytedev.tvtimer.core.LoginResult
import com.orbytedev.tvtimer.core.PinAuth
import com.orbytedev.tvtimer.core.PinChange
import com.orbytedev.tvtimer.core.TimerController
import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.CookieEncoding
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.withCharset
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.http.content.staticResources
import io.ktor.server.request.httpMethod
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val COOKIE = "kt_session"
private const val COOKIE_MAX_AGE_SEC = 365L * 24 * 60 * 60
private const val MAX_BODY_BYTES = 4 * 1024
private const val VERSION_HEADER = "X-App-Version"

// Trang và phông chữ được giữ trên điện thoại để mở lên không phải chờ TV. Có hạn để một trang hỏng
// không kẹt mãi. File khác không đặt hạn, để TV cập nhật là điện thoại lấy bản mới.
private const val PAGE_MAX_AGE_SEC = 30 * 24 * 60 * 60

private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")
private val BRACKETED_IPV6 = Regex("""\[[0-9a-fA-F:.]+(%[\w.]+)?]""")
private val PORT = Regex(""":\d*$""")

/**
 * Keeps pages from elsewhere away from the API. A browser sends Origin with every cross-site POST. A page whose
 * own domain name was repointed at the TV (DNS rebinding) passes that check, so names are refused as well: the
 * phone reaches the TV by its address or by [TV_HOSTNAME], which no public DNS server can point anywhere.
 */
private val SameSiteOnly = createApplicationPlugin("SameSiteOnly") {
    onCall { call ->
        val host = call.request.headers[HttpHeaders.Host]
        if (host != null && !isAddress(host)) return@onCall call.respond(HttpStatusCode.Forbidden)
        if (call.request.httpMethod != HttpMethod.Post) return@onCall
        val origin = call.request.headers[HttpHeaders.Origin] ?: return@onCall
        if (!origin.substringAfter("://").equals(host, ignoreCase = true)) call.respond(HttpStatusCode.Forbidden)
    }
}

private fun isAddress(host: String): Boolean {
    val name = host.replace(PORT, "")
    return name.equals("localhost", ignoreCase = true) || name.equals(TV_HOSTNAME, ignoreCase = true) || IPV4.matches(name) || BRACKETED_IPV6.matches(name)
}

/** The phone page and its API. The page itself is in the `web` resource directory. */
fun Application.parentApi(
    controller: TimerController,
    pin: PinAuth,
    code: CodeAuth,
    updater: AppUpdater? = null,
) {
    install(SameSiteOnly)
    val page = PhonePage()
    // The phone page reloads itself when this differs from its own: opened from the home screen it has no reload button.
    fun ApplicationCall.sayVersion() = response.headers.append(VERSION_HEADER, page.version)
    routing {
        for (path in listOf("/", "/index.html")) {
            get(path) {
                call.response.headers.append(HttpHeaders.CacheControl, "max-age=$PAGE_MAX_AGE_SEC")
                call.respondText(page.html, ContentType.Text.Html)
            }
        }
        get("/api/status") {
            call.sayVersion()
            call.respondJson(StatusDto(withContext(Dispatchers.IO) { pin.isPinSet() }))
        }
        post("/api/setup") {
            val body = receiveJson<SetupDto>() ?: return@post
            val client = call.clientAddress
            call.respondLogin(withContext(Dispatchers.IO) { pin.setUp(body.code, body.pin, client) })
        }
        post("/api/login") {
            val body = receiveJson<LoginDto>() ?: return@post
            val client = call.clientAddress
            val result = withContext(Dispatchers.IO) {
                if (body.code == null) pin.login(body.pin, client) else pin.loginWithCode(body.pin, body.code, client)
            }
            call.respondLogin(result)
        }
        post("/api/logout") {
            if (!authorized(pin)) return@post
            val token = call.sessionToken ?: return@post
            withContext(Dispatchers.IO) { pin.revokeToken(token) }
            call.clearSession()
        }
        post("/api/logout-all") {
            if (!authorized(pin)) return@post
            val body = receiveJson<ChangePinDto>() ?: return@post
            val token = call.sessionToken ?: return@post
            val client = call.clientAddress
            when (withContext(Dispatchers.IO) { pin.changePin(token, body.pin, body.newPin, client) }) {
                PinChange.Ok -> call.clearSession()
                // Không dùng 401: trang hiểu 401 là máy này đã bị đăng xuất.
                PinChange.Wrong -> call.respond(HttpStatusCode.Forbidden)
                PinChange.Invalid -> call.respond(HttpStatusCode.BadRequest)
                PinChange.SignedOut -> call.clearSession(HttpStatusCode.TooManyRequests)
            }
        }
        get("/api/state") {
            call.sayVersion()
            if (!authorized(pin)) return@get
            call.respondJson(controller.state.value.toDto())
        }
        get("/api/history") {
            if (!authorized(pin)) return@get
            call.response.headers.append(HttpHeaders.CacheControl, "no-store")
            call.respondJson(controller.state.value.toHistoryDto())
        }
        get("/api/history.csv") {
            if (!authorized(pin)) return@get
            val state = controller.state.value
            call.response.headers.append(HttpHeaders.CacheControl, "no-store")
            call.response.headers.append(
                HttpHeaders.ContentDisposition,
                "attachment; filename=\"lich-su-xem-${state.budget.day}.csv\"",
            )
            call.respondText(state.toCsv(), ContentType.Text.CSV.withCharset(Charsets.UTF_8))
        }
        post("/api/command") {
            if (!authorized(pin)) return@post
            val dto = receiveJson<CommandDto>() ?: return@post
            val command = dto.toCommand() ?: return@post call.respond(HttpStatusCode.BadRequest)
            when (val result = controller.dispatch(command)) {
                CommandResult.Ok -> call.respondJson(controller.state.value.toDto())
                is CommandResult.Rejected ->
                    call.respondJson(RejectedDto(result.reason.name), HttpStatusCode.Conflict)
            }
        }
        get("/api/totp") {
            if (!authorized(pin)) return@get
            val uri = withContext(Dispatchers.IO) { code.enrollmentUri() }
            call.respondJson(TotpDto(uri, secret = uri.substringAfter("secret=").substringBefore('&')))
        }
        if (updater != null) {
            get("/api/update") {
                if (!authorized(pin)) return@get
                updater.refresh()
                call.respondJson(updater.status.value.toDto())
            }
            post("/api/update") {
                if (!authorized(pin)) return@post
                updater.install()
                call.respondJson(updater.status.value.toDto(), HttpStatusCode.Accepted)
            }
        }
        staticResources("/", "web") {
            cacheControl { file ->
                if (file.path.endsWith(".woff2")) listOf(CacheControl.MaxAge(PAGE_MAX_AGE_SEC)) else emptyList()
            }
        }
    }
}

/** The address of the connection itself: a header such as X-Forwarded-For is whatever the caller wrote. */
private val ApplicationCall.clientAddress: String get() = request.local.remoteAddress

private val ApplicationCall.sessionToken: String? get() = request.cookies[COOKIE, CookieEncoding.RAW]

private suspend fun ApplicationCall.clearSession(status: HttpStatusCode = HttpStatusCode.NoContent) {
    response.cookies.append(name = COOKIE, value = "", maxAge = 0L, path = "/")
    respond(status)
}

/** Answers 401 and returns false without a valid session cookie. */
private suspend fun RoutingContext.authorized(pin: PinAuth): Boolean {
    val token = call.sessionToken
    val valid = token != null && withContext(Dispatchers.IO) { pin.isValidToken(token) }
    if (!valid) call.respond(HttpStatusCode.Unauthorized)
    return valid
}

/** Answers 400 or 413 and returns null when the body is not a [T] of reasonable size. */
private suspend inline fun <reified T : Any> RoutingContext.receiveJson(): T? {
    // Read with a ceiling: anyone on the Wi-Fi can post here, and the app runs on a TV with little memory.
    val bytes = call.receiveChannel().readRemaining(MAX_BODY_BYTES + 1L).readByteArray()
    if (bytes.size > MAX_BODY_BYTES) {
        call.respond(HttpStatusCode.PayloadTooLarge)
        return null
    }
    return try {
        Json.decodeFromString<T>(bytes.decodeToString())
    } catch (_: SerializationException) {
        call.respond(HttpStatusCode.BadRequest)
        null
    }
}

private suspend inline fun <reified T> ApplicationCall.respondJson(
    value: T,
    status: HttpStatusCode = HttpStatusCode.OK,
) = respondText(Json.encodeToString(value), ContentType.Application.Json, status)

private suspend fun ApplicationCall.respondLogin(result: LoginResult) = when (result) {
    is LoginResult.Ok -> {
        // Not Secure: the TV serves plain HTTP on the home network.
        response.cookies.append(
            name = COOKIE,
            value = result.token,
            encoding = CookieEncoding.RAW,
            maxAge = COOKIE_MAX_AGE_SEC,
            path = "/",
            httpOnly = true,
            extensions = mapOf("SameSite" to "Strict"),
        )
        respond(HttpStatusCode.NoContent)
    }
    LoginResult.Wrong -> respond(HttpStatusCode.Unauthorized)
    is LoginResult.LockedOut -> respondJson(RetryDto(result.seconds), HttpStatusCode.TooManyRequests)
}
