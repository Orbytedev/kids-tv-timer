package com.orbytedev.tvtimer.core

import java.time.DayOfWeek
import java.time.LocalDate

private const val STAR_SEC = 15 * 60L
private const val MAX_STARS = 8

/** Seconds the child can still watch on the day of [budget]. */
fun remainingSec(settings: Settings, budget: Budget, child: ChildId): Long =
    (quotaSec(settings, budget, child) - budget.used(child)).coerceAtLeast(0)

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
fun adjust(settings: Settings, budget: Budget, child: ChildId, deltaMin: Int): Budget {
    val remaining = remainingSec(settings, budget, child)
    val wanted = (remaining + deltaMin * 60L).coerceAtLeast(0)
    if (wanted == remaining) return budget
    // Solved from the wanted result, so that a limit lowered below the used time does not eat added minutes.
    val bonus = wanted + budget.used(child) - limitSec(settings, budget, child)
    return budget.copy(bonusSec = budget.bonusSec + (child to bonus))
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

private fun quotaSec(settings: Settings, budget: Budget, child: ChildId): Long =
    limitSec(settings, budget, child) + (budget.bonusSec[child] ?: 0)
