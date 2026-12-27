package com.orbytedev.tvtimer.core.auth

import com.orbytedev.tvtimer.core.AuthData
import com.orbytedev.tvtimer.core.CodeResult
import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TotpCodeAuthTest {
    // ASCII "12345678901234567890", khoá thử trong RFC 6238.
    private val rfcSecret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
    private var epoch = 59L
    private var mono = 0L
    private val store = FakeAuthStore(AuthData(totpSecretBase32 = rfcSecret))
    private val auth = newAuth()

    private fun newAuth() = TotpCodeAuth(store, { epoch }, { mono })

    @Test
    fun matchesTheRfcVectors() {
        for ((time, code) in listOf(59L to "287082", 1111111109L to "081804", 2000000000L to "279037")) {
            epoch = time
            assertEquals(code, CodeResult.OK, auth.verify(code))
        }
    }

    // 287082 là mã của bước 1 (giây 30 đến 59).
    @Test
    fun acceptsOneStepOfDrift() {
        for (time in listOf(29L, 60L, 89L)) {
            epoch = time
            store.data = AuthData(totpSecretBase32 = rfcSecret)
            assertEquals("t=$time", CodeResult.OK, auth.verify("287082"))
        }
    }

    @Test
    fun rejectsTwoStepsOfDrift() {
        epoch = 90
        assertEquals(CodeResult.WRONG, auth.verify("287082"))
    }

    @Test
    fun rejectsMalformedCodes() {
        for (code in listOf("", "28708", "2870820", "28708a", "94287082")) {
            assertEquals(code, CodeResult.WRONG, newAuth().verify(code))
        }
    }

    @Test
    fun aCodeWorksOnlyOnceEvenAfterARestart() {
        assertEquals(CodeResult.OK, auth.verify("287082"))
        assertEquals(CodeResult.REUSED, auth.verify("287082"))
        assertEquals(CodeResult.REUSED, newAuth().verify("287082"))
    }

    @Test
    fun aCodeOlderThanTheLastUsedOneIsReused() {
        epoch = 60
        // 359152 là mã của bước 2.
        assertEquals(CodeResult.OK, auth.verify("359152"))
        assertEquals(CodeResult.REUSED, auth.verify("287082"))
    }

    @Test
    fun fiveWrongCodesLockForSixtySeconds() {
        repeat(5) { assertEquals(CodeResult.WRONG, auth.verify("000000")) }
        assertEquals(CodeResult.LOCKED_OUT, auth.verify("287082"))
        mono += 59
        assertEquals(CodeResult.LOCKED_OUT, auth.verify("287082"))
        mono += 1
        assertEquals(CodeResult.OK, auth.verify("287082"))
    }

    @Test
    fun enrollmentUriCarriesTheStoredSecret() {
        assertEquals(
            "otpauth://totp/Kids%20TV%20Timer?secret=$rfcSecret&issuer=Kids%20TV%20Timer",
            auth.enrollmentUri(),
        )
    }

    @Test
    fun emptyStoreGetsANewSecretThatIsKept() {
        val empty = FakeAuthStore()
        val uri = TotpCodeAuth(empty, { epoch }, { mono }).enrollmentUri()
        val secret = empty.data!!.totpSecretBase32
        assertTrue(secret, Regex("[A-Z2-7]{32}").matches(secret))
        assertTrue(uri.contains("secret=$secret&"))
        assertEquals(uri, TotpCodeAuth(empty, { epoch }, { mono }).enrollmentUri())
    }

    @Test
    fun newAuthDataHasAFreshSecretAndNothingElse() {
        val a = newAuthData(SecureRandom())
        val b = newAuthData(SecureRandom())
        assertEquals(AuthData(totpSecretBase32 = a.totpSecretBase32), a)
        assertTrue(a.totpSecretBase32 != b.totpSecretBase32)
    }
}
