package com.orbytedev.tvtimer.app.update

import com.orbytedev.tvtimer.core.Command
import com.orbytedev.tvtimer.core.CommandResult
import com.orbytedev.tvtimer.core.Session
import com.orbytedev.tvtimer.core.TimerController
import com.orbytedev.tvtimer.core.UpdateError
import com.orbytedev.tvtimer.core.UpdatePhase
import com.orbytedev.tvtimer.core.UpdateStatus
import com.orbytedev.tvtimer.core.reduce
import com.orbytedev.tvtimer.core.restore
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateRuntimeTest {
    private val today = LocalDate.of(2027, 1, 1)
    private val controller = object : TimerController {
        override val state = MutableStateFlow(restore(null, today))
        override val warnings = MutableSharedFlow<Int>()
        val commands = mutableListOf<Command>()

        override suspend fun dispatch(command: Command): CommandResult {
            commands += command
            val reduction = reduce(state.value, command, today)
            state.value = reduction.state
            return reduction.result
        }
    }
    private val source = object : ReleaseSource {
        var latest = Release(7, "0.1.7")
        var offline = false
        var checks = 0
        var onLatest: () -> Unit = {}
        var onDownload: () -> Unit = {}
        var percents = emptyList<Int>()
        val downloaded = mutableListOf<Int>()

        override fun latest(): Release {
            checks++
            onLatest()
            if (offline) throw IOException("offline")
            return latest
        }

        override fun download(release: Release, into: File, onPercent: (Int) -> Unit) {
            if (offline) throw IOException("offline")
            downloaded += release.versionCode
            percents.forEach {
                onPercent(it)
                seenOnTv += updater?.percentOnTv?.value
            }
            onDownload()
        }
    }
    private val installer = object : ApkInstaller {
        var broken = false
        var installs = 0
        var cancels = 0

        override fun cancel() {
            cancels++
        }

        override fun install(apk: File) {
            if (broken) throw IOException("no space")
            installs++
        }
    }
    private var now = 0L
    private val holds = mutableListOf<Boolean>()
    private var updater: UpdateRuntime? = null
    private val seenOnTv = mutableListOf<Int?>()

    private fun TestScope.updater(current: Int = 5, noticeMs: Long = 0) = UpdateRuntime(
        current, "0.1.$current", source, installer, controller, File("update.apk"),
        scope = this, io = StandardTestDispatcher(testScheduler), elapsedMs = { now }, log = { _, _ -> },
        noticeMs = noticeMs, holdCounting = { holds += it },
    ).also { updater = it }

    @Test
    fun `the TV follows the download`() = runTest {
        source.percents = listOf(10, 45, 100)
        val updater = updater()
        assertNull(updater.percentOnTv.value)
        updater.install()
        runCurrent()
        // 100 chỉ dành cho lúc file đã về đủ và ghi xong.
        assertEquals(listOf<Int?>(10, 45, 99), seenOnTv)
    }

    @Test
    fun `the TV says what comes next before the system asks`() = runTest {
        val updater = updater(noticeMs = 6_000)
        updater.install()
        advanceTimeBy(5_999)
        assertEquals(100, updater.percentOnTv.value)
        assertEquals(0, installer.installs)
        assertEquals(emptyList<Command>(), controller.commands)
        advanceTimeBy(1)
        runCurrent()
        assertNull(updater.percentOnTv.value)
        assertEquals(1, installer.installs)
        assertTrue(controller.state.value.session is Session.ParentMode)
    }

    @Test
    fun `a TV locked while the notice is up is not updated`() = runTest {
        val updater = updater(noticeMs = 6_000)
        updater.install()
        advanceTimeBy(1_000)
        controller.dispatch(Command.LockNow)
        advanceUntilIdle()
        assertNull(updater.percentOnTv.value)
        assertEquals(0, installer.installs)
        assertEquals(UpdateError.LOCKED, updater.status.value.error)
    }

    @Test
    fun `no update screen when there is nothing to download`() = runTest {
        controller.dispatch(Command.LockNow)
        for (current in listOf(5, 7)) {
            val updater = updater(current, noticeMs = 6_000)
            updater.install()
            runCurrent()
            assertNull(updater.percentOnTv.value)
        }
        assertEquals(emptyList<Int>(), source.downloaded)
    }

    @Test
    fun `nobody is charged while the update screen is up`() = runTest {
        val updater = updater(noticeMs = 6_000)
        updater.install()
        runCurrent()
        assertEquals(listOf(true), holds)
        advanceTimeBy(6_000)
        runCurrent()
        assertEquals(listOf(true, false), holds)
    }

    @Test
    fun `a failed download starts charging again`() = runTest {
        source.onDownload = { throw IOException("cut off") }
        updater().install()
        runCurrent()
        assertEquals(listOf(true, false), holds)
    }

    @Test
    fun `a download that fails halfway clears the TV`() = runTest {
        source.percents = listOf(45)
        source.onDownload = { throw IOException("cut off") }
        val updater = updater()
        updater.install()
        runCurrent()
        assertEquals(listOf<Int?>(45), seenOnTv)
        assertNull(updater.percentOnTv.value)
        assertEquals(UpdateError.NETWORK, updater.status.value.error)
    }

    @Test
    fun `a newer release is offered`() = runTest {
        val updater = updater()
        updater.refresh()
        assertEquals(UpdatePhase.CHECKING, updater.status.value.phase)
        advanceUntilIdle()
        assertEquals(UpdateStatus("0.1.5", latestVersion = "0.1.7"), updater.status.value)
    }

    @Test
    fun `the running release and older ones are not offered`() = runTest {
        for (current in listOf(7, 9)) {
            val updater = updater(current)
            updater.refresh()
            advanceUntilIdle()
            assertEquals(UpdateStatus("0.1.$current"), updater.status.value)
        }
    }

    @Test
    fun `checks again only after a while`() = runTest {
        val updater = updater()
        repeat(3) {
            updater.refresh()
            advanceUntilIdle()
        }
        assertEquals(1, source.checks)
        now += 10 * 60_000L
        updater.refresh()
        advanceUntilIdle()
        assertEquals(2, source.checks)
    }

    @Test
    fun `a failed check is reported and retried sooner`() = runTest {
        source.offline = true
        val updater = updater()
        updater.refresh()
        advanceUntilIdle()
        assertEquals(UpdateError.NETWORK, updater.status.value.error)
        source.offline = false
        now += 60_000L
        updater.refresh()
        advanceUntilIdle()
        assertEquals(UpdateStatus("0.1.5", latestVersion = "0.1.7"), updater.status.value)
    }

    @Test
    fun `installing downloads, lets the parent in and hands the file over`() = runTest {
        val updater = updater()
        updater.install()
        assertEquals(UpdatePhase.DOWNLOADING, updater.status.value.phase)
        runCurrent()
        assertEquals(listOf(7), source.downloaded)
        assertEquals(1, installer.installs)
        assertTrue(controller.state.value.session is Session.ParentMode)
        assertEquals(UpdatePhase.CONFIRM_ON_TV, updater.status.value.phase)
    }

    @Test
    fun `nothing is installed when there is nothing newer`() = runTest {
        val updater = updater(current = 7)
        updater.install()
        runCurrent()
        assertEquals(0, installer.installs)
        assertEquals(emptyList<Command>(), controller.commands)
        assertEquals(UpdateStatus("0.1.7"), updater.status.value)
    }

    @Test
    fun `a second press while downloading does nothing`() = runTest {
        val updater = updater()
        updater.install()
        updater.install()
        runCurrent()
        assertEquals(1, installer.installs)
    }

    @Test
    fun `pressing again while the TV waits for the remote asks again`() = runTest {
        val updater = updater()
        updater.install()
        runCurrent()
        updater.install()
        runCurrent()
        assertEquals(2, installer.installs)
    }

    @Test
    fun `a failed download leaves the TV as it was`() = runTest {
        val updater = updater()
        updater.refresh()
        advanceUntilIdle()
        source.offline = true
        updater.install()
        runCurrent()
        assertEquals(
            UpdateStatus("0.1.5", "0.1.7", UpdatePhase.FAILED, UpdateError.NETWORK),
            updater.status.value,
        )
        assertEquals(emptyList<Command>(), controller.commands)
    }

    @Test
    fun `a refused install ends the parent mode it started`() = runTest {
        val updater = updater()
        updater.install()
        runCurrent()
        updater.onInstallFailed()
        runCurrent()
        assertEquals(Session.Choosing, controller.state.value.session)
        assertEquals(UpdateError.INSTALL, updater.status.value.error)
    }

    @Test
    fun `an installer that throws also ends the parent mode`() = runTest {
        installer.broken = true
        val updater = updater()
        updater.install()
        runCurrent()
        assertEquals(Session.Choosing, controller.state.value.session)
        assertEquals(UpdateError.INSTALL, updater.status.value.error)
    }

    @Test
    fun `parent mode that was already on is left on`() = runTest {
        controller.dispatch(Command.EnterParentMode)
        val updater = updater()
        updater.install()
        runCurrent()
        updater.onInstallFailed()
        runCurrent()
        assertTrue(controller.state.value.session is Session.ParentMode)
    }

    @Test
    fun `a dialog left unanswered ends the parent mode, whatever the remote does`() = runTest {
        val updater = updater()
        updater.install()
        runCurrent()
        repeat(4) {
            advanceTimeBy(30_000)
            controller.dispatch(Command.ParentActivity)
        }
        runCurrent()
        assertEquals(Session.Choosing, controller.state.value.session)
        assertEquals(1, installer.cancels)
        assertEquals(UpdateError.INSTALL, updater.status.value.error)
    }

    @Test
    fun `an unanswered dialog leaves the parent's own parent mode on`() = runTest {
        controller.dispatch(Command.EnterParentMode)
        val updater = updater()
        updater.install()
        advanceUntilIdle()
        assertTrue(controller.state.value.session is Session.ParentMode)
        assertEquals(0, installer.cancels)
        assertEquals(UpdatePhase.FAILED, updater.status.value.phase)
    }

    @Test
    fun `parent mode ending some other way ends the wait`() = runTest {
        val updater = updater()
        updater.install()
        runCurrent()
        controller.dispatch(Command.ScreenOff)
        runCurrent()
        assertEquals(UpdatePhase.IDLE, updater.status.value.phase)
        assertEquals(1, installer.cancels)

        controller.dispatch(Command.EnterParentMode)
        updater.install()
        runCurrent()
        updater.onInstallFailed()
        runCurrent()
        assertTrue(controller.state.value.session is Session.ParentMode)
    }

    @Test
    fun `a locked TV is not updated and stays locked`() = runTest {
        controller.dispatch(Command.LockNow)
        val updater = updater()
        updater.install()
        advanceUntilIdle()
        assertEquals(Session.Locked, controller.state.value.session)
        assertEquals(UpdateError.LOCKED, updater.status.value.error)
        assertEquals(0, installer.installs)
    }

    @Test
    fun `a retry that cannot download ends the parent mode of the first try`() = runTest {
        val updater = updater()
        updater.install()
        runCurrent()
        source.offline = true
        updater.install()
        runCurrent()
        assertEquals(Session.Choosing, controller.state.value.session)
        assertEquals(UpdateError.NETWORK, updater.status.value.error)
    }

    @Test
    fun `an answer to an earlier check does not replace the install's status`() = runTest {
        val updater = updater()
        updater.refresh()
        // The install is pressed while the check is waiting for GitHub.
        source.onLatest = {
            source.onLatest = {}
            updater.install()
        }
        val seen = mutableListOf<UpdatePhase>()
        val watch = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            updater.status.map { it.phase }.distinctUntilChanged().collect { seen += it }
        }
        runCurrent()
        watch.cancel()
        assertEquals(listOf(UpdatePhase.CHECKING, UpdatePhase.DOWNLOADING, UpdatePhase.CONFIRM_ON_TV), seen)
    }

    @Test
    fun `a retry does not keep the first try's parent mode while downloading`() = runTest {
        val updater = updater()
        updater.install()
        runCurrent()
        var duringDownload: Session? = null
        source.onDownload = {
            duringDownload = controller.state.value.session
            // Khoá từ điện thoại trong lúc tải lại.
            runBlocking { controller.dispatch(Command.LockNow) }
        }
        updater.install()
        runCurrent()
        assertEquals(Session.Choosing, duringDownload)
        assertEquals(UpdateError.LOCKED, updater.status.value.error)

        source.onDownload = {}
        controller.dispatch(Command.Unlock)
        controller.dispatch(Command.EnterParentMode)
        updater.install()
        advanceUntilIdle()
        assertTrue(controller.state.value.session is Session.ParentMode)
    }
}
