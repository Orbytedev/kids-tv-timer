package com.orbytedev.tvtimer.core

import com.orbytedev.tvtimer.core.ChildId.CHI
import com.orbytedev.tvtimer.core.ChildId.EM
import com.orbytedev.tvtimer.core.Session.Choosing
import com.orbytedev.tvtimer.core.Session.Locked
import com.orbytedev.tvtimer.core.Session.ParentMode
import com.orbytedev.tvtimer.core.Session.TimeUp
import com.orbytedev.tvtimer.core.Session.WaitingApproval
import com.orbytedev.tvtimer.core.Session.Watching
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRulesTest {
    private val friday = LocalDate.of(2027, 1, 1)
    private val saturday = LocalDate.of(2027, 1, 2)
    private val unsynced = LocalDate.of(1970, 1, 1)
    private val both = setOf(CHI, EM)

    private val everySession = listOf(
        Choosing,
        WaitingApproval(setOf(CHI)),
        Watching(setOf(CHI)),
        TimeUp(setOf(CHI), emptySet()),
        Locked,
        ParentMode(100),
    )

    /** The time-up screen follows the time left, so a command that changes it can move on. Tested further down. */
    private val sessionsThatIgnoreTime = everySession.filterNot { it is TimeUp }

    /** A Friday, with the seconds each child still has: at most 3600 for Chi and 1800 for Em. */
    private fun state(
        session: Session = Choosing,
        chiLeft: Long = 3600,
        emLeft: Long = 1800,
        approval: Boolean = false,
    ) = TimerState(
        settings = defaultSettings().copy(approvalRequired = approval),
        budget = Budget(friday.toString(), mapOf(CHI to 3600 - chiLeft, EM to 1800 - emLeft), emptyMap()),
        session = session,
    )

    private fun TimerState.send(command: Command, today: LocalDate = friday) = reduce(this, command, today)

    private fun TimerState.after(command: Command, today: LocalDate = friday): TimerState {
        val reduction = reduce(this, command, today)
        assertEquals(CommandResult.Ok, reduction.result)
        return reduction.state
    }

    private fun TimerState.left(child: ChildId) = remainingSec(settings, budget, child)

    private fun assertNotAllowed(state: TimerState, command: Command, today: LocalDate = friday) {
        val reduction = reduce(state, command, today)
        assertEquals("$command in ${state.session}", CommandResult.Rejected(RejectReason.NOT_ALLOWED_NOW), reduction.result)
        assertEquals("$command in ${state.session}", state, reduction.state)
    }

    // Select

    @Test
    fun selectingStartsWatching() {
        assertEquals(Watching(both), state().after(Command.Select(both)).session)
    }

    @Test
    fun selectingAChildWithNoTimeShowsTimeUp() {
        val after = state(emLeft = 0).after(Command.Select(both))

        assertEquals(TimeUp(expired = setOf(EM), canContinue = setOf(CHI)), after.session)
    }

    @Test
    fun selectingWithApprovalRequiredWaits() {
        val after = state(approval = true).after(Command.Select(setOf(CHI)))

        assertEquals(WaitingApproval(setOf(CHI)), after.session)
    }

    @Test
    fun noTimeLeftComesBeforeAskingForApproval() {
        val after = state(emLeft = 0, approval = true).after(Command.Select(setOf(EM)))

        assertEquals(TimeUp(expired = setOf(EM), canContinue = setOf(CHI)), after.session)
    }

    @Test
    fun selectingNobodyIsNotAllowed() {
        assertNotAllowed(state(), Command.Select(emptySet()))
    }

    @Test
    fun selectingIsOnlyAllowedWhileChoosing() {
        everySession.filter { it != Choosing }.forEach { assertNotAllowed(state(it), Command.Select(setOf(EM))) }
    }

    // Approve, Deny

    @Test
    fun approvingStartsWatching() {
        val after = state(WaitingApproval(both)).after(Command.Approve)

        assertEquals(Watching(both), after.session)
    }

    @Test
    fun denyingGoesBackToChoosingWithANotice() {
        val after = state(WaitingApproval(both)).after(Command.Deny)

        assertEquals(Choosing, after.session)
        assertEquals(Notice.DENIED, after.notice)
    }

    @Test
    fun approveAndDenyNeedAWaitingChild() {
        everySession.filter { it !is WaitingApproval }.forEach {
            assertNotAllowed(state(it), Command.Approve)
            assertNotAllowed(state(it), Command.Deny)
        }
    }

    @Test
    fun theNoticeIsGoneAfterTheNextSelect() {
        val denied = state(WaitingApproval(setOf(CHI)), approval = true).after(Command.Deny)

        assertNull(denied.after(Command.Select(setOf(CHI))).notice)
    }

    @Test
    fun theNoticeDoesNotComeBackAfterALock() {
        val denied = state(WaitingApproval(setOf(CHI))).after(Command.Deny)

        assertNull(denied.after(Command.LockNow).after(Command.Unlock).notice)
    }

    @Test
    fun aParentChangingTimeKeepsTheNotice() {
        val denied = state(WaitingApproval(setOf(CHI))).after(Command.Deny)

        assertEquals(Notice.DENIED, denied.after(Command.AdjustTime(CHI, 15)).notice)
    }

    @Test
    fun approvingAChildWhoHasSinceRunOutShowsTimeUp() {
        val after = state(WaitingApproval(both), emLeft = 0).after(Command.Approve)

        assertEquals(TimeUp(expired = setOf(EM), canContinue = setOf(CHI)), after.session)
    }

    // ChangeViewer, LockNow, Unlock

    @Test
    fun changingViewerGoesBackToChoosing() {
        everySession.filter { it != Locked }.forEach {
            assertEquals(Choosing, state(it).after(Command.ChangeViewer).session)
        }
    }

    @Test
    fun aLockedTvCannotChangeViewer() {
        assertNotAllowed(state(Locked), Command.ChangeViewer)
    }

    @Test
    fun lockingWorksAtAnyTime() {
        everySession.forEach { assertEquals(Locked, state(it).after(Command.LockNow).session) }
    }

    @Test
    fun unlockingGoesBackToChoosing() {
        assertEquals(Choosing, state(Locked).after(Command.Unlock).session)
    }

    @Test
    fun unlockingGoesBackToWhoeverWasWatching() {
        val locked = state(Watching(both), approval = true).after(Command.LockNow)

        assertEquals(Watching(both), locked.after(Command.Unlock).session)
    }

    @Test
    fun lockingTwiceStillRemembersTheViewers() {
        val locked = state(Watching(setOf(CHI))).after(Command.LockNow).after(Command.LockNow)

        assertEquals(Watching(setOf(CHI)), locked.after(Command.Unlock).session)
    }

    @Test
    fun unlockingAViewerWhoseTimeWasTakenAwayShowsTimeUp() {
        val locked = state(Watching(setOf(CHI))).after(Command.LockNow).after(Command.AdjustTime(CHI, -60))

        assertEquals(TimeUp(setOf(CHI), setOf(EM)), locked.after(Command.Unlock).session)
    }

    @Test
    fun turningTheScreenOffForgetsWhoWasWatching() {
        val locked = state(Watching(setOf(CHI))).after(Command.LockNow).after(Command.ScreenOff)

        assertEquals(Choosing, locked.after(Command.Unlock).session)
    }

    @Test
    fun unlockingNeedsALockedTv() {
        everySession.filter { it != Locked }.forEach { assertNotAllowed(state(it), Command.Unlock) }
    }

    // Parent mode

    @Test
    fun parentModeCanStartAtAnyTime() {
        everySession.forEach { assertEquals(ParentMode(0), state(it).after(Command.EnterParentMode).session) }
    }

    @Test
    fun leavingParentModeGoesBackToChoosing() {
        assertEquals(Choosing, state(ParentMode(100)).after(Command.ExitParentMode).session)
    }

    @Test
    fun parentActivityResetsTheIdleTime() {
        assertEquals(ParentMode(0), state(ParentMode(100)).after(Command.ParentActivity).session)
    }

    @Test
    fun parentCommandsNeedParentMode() {
        everySession.filter { it !is ParentMode }.forEach {
            assertNotAllowed(state(it), Command.ExitParentMode)
            assertNotAllowed(state(it), Command.ParentActivity)
        }
    }

    @Test
    fun anIdleParentModeEndsAfterHalfAnHour() {
        val almost = tick(state(ParentMode()), 1799, friday).state

        assertEquals(ParentMode(1799), almost.session)
        assertEquals(Choosing, tick(almost, 1, friday).state.session)
    }

    // Screen off and on

    @Test
    fun turningTheScreenOffOrOnAsksWhoIsWatching() {
        everySession.filter { it != Locked }.forEach {
            assertEquals(Choosing, state(it).after(Command.ScreenOff).session)
            assertEquals(Choosing, state(it).after(Command.ScreenOn).session)
        }
    }

    @Test
    fun aLockedTvStaysLockedThroughScreenOffAndOn() {
        assertEquals(Locked, state(Locked).after(Command.ScreenOff).after(Command.ScreenOn).session)
    }

    // Budget and settings

    @Test
    fun adjustingTimeKeepsTheSession() {
        sessionsThatIgnoreTime.forEach {
            val after = state(it, chiLeft = 600).after(Command.AdjustTime(CHI, 15))

            assertEquals(1500, after.left(CHI))
            assertEquals(it, after.session)
        }
    }

    @Test
    fun transferringUsedTimeKeepsTheSession() {
        sessionsThatIgnoreTime.forEach {
            val after = state(it, chiLeft = 2400).after(Command.TransferUsed(CHI, EM, 15))

            assertEquals(3300, after.left(CHI))
            assertEquals(900, after.left(EM))
            assertEquals(it, after.session)
        }
    }

    @Test
    fun aRefusedTransferGivesTheReasonAndChangesNothing() {
        val start = state()
        val reduction = start.send(Command.TransferUsed(CHI, EM, 15))

        assertEquals(CommandResult.Rejected(RejectReason.NOT_ENOUGH_USED), reduction.result)
        assertEquals(start, reduction.state)
    }

    @Test
    fun settingALimitKeepsTheSession() {
        sessionsThatIgnoreTime.forEach {
            val after = state(it).after(Command.SetLimit(EM, DailyLimit(45, 60)))

            assertEquals(DailyLimit(45, 60), after.settings.limits[EM])
            assertEquals(2700, after.left(EM))
            assertEquals(it, after.session)
        }
    }

    @Test
    fun switchingApprovalKeepsTheSession() {
        everySession.forEach {
            val after = state(it).after(Command.SetApprovalRequired(true))

            assertTrue(after.settings.approvalRequired)
            assertEquals(it, after.session)
        }
    }

    @Test
    fun aCommandAfterMidnightWorksOnTheNewDay() {
        val after = state(chiLeft = 0).after(Command.AdjustTime(CHI, 15), saturday)

        assertEquals(5400 + 900L, after.left(CHI))
    }

    // Time changed from the phone while the time-up screen is showing

    private val chiOut = TimeUp(expired = setOf(CHI), canContinue = setOf(EM))

    @Test
    fun takingTheOtherChildsTimeLeavesNobodyToContinue() {
        val after = state(chiOut, chiLeft = 0).after(Command.AdjustTime(EM, -30))

        assertEquals(TimeUp(expired = setOf(CHI), canContinue = emptySet()), after.session)
    }

    @Test
    fun givingTimeToTheOtherChildLetsThemContinue() {
        val bothOut = state(TimeUp(setOf(CHI), emptySet()), chiLeft = 0, emLeft = 0)

        assertEquals(chiOut, bothOut.after(Command.AdjustTime(EM, 15)).session)
    }

    @Test
    fun givingTimeBackToTheChildWhoRanOutReturnsToTheChoice() {
        val after = state(chiOut, chiLeft = 0).after(Command.AdjustTime(CHI, 15))

        assertEquals(Choosing, after.session)
    }

    @Test
    fun raisingTheLimitOfTheChildWhoRanOutReturnsToTheChoice() {
        val after = state(chiOut, chiLeft = 0).after(Command.SetLimit(CHI, DailyLimit(120, 120)))

        assertEquals(Choosing, after.session)
    }

    @Test
    fun movingWatchedTimeUpdatesWhoCanContinue() {
        val emOut = state(TimeUp(setOf(EM), setOf(CHI)), chiLeft = 900, emLeft = 0)

        // Moves 15 of Em's watched minutes onto Chi, who had exactly that much left.
        val after = emOut.after(Command.TransferUsed(from = EM, to = CHI, minutes = 15))

        assertEquals(Choosing, after.session)
    }

    // Clock

    @Test
    fun resettingTheDayStartsAFreshBudgetOnToday() {
        val dayBefore = friday.minusDays(1)
        val after = state(chiLeft = 0).after(Command.ResetDay, dayBefore)

        assertEquals(Budget(dayBefore.toString(), emptyMap(), emptyMap()), after.budget)
        assertFalse(after.clockBehind)
    }

    @Test
    fun theDayCannotBeResetBeforeTheClockHasSynced() {
        // Otherwise the budget would be made fresh a second time once the real date arrives.
        assertNotAllowed(state(chiLeft = 0).copy(clockBehind = true), Command.ResetDay, unsynced)
    }

    @Test
    fun resettingTheDayNeedsAClockThatIsBehind() {
        assertNotAllowed(state(), Command.ResetDay)
        assertNotAllowed(state(), Command.ResetDay, saturday)
    }

    @Test
    fun aClockThatIsBehindIsReportedAndKeepsTheBudget() {
        val behind = tick(state(chiLeft = 600), 0, unsynced).state

        assertTrue(behind.clockBehind)
        assertEquals(600, behind.left(CHI))
        assertFalse(tick(behind, 0, friday).state.clockBehind)
        assertEquals(600, tick(behind, 0, friday).state.left(CHI))
    }

    @Test
    fun aCommandReportsAClockThatIsBehind() {
        assertTrue(state().after(Command.ScreenOn, unsynced).clockBehind)
    }

    // Ticking

    @Test
    fun watchingIsCharged() {
        val after = tick(state(Watching(both)), 60, friday).state

        assertEquals(3540, after.left(CHI))
        assertEquals(1740, after.left(EM))
    }

    @Test
    fun nothingElseIsCharged() {
        everySession.filter { it !is Watching }.forEach {
            val after = tick(state(it), 60, friday).state

            assertEquals("$it", 3600, after.left(CHI))
            assertEquals("$it", 1800, after.left(EM))
        }
    }

    @Test
    fun oneChildRunningOutWhileWatchingTogetherShowsTimeUp() {
        val after = tick(state(Watching(both), emLeft = 30), 30, friday).state

        assertEquals(TimeUp(expired = setOf(EM), canContinue = setOf(CHI)), after.session)
        assertEquals(3570, after.left(CHI))
    }

    @Test
    fun theOtherChildWithTimeLeftCanContinue() {
        val after = tick(state(Watching(setOf(CHI)), chiLeft = 30), 60, friday).state

        assertEquals(TimeUp(expired = setOf(CHI), canContinue = setOf(EM)), after.session)
    }

    @Test
    fun nobodyCanContinueWhenBothAreOutOfTime() {
        val after = tick(state(Watching(setOf(CHI)), chiLeft = 30, emLeft = 0), 60, friday).state

        assertEquals(TimeUp(expired = setOf(CHI), canContinue = emptySet()), after.session)
    }

    @Test
    fun aLimitLoweredToNothingEndsTheSessionOnTheNextTick() {
        val lowered = state(Watching(setOf(CHI)), chiLeft = 3000).after(Command.SetLimit(CHI, DailyLimit(0, 0)))

        assertEquals(Watching(setOf(CHI)), lowered.session)
        assertEquals(TimeUp(setOf(CHI), setOf(EM)), tick(lowered, 1, friday).state.session)
    }

    @Test
    fun midnightGivesAFreshBudgetAndWatchingGoesOn() {
        val result = tick(state(Watching(setOf(CHI)), chiLeft = 10), 1, saturday)

        assertEquals(Watching(setOf(CHI)), result.state.session)
        assertEquals(5399, result.state.left(CHI))
        assertEquals(emptyList<Int>(), result.warnings)
    }

    // Warnings

    @Test
    fun warnsOnceAtFiveMinutesAndOnceAtOne() {
        var current = state(Watching(setOf(CHI)), chiLeft = 301)
        val heard = mutableListOf<Pair<Long, Int>>()
        repeat(300) {
            val result = tick(current, 1, friday)
            current = result.state
            result.warnings.forEach { minutes -> heard += current.left(CHI) to minutes }
        }

        assertEquals(listOf(300L to 5, 60L to 1), heard)
    }

    @Test
    fun aTickThatStepsOverAMarkStillWarns() {
        assertEquals(listOf(5), tick(state(Watching(setOf(CHI)), chiLeft = 301), 2, friday).warnings)
        assertEquals(listOf(1), tick(state(Watching(setOf(CHI)), chiLeft = 61), 2, friday).warnings)
    }

    @Test
    fun warningsFollowTheViewerWithTheLeastTime() {
        assertEquals(listOf(5), tick(state(Watching(both), emLeft = 301), 2, friday).warnings)
        assertEquals(emptyList<Int>(), tick(state(Watching(both), chiLeft = 301, emLeft = 200), 2, friday).warnings)
    }

    @Test
    fun runningOutGivesNoWarning() {
        val result = tick(state(Watching(setOf(CHI)), chiLeft = 310), 400, friday)

        assertTrue(result.state.session is TimeUp)
        assertEquals(emptyList<Int>(), result.warnings)
    }

    @Test
    fun aParentTakingTimeAwayPastAMarkWarns() {
        val watching = state(Watching(setOf(CHI)), chiLeft = 600)

        assertEquals(listOf(5), watching.send(Command.AdjustTime(CHI, -8)).warnings)
        assertEquals(listOf(5), watching.send(Command.SetLimit(CHI, DailyLimit(54, 54))).warnings)
    }

    @Test
    fun aParentTakingTimeAwayPastBothMarksGivesOnlyTheLastOne() {
        val watching = state(Watching(setOf(CHI)), chiLeft = 930)

        assertEquals(listOf(1), watching.send(Command.AdjustTime(CHI, -15)).warnings)
    }

    @Test
    fun startingToWatchWithLittleTimeWarns() {
        assertEquals(listOf(1), state(chiLeft = 40).send(Command.Select(setOf(CHI))).warnings)
        assertEquals(listOf(5), state(WaitingApproval(setOf(CHI)), chiLeft = 200).send(Command.Approve).warnings)
    }

    @Test
    fun commandsThatCrossNoMarkDoNotWarn() {
        val watching = state(Watching(setOf(CHI)), chiLeft = 200)
        val quiet = listOf(Command.AdjustTime(CHI, 15), Command.AdjustTime(EM, -30), Command.SetApprovalRequired(true))

        quiet.forEach { assertEquals("$it", emptyList<Int>(), watching.send(it).warnings) }
        assertEquals(emptyList<Int>(), watching.send(Command.AdjustTime(CHI, -15)).warnings)
        assertEquals(emptyList<Int>(), state(chiLeft = 40).send(Command.AdjustTime(CHI, -15)).warnings)
    }

    // Restoring

    private fun saved(locked: Boolean, day: LocalDate = friday) =
        PersistedState(defaultSettings(), Budget(day.toString(), mapOf(CHI to 600L), emptyMap()), locked)

    @Test
    fun restoringWithNothingSavedUsesTheDefaults() {
        val restored = restore(null, friday)

        assertEquals(TimerState(defaultSettings(), Budget(friday.toString(), emptyMap(), emptyMap()), Choosing), restored)
    }

    @Test
    fun restoringAsksWhoIsWatchingAndKeepsTheBudget() {
        val restored = restore(saved(locked = false), friday)

        assertEquals(Choosing, restored.session)
        assertEquals(3000, restored.left(CHI))
    }

    @Test
    fun restoringALockedTvStaysLocked() {
        assertEquals(Locked, restore(saved(locked = true), friday).session)
    }

    @Test
    fun restoringOnALaterDayStartsAFreshBudget() {
        assertEquals(5400, restore(saved(locked = false), saturday).left(CHI))
    }

    @Test
    fun restoringWithAClockThatIsBehindKeepsTheBudget() {
        val restored = restore(saved(locked = false), unsynced)

        assertTrue(restored.clockBehind)
        assertEquals(3000, restored.left(CHI))
    }

    @Test
    fun `a parent can switch who is watching from any screen, with no approval needed`() {
        for (session in everySession.filterNot { it == Locked }) {
            val next = state(session, approval = true).after(Command.SwitchViewer(EM))
            assertEquals("$session", Watching(setOf(EM)), next.session)
        }
    }

    @Test
    fun `switching to a child with no time left shows the time-up screen`() {
        val next = state(Watching(setOf(CHI)), emLeft = 0).after(Command.SwitchViewer(EM))
        assertEquals(TimeUp(setOf(EM), setOf(CHI)), next.session)
    }

    @Test
    fun `switching while locked keeps the lock and changes who unlocking goes back to`() {
        val switched = state(Watching(setOf(CHI))).after(Command.LockNow).after(Command.SwitchViewer(EM))
        assertEquals(Locked, switched.session)
        assertEquals(Watching(setOf(EM)), switched.after(Command.Unlock).session)
    }

    @Test
    fun `nobody can be switched to while the screen is off`() {
        for (before in listOf(Choosing, Locked)) {
            val off = state(before).after(Command.ScreenOff)
            assertNotAllowed(off, Command.SwitchViewer(CHI))
            assertEquals(Watching(setOf(CHI)), off.after(Command.ScreenOn).let {
                if (it.session == Locked) it.after(Command.Unlock) else it
            }.after(Command.SwitchViewer(CHI)).session)
        }
    }

    @Test
    fun `switching to a child who is nearly out of time warns at once`() {
        val watching = state(Watching(setOf(CHI)), emLeft = 180)
        assertEquals(listOf(5), watching.send(Command.SwitchViewer(EM)).warnings)
        assertEquals(listOf(1), state(Watching(setOf(CHI)), emLeft = 40).send(Command.SwitchViewer(EM)).warnings)
        assertEquals(emptyList<Int>(), state(Watching(setOf(EM)), emLeft = 180).send(Command.SwitchViewer(EM)).warnings)
    }

    @Test
    fun `restoring time gives back the exact seconds taken away`() {
        val taken = state(chiLeft = 100).after(Command.AdjustTime(CHI, -15))
        assertEquals(0L, taken.left(CHI))
        assertEquals(100L, taken.after(Command.RestoreTime(CHI, 100)).left(CHI))
    }
}
