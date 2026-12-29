package com.orbytedev.tvtimer.core

import java.time.DayOfWeek
import java.time.LocalDate

private const val STAR_SEC = 15 * 60L
private const val MAX_STARS = 8

/** How many days [recentDays] covers, today included. */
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
    return budget.copy(usedSec = used, hourSec = moveHours(budget.hourSec, from, to, seconds)) to CommandResult.Ok
}

/** Adds [seconds] watched by [child] during [hour]. */
fun recordHour(budget: Budget, child: ChildId, hour: Int, seconds: Long): Budget {
    if (seconds <= 0) return budget
    val hours = budget.hourSec[child].orEmpty()
    return budget.copy(hourSec = budget.hourSec + (child to hours + (hour to (hours[hour] ?: 0) + seconds)))
}

/** Moves the [seconds] watched last from one child's hours to the other's. */
private fun moveHours(
    hourSec: Map<ChildId, Map<Int, Long>>,
    from: ChildId,
    to: ChildId,
    seconds: Long,
): Map<ChildId, Map<Int, Long>> {
    val source = hourSec[from].orEmpty().toMutableMap()
    val target = hourSec[to].orEmpty().toMutableMap()
    var left = seconds
    for (hour in source.keys.sortedDescending()) {
        val moved = minOf(left, source.getValue(hour))
        if (moved <= 0) break
        source[hour] = source.getValue(hour) - moved
        target[hour] = (target[hour] ?: 0) + moved
        left -= moved
    }
    return hourSec + (from to source.filterValues { it > 0 }) + (to to target)
}

/** A fresh budget once a later day starts. An earlier date keeps the budget as it is. */
fun rollDay(budget: Budget, today: LocalDate): Budget =
    if (today.isAfter(LocalDate.parse(budget.day))) {
        Budget(today.toString(), usedSec = emptyMap(), bonusSec = emptyMap())
    } else {
        budget
    }

/** [history] with [ended] added. No day is ever dropped. */
fun recordDay(history: List<DayUsage>, settings: Settings, ended: Budget): List<DayUsage> =
    // A day counted before the clock was ever set has no real date. Kept, it would pass for the first day on record.
    if (isDated(ended.day)) mergeDays(history + dayOf(settings, ended)) else history

private fun isDated(day: String) = LocalDate.parse(day).year >= EARLIEST_SYNCED_YEAR

/**
 * Every day on record up to the day of [budget], that day included, oldest first. Days a wrong clock filed later than
 * that are left out.
 */
fun allDays(history: List<DayUsage>, settings: Settings, budget: Budget): List<DayUsage> {
    val now = dayOf(settings, budget)
    val days = mergeDays(history + now).filter { it.day == budget.day || (it.day < budget.day && isDated(it.day)) }
    // Today's allowance still changes, so what the history holds for today, after a reset, does not count.
    return days.map {
        if (it.day == budget.day) {
            it.copy(allowedSec = now.allowedSec, limitSec = now.limitSec, bonusSec = now.bonusSec)
        } else {
            it
        }
    }
}

private fun dayOf(settings: Settings, budget: Budget) = DayUsage(
    day = budget.day,
    usedSec = budget.usedSec,
    allowedSec = ChildId.entries.associateWith { allowedSec(settings, budget, it) },
    limitSec = ChildId.entries.associateWith { limitSec(settings, budget, it) },
    bonusSec = ChildId.entries.associateWith { budget.bonusSec[it] ?: 0 },
    hourSec = budget.hourSec,
)

/**
 * The days to show for the week ending on the day of [budget], oldest first. When anything older was recorded, the
 * list starts at the first day of that week, so that days with the TV off still count.
 */
fun recentDays(history: List<DayUsage>, budget: Budget): List<DayUsage> {
    val today = LocalDate.parse(budget.day)
    val oldest = today.minusDays(HISTORY_DAYS - 1L)
    // The history is in order and keeps growing, and this runs at every poll from a phone: only its end is read.
    val before = history.indexOfLast { it.day < oldest.toString() }
    val all = mergeDays(history.subList(before + 1, history.size) + DayUsage(budget.day, budget.usedSec))
    val shown = all.filter { LocalDate.parse(it.day) in oldest..today }
    val older = before >= 0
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
            entries.map { it.usedSec }.combine { it.sum() },
            entries.map { it.allowedSec }.combine { it.max() },
            entries.map { it.limitSec }.combine { it.max() },
            entries.map { it.bonusSec }.combine { it.max() },
            entries.map { it.hourSec }.combine { hours -> hours.combine { it.sum() } },
        )
    }

/** One map with the keys of all of these, [join] making one value out of those under the same key. */
private fun <K, V> List<Map<K, V>>.combine(join: (List<V>) -> V): Map<K, V> =
    flatMap { it.entries }.groupBy({ it.key }, { it.value }).mapValues { join(it.value) }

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
