package com.orbytedev.tvtimer.core

import java.time.LocalDate

private const val PARENT_IDLE_LIMIT_SEC = 30 * 60L
private val WARNING_MINUTES = listOf(5, 1)

data class Reduction(val state: TimerState, val result: CommandResult)

data class TickResult(val state: TimerState, val warnings: List<Int>)

/** Applies one command. A rejected command gives [state] back as it was. */
fun reduce(state: TimerState, command: Command, today: LocalDate): Reduction {
    val current = state.onDay(today)
    val session = current.session
    val next = when (command) {
        is Command.Select -> current.moveTo(
            if (session == Session.Choosing && command.viewers.isNotEmpty()) current.afterSelect(command.viewers) else null,
        )

        Command.Approve -> current.moveTo((session as? Session.WaitingApproval)?.let { Session.Watching(it.viewers) })

        Command.Deny -> current.moveTo(Session.Choosing.takeIf { session is Session.WaitingApproval })
            ?.copy(notice = Notice.DENIED)

        Command.ChangeViewer -> current.moveTo(Session.Choosing.takeIf { session != Session.Locked })

        Command.LockNow -> current.moveTo(Session.Locked)
        Command.Unlock -> current.moveTo(Session.Choosing.takeIf { session == Session.Locked })
        Command.EnterParentMode -> current.moveTo(Session.ParentMode())
        Command.ExitParentMode -> current.moveTo(Session.Choosing.takeIf { session is Session.ParentMode })
        Command.ParentActivity -> current.moveTo(Session.ParentMode().takeIf { session is Session.ParentMode })

        Command.ScreenOff, Command.ScreenOn ->
            current.moveTo(if (session == Session.Locked) Session.Locked else Session.Choosing)

        is Command.AdjustTime ->
            current.copy(budget = adjust(current.settings, current.budget, command.child, command.deltaMin))

        is Command.TransferUsed -> {
            val (budget, result) =
                transferUsed(current.settings, current.budget, command.from, command.to, command.minutes)
            if (result is CommandResult.Rejected) return Reduction(state, result)
            current.copy(budget = budget)
        }

        is Command.SetLimit -> current.copy(
            settings = current.settings.copy(limits = current.settings.limits + (command.child to command.limit)),
        )

        is Command.SetApprovalRequired -> current.copy(settings = current.settings.copy(approvalRequired = command.on))

        Command.ResetDay ->
            if (current.clockBehind) {
                current.copy(budget = freshBudget(today), clockBehind = false)
            } else {
                null
            }
    }
    return if (next == null) {
        Reduction(state, CommandResult.Rejected(RejectReason.NOT_ALLOWED_NOW))
    } else {
        Reduction(next, CommandResult.Ok)
    }
}

/** Lets [elapsedSec] pass. Only watching costs time, and only parent mode can sit idle. */
fun tick(state: TimerState, elapsedSec: Long, today: LocalDate): TickResult {
    val current = state.onDay(today)
    return when (val session = current.session) {
        is Session.Watching -> current.watch(session.viewers, elapsedSec)
        is Session.ParentMode -> {
            val idle = session.idleSec + elapsedSec.coerceAtLeast(0)
            val next = if (idle >= PARENT_IDLE_LIMIT_SEC) Session.Choosing else Session.ParentMode(idle)
            TickResult(current.copy(session = next), emptyList())
        }
        else -> TickResult(current, emptyList())
    }
}

/** The state to start from after the app or the TV restarts. */
fun restore(saved: PersistedState?, today: LocalDate): TimerState = TimerState(
    settings = saved?.settings ?: defaultSettings(),
    budget = saved?.budget ?: freshBudget(today),
    session = if (saved?.locked == true) Session.Locked else Session.Choosing,
).onDay(today)

private fun freshBudget(today: LocalDate) = Budget(today.toString(), usedSec = emptyMap(), bonusSec = emptyMap())

private fun TimerState.onDay(today: LocalDate): TimerState {
    val rolled = rollDay(budget, today)
    return copy(budget = rolled, clockBehind = isClockBehind(rolled, today))
}

/** Null when [next] is null, so the command is not allowed. A notice belongs to the screen it was shown on. */
private fun TimerState.moveTo(next: Session?): TimerState? = next?.let { copy(session = it, notice = null) }

private fun TimerState.afterSelect(viewers: Set<ChildId>): Session {
    val expired = expiredAmong(viewers)
    return when {
        expired.isNotEmpty() -> Session.TimeUp(expired, canContinue = viewers - expired)
        settings.approvalRequired -> Session.WaitingApproval(viewers)
        else -> Session.Watching(viewers)
    }
}

private fun TimerState.expiredAmong(viewers: Set<ChildId>): Set<ChildId> =
    viewers.filterTo(mutableSetOf()) { remainingSec(settings, budget, it) == 0L }

private fun TimerState.watch(viewers: Set<ChildId>, elapsedSec: Long): TickResult {
    val before = leastRemainingSec(viewers)
    val charged = copy(budget = charge(settings, budget, viewers, elapsedSec))
    val expired = charged.expiredAmong(viewers)
    if (expired.isNotEmpty()) {
        val timeUp = Session.TimeUp(expired, canContinue = viewers - expired)
        return TickResult(charged.copy(session = timeUp), emptyList())
    }
    val after = charged.leastRemainingSec(viewers)
    val warnings = WARNING_MINUTES.filter { before > it * 60L && after <= it * 60L }
    return TickResult(charged, warnings)
}

private fun TimerState.leastRemainingSec(viewers: Set<ChildId>): Long =
    viewers.minOf { remainingSec(settings, budget, it) }
