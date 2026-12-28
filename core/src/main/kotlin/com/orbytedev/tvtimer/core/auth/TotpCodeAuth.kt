package com.orbytedev.tvtimer.core.auth

import com.orbytedev.tvtimer.core.AuthData
import com.orbytedev.tvtimer.core.AuthStore
import com.orbytedev.tvtimer.core.CodeAuth
import com.orbytedev.tvtimer.core.CodeResult
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val TOTP_LOCK_SEC = 60L
private const val STEP_SEC = 30L
private const val SECRET_BYTES = 20
private const val BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

/** Dữ liệu cho lần chạy đầu: chưa có PIN, có sẵn secret TOTP. */
fun newAuthData(random: SecureRandom): AuthData =
    AuthData(totpSecretBase32 = base32Encode(ByteArray(SECRET_BYTES).also(random::nextBytes)))

/** Mã một lần theo RFC 6238: SHA-1, 6 số, bước 30 giây, chấp nhận lệch 1 bước. */
class TotpCodeAuth(
    private val store: AuthStore,
    private val epochSec: () -> Long,
    monotonicSec: () -> Long,
) : CodeAuth {
    private val limiter = AttemptLimiter(TOTP_LOCK_SEC, monotonicSec = monotonicSec)

    override fun verify(code: String): CodeResult = synchronized(store) {
        if (limiter.remainingLockSec() > 0) return CodeResult.LOCKED_OUT
        val data = loadOrCreate()
        val step = matchingTotpStep(data.totpSecretBase32, code, epochSec())
        if (step == null) {
            limiter.fail()
            return CodeResult.WRONG
        }
        if (step <= data.lastTotpStep) return CodeResult.REUSED
        limiter.succeed()
        store.save(data.copy(lastTotpStep = step))
        CodeResult.OK
    }

    override fun enrollmentUri(): String = synchronized(store) {
        "otpauth://totp/Kids%20TV%20Timer?secret=${loadOrCreate().totpSecretBase32}&issuer=Kids%20TV%20Timer"
    }

    private fun loadOrCreate(): AuthData =
        store.load() ?: newAuthData(SecureRandom()).also(store::save)
}

/** Bước thời gian mà [code] khớp (lệch tối đa 1 bước), hoặc null. Không đếm lần sai: nơi gọi tự giới hạn. */
internal fun matchingTotpStep(secretBase32: String, code: String, epochSec: Long): Long? {
    val key = base32Decode(secretBase32)
    val now = epochSec / STEP_SEC
    return (now + 1 downTo now - 1).firstOrNull {
        MessageDigest.isEqual(totp(key, it).toByteArray(), code.toByteArray())
    }
}

private fun totp(key: ByteArray, step: Long): String {
    val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(key, "HmacSHA1")) }
    val hash = mac.doFinal(ByteBuffer.allocate(Long.SIZE_BYTES).putLong(step).array())
    val offset = hash.last().toInt() and 0x0F
    val value = ByteBuffer.wrap(hash, offset, Int.SIZE_BYTES).int and Int.MAX_VALUE
    return "%06d".format(Locale.ROOT, value % 1_000_000)
}

private fun base32Encode(bytes: ByteArray): String {
    var buffer = 0
    var bits = 0
    return buildString {
        for (byte in bytes) {
            buffer = (buffer shl 8) or (byte.toInt() and 0xFF)
            bits += 8
            while (bits >= 5) {
                bits -= 5
                append(BASE32[(buffer shr bits) and 0x1F])
            }
        }
        if (bits > 0) append(BASE32[(buffer shl (5 - bits)) and 0x1F])
    }
}

private fun base32Decode(text: String): ByteArray {
    var buffer = 0
    var bits = 0
    val bytes = ByteArray(text.length * 5 / 8)
    var next = 0
    for (char in text) {
        buffer = (buffer shl 5) or BASE32.indexOf(char)
        bits += 5
        if (bits >= 8) {
            bits -= 8
            bytes[next++] = (buffer shr bits).toByte()
        }
    }
    return bytes
}
