package com.orbytedev.tvtimer.core

import com.orbytedev.tvtimer.core.ChildId.CHI
import com.orbytedev.tvtimer.core.Session.Bedtime
import com.orbytedev.tvtimer.core.Session.Choosing
import com.orbytedev.tvtimer.core.Session.Locked
import com.orbytedev.tvtimer.core.Session.ParentMode
import com.orbytedev.tvtimer.core.Session.TimeUp
import com.orbytedev.tvtimer.core.Session.WaitingApproval
import com.orbytedev.tvtimer.core.Session.Watching
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Test

class BedtimeTest {
    private val friday = LocalDate.of(2027, 1, 1)
    private val saturday = friday.plusDays(1)
    private val evening = LocalTime.of(20, 0)
    private val bedtime = LocalTime.of(21, 0)
    private val night = LocalTime.of(22, 0)
    private val morning = LocalTime.of(6, 0)

    private fun state(session: Session = Choosing, bedtimeMin: Int? = 21 * 60) = TimerState(
        settings = defaultSettings().copy(bedtimeMin = bedtimeMin),
        budget = Budget(friday.toString(), emptyMap(), emptyMap()),
        session = session,
    )

    private fun TimerState.send(command: Command, time: LocalTime, today: LocalDate = friday): TimerState {
        val reduction = reduce(this, command, today, time)
        assertEquals(CommandResult.Ok, reduction.result)
        return reduction.state
    }

    private fun TimerState.at(time: LocalTime, today: LocalDate = friday) = tick(this, 1, today, time).state

    @Test
    fun everyChildSessionGoesToBed() {
        val sessions = listOf(Choosing, WaitingApproval(setOf(CHI)), Watching(setOf(CHI)), TimeUp(setOf(CHI), emptySet()))
        for (session in sessions) assertEquals(Bedtime, state(session).at(bedtime).session)
    }

    @Test
    fun nothingHappensBeforeBedtimeOrWhenItIsOff() {
        assertEquals(Choosing, state().at(bedtime.minusSeconds(1)).session)
        assertEquals(Choosing, state(bedtimeMin = null).at(night).session)
    }

    @Test
    fun aManualLockAndParentModeAreLeftAlone() {
        assertEquals(Locked, state(Locked).at(night).session)
        assertEquals(ParentMode(1), state(ParentMode()).at(night).session)
        assertEquals(Bedtime, state(ParentMode()).send(Command.ExitParentMode, night).session)
    }

    @Test
    fun itLastsOverMidnightUntilMorning() {
        val asleep = state().at(night)

        assertEquals(Bedtime, asleep.at(morning.minusSeconds(1), saturday).session)
        assertEquals(Choosing, asleep.at(morning, saturday).session)
    }

    @Test
    fun aChildCannotPickAtBedtime() {
        val reduction = reduce(state(), Command.Select(setOf(CHI)), friday, night)

        assertEquals(CommandResult.Rejected(RejectReason.NOT_ALLOWED_NOW), reduction.result)
    }

    @Test
    fun turningTheTvOffAndOnStaysInBed() {
        assertEquals(Bedtime, state().at(night).send(Command.ScreenOff, night).session)
    }

    @Test
    fun unlockingAllowsTheRestOfTheNightOnly() {
        val allowed = state(Watching(setOf(CHI))).at(night).send(Command.Unlock, night)

        assertEquals(Watching(setOf(CHI)), allowed.session)
        assertEquals(Watching(setOf(CHI)), allowed.at(LocalTime.of(1, 0), saturday).session)
        assertEquals(Bedtime, allowed.at(morning, saturday).at(night, saturday).session)
    }

    @Test
    fun unlockingAManualLockAtNightAllowsTheNightToo() {
        assertEquals(Choosing, state(Locked).send(Command.Unlock, night).session)
    }

    @Test
    fun aNewBedtimeCountsAtOnce() {
        val allowed = state().at(night).send(Command.Unlock, night)
        assertEquals(Bedtime, allowed.send(Command.SetBedtime(20 * 60), night).session)
        assertEquals(Choosing, state().at(night).send(Command.SetBedtime(null), night).session)
    }

    @Test
    fun anUnsyncedClockIsNotBedtime() {
        assertEquals(Choosing, state().at(night, LocalDate.of(1970, 1, 1)).session)
    }

    @Test
    fun warningsComeBeforeBedtime() {
        val watching = state(Watching(setOf(CHI)))

        assertEquals(listOf(5), tick(watching, 1, friday, LocalTime.of(20, 55)).warnings)
        assertEquals(listOf(1), tick(watching, 1, friday, LocalTime.of(20, 59)).warnings)
        assertEquals(emptyList<Int>(), tick(watching, 1, friday, evening).warnings)
        assertEquals(
            listOf(5),
            reduce(state(), Command.Select(setOf(CHI)), friday, LocalTime.of(20, 57)).warnings,
        )
    }

    @Test
    fun theRestoredStateKnowsTheTime() {
        val saved = PersistedState(state().settings, state().budget, locked = false)

        assertEquals(Bedtime, restore(saved, friday, night).session)
        assertEquals(Choosing, restore(saved.copy(bedtimeSkipped = friday.toString()), friday, night).session)
    }

    @Test
    fun aSwitchFromThePhoneAtBedtimeOnlyChangesWhoUnlockingGoesBackTo() {
        val switched = state(Watching(setOf(CHI))).at(night).send(Command.SwitchViewer(ChildId.EM), night)

        assertEquals(Bedtime, switched.session)
        assertEquals(Watching(setOf(ChildId.EM)), switched.send(Command.Unlock, night).session)
    }

    @Test
    fun aWarningIsNotLostWhenTheWallClockRunsAheadOfTheTicks() {
        val before = tick(state(Watching(setOf(CHI))), 1, friday, LocalTime.of(20, 54, 59))
        assertEquals(emptyList<Int>(), before.warnings)

        // One second ticked, two passed on the clock.
        val after = tick(before.state, 1, friday, LocalTime.of(20, 55, 1))

        assertEquals(listOf(5), after.warnings)
        assertEquals(emptyList<Int>(), tick(after.state, 1, friday, LocalTime.of(20, 55, 2)).warnings)
    }

    @Test
    fun aRestartBeforeTheClockSyncsKeepsTonightsAllowance() {
        val saved = PersistedState(state().settings, state().budget, locked = false, bedtimeSkipped = friday.toString())

        val unsynced = restore(saved, LocalDate.of(1970, 1, 1), night)

        assertEquals(Choosing, unsynced.at(night).session)
    }

    @Test
    fun changingViewerAtBedtimeIsRefused() {
        val asleep = state(Watching(setOf(CHI))).at(night)

        val reduction = reduce(asleep, Command.ChangeViewer, friday, night)

        assertEquals(CommandResult.Rejected(RejectReason.NOT_ALLOWED_NOW), reduction.result)
        assertEquals(Watching(setOf(CHI)), reduction.state.send(Command.Unlock, night).session)
    }
}
