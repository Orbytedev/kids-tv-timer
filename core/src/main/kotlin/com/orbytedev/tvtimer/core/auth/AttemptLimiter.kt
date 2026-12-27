package com.orbytedev.tvtimer.core.auth

private const val MAX_FAILURES = 5

/**
 * Sai [MAX_FAILURES] lần liên tiếp thì khoá [lockSec] giây. Đếm lại từ đầu sau khi khoá.
 * Chỉ nhớ trong bộ nhớ, và không tự đồng bộ: nơi gọi phải giữ khoá.
 */
class AttemptLimiter(private val lockSec: Long, private val monotonicSec: () -> Long) {
    private var failures = 0
    private var lockedUntil: Long? = null

    fun remainingLockSec(): Long {
        val until = lockedUntil ?: return 0
        return (until - monotonicSec()).coerceAtLeast(0)
    }

    fun fail() {
        failures++
        if (failures == MAX_FAILURES) {
            failures = 0
            lockedUntil = monotonicSec() + lockSec
        }
    }

    fun succeed() {
        failures = 0
    }
}
