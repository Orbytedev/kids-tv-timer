package com.orbytedev.tvtimer.app.update

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 30_000

/** Màn cập nhật che TV suốt lúc tải, nên mạng nhỏ giọt thì bỏ sau chừng này. */
private const val DOWNLOAD_LIMIT_MS = 5 * 60_000L

/** Bản mà CI phát hành lên GitHub Releases: thẻ `build-<versionCode>`, gồm `app.apk` và `version.json`. */
class GitHubReleases(
    private val base: String = "https://github.com/Orbytedev/kids-tv-timer/releases",
    private val downloadLimitMs: Long = DOWNLOAD_LIMIT_MS,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 },
) : ReleaseSource {
    override fun latest(): Release {
        val text = get("$base/latest/download/version.json") { input, _ -> input.readBytes().decodeToString() }
        val file = Json.parseToJsonElement(text).jsonObject
        return Release(
            file.getValue("versionCode").jsonPrimitive.int,
            file.getValue("versionName").jsonPrimitive.content,
        )
    }

    override fun download(release: Release, into: File, onPercent: (Int) -> Unit) =
        get("$base/download/build-${release.versionCode}/app.apk") { input, size ->
            into.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var copied = 0L
                var told = 0
                val deadline = clockMs() + downloadLimitMs
                while (true) {
                    if (clockMs() > deadline) throw IOException("Tải lâu quá")
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    copied += read
                    val percent = if (size > 0) (copied * 100 / size).toInt() else 0
                    if (percent > told) {
                        told = percent
                        onPercent(percent)
                    }
                }
            }
        }

    /** [read] nhận thêm cỡ file, -1 nếu máy chủ không nói. */
    private fun <T> get(url: String, read: (InputStream, Long) -> T): T {
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.useCaches = false
        try {
            if (connection.responseCode != 200) throw IOException("$url trả ${connection.responseCode}")
            return connection.inputStream.use { read(it, connection.contentLengthLong) }
        } finally {
            connection.disconnect()
        }
    }
}
