package com.orbytedev.tvtimer.tvui

import com.orbytedev.tvtimer.core.ChildId

data class KidCard(val id: ChildId, val name: String, val minutesLeft: Int, val litStars: Int, val totalStars: Int)

enum class CodeError { WRONG, REUSED, LOCKED_OUT }

/**
 * [url] là địa chỉ theo IP, dùng cho mã QR vì điện thoại nào cũng mở được.
 * [nameUrl] là địa chỉ theo tên (tv.local) để gõ tay, null khi TV chưa giữ được tên.
 */
sealed interface TvScreen {
    data class Setup(val code: String, val url: String?, val nameUrl: String? = null) : TvScreen
    data class Pick(
        val kids: List<KidCard>,
        val url: String?,
        val notice: String? = null,
        val nameUrl: String? = null,
    ) : TvScreen
    data class Waiting(val viewers: Set<ChildId>) : TvScreen
    data class ParentCode(val error: CodeError? = null) : TvScreen
    data class TimeUp(val expired: Set<ChildId>, val canContinue: Set<ChildId>) : TvScreen
    data object Locked : TvScreen
    data object Bedtime : TvScreen
}

sealed interface TvAction {
    data class Start(val viewers: Set<ChildId>) : TvAction
    data object OpenParentCode : TvAction
    data class SubmitCode(val code: String) : TvAction
    data object Back : TvAction
    data object PickAgain : TvAction
}
