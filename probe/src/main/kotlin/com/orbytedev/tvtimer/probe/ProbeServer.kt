package com.orbytedev.tvtimer.probe

import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Máy chủ HTTP tối giản cổng 8080, đủ cho vài lệnh thử. */
class ProbeServer(
    private val show: () -> Unit,
    private val homeShow: () -> Unit,
    private val hide: () -> Unit,
    private val log: ProbeLog,
) {
    @Volatile private var socket: ServerSocket? = null
    @Volatile private var stopped = false

    fun start() {
        thread(name = "probe-server") {
            try {
                val server = ServerSocket(8080)
                socket = server
                log.add("server listening on 8080")
                while (!stopped) {
                    val client = server.accept()
                    thread { runCatching { handle(client) }.onFailure { log.add("request failed: $it") } }
                }
            } catch (e: Exception) {
                if (!stopped) log.add("server failed: $e")
            }
        }
    }

    fun stop() {
        stopped = true
        socket?.close()
    }

    private fun handle(client: Socket) = client.use {
        it.soTimeout = 5000
        val reader = it.getInputStream().bufferedReader()
        val parts = reader.readLine()?.split(" ") ?: return@use
        while (!reader.readLine().isNullOrEmpty()) Unit
        if (parts.size < 2) return@use
        val (method, path) = parts
        var type = "text/html"
        var status = "200 OK"
        val body = when {
            method == "GET" && path == "/" -> page("")
            method == "GET" && path == "/log" -> log.read().also { type = "text/plain" }
            method == "POST" && path == "/show" -> page("Đã bật lớp phủ.").also { show() }
            method == "POST" && path == "/home-show" -> page("Đã về Home và bật lớp phủ.").also { homeShow() }
            method == "POST" && path == "/hide" -> page("Đã gỡ lớp phủ.").also { hide() }
            else -> "Không có trang này.".also { status = "404 Not Found"; type = "text/plain" }
        }
        val bytes = body.toByteArray()
        it.getOutputStream().apply {
            write(
                ("HTTP/1.1 $status\r\nContent-Type: $type; charset=utf-8\r\n" +
                    "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray()
            )
            write(bytes)
            flush()
        }
    }

    private fun page(message: String): String {
        val now = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val buttons = listOf("/show" to "Phủ màn hình", "/home-show" to "Về Home rồi phủ", "/hide" to "Gỡ lớp phủ")
            .joinToString("") { (path, label) -> "<form method=post action=$path><button>$label</button></form>" }
        return "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'>" +
            "<style>body{font:18px sans-serif;padding:16px}button{font-size:20px;width:100%;padding:16px;margin:6px 0}</style>" +
            "<h1>TV Probe</h1><p>Giờ trên TV: $now</p><p>$message</p>$buttons<p><a href=/log>Xem nhật ký</a></p>"
    }
}
