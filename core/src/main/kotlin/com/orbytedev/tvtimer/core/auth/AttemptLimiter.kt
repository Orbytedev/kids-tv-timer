package com.orbytedev.tvtimer.core.auth

private const val DEFAULT_MAX_FAILURES = 5

/**
 * Sai [maxFailures] lần liên tiếp thì khoá [lockSec] giây. Đếm lại từ đầu sau khi khoá.
 * Mỗi đợt khoá tiếp theo dài gấp đôi, tối đa [maxLockSec]; nhập đúng thì về lại [lockSec].
 * Chỉ nhớ trong bộ nhớ, và không tự đồng bộ: nơi gọi phải giữ khoá.
 */
class AttemptLimiter(
    private val lockSec: Long,
    private val maxLockSec: Long = lockSec,
    private val maxFailures: Int = DEFAULT_MAX_FAILURES,
    private val monotonicSec: () -> Long,
) {
    private var failures = 0
    private var lockedUntil: Long? = null
    private var nextLockSec = lockSec

    fun remainingLockSec(): Long {
        val until = lockedUntil ?: return 0
        return (until - monotonicSec()).coerceAtLeast(0)
    }

    fun fail() {
        failures++
        if (failures == maxFailures) {
            failures = 0
            lockedUntil = monotonicSec() + nextLockSec
            nextLockSec = (nextLockSec * 2).coerceAtMost(maxLockSec)
        }
    }

    fun succeed() {
        failures = 0
        nextLockSec = lockSec
    }
}
