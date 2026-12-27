package com.orbytedev.tvtimer.core

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

interface TimerController {
    val state: StateFlow<TimerState>
    val warnings: SharedFlow<Int> // 5 hoặc 1 (phút)
    suspend fun dispatch(command: Command): CommandResult
}

@Serializable
data class PersistedState(val settings: Settings, val budget: Budget, val locked: Boolean)

interface StateStore {
    fun load(): PersistedState?
    fun save(state: PersistedState)
}

@Serializable
data class AuthData(
    val pinHash: String? = null,
    val pinSalt: String? = null,
    val tokenHashes: List<String> = emptyList(),
    val totpSecretBase32: String,
    val lastTotpStep: Long = -1,
)

interface AuthStore {
    fun load(): AuthData?
    fun save(data: AuthData)
}

sealed interface LoginResult {
    data class Ok(val token: String) : LoginResult
    data object Wrong : LoginResult
    data class LockedOut(val seconds: Long) : LoginResult
}

interface PinAuth {
    fun isPinSet(): Boolean
    fun setupCode(): String? // null khi đã có PIN
    fun setUp(code: String, pin: String): LoginResult
    fun login(pin: String): LoginResult
    fun isValidToken(token: String): Boolean
}

enum class CodeResult { OK, WRONG, REUSED, LOCKED_OUT }

interface CodeAuth {
    fun verify(code: String): CodeResult
    fun enrollmentUri(): String
}
