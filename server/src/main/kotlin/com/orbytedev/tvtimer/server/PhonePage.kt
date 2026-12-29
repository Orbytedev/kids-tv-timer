package com.orbytedev.tvtimer.server

import java.security.MessageDigest

/**
 * index.html with the version of the page written into it. The phone keeps the page so that opening it does not wait
 * for the TV; the version tells a kept page that the TV now serves another one. It is a hash of what makes up the
 * page, so it changes exactly when the page does.
 */
internal class PhonePage {
    val version: String
    val html: String

    init {
        val index = read("index.html")
        val style = read("style.css")
        val script = read("app.js")
        version = MessageDigest.getInstance("SHA-256")
            .digest(index + style + script)
            .take(8)
            .joinToString("") { "%02x".format(it) }
        html = index.decodeToString()
            .replaceOnce("""<meta name="app-version" content="">""", """<meta name="app-version" content="$version">""")
            .replaceOnce("""href="style.css"""", """href="style.css?v=$version"""")
            .replaceOnce("'app.js'", "'app.js?v=$version'")
    }

    private fun read(name: String): ByteArray =
        checkNotNull(PhonePage::class.java.getResourceAsStream("/web/$name")) { "missing web/$name" }
            .use { it.readBytes() }

    private fun String.replaceOnce(old: String, new: String): String {
        check(split(old).size == 2) { "index.html must contain $old once" }
        return replace(old, new)
    }
}
