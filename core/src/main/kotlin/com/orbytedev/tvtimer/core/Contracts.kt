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
data class PersistedState(
    val settings: Settings,
    val budget: Budget,
    val locked: Boolean,
    val history: List<DayUsage> = emptyList(),
    val bedtimeSkipped: String? = null,
)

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

sealed interface PinChange {
    data object Ok : PinChange
    data object Wrong : PinChange // sai PIN cũ
    data object Invalid : PinChange // PIN mới không đúng dạng, hoặc trùng PIN cũ
    data object SignedOut : PinChange // sai PIN cũ quá nhiều lần: phiên này bị thu hồi
}

interface PinAuth {
    fun isPinSet(): Boolean
    fun setupCode(): String? // null khi đã có PIN
    // client là địa chỉ máy đang gọi: số lần sai được đếm riêng cho từng máy.
    fun setUp(code: String, pin: String, client: String): LoginResult
    fun login(pin: String, client: String): LoginResult

    /** Lối vào khi [login] bị khoá: PIN kèm mã trong ứng dụng xác thực. */
    fun loginWithCode(pin: String, code: String, client: String): LoginResult
    fun isValidToken(token: String): Boolean
    /** Đăng xuất một máy. */
    fun revokeToken(token: String)

    /** Đổi PIN và đăng xuất mọi máy trong một lần ghi. Chỉ gọi cho máy đã đăng nhập. */
    fun changePin(token: String, oldPin: String, newPin: String, client: String): PinChange
}

enum class CodeResult { OK, WRONG, REUSED, LOCKED_OUT }

interface CodeAuth {
    fun verify(code: String): CodeResult
    fun enrollmentUri(): String
}
