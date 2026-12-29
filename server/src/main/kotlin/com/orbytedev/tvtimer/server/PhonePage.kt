package com.orbytedev.tvtimer.server

import java.security.MessageDigest

// Đoạn nạp app.js trong index.html, gồm cả hàm load. Trang TV phục vụ thì nhúng thẳng app.js thay cho đoạn này.
private val LOADER = Regex("""\(function load\(\) \{.*?\}\)\(\);\n</script>""", RegexOption.DOT_MATCHES_ALL)

/**
 * index.html with its CSS and script written into it, and the version of the three. The phone keeps the page so
 * that opening it does not wait for the TV. One file means a kept page can never run beside a newer script or
 * stylesheet. The version, a hash of the page as served, tells that page that the TV now serves another one.
 */
internal class PhonePage {
    val version: String
    val html: String

    init {
        val index = read("index.html").decodeToString()
        val css = read("style.css").decodeToString()
        val js = read("app.js").decodeToString()
        check("</style" !in css && "</script" !in js) { "style.css and app.js must not close their own tag" }
        val styled = index.replaceOnce("""<link rel="stylesheet" href="style.css">""", "<style>\n$css</style>")
        check(LOADER.findAll(styled).count() == 1) { "index.html must load app.js once" }
        val page = LOADER.replace(styled) { "</script>\n<script>\n$js</script>" }
        // Hash trang đã ghép, trước khi ghi mã vào: đổi cách ghép thì mã cũng đổi.
        version = MessageDigest.getInstance("SHA-256")
            .digest(page.encodeToByteArray())
            .take(8)
            .joinToString("") { "%02x".format(it) }
        html = page.replaceOnce("""<meta name="app-version" content="">""", """<meta name="app-version" content="$version">""")
    }

    private fun read(name: String): ByteArray =
        checkNotNull(PhonePage::class.java.getResourceAsStream("/web/$name")) { "missing web/$name" }
            .use { it.readBytes() }

    private fun String.replaceOnce(old: String, new: String): String {
        check(split(old).size == 2) { "index.html must contain $old once" }
        return replace(old, new)
    }
}
