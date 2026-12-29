package com.orbytedev.tvtimer.server

import com.orbytedev.tvtimer.core.CodeAuth
import com.orbytedev.tvtimer.core.CodeResult
import com.orbytedev.tvtimer.core.LoginResult
import com.orbytedev.tvtimer.core.PinAuth
import com.orbytedev.tvtimer.core.PinChange
import java.net.ServerSocket
import org.junit.Assert.assertThrows
import org.junit.Test

class ParentServerTest {
    private val pin = object : PinAuth {
        override fun isPinSet() = false
        override fun setupCode() = null
        override fun setUp(code: String, pin: String, client: String) = LoginResult.Wrong
        override fun login(pin: String, client: String) = LoginResult.Wrong
        override fun loginWithCode(pin: String, code: String, client: String) = LoginResult.Wrong
        override fun revokeToken(token: String) = Unit
        override fun changePin(token: String, oldPin: String, newPin: String, client: String) = PinChange.Wrong
        override fun isValidToken(token: String) = false
    }
    private val code = object : CodeAuth {
        override fun verify(code: String) = CodeResult.WRONG
        override fun enrollmentUri() = ""
    }

    /** The app retries, so a busy port must be reported to the caller rather than crash a background thread. */
    @Test
    fun aBusyPortFailsStartAndCanBeRetried() {
        val busy = ServerSocket(0)
        val server = ParentServer(FakeController(), pin, code, busy.localPort)
        assertThrows(Exception::class.java) { server.start() }
        busy.close()
        server.start()
        server.stop()
    }
}
