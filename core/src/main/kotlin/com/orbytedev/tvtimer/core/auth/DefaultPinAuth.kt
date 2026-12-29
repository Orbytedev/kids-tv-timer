package com.orbytedev.tvtimer.core.auth

import com.orbytedev.tvtimer.core.AuthData
import com.orbytedev.tvtimer.core.AuthStore
import com.orbytedev.tvtimer.core.LoginResult
import com.orbytedev.tvtimer.core.PinAuth
import com.orbytedev.tvtimer.core.PinChange
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private const val PIN_LOCK_SEC = 300L
private const val PIN_MAX_LOCK_SEC = 3600L
private const val SHARED_MAX_FAILURES = 20
private const val SHARED_LOCK_SEC = 3600L
private const val SHARED_MAX_LOCK_SEC = 24 * 3600L
private const val MAX_CLIENTS = 512
private const val MAX_WRONG_OLD_PINS = 5
private const val MAX_TOKENS = 10
private const val SALT_BYTES = 16
private const val TOKEN_BYTES = 32
private const val PBKDF2_ROUNDS = 100_000
private const val HASH_BITS = 256

/**
 * PIN và token của điện thoại. Mã cài đặt và số lần nhập sai chỉ nhớ trong bộ nhớ.
 *
 * Số lần sai đếm riêng cho từng máy, nên máy này nhập bậy không khoá máy khác. Vì đổi địa chỉ là có
 * lượt mới, còn một giới hạn chung cho mọi máy. Người lạ làm đầy được giới hạn chung, nên
 * [loginWithCode] (PIN kèm mã xác thực) không dùng nó, chỉ giới hạn theo máy.
 * Dùng chung một [AuthStore] với [TotpCodeAuth]: cả hai khoá trên đối tượng đó để không ghi đè nhau.
 */
class DefaultPinAuth(
    private val store: AuthStore,
    private val random: SecureRandom,
    private val epochSec: () -> Long,
    monotonicSec: () -> Long,
) : PinAuth {
    private val pinLimits = ClientLimits(monotonicSec)
    private val codeLimits = ClientLimits(monotonicSec)
    private val sharedLimit =
        AttemptLimiter(SHARED_LOCK_SEC, SHARED_MAX_LOCK_SEC, SHARED_MAX_FAILURES, monotonicSec)
    // Số lần sai PIN cũ đếm theo phiên đăng nhập, không theo máy hay chung: máy bị mất không được làm
    // bố mẹ bị khoá, mà đổi địa chỉ cũng không có thêm lượt đoán.
    private val wrongOldPins = HashMap<String, Int>()
    private val newSetupCode by lazy { "%06d".format(java.util.Locale.ROOT, random.nextInt(1_000_000)) }

    override fun isPinSet(): Boolean = synchronized(store) { store.load()?.pinHash != null }

    override fun setupCode(): String? = synchronized(store) { if (isPinSet()) null else newSetupCode }

    override fun setUp(code: String, pin: String, client: String): LoginResult = synchronized(store) {
        if (isPinSet()) return LoginResult.Wrong
        lockedOut(client)?.let { return it }
        if (!matches(code.toByteArray(), newSetupCode.toByteArray())) return wrong(client)
        if (!wellFormed(pin)) return LoginResult.Wrong
        succeed(client)
        issueToken(withPin(store.load() ?: newAuthData(random), pin))
    }

    override fun login(pin: String, client: String): LoginResult = synchronized(store) {
        lockedOut(client)?.let { return it }
        val data = store.load() ?: return LoginResult.Wrong
        if (data.pinHash == null) return LoginResult.Wrong
        if (!pinMatches(data, pin)) return wrong(client)
        succeed(client)
        issueToken(data)
    }

    override fun loginWithCode(pin: String, code: String, client: String): LoginResult = synchronized(store) {
        codeLimits.lockedSec(client).takeIf { it > 0 }?.let { return LoginResult.LockedOut(it) }
        val data = store.load() ?: return LoginResult.Wrong
        if (data.pinHash == null) return LoginResult.Wrong
        // Mã đã dùng rồi cũng tính là sai, nhưng cả hai trường hợp trả lời như sai PIN.
        val step = matchingTotpStep(data.totpSecretBase32, code, epochSec())?.takeIf { it > data.lastTotpStep }
        // Luôn băm PIN, kể cả khi mã sai: nếu không, câu trả lời chậm sẽ lộ ra là mã đúng.
        val pinOk = pinMatches(data, pin)
        if (step == null || !pinOk) {
            codeLimits.fail(client)
            return LoginResult.Wrong
        }
        codeLimits.succeed(client)
        succeed(client)
        issueToken(data.copy(lastTotpStep = step))
    }

    override fun isValidToken(token: String): Boolean = synchronized(store) {
        val hash = sha256(token)
        store.load()?.tokenHashes.orEmpty().any { matches(hash, decode(it)) }
    }

    override fun revokeToken(token: String): Unit = synchronized(store) {
        val data = store.load() ?: return
        val hash = sha256(token)
        store.save(data.copy(tokenHashes = data.tokenHashes.filterNot { matches(hash, decode(it)) }))
    }

    override fun changePin(token: String, oldPin: String, newPin: String, client: String): PinChange =
        synchronized(store) {
            if (!isValidToken(token)) return PinChange.SignedOut
            val data = store.load() ?: return PinChange.SignedOut
            val session = encode(sha256(token))
            if (!pinMatches(data, oldPin)) {
                val wrong = (wrongOldPins[session] ?: 0) + 1
                wrongOldPins[session] = wrong
                if (wrong < MAX_WRONG_OLD_PINS) return PinChange.Wrong
                wrongOldPins.remove(session)
                revokeToken(token)
                return PinChange.SignedOut
            }
            wrongOldPins.remove(session)
            if (!wellFormed(newPin) || newPin == oldPin) return PinChange.Invalid
            succeed(client)
            store.save(withPin(data, newPin).copy(tokenHashes = emptyList()))
            wrongOldPins.clear()
            PinChange.Ok
        }

    private fun wellFormed(pin: String) = pin.length in 4..6 && pin.all { it in '0'..'9' }

    private fun withPin(data: AuthData, pin: String): AuthData {
        val salt = randomBytes(SALT_BYTES)
        return data.copy(pinHash = encode(hashPin(pin, salt)), pinSalt = encode(salt))
    }

    private fun lockedOut(client: String): LoginResult.LockedOut? =
        maxOf(pinLimits.lockedSec(client), sharedLimit.remainingLockSec())
            .takeIf { it > 0 }
            ?.let { LoginResult.LockedOut(it) }

    private fun wrong(client: String): LoginResult {
        pinLimits.fail(client)
        sharedLimit.fail()
        return LoginResult.Wrong
    }

    private fun succeed(client: String) {
        pinLimits.succeed(client)
        sharedLimit.succeed()
    }

    private fun pinMatches(data: AuthData, pin: String): Boolean {
        val hash = data.pinHash ?: return false
        val salt = data.pinSalt ?: return false
        return matches(hashPin(pin, decode(salt)), decode(hash))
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

/** Một [AttemptLimiter] cho mỗi máy đã từng nhập sai. Không tự đồng bộ. */
private class ClientLimits(private val monotonicSec: () -> Long) {
    private val limiters = LinkedHashMap<String, AttemptLimiter>(16, 0.75f, true)

    fun lockedSec(client: String): Long = limiters[client]?.remainingLockSec() ?: 0

    fun fail(client: String) {
        limiters.getOrPut(client) { AttemptLimiter(PIN_LOCK_SEC, PIN_MAX_LOCK_SEC, monotonicSec = monotonicSec) }
            .fail()
        if (limiters.size <= MAX_CLIENTS) return
        // Bỏ máy lâu nhất không gọi mà không đang bị khoá, để đổi địa chỉ liên tục không xoá được án khoá.
        limiters.entries.firstOrNull { it.value.remainingLockSec() == 0L }?.let { limiters.remove(it.key) }
    }

    fun succeed(client: String) {
        limiters.remove(client)
    }
}
