package com.orbytedev.tvtimer.app

import com.orbytedev.tvtimer.app.EmulatorDevice.await
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

const val PIN = "2468"

/** "Điện thoại của bố mẹ": các lời gọi HTTP thật tới web server của app. */
class Phone {
    private var cookie: String? = null

    /** [setupCode] khác null nghĩa là TV chưa có PIN, nên đặt [PIN]; không thì đăng nhập. */
    fun signIn(setupCode: String?) {
        await("the web server") { runCatching { request("GET", "/api/status") }.isSuccess }
        if (setupCode != null) {
            post("/api/setup", JSONObject().put("code", setupCode).put("pin", PIN))
        } else {
            post("/api/login", JSONObject().put("pin", PIN))
        }
        check(cookie != null) { "The phone did not get a session cookie" }
    }

    fun command(type: String, vararg fields: Pair<String, Any>) {
        val body = JSONObject().put("type", type)
        fields.forEach { (name, value) -> body.put(name, value) }
        post("/api/command", body)
    }

    fun get(path: String): String {
        val (status, text) = request("GET", path)
        check(status in 200..299) { "$path: $status $text" }
        return text
    }

    private fun post(path: String, body: JSONObject) {
        val (status, text) = request("POST", path, body.toString())
        check(status in 200..299) { "$path $body: $status $text" }
    }

    private fun request(method: String, path: String, body: String? = null): Pair<Int, String> {
        val connection = URL("http://127.0.0.1:8080$path").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            cookie?.let { connection.setRequestProperty("Cookie", it) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = connection.responseCode
            connection.getHeaderField("Set-Cookie")?.let { cookie = it.substringBefore(';') }
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            return status to (stream?.use { it.readBytes().decodeToString() } ?: "")
        } finally {
            connection.disconnect()
        }
    }

    /** Mã 6 số hiện tại, như ứng dụng xác thực trên điện thoại (RFC 6238). */
    fun totp(): String {
        val secret = JSONObject(get("/api/totp")).getString("secret")
        var buffer = 0
        var bits = 0
        val key = ArrayList<Byte>()
        for (char in secret) {
            buffer = (buffer shl 5) or "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(char)
            bits += 5
            if (bits >= 8) {
                bits -= 8
                key.add((buffer shr bits).toByte())
            }
        }
        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(key.toByteArray(), "HmacSHA1")) }
        val hash = mac.doFinal(ByteBuffer.allocate(8).putLong(System.currentTimeMillis() / 30_000).array())
        val value = ByteBuffer.wrap(hash, hash.last().toInt() and 0x0F, 4).int and Int.MAX_VALUE
        return "%06d".format(value % 1_000_000)
    }
}
