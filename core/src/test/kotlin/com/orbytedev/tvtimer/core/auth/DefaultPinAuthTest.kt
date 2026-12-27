package com.orbytedev.tvtimer.core.auth

import com.orbytedev.tvtimer.core.LoginResult
import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultPinAuthTest {
    private var now = 0L
    private val store = FakeAuthStore()
    private val auth = newAuth()

    private fun newAuth() = DefaultPinAuth(store, SecureRandom()) { now }

    private fun wrongCode(): String = if (auth.setupCode() == "000000") "000001" else "000000"

    private fun setUpPin(pin: String = "2468"): String =
        (auth.setUp(auth.setupCode()!!, pin) as LoginResult.Ok).token

    @Test
    fun setupCodeIsSixDigitsAndStable() {
        val code = auth.setupCode()!!
        assertTrue(code, Regex("[0-9]{6}").matches(code))
        assertEquals(code, auth.setupCode())
        assertFalse(auth.isPinSet())
    }

    @Test
    fun wrongSetupCodeIsRejected() {
        assertEquals(LoginResult.Wrong, auth.setUp(wrongCode(), "2468"))
        assertFalse(auth.isPinSet())
    }

    @Test
    fun setUpReturnsAUsableTokenAndClearsTheCode() {
        val token = setUpPin()
        assertTrue(auth.isPinSet())
        assertNull(auth.setupCode())
        assertTrue(auth.isValidToken(token))
        assertFalse(auth.isValidToken(token + "x"))
        assertFalse(auth.isValidToken(""))
    }

    @Test
    fun setUpIsRejectedOnceThePinExists() {
        val code = auth.setupCode()!!
        setUpPin()
        assertEquals(LoginResult.Wrong, auth.setUp(code, "1357"))
        assertEquals(LoginResult.Wrong, auth.login("1357"))
    }

    @Test
    fun badPinsAreRejectedAndNotStored() {
        for (pin in listOf("123", "12a4", "1234567", "", "١٢٣٤")) {
            assertEquals(pin, LoginResult.Wrong, auth.setUp(auth.setupCode()!!, pin))
        }
        assertFalse(auth.isPinSet())
        assertNull(store.data?.pinHash)
        assertNull(store.data?.pinSalt)
        assertTrue(store.data?.tokenHashes.orEmpty().isEmpty())
    }

    @Test
    fun loginChecksThePinAndIssuesANewToken() {
        val first = setUpPin()
        assertEquals(LoginResult.Wrong, auth.login("1111"))
        val second = (auth.login("2468") as LoginResult.Ok).token
        assertNotEquals(first, second)
        assertTrue(auth.isValidToken(first))
        assertTrue(auth.isValidToken(second))
    }

    @Test
    fun pinAndTokensSurviveARestart() {
        val token = setUpPin()
        val restarted = newAuth()
        assertTrue(restarted.isPinSet())
        assertNull(restarted.setupCode())
        assertTrue(restarted.isValidToken(token))
        assertTrue(restarted.login("2468") is LoginResult.Ok)
    }

    @Test
    fun storeNeverHoldsTheRawPinOrToken() {
        val token = setUpPin("246813")
        val stored = store.data.toString()
        assertNotNull(store.data!!.pinHash)
        assertFalse(stored.contains("246813"))
        assertFalse(stored.contains(token))
    }

    @Test
    fun fiveWrongPinsLockLoginForThreeHundredSeconds() {
        setUpPin()
        repeat(5) { assertEquals(LoginResult.Wrong, auth.login("1111")) }
        assertEquals(LoginResult.LockedOut(300), auth.login("2468"))
        now += 299
        assertEquals(LoginResult.LockedOut(1), auth.login("2468"))
        now += 1
        assertTrue(auth.login("2468") is LoginResult.Ok)
    }

    @Test
    fun fiveWrongSetupCodesLockSetUp() {
        val code = auth.setupCode()!!
        repeat(5) { auth.setUp(wrongCode(), "2468") }
        assertEquals(LoginResult.LockedOut(300), auth.setUp(code, "2468"))
        assertFalse(auth.isPinSet())
        now += 300
        assertTrue(auth.setUp(code, "2468") is LoginResult.Ok)
    }

    @Test
    fun onlyTheTenNewestTokensStayValid() {
        val first = setUpPin()
        val later = List(10) { (auth.login("2468") as LoginResult.Ok).token }
        assertFalse(auth.isValidToken(first))
        later.forEach { assertTrue(auth.isValidToken(it)) }
        assertEquals(10, store.data!!.tokenHashes.size)
    }

    @Test
    fun eachFurtherPinLockIsTwiceAsLongUpToOneHour() {
        setUpPin()
        for (seconds in listOf(300L, 600L, 1200L, 2400L, 3600L, 3600L)) {
            repeat(5) { assertEquals(LoginResult.Wrong, auth.login("1111")) }
            assertEquals(LoginResult.LockedOut(seconds), auth.login("2468"))
            now += seconds
        }
    }

    @Test
    fun aCorrectPinBringsTheLockBackToThreeHundredSeconds() {
        setUpPin()
        repeat(5) { auth.login("1111") }
        now += 300
        assertTrue(auth.login("2468") is LoginResult.Ok)
        repeat(5) { auth.login("1111") }
        assertEquals(LoginResult.LockedOut(300), auth.login("2468"))
    }
}
