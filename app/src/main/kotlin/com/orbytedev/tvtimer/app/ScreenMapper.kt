package com.orbytedev.tvtimer.app

import com.orbytedev.tvtimer.core.ChildId
import com.orbytedev.tvtimer.core.Notice
import com.orbytedev.tvtimer.core.Session
import com.orbytedev.tvtimer.core.TimerState
import com.orbytedev.tvtimer.core.limitTodayMin
import com.orbytedev.tvtimer.core.remainingSec
import com.orbytedev.tvtimer.core.rollDay
import com.orbytedev.tvtimer.core.starsFor
import com.orbytedev.tvtimer.tvui.CodeError
import com.orbytedev.tvtimer.tvui.KidCard
import com.orbytedev.tvtimer.tvui.TvScreen
import java.time.LocalDate

/** Bố mẹ đang nhập mã trên TV. [approve]: mở từ màn hình chờ duyệt, nên mã đúng là duyệt cho bé xem. */
data class CodeEntry(val approve: Boolean, val error: CodeError?)

private const val DENIED_NOTICE = "Bố mẹ bảo chưa được, lát nữa mình thử lại nhé"

/**
 * Màn hình phủ lên TV, hoặc null khi không phủ gì. [setupCode] khác null nghĩa là chưa có PIN.
 * [updatePercent] khác null nghĩa là đang tải bản mới.
 */
fun toScreen(
    state: TimerState,
    setupCode: String?,
    codeEntry: CodeEntry?,
    url: String?,
    today: LocalDate,
    updatePercent: Int? = null,
): TvScreen? {
    if (setupCode != null) return TvScreen.Setup(setupCode, url)
    // TV bị khoá thì không cập nhật, nên màn khoá đứng trước.
    if (updatePercent != null && state.session != Session.Locked) return TvScreen.Updating(updatePercent)
    if (codeEntry != null) return TvScreen.ParentCode(codeEntry.error)
    return when (val session = state.session) {
        Session.Choosing -> TvScreen.Pick(
            kidCards(state, today),
            url,
            notice = DENIED_NOTICE.takeIf { state.notice == Notice.DENIED },
        )
        is Session.WaitingApproval -> TvScreen.Waiting(session.viewers)
        is Session.TimeUp -> TvScreen.TimeUp(session.expired, session.canContinue)
        Session.Locked -> TvScreen.Locked(timeLeft = lockedKidsHaveTime(state, today))
        Session.Bedtime -> TvScreen.Bedtime
        is Session.Watching, is Session.ParentMode -> null
    }
}

/** Những bé đang xem lúc bị khoá còn giờ không; khoá khi không ai đang xem thì xét cả hai. */
private fun lockedKidsHaveTime(state: TimerState, today: LocalDate): Boolean {
    val budget = rollDay(state.budget, today)
    return state.lockedViewers.ifEmpty { ChildId.entries.toSet() }
        .all { remainingSec(state.settings, budget, it) > 0 }
}

private fun kidCards(state: TimerState, today: LocalDate): List<KidCard> {
    // Ngay sau nửa đêm, trạng thái có thể còn là của hôm qua cho tới nhịp đồng hồ kế tiếp.
    val budget = rollDay(state.budget, today)
    return ChildId.entries.map { child ->
        val remaining = remainingSec(state.settings, budget, child)
        val (lit, total) = starsFor(remaining, limitTodayMin(state.settings, budget, child))
        val name = when (child) {
            ChildId.CHI -> "Coca"
            ChildId.EM -> "Sóc"
        }
        KidCard(child, name, minutesLeft = ((remaining + 59) / 60).toInt(), litStars = lit, totalStars = total)
    }
}
