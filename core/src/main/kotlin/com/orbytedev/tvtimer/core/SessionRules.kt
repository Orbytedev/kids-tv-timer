package com.orbytedev.tvtimer.core

import java.time.LocalDate
import java.time.LocalTime

private const val PARENT_IDLE_LIMIT_SEC = 30 * 60L
private val WARNING_MINUTES = listOf(5, 1)

/** [warnings] are the minute marks the command itself took the viewers past, which [tick] will not report. */
data class Reduction(val state: TimerState, val result: CommandResult, val warnings: List<Int> = emptyList())

data class TickResult(val state: TimerState, val warnings: List<Int>)

/** Applies one command. A rejected command gives [state] back as it was. */
fun reduce(state: TimerState, command: Command, today: LocalDate, time: LocalTime = LocalTime.NOON): Reduction {
    val current = state.onDay(today).atTime(today, time)
    val session = current.session
    val next = when (command) {
        is Command.Select -> current.moveTo(
            if (session == Session.Choosing && command.viewers.isNotEmpty()) current.afterSelect(command.viewers) else null,
        )

        // Never while the screen is off: nobody is watching, and the time would still be counted.
        is Command.SwitchViewer -> current.takeUnless { it.screenOff }?.let {
            if (session == Session.Locked || session == Session.Bedtime) {
                it.copy(lockedViewers = setOf(command.child))
            } else {
                it.moveTo(it.watchOrTimeUp(setOf(command.child)))
            }
        }

        Command.Approve -> current.moveTo((session as? Session.WaitingApproval)?.let { current.watchOrTimeUp(it.viewers) })

        Command.Deny -> current.moveTo(Session.Choosing.takeIf { session is Session.WaitingApproval })
            ?.copy(notice = Notice.DENIED)

        Command.ChangeViewer -> current.moveTo(Session.Choosing.takeIf { session != Session.Locked && session != Session.Bedtime })

        Command.LockNow -> current.moveTo(Session.Locked)?.copy(
            lockedViewers = when (session) {
                is Session.Watching -> session.viewers
                Session.Locked -> current.lockedViewers
                else -> emptySet()
            },
        )

        // Straight back to whoever was watching. The parent unlocking is approval enough, at bedtime too.
        Command.Unlock -> current.moveTo(
            if (session != Session.Locked && session != Session.Bedtime) {
                null
            } else if (current.lockedViewers.isEmpty()) {
                Session.Choosing
            } else {
                current.watchOrTimeUp(current.lockedViewers)
            },
        )?.skipTonight(today, time)

        // A new bedtime counts from now, whatever was allowed under the old one.
        is Command.SetBedtime -> current.copy(
            settings = current.settings.copy(bedtimeMin = command.minute),
            bedtimeSkipped = null,
        )

        Command.EnterParentMode -> current.moveTo(Session.ParentMode())
        Command.ExitParentMode -> current.moveTo(Session.Choosing.takeIf { session is Session.ParentMode })
        Command.ParentActivity -> current.moveTo(Session.ParentMode().takeIf { session is Session.ParentMode })

        Command.ScreenOff, Command.ScreenOn ->
            current.moveTo(if (session == Session.Locked) Session.Locked else Session.Choosing)
                // Someone else may be in front of the TV by the time it is back on.
                ?.copy(lockedViewers = emptySet(), screenOff = command == Command.ScreenOff)

        is Command.AdjustTime ->
            current.copy(budget = adjust(current.settings, current.budget, command.child, command.deltaMin))
                .refreshTimeUp()

        is Command.RestoreTime ->
            current.copy(budget = adjustSec(current.settings, current.budget, command.child, command.seconds.toLong()))
                .refreshTimeUp()

        is Command.TransferUsed -> {
            val (budget, result) =
                transferUsed(current.settings, current.budget, command.from, command.to, command.minutes)
            if (result is CommandResult.Rejected) return Reduction(state, result)
            current.copy(budget = budget).refreshTimeUp()
        }

        is Command.SetLimit -> current.copy(
            settings = current.settings.copy(limits = current.settings.limits + (command.child to command.limit)),
        ).refreshTimeUp()

        is Command.SetApprovalRequired -> current.copy(settings = current.settings.copy(approvalRequired = command.on))

        Command.ResetDay ->
            if (current.clockBehind && today.year >= EARLIEST_SYNCED_YEAR) {
                // What a wrong clock filed under days that have not happened yet, and what the dropped budget
                // counted, was watched all the same, so it goes to today.
                val past = current.history.map {
                    if (LocalDate.parse(it.day).isAfter(today)) it.copy(day = today.toString()) else it
                }
                current.copy(
                    budget = freshBudget(today),
                    clockBehind = false,
                    history = recordDay(past, current.settings, current.budget.copy(day = today.toString())),
                ).refreshTimeUp()
            } else {
                null
            }
    }
    return if (next == null) {
        Reduction(state, CommandResult.Rejected(RejectReason.NOT_ALLOWED_NOW))
    } else {
        val result = next.atTime(today, time).readingBedtime(today, time)
        Reduction(result, CommandResult.Ok, warningsFrom(current, result, today, time))
    }
}

/** Lets [elapsedSec] pass. Only watching costs time, and only parent mode can sit idle. */
fun tick(state: TimerState, elapsedSec: Long, today: LocalDate, time: LocalTime = LocalTime.NOON): TickResult {
    val current = state.onDay(today).atTime(today, time)
    return when (val session = current.session) {
        is Session.Watching -> current.watch(session.viewers, elapsedSec, secondsToBedtime(current, today, time))
            .let { it.copy(state = it.state.recordingHour(current.budget, time).readingBedtime(today, time)) }
        is Session.ParentMode -> {
            val idle = session.idleSec + elapsedSec.coerceAtLeast(0)
            val next = if (idle >= PARENT_IDLE_LIMIT_SEC) Session.Choosing else Session.ParentMode(idle)
            // atTime again: parent mode that runs out at night goes straight to bed.
            TickResult(current.copy(session = next).atTime(today, time), emptyList())
        }
        else -> TickResult(current, emptyList())
    }
}

/** The state to start from after the app or the TV restarts. */
fun restore(saved: PersistedState?, today: LocalDate, time: LocalTime = LocalTime.NOON): TimerState = TimerState(
    settings = saved?.settings ?: defaultSettings(),
    budget = saved?.budget ?: freshBudget(today),
    session = if (saved?.locked == true) Session.Locked else Session.Choosing,
    history = saved?.history.orEmpty(),
    bedtimeSkipped = saved?.bedtimeSkipped,
).onDay(today).atTime(today, time)

private fun freshBudget(today: LocalDate) = Budget(today.toString(), usedSec = emptyMap(), bonusSec = emptyMap())

private fun TimerState.onDay(today: LocalDate): TimerState {
    val rolled = rollDay(budget, today)
    val past = if (rolled.day == budget.day) history else recordDay(history, settings, budget)
    return copy(budget = rolled, clockBehind = isClockBehind(rolled, today), history = past)
}

/** Null when [next] is null, so the command is not allowed. A notice belongs to the screen it was shown on. */
private fun TimerState.moveTo(next: Session?): TimerState? = next?.let { copy(session = it, notice = null) }

private fun TimerState.afterSelect(viewers: Set<ChildId>): Session {
    val session = watchOrTimeUp(viewers)
    val needsApproval = session is Session.Watching && settings.approvalRequired
    return if (needsApproval) Session.WaitingApproval(viewers) else session
}

private fun TimerState.watchOrTimeUp(viewers: Set<ChildId>): Session {
    val expired = expiredAmong(viewers)
    return if (expired.isEmpty()) {
        Session.Watching(viewers)
    } else {
        timeUp(expired)
    }
}

/** Only the most urgent mark, when one command passes several. Nobody is warned about time that is already up. */
private fun warningsFrom(old: TimerState, new: TimerState, today: LocalDate, time: LocalTime): List<Int> {
    val viewers = (new.session as? Session.Watching)?.viewers ?: return emptyList()
    fun TimerState.left() =
        minOf(leastRemainingSec(viewers), toBedtimeSec ?: secondsToBedtime(this, today, time))
    // Someone who has only just started has heard none of the marks, whoever was watching before.
    val same = (old.session as? Session.Watching)?.viewers == viewers
    val before = if (same) old.left() else Long.MAX_VALUE
    val after = minOf(new.leastRemainingSec(viewers), secondsToBedtime(new, today, time))
    if (after == 0L) return emptyList()
    return listOfNotNull(marksPassed(before, after).lastOrNull())
}

private fun marksPassed(beforeSec: Long, afterSec: Long): List<Int> =
    WARNING_MINUTES.filter { beforeSec > it * 60L && afterSec <= it * 60L }

private fun TimerState.expiredAmong(viewers: Set<ChildId>): Set<ChildId> =
    viewers.filterTo(mutableSetOf()) { remainingSec(settings, budget, it) == 0L }

/** Any child with time left can carry on by being picked again, whether or not they were watching. */
private fun TimerState.timeUp(expired: Set<ChildId>): Session =
    Session.TimeUp(expired, canContinue = ChildId.entries.toSet() - expiredAmong(ChildId.entries.toSet()))

/**
 * For commands that change the time left, which can arrive from the phone while the time-up screen is showing.
 * Back to the choice once nobody on that screen is out of time any more.
 */
private fun TimerState.refreshTimeUp(): TimerState {
    val shown = session as? Session.TimeUp ?: return this
    val expired = expiredAmong(shown.expired)
    return copy(session = if (expired.isEmpty()) Session.Choosing else timeUp(expired))
}

/** [bedtimeInSec] is counted from the end of the elapsed time, so the warnings go by whichever ends first. */
private fun TimerState.watch(viewers: Set<ChildId>, elapsedSec: Long, bedtimeInSec: Long): TickResult {
    // Without an earlier reading, the elapsed time is the best guess at what it was.
    val beforeBedtime = toBedtimeSec
        ?: if (bedtimeInSec == Long.MAX_VALUE) bedtimeInSec else bedtimeInSec + elapsedSec.coerceAtLeast(0)
    val before = minOf(leastRemainingSec(viewers), beforeBedtime)
    val charged = copy(budget = charge(settings, budget, viewers, elapsedSec))
    val expired = charged.expiredAmong(viewers)
    if (expired.isNotEmpty()) {
        return TickResult(charged.copy(session = charged.timeUp(expired)), emptyList())
    }
    return TickResult(charged, marksPassed(before, minOf(charged.leastRemainingSec(viewers), bedtimeInSec)))
}

/** Files what was charged since [before] under the hour of [time]. A clock that is behind says nothing about the hour. */
private fun TimerState.recordingHour(before: Budget, time: LocalTime): TimerState {
    if (clockBehind) return this
    val recorded = ChildId.entries.fold(budget) { result, child ->
        val charged = (budget.usedSec[child] ?: 0) - (before.usedSec[child] ?: 0)
        recordHour(result, child, time.hour, charged)
    }
    return copy(budget = recorded)
}

private fun TimerState.leastRemainingSec(viewers: Set<ChildId>): Long =
    viewers.minOf { remainingSec(settings, budget, it) }
