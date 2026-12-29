package com.orbytedev.tvtimer.core

sealed interface Command {
    data class Select(val viewers: Set<ChildId>) : Command
    /** A parent picks on the phone who is watching. No approval is needed, and a locked TV stays locked, at bedtime too. */
    data class SwitchViewer(val child: ChildId) : Command
    data object Approve : Command
    data object Deny : Command
    data class AdjustTime(val child: ChildId, val deltaMin: Int) : Command
    /** Undoes taking time away, to the second: the last of a child's time is rarely a whole number of minutes. */
    data class RestoreTime(val child: ChildId, val seconds: Int) : Command
    data class TransferUsed(val from: ChildId, val to: ChildId, val minutes: Int) : Command
    data class SetLimit(val child: ChildId, val limit: DailyLimit) : Command
    data class SetApprovalRequired(val on: Boolean) : Command
    data class SetBedtime(val minute: Int?) : Command
    data object LockNow : Command
    data object Unlock : Command
    data object EnterParentMode : Command
    data object ExitParentMode : Command
    data object ParentActivity : Command
    data object ChangeViewer : Command
    data object ScreenOff : Command
    data object ScreenOn : Command
    data object ResetDay : Command
}

enum class RejectReason { RECEIVER_NOT_ENOUGH, NOT_ENOUGH_USED, NOT_ALLOWED_NOW }

sealed interface CommandResult {
    data object Ok : CommandResult
    data class Rejected(val reason: RejectReason) : CommandResult
}
