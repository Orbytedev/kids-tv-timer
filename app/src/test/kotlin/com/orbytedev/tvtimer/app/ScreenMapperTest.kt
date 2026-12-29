package com.orbytedev.tvtimer.app

import com.orbytedev.tvtimer.core.Budget
import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.core.ChildId.CHI
import com.orbytedev.tvtimer.core.ChildId.EM
import com.orbytedev.tvtimer.core.Notice
import com.orbytedev.tvtimer.core.Session
import com.orbytedev.tvtimer.core.TimerState
import com.orbytedev.tvtimer.core.defaultSettings
import com.orbytedev.tvtimer.tvui.CodeError
import com.orbytedev.tvtimer.tvui.KidCard
import com.orbytedev.tvtimer.tvui.TvScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ScreenMapperTest {
    // Thứ Hai, nên mức trong ngày là 60 phút cho Coca và 30 phút cho Sóc.
    private val today = LocalDate.of(2026, 12, 28)
    private val url = "http://192.168.0.103:8080"

    private fun state(session: Session, usedChi: Long = 900, notice: Notice? = null) = TimerState(
        defaultSettings(),
        Budget(today.toString(), usedSec = mapOf(CHI to usedChi), bonusSec = emptyMap()),
        session,
        notice,
    )

    private fun screen(state: TimerState, setupCode: String? = null, entry: CodeEntry? = null, address: String? = url) =
        toScreen(state, setupCode, entry, address, today)

    private val kids = listOf(KidCard(CHI, "Coca", 45, 3, 4), KidCard(EM, "Sóc", 30, 2, 2))

    @Test
    fun eachSessionHasItsScreen() {
        assertEquals(TvScreen.Pick(kids, url), screen(state(Session.Choosing)))
        assertEquals(TvScreen.Waiting(setOf(CHI)), screen(state(Session.WaitingApproval(setOf(CHI)))))
        assertEquals(
            TvScreen.TimeUp(setOf(EM), setOf(CHI)),
            screen(state(Session.TimeUp(setOf(EM), setOf(CHI)))),
        )
        assertEquals(TvScreen.Locked(), screen(state(Session.Locked)))
        assertEquals(TvScreen.Bedtime, screen(state(Session.Bedtime)))
        assertNull(screen(state(Session.Watching(setOf(CHI)))))
        assertNull(screen(state(Session.ParentMode())))
    }

    @Test
    fun theLockOnlyPromisesTimeThatIsThere() {
        // Coca đã dùng hết 60 phút.
        val out = state(Session.Locked, usedChi = 3600)
        assertEquals(TvScreen.Locked(timeLeft = false), screen(out))
        assertEquals(TvScreen.Locked(timeLeft = false), screen(out.copy(lockedViewers = setOf(CHI))))
        assertEquals(TvScreen.Locked(timeLeft = true), screen(out.copy(lockedViewers = setOf(EM))))
    }

    @Test
    fun aSetupCodeCoversEverything() {
        val sessions = listOf(Session.Choosing, Session.Watching(setOf(CHI)), Session.ParentMode(), Session.Locked)
        for (session in sessions) {
            assertEquals(
                TvScreen.Setup("048213", url),
                screen(state(session), setupCode = "048213", entry = CodeEntry(false, null)),
            )
        }
    }

    @Test
    fun codeEntryCoversTheSessionScreen() {
        assertEquals(TvScreen.ParentCode(), screen(state(Session.Locked), entry = CodeEntry(false, null)))
        assertEquals(
            TvScreen.ParentCode(CodeError.REUSED),
            screen(state(Session.WaitingApproval(setOf(CHI))), entry = CodeEntry(true, CodeError.REUSED)),
        )
    }

    @Test
    fun anUpdateCoversTheSessionScreenButNotTheLock() {
        fun updating(session: Session, setupCode: String? = null) =
            toScreen(state(session), setupCode, null, url, today, updatePercent = 45)

        for (session in listOf(Session.Choosing, Session.Watching(setOf(CHI)), Session.ParentMode(), Session.Bedtime)) {
            assertEquals(TvScreen.Updating(45), updating(session))
        }
        assertEquals(TvScreen.Locked(), updating(Session.Locked))
        assertEquals(TvScreen.Setup("048213", url), updating(Session.Choosing, setupCode = "048213"))
    }

    @Test
    fun partOfAMinuteCountsAsAMinuteLeft() {
        val pick = screen(state(Session.Choosing, usedChi = 3599)) as TvScreen.Pick
        assertEquals(KidCard(CHI, "Coca", 1, 1, 4), pick.kids.first())
    }

    @Test
    fun yesterdaysUseIsNotShownToday() {
        val old = state(Session.Choosing, usedChi = 3600)
            .let { it.copy(budget = it.budget.copy(day = today.minusDays(1).toString())) }
        val pick = screen(old) as TvScreen.Pick
        assertEquals(60, pick.kids.first().minutesLeft)
    }

    @Test
    fun aDeniedRequestSaysSo() {
        val pick = screen(state(Session.Choosing, notice = Notice.DENIED)) as TvScreen.Pick
        assertEquals("Bố mẹ bảo chưa được, lát nữa mình thử lại nhé", pick.notice)
    }

    @Test
    fun theAddressFollowsTheNetwork() {
        assertEquals("http://10.0.0.7:8080", (screen(state(Session.Choosing), address = "http://10.0.0.7:8080") as TvScreen.Pick).url)
        assertNull((screen(state(Session.Choosing), address = null) as TvScreen.Pick).url)
        assertNull(screen(state(Session.Watching(setOf<ChildId>(CHI))), address = null))
    }
}
