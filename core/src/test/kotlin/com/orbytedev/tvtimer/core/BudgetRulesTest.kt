package com.orbytedev.tvtimer.core

import com.orbytedev.tvtimer.core.ChildId.CHI
import com.orbytedev.tvtimer.core.ChildId.EM
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetRulesTest {
    private val settings = defaultSettings()
    private val friday = LocalDate.of(2027, 1, 1)
    private val saturday = LocalDate.of(2027, 1, 2)
    private val sunday = LocalDate.of(2027, 1, 3)

    private fun budget(day: LocalDate = friday) = Budget(day.toString(), emptyMap(), emptyMap())

    private fun left(budget: Budget, child: ChildId) = remainingSec(settings, budget, child)

    @Test
    fun weekdayAndWeekendHaveTheirOwnLimit() {
        assertEquals(3600, left(budget(friday), CHI))
        assertEquals(5400, left(budget(saturday), CHI))
        assertEquals(5400, left(budget(sunday), CHI))
        assertEquals(1800, left(budget(friday), EM))
    }

    @Test
    fun watchingTogetherChargesEachViewer() {
        val after = charge(settings, budget(), setOf(CHI, EM), 600)

        assertEquals(3000, left(after, CHI))
        assertEquals(1200, left(after, EM))
    }

    @Test
    fun chargingOneChildLeavesTheOtherAlone() {
        val after = charge(settings, budget(), setOf(CHI), 600)

        assertEquals(1800, left(after, EM))
    }

    @Test
    fun chargeNeverGoesPastTheBudget() {
        val empty = charge(settings, budget(), setOf(CHI), 4000)
        assertEquals(0, left(empty, CHI))

        assertEquals(900, left(adjust(settings, empty, CHI, 15), CHI))
    }

    @Test
    fun takingAwayMoreThanIsLeftStopsAtZero() {
        val tenLeft = charge(settings, budget(), setOf(CHI), 3000)

        val none = adjust(settings, tenLeft, CHI, -15)
        assertEquals(0, left(none, CHI))
        assertEquals(900, left(adjust(settings, none, CHI, 15), CHI))
    }

    @Test
    fun addingTimeAfterTheLimitWasLoweredGivesTheWholeAmount() {
        val watched = charge(settings, budget(), setOf(CHI), 2700)
        val lowered = settings.copy(limits = settings.limits + (CHI to DailyLimit(30, 30)))
        assertEquals(0, remainingSec(lowered, watched, CHI))

        assertEquals(900, remainingSec(lowered, adjust(lowered, watched, CHI, 15), CHI))
    }

    @Test
    fun minutesAddedUnderALoweredLimitAreNotPaidOutTwiceWhenItIsRaisedAgain() {
        val watched = charge(settings, budget(), setOf(CHI), 2700)
        val lowered = settings.copy(limits = settings.limits + (CHI to DailyLimit(30, 30)))

        val added = adjust(lowered, watched, CHI, 15)

        assertEquals(900, remainingSec(lowered, added, CHI))
        assertEquals(1800, left(added, CHI))
    }

    @Test
    fun takingBackMinutesAddedUnderALoweredLimitRestoresTheOldBudget() {
        val watched = charge(settings, budget(), setOf(CHI), 2700)
        val lowered = settings.copy(limits = settings.limits + (CHI to DailyLimit(30, 30)))

        val takenBack = adjust(lowered, adjust(lowered, watched, CHI, 15), CHI, -15)

        assertEquals(0, remainingSec(lowered, takenBack, CHI))
        assertEquals(900, left(takenBack, CHI))
    }

    @Test
    fun loweringTheLimitAgainAlsoCutsMinutesAddedUnderALoweredLimit() {
        fun limit(minutes: Int) = settings.copy(limits = settings.limits + (CHI to DailyLimit(minutes, minutes)))
        val watched = charge(settings, budget(), setOf(CHI), 2700)

        val added = adjust(limit(30), watched, CHI, 15)

        assertEquals(300, remainingSec(limit(20), added, CHI))
        assertEquals(0, remainingSec(limit(10), added, CHI))
        assertEquals(900, remainingSec(limit(45), added, CHI))
        assertEquals(900, remainingSec(limit(10), adjust(limit(10), added, CHI, 15), CHI))
    }

    @Test
    fun transferMovesUsedTimeFromOneChildToTheOther() {
        val watched = charge(settings, budget(), setOf(CHI), 1200)

        val (after, result) = transferUsed(settings, watched, CHI, EM, 15)

        assertEquals(CommandResult.Ok, result)
        assertEquals(3300, left(after, CHI))
        assertEquals(900, left(after, EM))
    }

    @Test
    fun transferIsRejectedWhenTheReceiverHasTooLittleLeft() {
        val start = charge(settings, charge(settings, budget(), setOf(CHI), 1200), setOf(EM), 1200)

        val (after, result) = transferUsed(settings, start, CHI, EM, 15)

        assertEquals(CommandResult.Rejected(RejectReason.RECEIVER_NOT_ENOUGH), result)
        assertEquals(start, after)
    }

    @Test
    fun transferIsRejectedWhenTheGiverHasNotWatchedEnough() {
        val start = charge(settings, budget(), setOf(CHI), 300)

        val (after, result) = transferUsed(settings, start, CHI, EM, 15)

        assertEquals(CommandResult.Rejected(RejectReason.NOT_ENOUGH_USED), result)
        assertEquals(start, after)
    }

    @Test
    fun transferToTheSameChildOrOfNoTimeIsNotAllowed() {
        val start = charge(settings, budget(), setOf(CHI), 1200)
        val notAllowed = CommandResult.Rejected(RejectReason.NOT_ALLOWED_NOW)

        assertEquals(start to notAllowed, transferUsed(settings, start, CHI, CHI, 15))
        assertEquals(start to notAllowed, transferUsed(settings, start, CHI, EM, 0))
        assertEquals(start to notAllowed, transferUsed(settings, start, CHI, EM, -15))
    }

    @Test
    fun aNewDayStartsFreshWithoutCarryingLeftovers() {
        val yesterday = adjust(settings, charge(settings, budget(), setOf(CHI), 600), EM, 15)

        val today = rollDay(yesterday, saturday)

        assertEquals(budget(saturday), today)
        assertEquals(5400, left(today, CHI))
    }

    @Test
    fun theSameDayKeepsTheBudget() {
        val used = charge(settings, budget(), setOf(CHI), 600)

        assertEquals(used, rollDay(used, friday))
        assertFalse(isClockBehind(used, friday))
    }

    @Test
    fun aClockThatGoesBackDoesNotRefreshTheBudget() {
        val used = charge(settings, budget(saturday), setOf(CHI), 600)

        for (wrong in listOf(friday, LocalDate.of(1970, 1, 1))) {
            val rolled = rollDay(used, wrong)
            assertEquals(used, rolled)
            assertTrue(isClockBehind(rolled, wrong))
            assertEquals(used, rollDay(rolled, saturday))
        }
        assertFalse(isClockBehind(used, saturday))
    }

    @Test
    fun starsShowQuarterHoursRoundedUp() {
        assertEquals(3 to 4, starsFor(2700, 60))
        assertEquals(4 to 4, starsFor(2760, 60))
        assertEquals(5 to 5, starsFor(4500, 60))
        assertEquals(0 to 2, starsFor(0, 30))
        assertEquals(8 to 8, starsFor(36000, 60))
    }

    @Test
    fun `today's limit is the weekend one on Saturday and Sunday`() {
        for ((day, expected) in listOf("2027-01-01" to 60, "2027-01-02" to 90, "2027-01-03" to 90, "2027-01-04" to 60)) {
            val budget = Budget(day, usedSec = emptyMap(), bonusSec = emptyMap())
            assertEquals(day, expected, limitTodayMin(defaultSettings(), budget, ChildId.CHI))
        }
    }
}
