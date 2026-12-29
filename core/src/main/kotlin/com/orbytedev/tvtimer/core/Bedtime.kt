package com.orbytedev.tvtimer.core

import java.time.LocalDate
import java.time.LocalTime

/** When a night that began at bedtime is over. */
val BEDTIME_END: LocalTime = LocalTime.of(6, 0)

/** The range a bedtime can be set to, in minutes after midnight: from noon, so it never meets [BEDTIME_END]. */
val BEDTIME_RANGE = 12 * 60..23 * 60 + 59

// A TV that has not synced its clock yet reports 1970, and then the time of day means nothing either.
internal const val EARLIEST_SYNCED_YEAR = 2026

/** The date the current night started on, or null outside bedtime. */
private fun nightOf(settings: Settings, today: LocalDate, time: LocalTime): LocalDate? {
    val bedtime = settings.bedtimeMin ?: return null
    return when {
        today.year < EARLIEST_SYNCED_YEAR -> null
        time.hour * 60 + time.minute >= bedtime -> today
        time < BEDTIME_END -> today.minusDays(1)
        else -> null
    }
}

/** Seconds until the TV locks for the night, or [Long.MAX_VALUE] when it will not tonight. */
internal fun secondsToBedtime(state: TimerState, today: LocalDate, time: LocalTime): Long {
    val bedtime = state.settings.bedtimeMin ?: return Long.MAX_VALUE
    if (today.year < EARLIEST_SYNCED_YEAR || state.bedtimeSkipped == today.toString()) return Long.MAX_VALUE
    if (nightOf(state.settings, today, time) != null) return Long.MAX_VALUE
    return bedtime * 60L - time.toSecondOfDay()
}

/** Puts the TV to bed, or wakes it up. A manual lock and parent mode are left alone. */
internal fun TimerState.atTime(today: LocalDate, time: LocalTime): TimerState {
    val night = nightOf(settings, today, time)?.toString()
    // An allowance only lasts for its own night. An unsynced clock cannot tell which night this is, so it keeps it.
    val skipped = if (today.year < EARLIEST_SYNCED_YEAR) bedtimeSkipped else bedtimeSkipped?.takeIf { it == night }
    val asleep = night != null && skipped == null
    val next = when (val current = session) {
        Session.Bedtime -> if (asleep) current else Session.Choosing
        Session.Locked, is Session.ParentMode -> current
        else -> if (asleep) Session.Bedtime else current
    }
    if (next == session) return copy(bedtimeSkipped = skipped)
    return copy(
        session = next,
        bedtimeSkipped = skipped,
        notice = null,
        lockedViewers = (session as? Session.Watching)?.viewers ?: emptySet(),
    )
}

/** Notes the time left to bedtime as just read, for the next warning to start from. */
internal fun TimerState.readingBedtime(today: LocalDate, time: LocalTime): TimerState = copy(
    toBedtimeSec = secondsToBedtime(this, today, time).takeIf { session is Session.Watching && it != Long.MAX_VALUE },
)

/** The state after a parent has allowed watching for the rest of the night, if it is night. */
internal fun TimerState.skipTonight(today: LocalDate, time: LocalTime): TimerState =
    copy(bedtimeSkipped = nightOf(settings, today, time)?.toString() ?: bedtimeSkipped)
