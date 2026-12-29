package com.orbytedev.tvtimer.server

import com.orbytedev.tvtimer.core.AppUpdater
import com.orbytedev.tvtimer.core.CodeAuth
import com.orbytedev.tvtimer.core.PinAuth
import com.orbytedev.tvtimer.core.TimerController
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer

/** The web server for the parents' phones, reachable on the home network. [start] and [stop] may be repeated. */
class ParentServer(
    private val controller: TimerController,
    private val pin: PinAuth,
    private val code: CodeAuth,
    private val port: Int = 8080,
    private val updater: AppUpdater? = null,
    private val localName: () -> String? = { null },
) {
    private var server: EmbeddedServer<*, *>? = null

    @Synchronized
    fun start() {
        if (server != null) return
        server = embeddedServer(CIO, port = port, host = "0.0.0.0") { parentApi(controller, pin, code, updater, localName) }
            .start(wait = false)
    }

    @Synchronized
    fun stop() {
        server?.stop(gracePeriodMillis = 500, timeoutMillis = 2_000)
        server = null
    }
}
