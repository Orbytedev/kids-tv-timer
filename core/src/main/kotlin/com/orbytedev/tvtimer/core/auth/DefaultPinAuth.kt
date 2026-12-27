package com.orbytedev.tvtimer.core.auth

import com.orbytedev.tvtimer.core.AuthData
import com.orbytedev.tvtimer.core.AuthStore
import com.orbytedev.tvtimer.core.LoginResult
import com.orbytedev.tvtimer.core.PinAuth
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private const val PIN_LOCK_SEC = 300L
private const val PIN_MAX_LOCK_SEC = 3600L
private const val MAX_TOKENS = 10
private const val SALT_BYTES = 16
private const val TOKEN_BYTES = 32
private const val PBKDF2_ROUNDS = 100_000
private const val HASH_BITS = 256

/**
 * PIN và token của điện thoại. Mã cài đặt và số lần nhập sai chỉ nhớ trong bộ nhớ.
 * Dùng chung một [AuthStore] với [TotpCodeAuth]: cả hai khoá trên đối tượng đó để không ghi đè nhau.
 */
class DefaultPinAuth(
    private val store: AuthStore,
    private val random: SecureRandom,
    monotonicSec: () -> Long,
) : PinAuth {
    private val limiter = AttemptLimiter(PIN_LOCK_SEC, PIN_MAX_LOCK_SEC, monotonicSec)
    private val newSetupCode by lazy { "%06d".format(java.util.Locale.ROOT, random.nextInt(1_000_000)) }

    override fun isPinSet(): Boolean = synchronized(store) { store.load()?.pinHash != null }

    override fun setupCode(): String? = synchronized(store) { if (isPinSet()) null else newSetupCode }

    override fun setUp(code: String, pin: String): LoginResult = synchronized(store) {
        if (isPinSet()) return LoginResult.Wrong
        lockedOut()?.let { return it }
        if (!matches(code.toByteArray(), newSetupCode.toByteArray())) return wrong()
        if (pin.length !in 4..6 || pin.any { it !in '0'..'9' }) return LoginResult.Wrong
        limiter.succeed()
        val salt = randomBytes(SALT_BYTES)
        val data = store.load() ?: newAuthData(random)
        issueToken(data.copy(pinHash = encode(hashPin(pin, salt)), pinSalt = encode(salt)))
    }

    override fun login(pin: String): LoginResult = synchronized(store) {
        lockedOut()?.let { return it }
        val data = store.load()
        val hash = data?.pinHash ?: return LoginResult.Wrong
        val salt = data.pinSalt ?: return LoginResult.Wrong
        if (!matches(hashPin(pin, decode(salt)), decode(hash))) return wrong()
        limiter.succeed()
        issueToken(data)
    }

    override fun isValidToken(token: String): Boolean = synchronized(store) {
        val hash = sha256(token)
        store.load()?.tokenHashes.orEmpty().any { matches(hash, decode(it)) }
    }

    private fun lockedOut(): LoginResult.LockedOut? =
        limiter.remainingLockSec().takeIf { it > 0 }?.let { LoginResult.LockedOut(it) }

    private fun wrong(): LoginResult {
        limiter.fail()
        return LoginResult.Wrong
    }

    private fun issueToken(data: AuthData): LoginResult {
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(TOKEN_BYTES))
        store.save(data.copy(tokenHashes = (data.tokenHashes + encode(sha256(token))).takeLast(MAX_TOKENS)))
        return LoginResult.Ok(token)
    }

    private fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)

    private fun hashPin(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ROUNDS, HASH_BITS))
            .encoded

    private fun sha256(text: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())

    private fun matches(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun decode(text: String): ByteArray = Base64.getDecoder().decode(text)
}
