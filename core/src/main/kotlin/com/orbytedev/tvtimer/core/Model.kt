package com.orbytedev.tvtimer.core

import kotlinx.serialization.Serializable

@Serializable
enum class ChildId { CHI, EM }

@Serializable
data class DailyLimit(val weekdayMin: Int, val weekendMin: Int)

@Serializable
data class Settings(
    val limits: Map<ChildId, DailyLimit>,
    val approvalRequired: Boolean = false,
    /** Minutes after midnight from which the TV locks itself until [BEDTIME_END]. Null when off. */
    val bedtimeMin: Int? = null,
)

@Serializable
data class Budget(
    val day: String, // yyyy-MM-dd
    val usedSec: Map<ChildId, Long>,
    val bonusSec: Map<ChildId, Long>,
    val floors: Map<ChildId, LimitFloor> = emptyMap(),
)

/**
 * Kept when minutes are added while a lowered limit is already overspent. Until the limit goes back up, it counts
 * as [floorSec] instead of [limitSec], so that the added minutes can be watched.
 */
@Serializable
data class LimitFloor(val floorSec: Long, val limitSec: Long)

/** What each child watched on a day that has ended. */
@Serializable
data class DayUsage(
    val day: String,
    val usedSec: Map<ChildId, Long>,
    /** What each child could watch that day, added minutes included. Empty for days saved before this was kept. */
    val allowedSec: Map<ChildId, Long> = emptyMap(),
)

sealed interface Session {
    data object Choosing : Session
    data class WaitingApproval(val viewers: Set<ChildId>) : Session
    data class Watching(val viewers: Set<ChildId>) : Session
    data class TimeUp(val expired: Set<ChildId>, val canContinue: Set<ChildId>) : Session
    data object Locked : Session

    /** Locked because it is past bedtime. Ends by itself in the morning. */
    data object Bedtime : Session
    data class ParentMode(val idleSec: Long = 0) : Session
}

enum class Notice { DENIED }

data class TimerState(
    val settings: Settings,
    val budget: Budget,
    val session: Session,
    val notice: Notice? = null,
    val clockBehind: Boolean = false,
    /** Who was watching when the TV was locked, for unlocking to resume. Not saved. */
    val lockedViewers: Set<ChildId> = emptySet(),
    /** The TV's screen is off, so nobody can be watching. Not saved. */
    val screenOff: Boolean = false,
    /**
     * Ended days, oldest first, at most a week of entries. A day the TV was off is missing. It can also hold the day
     * in [budget], after a reset. Read it through [recentDays].
     */
    val history: List<DayUsage> = emptyList(),
    /** The date the night started on, when a parent has let the TV be watched past bedtime that night. */
    val bedtimeSkipped: String? = null,
    /**
     * Seconds to bedtime when the clock was last read while watching. The wall clock and the ticks drift apart,
     * so it cannot be worked out again later. Not saved.
     */
    val toBedtimeSec: Long? = null,
)

fun defaultSettings(): Settings = Settings(
    limits = mapOf(
        ChildId.CHI to DailyLimit(weekdayMin = 60, weekendMin = 90),
        ChildId.EM to DailyLimit(weekdayMin = 30, weekendMin = 45),
    ),
)
