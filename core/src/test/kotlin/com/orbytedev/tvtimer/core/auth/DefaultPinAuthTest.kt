package com.orbytedev.tvtimer.core.auth

import com.orbytedev.tvtimer.core.LoginResult
import com.orbytedev.tvtimer.core.PinChange
import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val PHONE = "192.168.1.10"
private const val OTHER = "192.168.1.66"

class DefaultPinAuthTest {
    private var now = 0L
    private var epoch = 59L
    private val store = FakeAuthStore()
    private val auth = newAuth()

    private fun newAuth() = DefaultPinAuth(store, SecureRandom(), epochSec = { epoch }) { now }

    private fun wrongCode(): String = if (auth.setupCode() == "000000") "000001" else "000000"

    private fun setUpPin(pin: String = "2468"): String =
        (auth.setUp(auth.setupCode()!!, pin, PHONE) as LoginResult.Ok).token

    @Test
    fun setupCodeIsSixDigitsAndStable() {
        val code = auth.setupCode()!!
        assertTrue(code, Regex("[0-9]{6}").matches(code))
        assertEquals(code, auth.setupCode())
        assertFalse(auth.isPinSet())
    }

    @Test
    fun wrongSetupCodeIsRejected() {
        assertEquals(LoginResult.Wrong, auth.setUp(wrongCode(), "2468", PHONE))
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
        assertEquals(LoginResult.Wrong, auth.setUp(code, "1357", PHONE))
        assertEquals(LoginResult.Wrong, auth.login("1357", PHONE))
    }

    @Test
    fun badPinsAreRejectedAndNotStored() {
        for (pin in listOf("123", "12a4", "1234567", "", "١٢٣٤")) {
            assertEquals(pin, LoginResult.Wrong, auth.setUp(auth.setupCode()!!, pin, PHONE))
        }
        assertFalse(auth.isPinSet())
        assertNull(store.data?.pinHash)
        assertNull(store.data?.pinSalt)
        assertTrue(store.data?.tokenHashes.orEmpty().isEmpty())
    }

    @Test
    fun loginChecksThePinAndIssuesANewToken() {
        val first = setUpPin()
        assertEquals(LoginResult.Wrong, auth.login("1111", PHONE))
        val second = (auth.login("2468", PHONE) as LoginResult.Ok).token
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
        assertTrue(restarted.login("2468", PHONE) is LoginResult.Ok)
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
        repeat(5) { assertEquals(LoginResult.Wrong, auth.login("1111", PHONE)) }
        assertEquals(LoginResult.LockedOut(300), auth.login("2468", PHONE))
        now += 299
        assertEquals(LoginResult.LockedOut(1), auth.login("2468", PHONE))
        now += 1
        assertTrue(auth.login("2468", PHONE) is LoginResult.Ok)
    }

    @Test
    fun fiveWrongSetupCodesLockSetUp() {
        val code = auth.setupCode()!!
        repeat(5) { auth.setUp(wrongCode(), "2468", PHONE) }
        assertEquals(LoginResult.LockedOut(300), auth.setUp(code, "2468", PHONE))
        assertFalse(auth.isPinSet())
        now += 300
        assertTrue(auth.setUp(code, "2468", PHONE) is LoginResult.Ok)
    }

    @Test
    fun onlyTheTenNewestTokensStayValid() {
        val first = setUpPin()
        val later = List(10) { (auth.login("2468", PHONE) as LoginResult.Ok).token }
        assertFalse(auth.isValidToken(first))
        later.forEach { assertTrue(auth.isValidToken(it)) }
        assertEquals(10, store.data!!.tokenHashes.size)
    }

    @Test
    fun eachFurtherPinLockIsTwiceAsLongUpToOneHour() {
        setUpPin()
        // Đợt thứ tư là lần sai thứ 20: giới hạn chung (1 giờ) dài hơn 2400 giây của riêng máy này.
        for (seconds in listOf(300L, 600L, 1200L, 3600L, 3600L, 3600L)) {
            repeat(5) { assertEquals(LoginResult.Wrong, auth.login("1111", PHONE)) }
            assertEquals(LoginResult.LockedOut(seconds), auth.login("2468", PHONE))
            now += seconds
        }
    }

    @Test
    fun aCorrectPinBringsTheLockBackToThreeHundredSeconds() {
        setUpPin()
        repeat(5) { auth.login("1111", PHONE) }
        now += 300
        assertTrue(auth.login("2468", PHONE) is LoginResult.Ok)
        repeat(5) { auth.login("1111", PHONE) }
        assertEquals(LoginResult.LockedOut(300), auth.login("2468", PHONE))
    }

    /** Mã trong ứng dụng xác thực tại thời điểm [epoch], đọc từ secret đang lưu (RFC 6238). */
    private fun totp(stepOffset: Long = 0): String = testTotp(store.data!!.totpSecretBase32, epoch / 30 + stepOffset)

    private fun wrongTotp(): String = (0..9).map { "00000$it" }
        .first { code -> (-1L..1L).none { totp(it) == code } }

    /** Mỗi máy sai đúng 5 lần, đủ [machines] máy. */
    private fun guessFrom(machines: Int) {
        repeat(machines) { machine -> repeat(5) { auth.login("1111", "10.0.0.$machine") } }
    }

    @Test
    fun oneDeviceBeingLockedDoesNotLockAnother() {
        setUpPin()
        repeat(5) { auth.login("1111", OTHER) }
        assertEquals(LoginResult.LockedOut(300), auth.login("2468", OTHER))
        assertTrue(auth.login("2468", PHONE) is LoginResult.Ok)
    }

    @Test
    fun twentyWrongPinsFromManyDevicesStopPinOnlyLogin() {
        setUpPin()
        guessFrom(4)
        assertEquals(LoginResult.LockedOut(3600), auth.login("2468", PHONE))
        assertEquals(LoginResult.LockedOut(3600), auth.login("2468", "10.0.0.200"))
        now += 3600
        assertTrue(auth.login("2468", PHONE) is LoginResult.Ok)
    }

    @Test
    fun pinWithAuthenticatorCodeStillWorksWhenEveryoneElseFilledTheSharedLimit() {
        setUpPin()
        guessFrom(4)
        val result = auth.loginWithCode("2468", totp(), PHONE)
        assertTrue(result.toString(), result is LoginResult.Ok)
        assertTrue(auth.isValidToken((result as LoginResult.Ok).token))
    }

    @Test
    fun loginWithCodeNeedsBothThePinAndTheCode() {
        setUpPin()
        assertEquals(LoginResult.Wrong, auth.loginWithCode("1111", totp(), PHONE))
        assertEquals(LoginResult.Wrong, auth.loginWithCode("2468", wrongTotp(), PHONE))
        assertTrue(auth.loginWithCode("2468", totp(), PHONE) is LoginResult.Ok)
    }

    @Test
    fun anAuthenticatorCodeWorksOnlyOnce() {
        setUpPin()
        val code = totp()
        assertTrue(auth.loginWithCode("2468", code, PHONE) is LoginResult.Ok)
        assertEquals(LoginResult.Wrong, auth.loginWithCode("2468", code, PHONE))
    }

    @Test
    fun loginWithCodeHasItsOwnLimitPerDevice() {
        setUpPin()
        repeat(5) { auth.loginWithCode("2468", wrongTotp(), OTHER) }
        assertEquals(LoginResult.LockedOut(300), auth.loginWithCode("2468", totp(), OTHER))
        assertTrue(auth.login("2468", OTHER) is LoginResult.Ok)
        assertTrue(auth.loginWithCode("2468", totp(), PHONE) is LoginResult.Ok)
    }

    @Test
    fun aDeviceLockedOnPinCanStillUseTheCode() {
        setUpPin()
        repeat(5) { auth.login("1111", PHONE) }
        assertTrue(auth.loginWithCode("2468", totp(), PHONE) is LoginResult.Ok)
    }

    @Test
    fun manyNewAddressesDoNotFreeALockedOne() {
        setUpPin()
        repeat(5) { auth.login("1111", OTHER) }
        repeat(1000) { auth.login("1111", "10.1.${it / 250}.${it % 250}") }
        now += 299
        assertTrue(auth.login("2468", OTHER) is LoginResult.LockedOut)
    }

    @Test
    fun revokingOneTokenLeavesTheOtherPhonesSignedIn() {
        val first = setUpPin()
        val second = (auth.login("2468", OTHER) as LoginResult.Ok).token
        auth.revokeToken(first)
        assertFalse(auth.isValidToken(first))
        assertFalse(newAuth().isValidToken(first))
        assertTrue(auth.isValidToken(second))
        auth.revokeToken("khong-co")
        assertTrue(auth.isValidToken(second))
    }

    @Test
    fun changingThePinSignsEveryDeviceOutAndOnlyTheNewPinWorks() {
        val first = setUpPin()
        val second = (auth.login("2468", OTHER) as LoginResult.Ok).token
        assertEquals(PinChange.Ok, auth.changePin(first, "2468", "135790", PHONE))
        assertFalse(auth.isValidToken(first))
        assertFalse(auth.isValidToken(second))
        assertFalse(newAuth().isValidToken(first))
        assertEquals(LoginResult.Wrong, auth.login("2468", PHONE))
        assertTrue(auth.login("135790", PHONE) is LoginResult.Ok)
    }

    @Test
    fun aWrongOldPinChangesNothing() {
        val token = setUpPin()
        assertEquals(PinChange.Wrong, auth.changePin(token, "0000", "1357", PHONE))
        assertTrue(auth.isValidToken(token))
        assertTrue(auth.login("2468", PHONE) is LoginResult.Ok)
    }

    @Test
    fun theNewPinMustBeFourToSixDigitsAndDifferent() {
        val token = setUpPin()
        for (bad in listOf("123", "1234567", "12a4", "", "2468")) {
            assertEquals(bad, PinChange.Invalid, auth.changePin(token, "2468", bad, PHONE))
        }
        assertTrue(auth.isValidToken(token))
    }

    // Máy bị mất còn phiên đăng nhập: đoán PIN cũ 5 lần thì mất phiên, đổi địa chỉ cũng vậy.
    @Test
    fun fiveWrongOldPinsSignThatSessionOut() {
        val token = setUpPin()
        repeat(4) { assertEquals(PinChange.Wrong, auth.changePin(token, "0000", "1357", "10.1.0.$it")) }
        assertEquals(PinChange.SignedOut, auth.changePin(token, "0000", "1357", "10.1.0.4"))
        assertFalse(auth.isValidToken(token))
        assertEquals(PinChange.SignedOut, auth.changePin(token, "2468", "1357", OTHER))
        assertTrue(auth.login("2468", PHONE) is LoginResult.Ok)
    }

    @Test
    fun aGuessingSessionDoesNotStopTheParentsChangingThePin() {
        val lost = setUpPin()
        val parent = (auth.login("2468", OTHER) as LoginResult.Ok).token
        repeat(20) { auth.changePin(lost, "0000", "1357", "10.1.0.$it") }
        assertEquals(PinChange.Ok, auth.changePin(parent, "2468", "1357", OTHER))
        assertFalse(auth.isValidToken(lost))
    }

    // Người lạ chưa đăng nhập làm đầy được giới hạn chung của đăng nhập, không được vì thế mà chặn bố mẹ đổi PIN.
    @Test
    fun strangersLockingTheLoginDoNotStopThePinChange() {
        val token = setUpPin()
        repeat(20) { auth.login("0000", "10.2.0.$it") }
        assertTrue(auth.login("2468", PHONE) is LoginResult.LockedOut)
        assertEquals(PinChange.Ok, auth.changePin(token, "2468", "1357", PHONE))
    }

    // TV chỉ nhớ 512 máy gần đây. Đổi địa chỉ liên tục không được đẩy án khoá của một máy ra khỏi đó.
    // Dùng đường mã xác thực vì ở đó không có khoá chung chặn các máy lạ.
    @Test
    fun changingAddressesDoesNotClearALockedPhonesLock() {
        setUpPin()
        repeat(5) { auth.loginWithCode("0000", "000000", PHONE) }
        assertTrue(auth.loginWithCode("0000", "000000", PHONE) is LoginResult.LockedOut)

        repeat(520) { auth.loginWithCode("0000", "000000", "10.0.${it / 256}.${it % 256}") }

        assertTrue(auth.loginWithCode("0000", "000000", PHONE) is LoginResult.LockedOut)
    }
}
