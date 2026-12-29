package com.orbytedev.tvtimer.core

import kotlinx.coroutines.flow.StateFlow

enum class UpdatePhase { IDLE, CHECKING, DOWNLOADING, CONFIRM_ON_TV, FAILED }

enum class UpdateError { NETWORK, INSTALL, LOCKED }

/** [latestVersion] is null unless a version newer than the one running has been found. */
data class UpdateStatus(
    val currentVersion: String,
    val latestVersion: String? = null,
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val error: UpdateError? = null,
)

/** Updates this app on the TV. Both calls return at once; [status] says how it goes. */
interface AppUpdater {
    val status: StateFlow<UpdateStatus>

    /** Looks for a newer version, unless that was done a short while ago. */
    fun refresh()

    fun install()
}
