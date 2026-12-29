package com.orbytedev.tvtimer.core

import java.time.DayOfWeek
import java.time.LocalDate

private const val STAR_SEC = 15 * 60L
private const val MAX_STARS = 8

/** How many days the history covers, today included. */
const val HISTORY_DAYS = 7

/** Seconds the child can still watch on the day of [budget]. */
fun remainingSec(settings: Settings, budget: Budget, child: ChildId): Long =
    (allowedSec(settings, budget, child) - budget.used(child)).coerceAtLeast(0)

/** The daily limit that applies on the day of [budget], in minutes. */
fun limitTodayMin(settings: Settings, budget: Budget, child: ChildId): Int {
    val limit = settings.limits.getValue(child)
    val weekend = LocalDate.parse(budget.day).dayOfWeek in setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
    return if (weekend) limit.weekendMin else limit.weekdayMin
}

/** Records watching time, never more than what each viewer has left. */
fun charge(settings: Settings, budget: Budget, viewers: Set<ChildId>, elapsedSec: Long): Budget {
    val used = viewers.associateWith { child ->
        budget.used(child) + elapsedSec.coerceIn(0, remainingSec(settings, budget, child))
    }
    return budget.copy(usedSec = budget.usedSec + used)
}

/** Adds or takes away minutes. What is left afterwards is never below zero. */
fun adjust(settings: Settings, budget: Budget, child: ChildId, deltaMin: Int): Budget =
    adjustSec(settings, budget, child, deltaMin * 60L)

/** [adjust] in seconds. */
fun adjustSec(settings: Settings, budget: Budget, child: ChildId, deltaSec: Long): Budget {
    val delta = deltaSec.coerceAtLeast(-remainingSec(settings, budget, child))
    if (delta == 0L) return budget
    val bonus = budget.bonusSec[child] ?: 0
    // A limit lowered below the used time must not eat the added minutes. Keeping this apart from the bonus
    // means that raising the limit again does not give the difference a second time.
    val overdrawn = delta > 0 && budget.used(child) > allowedSec(settings, budget, child)
    val floors = if (overdrawn) {
        val floor = LimitFloor(floorSec = budget.used(child) - bonus, limitSec = limitSec(settings, budget, child))
        budget.floors + (child to floor)
    } else {
        budget.floors
    }
    return budget.copy(bonusSec = budget.bonusSec + (child to bonus + delta), floors = floors)
}

/** Moves time already counted against [from] over to [to], when it turns out [to] was the one watching. */
fun transferUsed(
    settings: Settings,
    budget: Budget,
    from: ChildId,
    to: ChildId,
    minutes: Int,
): Pair<Budget, CommandResult> {
    val seconds = minutes * 60L
    val reason = when {
        from == to || minutes <= 0 -> RejectReason.NOT_ALLOWED_NOW
        budget.used(from) < seconds -> RejectReason.NOT_ENOUGH_USED
        remainingSec(settings, budget, to) < seconds -> RejectReason.RECEIVER_NOT_ENOUGH
        else -> null
    }
    if (reason != null) return budget to CommandResult.Rejected(reason)
    val used = budget.usedSec +
        (from to budget.used(from) - seconds) +
        (to to budget.used(to) + seconds)
    return budget.copy(usedSec = used) to CommandResult.Ok
}

/** A fresh budget once a later day starts. An earlier date keeps the budget as it is. */
fun rollDay(budget: Budget, today: LocalDate): Budget =
    if (today.isAfter(LocalDate.parse(budget.day))) {
        Budget(today.toString(), usedSec = emptyMap(), bonusSec = emptyMap())
    } else {
        budget
    }

/**
 * [history] with [ended] added. Trimmed by count and not by date: a TV clock that jumps ahead must not erase days.
 */
fun recordDay(history: List<DayUsage>, settings: Settings, ended: Budget): List<DayUsage> {
    val allowed = ChildId.entries.associateWith { allowedSec(settings, ended, it) }
    return mergeDays(history + DayUsage(ended.day, ended.usedSec, allowed)).takeLast(HISTORY_DAYS)
}

/**
 * The days to show for the week ending on the day of [budget], oldest first. When anything older was recorded, the
 * list starts at the first day of that week, so that days with the TV off still count.
 */
fun recentDays(history: List<DayUsage>, budget: Budget): List<DayUsage> {
    val today = LocalDate.parse(budget.day)
    val oldest = today.minusDays(HISTORY_DAYS - 1L)
    val all = mergeDays(history + DayUsage(budget.day, budget.usedSec))
    val shown = all.filter { LocalDate.parse(it.day) in oldest..today }
    val older = all.any { LocalDate.parse(it.day).isBefore(oldest) }
    return if (older && shown.first().day != oldest.toString()) {
        listOf(DayUsage(oldest.toString(), emptyMap())) + shown
    } else {
        shown
    }
}

/** One entry per day, oldest first. A day can be there twice after [Command.ResetDay]. */
private fun mergeDays(days: List<DayUsage>): List<DayUsage> =
    days.groupBy { it.day }.toSortedMap().map { (day, entries) ->
        DayUsage(
            day,
            entries.flatMap { it.usedSec.entries }.groupBy({ it.key }, { it.value }).mapValues { it.value.sum() },
            entries.flatMap { it.allowedSec.entries }.groupBy({ it.key }, { it.value }).mapValues { it.value.max() },
        )
    }

fun isClockBehind(budget: Budget, today: LocalDate): Boolean = today.isBefore(LocalDate.parse(budget.day))

/** Lit and total stars, one star per 15 minutes. */
fun starsFor(remainingSec: Long, limitMin: Int): Pair<Int, Int> {
    val lit = starsCovering(remainingSec)
    return lit to maxOf(starsCovering(limitMin * 60L), lit)
}

private fun starsCovering(seconds: Long): Int =
    ((seconds + STAR_SEC - 1) / STAR_SEC).coerceIn(0, MAX_STARS.toLong()).toInt()

private fun Budget.used(child: ChildId): Long = usedSec[child] ?: 0

private fun limitSec(settings: Settings, budget: Budget, child: ChildId): Long =
    limitTodayMin(settings, budget, child) * 60L

/** Everything the child may watch on the day of [budget], used time included. */
fun allowedSec(settings: Settings, budget: Budget, child: ChildId): Long =
    flooredLimitSec(settings, budget, child) + (budget.bonusSec[child] ?: 0)

private fun flooredLimitSec(settings: Settings, budget: Budget, child: ChildId): Long {
    val limit = limitSec(settings, budget, child)
    val floor = budget.floors[child] ?: return limit
    // Lowering the limit further than it was when the minutes were added takes the difference off again.
    val loweredSince = (floor.limitSec - limit).coerceAtLeast(0)
    return maxOf(limit, floor.floorSec - loweredSince)
}
