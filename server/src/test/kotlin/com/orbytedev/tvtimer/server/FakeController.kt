package com.orbytedev.tvtimer.server

import com.orbytedev.tvtimer.core.Budget
import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.core.CodeAuth
import com.orbytedev.tvtimer.core.CodeResult
import com.orbytedev.tvtimer.core.Command
import com.orbytedev.tvtimer.core.CommandResult
import com.orbytedev.tvtimer.core.LoginResult
import com.orbytedev.tvtimer.core.PinAuth
import com.orbytedev.tvtimer.core.Session
import com.orbytedev.tvtimer.core.TimerController
import com.orbytedev.tvtimer.core.TimerState
import com.orbytedev.tvtimer.core.defaultSettings
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** Thứ Sáu, Coca đã xem 15 phút và đang xem. */
fun watchingState() = TimerState(
    settings = defaultSettings(),
    budget = Budget("2027-01-01", usedSec = mapOf(ChildId.CHI to 900L), bonusSec = emptyMap()),
    session = Session.Watching(setOf(ChildId.CHI)),
)

class FakeController(initial: TimerState = watchingState()) : TimerController {
    override val state = MutableStateFlow(initial)
    override val warnings = MutableSharedFlow<Int>()
    val commands = mutableListOf<Command>()
    var result: CommandResult = CommandResult.Ok

    override suspend fun dispatch(command: Command): CommandResult {
        commands += command
        return result
    }
}

class FakePinAuth(var pinSet: Boolean = true) : PinAuth {
    var lockedSec: Long? = null

    override fun isPinSet() = pinSet
    override fun setupCode() = if (pinSet) null else "123456"

    override fun setUp(code: String, pin: String): LoginResult = attempt(!pinSet && code == "123456" && pin == "2468")
        .also { if (it is LoginResult.Ok) pinSet = true }

    override fun login(pin: String): LoginResult = attempt(pinSet && pin == "2468")

    override fun isValidToken(token: String) = token == TOKEN

    private fun attempt(correct: Boolean): LoginResult =
        lockedSec?.let { LoginResult.LockedOut(it) } ?: if (correct) LoginResult.Ok(TOKEN) else LoginResult.Wrong

    companion object {
        const val TOKEN = "token-Abc_123"
    }
}

class FakeCodeAuth : CodeAuth {
    override fun verify(code: String) = CodeResult.WRONG
    override fun enrollmentUri() = "otpauth://totp/Kids%20TV%20Timer?secret=JBSWY3DPEHPK3PXP&issuer=Kids%20TV%20Timer"
}
