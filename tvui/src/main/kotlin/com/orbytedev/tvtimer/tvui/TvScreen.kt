package com.orbytedev.tvtimer.tvui

import com.orbytedev.tvtimer.core.ChildId

data class KidCard(val id: ChildId, val name: String, val minutesLeft: Int, val litStars: Int, val totalStars: Int)

enum class CodeError { WRONG, REUSED, LOCKED_OUT }

/** [url] là địa chỉ theo IP của trang điều khiển, null khi TV chưa có mạng. */
sealed interface TvScreen {
    data class Setup(val code: String, val url: String?) : TvScreen
    data class Pick(val kids: List<KidCard>, val url: String?, val notice: String? = null) : TvScreen
    data class Waiting(val viewers: Set<ChildId>) : TvScreen
    data class ParentCode(val error: CodeError? = null) : TvScreen
    data class TimeUp(val expired: Set<ChildId>, val canContinue: Set<ChildId>) : TvScreen
    /** [timeLeft]: các bé bị khoá còn giờ, nên được phép hứa là giờ xem còn nguyên. */
    data class Locked(val timeLeft: Boolean = true) : TvScreen
    data object Bedtime : TvScreen

    /** Đang tải bản mới. [percent] 100 là tải xong, sắp hỏi cài. */
    data class Updating(val percent: Int) : TvScreen
}

sealed interface TvAction {
    data class Start(val viewers: Set<ChildId>) : TvAction
    data object OpenParentCode : TvAction
    data class SubmitCode(val code: String) : TvAction
    data object Back : TvAction
    data object PickAgain : TvAction
}
