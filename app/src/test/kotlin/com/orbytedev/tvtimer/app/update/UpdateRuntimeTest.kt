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
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
        val downloaded = mutableListOf<Int>()

        override fun latest(): Release {
            checks++
            if (offline) throw IOException("offline")
            return latest
        }

        override fun download(release: Release, into: File) {
            if (offline) throw IOException("offline")
            downloaded += release.versionCode
        }
    }
    private val installer = object : ApkInstaller {
        var broken = false
        var installs = 0

        override fun install(apk: File) {
            if (broken) throw IOException("no space")
            installs++
        }
    }
    private var now = 0L

    private fun TestScope.updater(current: Int = 5) = UpdateRuntime(
        current, "0.1.$current", source, installer, controller, File("update.apk"),
        scope = this, io = StandardTestDispatcher(testScheduler), elapsedMs = { now }, log = { _, _ -> },
    )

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
        advanceUntilIdle()
        assertEquals(listOf(7), source.downloaded)
        assertEquals(1, installer.installs)
        assertTrue(controller.state.value.session is Session.ParentMode)
        assertEquals(UpdatePhase.CONFIRM_ON_TV, updater.status.value.phase)
    }

    @Test
    fun `nothing is installed when there is nothing newer`() = runTest {
        val updater = updater(current = 7)
        updater.install()
        advanceUntilIdle()
        assertEquals(0, installer.installs)
        assertEquals(emptyList<Command>(), controller.commands)
        assertEquals(UpdateStatus("0.1.7"), updater.status.value)
    }

    @Test
    fun `a second press while downloading does nothing`() = runTest {
        val updater = updater()
        updater.install()
        updater.install()
        advanceUntilIdle()
        assertEquals(1, installer.installs)
    }

    @Test
    fun `pressing again while the TV waits for the remote asks again`() = runTest {
        val updater = updater()
        updater.install()
        advanceUntilIdle()
        updater.install()
        advanceUntilIdle()
        assertEquals(2, installer.installs)
    }

    @Test
    fun `a failed download leaves the TV as it was`() = runTest {
        val updater = updater()
        updater.refresh()
        advanceUntilIdle()
        source.offline = true
        updater.install()
        advanceUntilIdle()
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
        advanceUntilIdle()
        updater.onInstallFailed()
        advanceUntilIdle()
        assertEquals(Session.Choosing, controller.state.value.session)
        assertEquals(UpdateError.INSTALL, updater.status.value.error)
    }

    @Test
    fun `an installer that throws also ends the parent mode`() = runTest {
        installer.broken = true
        val updater = updater()
        updater.install()
        advanceUntilIdle()
        assertEquals(Session.Choosing, controller.state.value.session)
        assertEquals(UpdateError.INSTALL, updater.status.value.error)
    }

    @Test
    fun `parent mode that was already on is left on`() = runTest {
        controller.dispatch(Command.EnterParentMode)
        val updater = updater()
        updater.install()
        advanceUntilIdle()
        updater.onInstallFailed()
        advanceUntilIdle()
        assertTrue(controller.state.value.session is Session.ParentMode)
    }
}
