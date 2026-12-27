package com.orbytedev.tvtimer.core

import kotlinx.serialization.Serializable

@Serializable
enum class ChildId { CHI, EM }

@Serializable
data class DailyLimit(val weekdayMin: Int, val weekendMin: Int)

@Serializable
data class Settings(val limits: Map<ChildId, DailyLimit>, val approvalRequired: Boolean = false)

@Serializable
data class Budget(
    val day: String, // yyyy-MM-dd
    val usedSec: Map<ChildId, Long>,
    val bonusSec: Map<ChildId, Long>,
    // Used time a lowered limit no longer covered when minutes were added. The limit counts as at least this much.
    val baseSec: Map<ChildId, Long> = emptyMap(),
)

sealed interface Session {
    data object Choosing : Session
    data class WaitingApproval(val viewers: Set<ChildId>) : Session
    data class Watching(val viewers: Set<ChildId>) : Session
    data class TimeUp(val expired: Set<ChildId>, val canContinue: Set<ChildId>) : Session
    data object Locked : Session
    data class ParentMode(val idleSec: Long = 0) : Session
}

enum class Notice { DENIED }

data class TimerState(
    val settings: Settings,
    val budget: Budget,
    val session: Session,
    val notice: Notice? = null,
    val clockBehind: Boolean = false,
)

fun defaultSettings(): Settings = Settings(
    limits = mapOf(
        ChildId.CHI to DailyLimit(weekdayMin = 60, weekendMin = 90),
        ChildId.EM to DailyLimit(weekdayMin = 30, weekendMin = 45),
    ),
)
