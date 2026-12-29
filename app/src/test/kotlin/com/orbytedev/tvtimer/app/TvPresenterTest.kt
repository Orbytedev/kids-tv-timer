@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.orbytedev.tvtimer.app

import com.orbytedev.tvtimer.app.runtime.TimerRuntime
import com.orbytedev.tvtimer.core.ChildId.CHI
import com.orbytedev.tvtimer.core.CodeAuth
import com.orbytedev.tvtimer.core.CodeResult
import com.orbytedev.tvtimer.core.Command
import com.orbytedev.tvtimer.core.PersistedState
import com.orbytedev.tvtimer.core.Session
import com.orbytedev.tvtimer.core.StateStore
import com.orbytedev.tvtimer.tvui.CodeError
import com.orbytedev.tvtimer.tvui.TvAction
import com.orbytedev.tvtimer.tvui.TvScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

// Robolectric cho android.util.Log, dùng khi không kiểm tra được mã.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TvPresenterTest {
    private class Fixture(scope: TestScope) {
        var verdict = CodeResult.OK
        var unreadable = false
        val setupCode = MutableStateFlow<String?>(null)
        val updatePercent = MutableStateFlow<Int?>(null)
        val runtime = TimerRuntime(
            object : StateStore {
                override fun load(): PersistedState? = null
                override fun save(state: PersistedState) = Unit
            },
            elapsedMs = { 0 },
            now = { LocalDate.of(2026, 12, 28).atTime(12, 0) },
            scope = scope.backgroundScope,
        )
        private val code = object : CodeAuth {
            override fun verify(code: String) = if (unreadable) throw java.io.IOException("disk") else verdict
            override fun enrollmentUri() = ""
        }
        val presenter = TvPresenter(
            runtime, code, setupCode, MutableStateFlow(null), { LocalDate.of(2026, 12, 28) },
            scope.backgroundScope, StandardTestDispatcher(scope.testScheduler), updatePercent,
        )
        var screen: TvScreen? = null

        init {
            scope.backgroundScope.launch { presenter.screen.collect { screen = it } }
        }
    }

    @Test
    fun theUpdateScreenComesAndGoesWithTheDownload() = test { fixture ->
        val before = fixture.screen
        fixture.updatePercent.value = 45
        runCurrent()
        assertEquals(TvScreen.Updating(45), fixture.screen)
        fixture.updatePercent.value = null
        runCurrent()
        assertEquals(before, fixture.screen)
    }

    @Test
    fun anUpdateDropsAHalfTypedCode() = test { fixture ->
        send(fixture, Command.LockNow)
        send(fixture, Command.Unlock)
        act(fixture, TvAction.OpenParentCode)
        val pick = TvScreen.ParentCode()
        assertEquals(pick, fixture.screen)
        fixture.updatePercent.value = 45
        runCurrent()
        fixture.updatePercent.value = null
        runCurrent()
        assertTrue(fixture.screen is TvScreen.Pick)
    }

    private fun test(block: suspend TestScope.(Fixture) -> Unit) = runTest {
        val fixture = Fixture(this)
        runCurrent()
        block(fixture)
    }

    private fun TestScope.act(fixture: Fixture, action: TvAction) {
        fixture.presenter.onAction(action)
        runCurrent()
    }

    private suspend fun TestScope.send(fixture: Fixture, command: Command) {
        fixture.runtime.dispatch(command)
        runCurrent()
    }

    private suspend fun TestScope.waiting(fixture: Fixture) {
        send(fixture, Command.SetApprovalRequired(true))
        act(fixture, TvAction.Start(setOf(CHI)))
        assertEquals(TvScreen.Waiting(setOf(CHI)), fixture.screen)
    }

    @Test
    fun startingWatchingUncoversTheScreen() = test { f ->
        act(f, TvAction.Start(setOf(CHI)))
        assertEquals(Session.Watching(setOf(CHI)), f.runtime.state.value.session)
        assertNull(f.screen)
    }

    @Test
    fun theRightCodeWhileWaitingApproves() = test { f ->
        waiting(f)
        act(f, TvAction.OpenParentCode)
        assertEquals(TvScreen.ParentCode(), f.screen)
        act(f, TvAction.SubmitCode("123456"))
        assertEquals(Session.Watching(setOf(CHI)), f.runtime.state.value.session)
        assertNull(f.screen)
    }

    @Test
    fun theRightCodeElsewhereEntersParentMode() = test { f ->
        send(f, Command.LockNow)
        act(f, TvAction.OpenParentCode)
        act(f, TvAction.SubmitCode("123456"))
        assertTrue(f.runtime.state.value.session is Session.ParentMode)
        assertNull(f.screen)
    }

    @Test
    fun aBadCodeShowsWhyAndChangesNothing() = test { f ->
        send(f, Command.LockNow)
        act(f, TvAction.OpenParentCode)
        for ((result, error) in listOf(
            CodeResult.WRONG to CodeError.WRONG,
            CodeResult.REUSED to CodeError.REUSED,
            CodeResult.LOCKED_OUT to CodeError.LOCKED_OUT,
        )) {
            f.verdict = result
            act(f, TvAction.SubmitCode("000000"))
            assertEquals(TvScreen.ParentCode(error), f.screen)
            assertEquals(Session.Locked, f.runtime.state.value.session)
        }
    }

    // Không đọc được dữ liệu đăng nhập thì TV vẫn khoá, không chết.
    @Test
    fun aCodeThatCannotBeCheckedCountsAsWrong() = test { f ->
        send(f, Command.LockNow)
        act(f, TvAction.OpenParentCode)
        f.unreadable = true
        act(f, TvAction.SubmitCode("123456"))
        assertEquals(TvScreen.ParentCode(CodeError.WRONG), f.screen)
        assertEquals(Session.Locked, f.runtime.state.value.session)
    }

    @Test
    fun backLeavesTheCodeScreenThenTheWaitingScreen() = test { f ->
        waiting(f)
        act(f, TvAction.OpenParentCode)
        act(f, TvAction.Back)
        assertEquals(TvScreen.Waiting(setOf(CHI)), f.screen)
        act(f, TvAction.Back)
        assertEquals(Session.Choosing, f.runtime.state.value.session)
    }

    @Test
    fun aCodeStillBeingCheckedAfterBackDoesNothing() = test { f ->
        send(f, Command.LockNow)
        act(f, TvAction.OpenParentCode)
        f.presenter.onAction(TvAction.SubmitCode("123456"))
        f.presenter.onAction(TvAction.Back)
        runCurrent()
        assertEquals(Session.Locked, f.runtime.state.value.session)
        assertEquals(TvScreen.Locked(), f.screen)
    }

    @Test
    fun turningTheScreenOffClosesTheCodeScreen() = test { f ->
        send(f, Command.LockNow)
        act(f, TvAction.OpenParentCode)
        f.presenter.onScreenOff()
        runCurrent()
        assertEquals(TvScreen.Locked(), f.screen)
    }

    @Test
    fun aPhoneChangingTheSessionClosesTheCodeScreen() = test { f ->
        waiting(f)
        act(f, TvAction.OpenParentCode)
        send(f, Command.Approve)
        assertNull(f.screen)
        send(f, Command.ChangeViewer)
        act(f, TvAction.Start(setOf(CHI)))
        assertEquals("the old code screen stays closed", TvScreen.Waiting(setOf(CHI)), f.screen)
    }

    @Test
    fun pickingAgainAfterTimeIsUpReturnsToTheChoice() = test { f ->
        send(f, Command.AdjustTime(CHI, -60))
        act(f, TvAction.Start(setOf(CHI)))
        assertTrue(f.screen is TvScreen.TimeUp)
        act(f, TvAction.PickAgain)
        assertTrue(f.screen is TvScreen.Pick)
    }

    @Test
    fun aKeyPressKeepsParentModeAwake() = test { f ->
        send(f, Command.EnterParentMode)
        var sent = 0
        backgroundScope.launch { f.runtime.state.collect { sent++ } }
        runCurrent()
        f.presenter.onKeyDown()
        runCurrent()
        assertTrue(f.runtime.state.value.session is Session.ParentMode)
        f.presenter.onKeyDown()
        send(f, Command.ExitParentMode)
        f.presenter.onKeyDown()
        runCurrent()
        assertEquals(Session.Choosing, f.runtime.state.value.session)
    }
}
