package com.orbytedev.tvtimer.core

import com.orbytedev.tvtimer.core.ChildId.CHI
import com.orbytedev.tvtimer.core.ChildId.EM
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

private val MONDAY: LocalDate = LocalDate.of(2027, 1, 4)

/** The Monday limits of [defaultSettings], which an ended day keeps with it. */
private val ALLOWED = mapOf(CHI to 3600L, EM to 1800L)
private val NO_BONUS = mapOf(CHI to 0L, EM to 0L)

/** An ended day as it is kept, with nothing added by a parent unless said. */
private fun ended(
    day: String,
    used: Map<ChildId, Long>,
    allowed: Map<ChildId, Long> = ALLOWED,
    bonus: Map<ChildId, Long> = NO_BONUS,
) = DayUsage(day, used, allowed, limitSec = ALLOWED, bonusSec = bonus)

class HistoryTest {
    private fun state(day: LocalDate = MONDAY, history: List<DayUsage> = emptyList()) = TimerState(
        settings = defaultSettings(),
        budget = Budget(day.toString(), usedSec = mapOf(CHI to 600L, EM to 300L), bonusSec = emptyMap()),
        session = Session.Choosing,
        history = history,
    )

    private fun usage(day: LocalDate, chiSec: Long = 60) = DayUsage(day.toString(), mapOf(CHI to chiSec))

    @Test
    fun `a new day keeps what was watched the day before`() {
        val next = tick(state(), 1, MONDAY.plusDays(1)).state
        assertEquals(listOf(ended("2027-01-04", mapOf(CHI to 600L, EM to 300L))), next.history)
    }

    @Test
    fun `the same day adds nothing`() {
        assertEquals(emptyList<DayUsage>(), tick(state(), 1, MONDAY).state.history)
    }

    @Test
    fun `no ended day is ever dropped`() {
        val history = (400L downTo 1L).map { usage(MONDAY.minusDays(it)) }
        val next = tick(state(history = history), 1, MONDAY.plusDays(1)).state
        assertEquals((400L downTo 0L).map { MONDAY.minusDays(it).toString() }, next.history.map { it.day })
    }

    @Test
    fun `a clock far ahead hides the real days but does not erase them`() {
        val next = tick(state(history = listOf(usage(MONDAY.minusDays(1)))), 1, MONDAY.plusDays(400)).state
        assertEquals(listOf("2027-01-03", "2027-01-04"), next.history.map { it.day })
    }

    @Test
    fun `shown days are the last seven, today included`() {
        val history = (6L downTo 1L).map { usage(MONDAY.minusDays(it)) }
        val shown = recentDays(history, state().budget)
        assertEquals((6L downTo 0L).map { MONDAY.minusDays(it).toString() }, shown.map { it.day })
        assertEquals(mapOf(CHI to 600L, EM to 300L), shown.last().usedSec)
    }

    @Test
    fun `an older record makes the window start a week back, even with the TV off since`() {
        val shown = recentDays(listOf(usage(MONDAY.minusDays(10))), state().budget)
        assertEquals(listOf(DayUsage("2026-12-29", emptyMap()), DayUsage("2027-01-04", mapOf(CHI to 600L, EM to 300L))), shown)
    }

    @Test
    fun `a restart on a later day keeps the saved day in the history`() {
        val saved = PersistedState(defaultSettings(), state().budget, locked = false, history = listOf(usage(MONDAY.minusDays(1))))
        val restored = restore(saved, MONDAY.plusDays(1))
        assertEquals(listOf("2027-01-03", "2027-01-04"), restored.history.map { it.day })
    }

    @Test
    fun `resetting a day from a wrong clock keeps what was watched today`() {
        // Coca xem 10 phút hôm thứ Hai, đồng hồ nhảy sang thứ Tư, xem thêm, rồi đồng hồ đúng lại.
        val history = listOf(DayUsage(MONDAY.toString(), mapOf(CHI to 500L)), usage(MONDAY.plusDays(1)))
        val wrong = state(day = MONDAY.plusDays(2), history = history).copy(clockBehind = true)
        val reset = reduce(wrong, Command.ResetDay, MONDAY).state
        assertEquals(listOf(ended(MONDAY.toString(), mapOf(CHI to 1160L, EM to 300L))), reset.history)
        assertEquals(emptyMap<ChildId, Long>(), reset.budget.usedSec)
    }

    @Test
    fun `time kept by a reset and time watched after it show as one day`() {
        val shown = recentDays(listOf(usage(MONDAY, chiSec = 100)), state().budget)
        assertEquals(listOf(DayUsage(MONDAY.toString(), mapOf(CHI to 700L, EM to 300L))), shown)
        val next = tick(state(history = listOf(usage(MONDAY, chiSec = 100))), 1, MONDAY.plusDays(1)).state
        assertEquals(shown.map { ended(it.day, it.usedSec) }, next.history)
    }

    @Test
    fun `an ended day keeps what was allowed, added minutes included`() {
        val added = reduce(state(), Command.AdjustTime(CHI, 15), MONDAY).state
        val next = tick(added, 1, MONDAY.plusDays(1)).state
        assertEquals(mapOf(CHI to 4500L, EM to 1800L), next.history.single().allowedSec)
    }

    @Test
    fun `resetting a day keeps time filed under an earlier wrong date`() {
        // Đồng hồ sai hai lần: thứ Ba xem 100 giây, rồi sang thứ Tư, sau đó đúng lại thứ Hai.
        val wrong = state(day = MONDAY.plusDays(2), history = listOf(usage(MONDAY.plusDays(1), chiSec = 100)))
            .copy(clockBehind = true)
        val reset = reduce(wrong, Command.ResetDay, MONDAY).state
        assertEquals(listOf(ended(MONDAY.toString(), mapOf(CHI to 700L, EM to 300L))), reset.history)
    }

    @Test
    fun `an ended day keeps the limit and the added minutes apart`() {
        val added = reduce(state(), Command.AdjustTime(CHI, 15), MONDAY).state
        val day = tick(added, 1, MONDAY.plusDays(1)).state.history.single()
        assertEquals(ALLOWED, day.limitSec)
        assertEquals(mapOf(CHI to 900L, EM to 0L), day.bonusSec)
    }

    @Test
    fun `watched time is filed under the hour it was watched`() {
        val watching = state().copy(session = Session.Watching(setOf(CHI)))
        val morning = tick(watching, 30, MONDAY, LocalTime.of(7, 59)).state
        val later = tick(morning, 20, MONDAY, LocalTime.of(20, 0)).state
        val day = tick(later, 1, MONDAY.plusDays(1)).state.history.single()
        assertEquals(mapOf(CHI to mapOf(7 to 30L, 20 to 20L)), day.hourSec)
    }

    @Test
    fun `a clock that is behind records no hour`() {
        val watching = state(day = MONDAY.plusDays(2)).copy(session = Session.Watching(setOf(CHI)))
        val next = tick(watching, 30, MONDAY).state
        assertEquals(630L, next.budget.usedSec[CHI])
        assertEquals(emptyMap<ChildId, Map<Int, Long>>(), next.budget.hourSec)
    }

    @Test
    fun `moving watched time to the other child moves the latest hours with it`() {
        val start = state().copy(
            budget = Budget(
                MONDAY.toString(),
                usedSec = mapOf(CHI to 1500L),
                bonusSec = emptyMap(),
                hourSec = mapOf(CHI to mapOf(8 to 1000L, 19 to 500L)),
            ),
        )
        val moved = reduce(start, Command.TransferUsed(CHI, EM, 15), MONDAY).state.budget
        assertEquals(mapOf(CHI to mapOf(8 to 600L), EM to mapOf(19 to 500L, 8 to 400L)), moved.hourSec)
    }

    @Test
    fun `all days end with today as it stands, and leave out days after it`() {
        val history = listOf(usage(MONDAY.minusDays(30)), usage(MONDAY.plusDays(5)))
        val today = reduce(state(), Command.AdjustTime(CHI, 15), MONDAY).state
        val days = allDays(history, today.settings, today.budget)
        assertEquals(listOf("2026-12-05", "2027-01-04"), days.map { it.day })
        assertEquals(
            ended("2027-01-04", mapOf(CHI to 600L, EM to 300L), mapOf(CHI to 4500L, EM to 1800L), mapOf(CHI to 900L, EM to 0L)),
            days.last(),
        )
    }

    @Test
    fun `a day counted by a clock that was never set is not kept`() {
        val unset = LocalDate.of(1970, 1, 1)
        val synced = tick(state(day = unset), 1, MONDAY).state
        assertEquals(emptyList<DayUsage>(), synced.history)

        // Bản trước có thể đã lưu một ngày như vậy.
        val days = allDays(listOf(usage(unset)), synced.settings, synced.budget)
        assertEquals(listOf("2027-01-04"), days.map { it.day })
    }
}
