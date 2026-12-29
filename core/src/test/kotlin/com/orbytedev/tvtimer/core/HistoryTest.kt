package com.orbytedev.tvtimer.core

import com.orbytedev.tvtimer.core.ChildId.CHI
import com.orbytedev.tvtimer.core.ChildId.EM
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

private val MONDAY: LocalDate = LocalDate.of(2027, 1, 4)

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
        assertEquals(listOf(DayUsage("2027-01-04", mapOf(CHI to 600L, EM to 300L))), next.history)
    }

    @Test
    fun `the same day adds nothing`() {
        assertEquals(emptyList<DayUsage>(), tick(state(), 1, MONDAY).state.history)
    }

    @Test
    fun `only the six days before today are kept`() {
        val history = (6L downTo 1L).map { usage(MONDAY.minusDays(it)) }
        val next = tick(state(history = history), 1, MONDAY.plusDays(1)).state
        assertEquals((5L downTo 0L).map { MONDAY.minusDays(it).toString() }, next.history.map { it.day })
    }

    @Test
    fun `days older than a week are dropped after the TV was off for long`() {
        val next = tick(state(history = listOf(usage(MONDAY.minusDays(1)))), 1, MONDAY.plusDays(10)).state
        assertEquals(emptyList<DayUsage>(), next.history)
    }

    @Test
    fun `a restart on a later day keeps the saved day in the history`() {
        val saved = PersistedState(defaultSettings(), state().budget, locked = false, history = listOf(usage(MONDAY.minusDays(1))))
        val restored = restore(saved, MONDAY.plusDays(1))
        assertEquals(listOf("2027-01-03", "2027-01-04"), restored.history.map { it.day })
    }

    @Test
    fun `resetting a day from a wrong clock leaves no days from the future`() {
        val history = listOf(usage(MONDAY.minusDays(1)), usage(MONDAY.plusDays(1)))
        val wrong = state(day = MONDAY.plusDays(2), history = history).copy(clockBehind = true)
        val reset = reduce(wrong, Command.ResetDay, MONDAY).state
        assertEquals(listOf("2027-01-03"), reset.history.map { it.day })
    }
}
