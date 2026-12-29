package com.orbytedev.tvtimer.server

import com.orbytedev.tvtimer.core.BEDTIME_RANGE
import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.core.Command
import com.orbytedev.tvtimer.core.DailyLimit
import com.orbytedev.tvtimer.core.Session
import com.orbytedev.tvtimer.core.TimerState
import com.orbytedev.tvtimer.core.limitTodayMin
import com.orbytedev.tvtimer.core.recentDays
import com.orbytedev.tvtimer.core.remainingSec
import kotlinx.serialization.Serializable

private const val MAX_DELTA_MIN = 240
private const val MAX_LIMIT_MIN = 1440

@Serializable
data class StatusDto(val pinSet: Boolean)

@Serializable
data class SetupDto(val code: String, val pin: String)

@Serializable
data class LoginDto(val pin: String, val code: String? = null)

@Serializable
data class RetryDto(val retryAfterSec: Long)

@Serializable
data class RejectedDto(val reason: String)

@Serializable
data class TotpDto(val uri: String, val secret: String)

@Serializable
data class KidDto(
    val id: ChildId,
    val name: String,
    val remainingSec: Long,
    val limitTodayMin: Int,
    val weekdayMin: Int,
    val weekendMin: Int,
)

@Serializable
data class DayDto(val day: String, val usedSec: Map<ChildId, Long>)

@Serializable
data class StateDto(
    val session: String,
    val viewers: List<ChildId>,
    val approvalRequired: Boolean,
    /** Minutes after midnight, null when off. */
    val bedtimeMin: Int?,
    /** A parent has let the TV be watched past bedtime tonight. */
    val bedtimeSkipped: Boolean,
    val clockBehind: Boolean,
    val kids: List<KidDto>,
    /** Oldest first; the last one is the day now being counted. */
    val history: List<DayDto>,
)

/** Which fields are needed depends on [type]. */
@Serializable
data class CommandDto(
    val type: String,
    val child: ChildId? = null,
    val deltaMin: Int? = null,
    val from: ChildId? = null,
    val to: ChildId? = null,
    val minutes: Int? = null,
    val weekdayMin: Int? = null,
    val weekendMin: Int? = null,
    val on: Boolean? = null,
    val bedtimeMin: Int? = null,
)

/** Null for an unknown type, a missing field or a number out of range. */
fun CommandDto.toCommand(): Command? = when (type) {
    "APPROVE" -> Command.Approve
    "DENY" -> Command.Deny
    "LOCK_NOW" -> Command.LockNow
    "UNLOCK" -> Command.Unlock
    "ENTER_PARENT_MODE" -> Command.EnterParentMode
    "EXIT_PARENT_MODE" -> Command.ExitParentMode
    "RESET_DAY" -> Command.ResetDay
    "ADJUST_TIME" -> adjustTime()
    "TRANSFER_USED" -> transferUsed()
    "SET_LIMIT" -> setLimit()
    "SET_BEDTIME" -> setBedtime()
    "SET_APPROVAL_REQUIRED" -> on?.let { Command.SetApprovalRequired(it) }
    else -> null
}

private fun CommandDto.adjustTime(): Command? {
    val delta = deltaMin?.takeIf { it in -MAX_DELTA_MIN..MAX_DELTA_MIN } ?: return null
    return Command.AdjustTime(child ?: return null, delta)
}

private fun CommandDto.transferUsed(): Command? =
    Command.TransferUsed(from ?: return null, to ?: return null, minutes ?: return null)

private fun CommandDto.setLimit(): Command? {
    val weekday = weekdayMin?.takeIf { it in 0..MAX_LIMIT_MIN } ?: return null
    val weekend = weekendMin?.takeIf { it in 0..MAX_LIMIT_MIN } ?: return null
    return Command.SetLimit(child ?: return null, DailyLimit(weekday, weekend))
}

// `on` false turns the bedtime off; true needs the time.
private fun CommandDto.setBedtime(): Command? = when (on) {
    false -> Command.SetBedtime(null)
    true -> bedtimeMin?.takeIf { it in BEDTIME_RANGE }?.let { Command.SetBedtime(it) }
    null -> null
}

fun TimerState.toDto(): StateDto {
    val (name, viewers) = when (val current = session) {
        Session.Choosing -> "CHOOSING" to emptySet()
        is Session.WaitingApproval -> "WAITING_APPROVAL" to current.viewers
        is Session.Watching -> "WATCHING" to current.viewers
        is Session.TimeUp -> "TIME_UP" to current.expired
        Session.Locked -> "LOCKED" to emptySet()
        Session.Bedtime -> "BEDTIME" to emptySet()
        is Session.ParentMode -> "PARENT_MODE" to emptySet()
    }
    return StateDto(
        session = name,
        viewers = viewers.sorted(),
        approvalRequired = settings.approvalRequired,
        bedtimeMin = settings.bedtimeMin,
        bedtimeSkipped = bedtimeSkipped != null,
        clockBehind = clockBehind,
        kids = ChildId.entries.map { child ->
            val limit = settings.limits.getValue(child)
            KidDto(
                id = child,
                name = child.displayName,
                remainingSec = remainingSec(settings, budget, child),
                limitTodayMin = limitTodayMin(settings, budget, child),
                weekdayMin = limit.weekdayMin,
                weekendMin = limit.weekendMin,
            )
        },
        history = recentDays(history, budget).map { day ->
            DayDto(day.day, ChildId.entries.associateWith { day.usedSec[it] ?: 0 })
        },
    )
}

private val ChildId.displayName: String
    get() = when (this) {
        ChildId.CHI -> "Coca"
        ChildId.EM -> "Sóc"
    }
