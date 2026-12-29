package com.orbytedev.tvtimer.app.runtime

import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.core.Command
import com.orbytedev.tvtimer.core.CommandResult
import com.orbytedev.tvtimer.core.DailyLimit
import com.orbytedev.tvtimer.core.DayUsage
import com.orbytedev.tvtimer.core.PersistedState
import com.orbytedev.tvtimer.core.RejectReason
import com.orbytedev.tvtimer.core.Session
import com.orbytedev.tvtimer.core.StateStore
import com.orbytedev.tvtimer.core.remainingSec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime

/** Thứ Sáu: Coca 60 phút, Sóc 30 phút. */
private val FRIDAY = LocalDate.of(2027, 1, 1)
private const val CHI_SEC = 60 * 60L

private class FakeStore(var saved: PersistedState? = null) : StateStore {
    var loadError: IOException? = null
    var saveError: Exception? = null
    var saves = 0

    /** Ghi xong bản chính rồi mới lỗi (ví dụ lỗi ở bản .bak). */
    var errorAfterSave: IOException? = null

    override fun load(): PersistedState? {
        loadError?.let { throw it }
        return saved
    }

    override fun save(state: PersistedState) {
        saveError?.let { throw it }
        saves++
        saved = state
        errorAfterSave?.let { throw it }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TimerRuntimeTest {
    private val store = FakeStore()
    private val logs = mutableListOf<Throwable>()
    private var nowMs = 0L
    private var today = FRIDAY
    private var timeOfDay = LocalTime.NOON

    private fun TestScope.runtime() =
        TimerRuntime(store, { nowMs }, { today.atTime(timeOfDay) }, backgroundScope, { _, error -> logs += error })

    private suspend fun TimerRuntime.watch(vararg viewers: ChildId) =
        assertEquals(CommandResult.Ok, dispatch(Command.Select(viewers.toSet())))

    /** Cho đồng hồ chạy [times] nhịp, mỗi nhịp [ms]. */
    private suspend fun TimerRuntime.ticks(times: Int, ms: Long = 1000) = repeat(times) {
        nowMs += ms
        tick()
    }

    private fun TimerRuntime.left(child: ChildId) =
        remainingSec(state.value.settings, state.value.budget, child)

    private fun TestScope.warningsOf(runtime: TimerRuntime): List<Int> {
        val seen = mutableListOf<Int>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { runtime.warnings.collect { seen += it } }
        return seen
    }

    @Test
    fun `bị che để cập nhật thì không trừ giờ, hết che thì trừ tiếp`() = runTest {
        val runtime = runtime()
        runtime.watch(ChildId.CHI)
        runtime.ticks(10)
        // Phần trước khi bị che vẫn tính, kể cả khi nhịp chưa kịp chạy.
        nowMs += 5_000
        runtime.holdCounting(true)
        runtime.ticks(300)
        assertEquals(CHI_SEC - 15, runtime.left(ChildId.CHI))
        nowMs += 40_000
        runtime.holdCounting(false)
        runtime.ticks(5)
        assertEquals(CHI_SEC - 20, runtime.left(ChildId.CHI))
    }

    @Test
    fun `sang ngày mới thì ngày cũ được lưu vào lịch sử và còn sau khi mở lại app`() = runTest {
        val runtime = runtime()
        runtime.watch(ChildId.CHI)
        runtime.ticks(30)

        today = FRIDAY.plusDays(1)
        runtime.ticks(1)

        val allowed = mapOf(ChildId.CHI to 3600L, ChildId.EM to 1800L)
        val expected = listOf(
            DayUsage(
                FRIDAY.toString(),
                mapOf(ChildId.CHI to 30L),
                allowed,
                limitSec = allowed,
                bonusSec = mapOf(ChildId.CHI to 0L, ChildId.EM to 0L),
                hourSec = mapOf(ChildId.CHI to mapOf(timeOfDay.hour to 30L)),
            ),
        )
        assertEquals(expected, store.saved?.history)
        assertEquals(expected, runtime().state.value.history)
    }

    @Test
    fun `phần lẻ dưới một giây được giữ cho nhịp sau`() = runTest {
        val runtime = runtime()
        runtime.watch(ChildId.CHI)

        runtime.ticks(60, ms = 1016)
        assertEquals(CHI_SEC - 60, runtime.left(ChildId.CHI))

        // 60 nhịp đã dư 960 ms, thêm 40 ms là đủ một giây nữa.
        runtime.ticks(1, ms = 40)
        assertEquals(CHI_SEC - 61, runtime.left(ChildId.CHI))
    }

    @Test
    fun `start tự đếm mỗi giây, stop thì thôi và lưu`() = runTest {
        val runtime = TimerRuntime(store, { testScheduler.currentTime }, { today.atTime(timeOfDay) }, backgroundScope)
        runtime.watch(ChildId.CHI)
        runtime.start()
        runtime.start()

        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(CHI_SEC - 10, runtime.left(ChildId.CHI))

        runtime.stop()
        assertEquals(10L, store.saved!!.budget.usedSec[ChildId.CHI])
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(CHI_SEC - 10, runtime.left(ChildId.CHI))
    }

    @Test
    fun `đổi ngày lùi lại khi đang xem thì không được thêm giờ`() = runTest {
        val runtime = runtime()
        runtime.watch(ChildId.CHI)
        runtime.ticks(100)

        today = FRIDAY.minusDays(1)
        runtime.ticks(1)

        assertEquals(CHI_SEC - 101, runtime.left(ChildId.CHI))
        assertTrue(runtime.state.value.clockBehind)
    }

    @Test
    fun `tắt màn hình hai tiếng rồi bật thì không trừ thêm`() = runTest {
        val runtime = runtime()
        runtime.watch(ChildId.CHI)
        runtime.ticks(30)

        runtime.dispatch(Command.ScreenOff)
        nowMs += 2 * 60 * 60 * 1000L
        runtime.dispatch(Command.ScreenOn)

        assertEquals(CHI_SEC - 30, runtime.left(ChildId.CHI))
        assertEquals(Session.Choosing, runtime.state.value.session)
    }

    @Test
    fun `màn hình tắt từ lúc chưa đọc được dữ liệu thì điện thoại vẫn không chọn được bé`() = runTest {
        store.loadError = IOException("hỏng")
        val runtime = runtime()
        runtime.dispatch(Command.ScreenOff)
        store.loadError = null

        assertEquals(
            CommandResult.Rejected(RejectReason.NOT_ALLOWED_NOW),
            runtime.dispatch(Command.SwitchViewer(ChildId.CHI)),
        )
    }

    @Test
    fun `bật màn hình không tính thời gian đã tắt dù lỡ tin tắt`() = runTest {
        val runtime = runtime()
        runtime.watch(ChildId.CHI)
        runtime.ticks(30)

        nowMs += 2 * 60 * 60 * 1000L
        runtime.dispatch(Command.ScreenOn)

        assertEquals(CHI_SEC - 30, runtime.left(ChildId.CHI))
    }

    @Test
    fun `lỡ tin tắt mà nhịp chạy trước tin bật thì chỉ tính tối đa một phút`() = runTest {
        val runtime = runtime()
        runtime.watch(ChildId.CHI)
        runtime.ticks(30)

        runtime.ticks(1, ms = 2 * 60 * 60 * 1000L)
        runtime.dispatch(Command.ScreenOn)

        assertEquals(CHI_SEC - 90, runtime.left(ChildId.CHI))
    }

    @Test
    fun `stop chen vào lúc start đang khởi động thì vẫn là đã dừng`() = runTest {
        var onClockRead: (() -> Unit)? = null
        val runtime = TimerRuntime(
            store,
            { onClockRead?.also { onClockRead = null }?.invoke(); nowMs },
            { today.atTime(timeOfDay) },
            backgroundScope,
        )
        runtime.watch(ChildId.CHI)
        runtime.start()
        onClockRead = { runtime.stop() } // chạy đúng lúc nhịp mới đang đặt lại đồng hồ
        runCurrent()

        nowMs += 60 * 60 * 1000L
        runtime.dispatch(Command.ChangeViewer)

        assertEquals(CHI_SEC, runtime.left(ChildId.CHI))
    }

    @Test
    fun `thời gian đã trôi được tính trước khi chạy lệnh`() = runTest {
        val runtime = runtime()
        runtime.watch(ChildId.CHI)

        nowMs += 3500
        runtime.dispatch(Command.ChangeViewer)

        assertEquals(CHI_SEC - 3, runtime.left(ChildId.CHI))
    }

    @Test
    fun `thời gian ở màn hình chọn không bị tính cho phiên xem sau đó`() = runTest {
        val runtime = runtime()
        nowMs += 900
        runtime.tick()
        runtime.watch(ChildId.CHI)

        nowMs += 900
        runtime.tick()

        assertEquals(CHI_SEC, runtime.left(ChildId.CHI))
    }

    @Test
    fun `tạo lại sau 14 giây chưa lưu thì mất không quá 15 giây`() = runTest {
        val runtime = runtime()
        runtime.watch(ChildId.CHI)
        runtime.ticks(29)

        val restarted = runtime()

        assertEquals(15L, restarted.state.value.budget.usedSec[ChildId.CHI])
        assertEquals(Session.Choosing, restarted.state.value.session)
    }

    @Test
    fun `lưu ngay sau mỗi lệnh thành công, lệnh bị từ chối thì không`() = runTest {
        val runtime = runtime()

        runtime.dispatch(Command.LockNow)
        assertEquals(1, store.saves)
        assertTrue(store.saved!!.locked)

        assertEquals(
            CommandResult.Rejected(RejectReason.NOT_ALLOWED_NOW),
            runtime.dispatch(Command.Approve),
        )
        assertEquals(1, store.saves)
        assertEquals(Session.Locked, runtime().state.value.session)
    }

    @Test
    fun `lệnh không đổi gì trên đĩa thì không ghi lại`() = runTest {
        val runtime = runtime()
        runtime.dispatch(Command.EnterParentMode)
        val saves = store.saves

        repeat(10) { runtime.dispatch(Command.ParentActivity) }

        assertEquals(saves, store.saves)
    }

    @Test
    fun `hết giờ thì lưu ngay`() = runTest {
        val runtime = runtime()
        runtime.watch(ChildId.EM)

        runtime.ticks(30, ms = 60 * 1000L)

        assertTrue(runtime.state.value.session is Session.TimeUp)
        assertEquals(30 * 60L, store.saved!!.budget.usedSec[ChildId.EM])
    }

    @Test
    fun `sang ngày mới thì lưu ngay dù không ai xem`() = runTest {
        val runtime = runtime()

        today = FRIDAY.plusDays(1)
        runtime.ticks(1)

        assertEquals("2027-01-02", store.saved!!.budget.day)
    }

    @Test
    fun `100 lệnh cộng trừ gửi cùng lúc đều chạy đủ`() = runTest {
        val runtime = runtime()
        // Cộng trước cho đủ, để thứ tự lệnh nào cũng không chạm đáy 0.
        repeat(50) { runtime.dispatch(Command.AdjustTime(ChildId.CHI, 15)) }
        val before = runtime.left(ChildId.CHI)

        val results = withContext(Dispatchers.Default) {
            coroutineScope {
                (0 until 100).map {
                    async { runtime.dispatch(Command.AdjustTime(ChildId.CHI, if (it % 2 == 0) 15 else -15)) }
                }.awaitAll()
            }
        }

        assertEquals(List(100) { CommandResult.Ok }, results)
        assertEquals(before, runtime.left(ChildId.CHI))
        assertEquals(before, remainingSec(store.saved!!.settings, store.saved!!.budget, ChildId.CHI))
    }

    @Test
    fun `lưu bị lỗi thì vẫn đếm, ghi log, và lưu lại sau`() = runTest {
        val runtime = runtime()
        store.saveError = IOException("đĩa đầy")

        runtime.watch(ChildId.CHI)
        runtime.ticks(20)
        assertEquals(CHI_SEC - 20, runtime.left(ChildId.CHI))
        assertTrue(logs.isNotEmpty())

        store.saveError = null
        runtime.dispatch(Command.ChangeViewer)
        assertEquals(20L, store.saved!!.budget.usedSec[ChildId.CHI])
    }

    @Test
    fun `lệnh lưu lỗi khi không ai xem vẫn được lưu lại`() = runTest {
        val runtime = runtime()
        store.saveError = IOException("đĩa đầy")
        runtime.dispatch(Command.SetLimit(ChildId.EM, DailyLimit(45, 45)))

        store.saveError = null
        runtime.ticks(15)

        assertEquals(DailyLimit(45, 45), store.saved!!.settings.limits[ChildId.EM])
    }

    @Test
    fun `lưu lỗi nửa chừng rồi quay về trạng thái cũ thì vẫn ghi lại`() = runTest {
        val runtime = runtime()
        runtime.dispatch(Command.SetApprovalRequired(false))

        store.errorAfterSave = IOException("lỗi ở bản .bak")
        runtime.dispatch(Command.LockNow)
        store.errorAfterSave = null
        runtime.dispatch(Command.Unlock)

        assertEquals(false, store.saved!!.locked)
    }

    @Test
    fun `stop rồi start lại thì không tính thời gian đã dừng`() = runTest {
        val runtime = TimerRuntime(store, { testScheduler.currentTime }, { today.atTime(timeOfDay) }, backgroundScope)
        runtime.watch(ChildId.CHI)
        runtime.start()
        advanceTimeBy(10_000)
        runCurrent()

        runtime.stop()
        advanceTimeBy(60 * 60 * 1000L)
        runtime.start()
        advanceTimeBy(5_000)
        runCurrent()

        assertEquals(CHI_SEC - 15, runtime.left(ChildId.CHI))
    }

    @Test
    fun `lệnh đến khi đang dừng không tính thời gian đã dừng`() = runTest {
        val runtime = runtime()
        runtime.watch(ChildId.CHI)
        runtime.stop()

        nowMs += 60 * 60 * 1000L
        runtime.dispatch(Command.ChangeViewer)

        assertEquals(CHI_SEC, runtime.left(ChildId.CHI))
    }

    @Test
    fun `cảnh báo phát ra khi đồng hồ chạy qua mốc`() = runTest {
        val runtime = runtime()
        val warnings = warningsOf(runtime)
        runtime.watch(ChildId.EM)

        runtime.ticks(30 * 60 - 60)

        assertEquals(listOf(5, 1), warnings)
    }

    @Test
    fun `cảnh báo của chính lệnh cũng được phát`() = runTest {
        val runtime = runtime()
        val warnings = warningsOf(runtime)
        runtime.watch(ChildId.EM)

        runtime.dispatch(Command.AdjustTime(ChildId.EM, -29))

        assertEquals(listOf(1), warnings)
    }

    @Test
    fun `đọc lỗi thì khoá TV, không ghi đè, và từ chối lệnh mở khoá hay sửa giờ`() = runTest {
        store.loadError = IOException("EIO")
        val runtime = runtime()

        assertEquals(Session.Locked, runtime.state.value.session)
        for (command in listOf(
            Command.Unlock,
            Command.LockNow,
            Command.Select(setOf(ChildId.CHI)),
            Command.AdjustTime(ChildId.CHI, 15),
            Command.ResetDay,
        )) {
            assertEquals(CommandResult.Rejected(RejectReason.NOT_ALLOWED_NOW), runtime.dispatch(command))
        }
        runtime.ticks(60)
        runtime.stop()

        assertEquals(0, store.saves)
        assertNull(store.saved)
        assertTrue(logs.isNotEmpty())
    }

    @Test
    fun `đọc lỗi thì bố mẹ vẫn vào được chế độ bố mẹ, thoát ra lại khoá`() = runTest {
        store.loadError = IOException("EIO")
        val runtime = runtime()

        assertEquals(CommandResult.Ok, runtime.dispatch(Command.EnterParentMode))
        assertEquals(Session.ParentMode(), runtime.state.value.session)
        runtime.dispatch(Command.ExitParentMode)
        assertEquals(Session.Locked, runtime.state.value.session)

        runtime.dispatch(Command.EnterParentMode)
        runtime.ticks(1, ms = 31 * 60 * 1000L)
        assertEquals(Session.Locked, runtime.state.value.session)
        assertEquals(0, store.saves)
    }

    @Test
    fun `đọc lại được thì dùng dữ liệu đã lưu`() = runTest {
        val first = runtime()
        first.watch(ChildId.CHI)
        first.ticks(30)
        first.dispatch(Command.ChangeViewer)

        store.loadError = IOException("EIO")
        val runtime = runtime()
        store.loadError = null
        runtime.ticks(1)

        assertEquals(Session.Choosing, runtime.state.value.session)
        assertEquals(CHI_SEC - 30, runtime.left(ChildId.CHI))
    }

    @Test
    fun `tới giờ đi ngủ thì TV khoá, lưu giờ đã xem, sáng ra tự mở`() = runTest {
        val runtime = runtime()
        val warnings = warningsOf(runtime)
        timeOfDay = LocalTime.of(20, 54)
        assertEquals(CommandResult.Ok, runtime.dispatch(Command.SetBedtime(21 * 60)))
        runtime.watch(ChildId.CHI)

        timeOfDay = LocalTime.of(20, 55)
        runtime.ticks(1)
        runCurrent()
        assertEquals(listOf(5), warnings)

        timeOfDay = LocalTime.of(21, 0)
        runtime.ticks(1)
        assertEquals(Session.Bedtime, runtime.state.value.session)
        assertEquals(1L, store.saved?.budget?.usedSec?.get(ChildId.CHI))
        assertEquals(Session.Bedtime, runtime().state.value.session)

        today = FRIDAY.plusDays(1)
        timeOfDay = LocalTime.of(6, 0)
        runtime.ticks(1)
        assertEquals(Session.Choosing, runtime.state.value.session)
    }

    @Test
    fun `bố mẹ mở cho xem tối nay thì mở lại app vẫn còn được mở`() = runTest {
        val runtime = runtime()
        timeOfDay = LocalTime.of(22, 0)
        runtime.dispatch(Command.SetBedtime(21 * 60))
        assertEquals(Session.Bedtime, runtime.state.value.session)

        assertEquals(CommandResult.Ok, runtime.dispatch(Command.Unlock))

        assertEquals(Session.Choosing, runtime().state.value.session)
    }
}
