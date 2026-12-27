package com.orbytedev.tvtimer.core.auth

import org.junit.Assert.assertEquals
import org.junit.Test

class AttemptLimiterTest {
    private var now = 1000L
    private val limiter = AttemptLimiter(lockSec = 60) { now }

    @Test
    fun locksAfterFiveFailuresAndCountsDown() {
        repeat(4) { limiter.fail() }
        assertEquals(0, limiter.remainingLockSec())
        limiter.fail()
        assertEquals(60, limiter.remainingLockSec())
        now += 59
        assertEquals(1, limiter.remainingLockSec())
        now += 1
        assertEquals(0, limiter.remainingLockSec())
    }

    @Test
    fun successResetsTheCount() {
        repeat(4) { limiter.fail() }
        limiter.succeed()
        repeat(4) { limiter.fail() }
        assertEquals(0, limiter.remainingLockSec())
    }

    @Test
    fun countStartsOverAfterALock() {
        repeat(5) { limiter.fail() }
        now += 60
        repeat(4) { limiter.fail() }
        assertEquals(0, limiter.remainingLockSec())
    }
}
