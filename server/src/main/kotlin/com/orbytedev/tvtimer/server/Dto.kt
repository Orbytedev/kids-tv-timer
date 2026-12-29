package com.orbytedev.tvtimer.server

import com.orbytedev.tvtimer.core.BEDTIME_RANGE
import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.core.Command
import com.orbytedev.tvtimer.core.DailyLimit
import com.orbytedev.tvtimer.core.Session
import com.orbytedev.tvtimer.core.TimerState
import com.orbytedev.tvtimer.core.UpdateError
import com.orbytedev.tvtimer.core.UpdatePhase
import com.orbytedev.tvtimer.core.UpdateStatus
import com.orbytedev.tvtimer.core.allDays
import com.orbytedev.tvtimer.core.allowedSec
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

/** Đăng xuất mọi máy: PIN đang dùng và PIN mới. */
@Serializable
data class ChangePinDto(val pin: String, val newPin: String)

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
data class DayDto(
    val day: String,
    val usedSec: Map<ChildId, Long>,
    /** Left out for a day saved before this was kept. */
    val allowedSec: Map<ChildId, Long> = emptyMap(),
    /** Added minutes, in seconds. Only in [HistoryDto], and left out for a day saved before this was kept. */
    val bonusSec: Map<ChildId, Long> = emptyMap(),
)

/** Every day on record, oldest first; the last one is the day now being counted. */
@Serializable
data class HistoryDto(val days: List<DayDto>)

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

@Serializable
data class UpdateDto(val current: String, val latest: String?, val phase: UpdatePhase, val error: UpdateError?)

fun UpdateStatus.toDto() = UpdateDto(currentVersion, latestVersion, phase, error)

/** Which fields are needed depends on [type]. */
@Serializable
data class CommandDto(
    val type: String,
    val child: ChildId? = null,
    val deltaMin: Int? = null,
    val seconds: Int? = null,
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
    "SWITCH_VIEWER" -> child?.let { Command.SwitchViewer(it) }
    "APPROVE" -> Command.Approve
    "DENY" -> Command.Deny
    "LOCK_NOW" -> Command.LockNow
    "UNLOCK" -> Command.Unlock
    "ENTER_PARENT_MODE" -> Command.EnterParentMode
    "EXIT_PARENT_MODE" -> Command.ExitParentMode
    "RESET_DAY" -> Command.ResetDay
    "ADJUST_TIME" -> adjustTime()
    "RESTORE_TIME" -> restoreTime()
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

private fun CommandDto.restoreTime(): Command? {
    val restored = seconds?.takeIf { it in 1..MAX_DELTA_MIN * 60 } ?: return null
    return Command.RestoreTime(child ?: return null, restored)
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
        // Who unlocking goes back to.
        Session.Locked -> "LOCKED" to lockedViewers
        Session.Bedtime -> "BEDTIME" to lockedViewers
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
            // Today's allowance still changes, so it is worked out here and not read from the history.
            val allowed = if (day.day == budget.day) {
                ChildId.entries.associateWith { allowedSec(settings, budget, it) }
            } else {
                day.allowedSec
            }
            DayDto(day.day, ChildId.entries.associateWith { day.usedSec[it] ?: 0 }, allowed)
        },
    )
}

fun TimerState.toHistoryDto() = HistoryDto(
    allDays(history, settings, budget).map { day ->
        DayDto(
            day.day,
            ChildId.entries.associateWith { day.usedSec[it] ?: 0 },
            day.allowedSec,
            day.bonusSec,
        )
    },
)

/**
 * The whole history as a spreadsheet, one line per child per day, in minutes. Minutes by the hour are only here, the
 * phone page does not show them. A cell is empty where nothing was recorded.
 */
fun TimerState.toCsv(): String {
    val header = listOf("Ngày", "Bé", "Đã xem (phút)", "Mức được xem (phút)", "Mức đặt (phút)", "Cộng trừ (phút)") +
        (0..23).map { "${it}h" }
    val rows = allDays(history, settings, budget).flatMap { day ->
        ChildId.entries.map { child ->
            val used = day.usedSec[child] ?: 0
            // Hours that do not add up to the time watched are left out: part of it was counted before the hours
            // were kept, or while the clock was wrong.
            val byHour = day.hourSec[child].orEmpty()
            val hoursKnown = byHour.values.sum() >= used
            listOf(day.day, child.displayName, minutes(used)) +
                listOf(day.allowedSec[child], day.limitSec[child], day.bonusSec[child]).map { it?.let(::minutes).orEmpty() } +
                (0..23).map { hour -> if (hoursKnown) minutes(byHour[hour] ?: 0) else "" }
        }
    }
    // The mark at the start is how Excel knows that the file is UTF-8.
    return "\uFEFF" + (listOf(header) + rows).joinToString("") { it.joinToString(",") + "\r\n" }
}

private fun minutes(seconds: Long) = (seconds / 60).toString()

private val ChildId.displayName: String
    get() = when (this) {
        ChildId.CHI -> "Coca"
        ChildId.EM -> "Sóc"
    }
