package com.orbytedev.tvtimer.app

import androidx.compose.runtime.Composable
import com.orbytedev.tvtimer.tvui.TvAction
import com.orbytedev.tvtimer.tvui.TvScreen
import com.orbytedev.tvtimer.tvui.screen.BedtimeScreen
import com.orbytedev.tvtimer.tvui.screen.LockedScreen
import com.orbytedev.tvtimer.tvui.screen.ParentCodeScreen
import com.orbytedev.tvtimer.tvui.screen.PickScreen
import com.orbytedev.tvtimer.tvui.screen.SetupScreen
import com.orbytedev.tvtimer.tvui.screen.TimeUpScreen
import com.orbytedev.tvtimer.tvui.screen.UpdatingScreen
import com.orbytedev.tvtimer.tvui.screen.WaitingScreen
import com.orbytedev.tvtimer.tvui.theme.TvTheme

/** Vẽ [screen]. [version] là phiên bản app, hiện mờ ở màn hình chọn bé. Mỗi loại là một nhánh riêng, nên đổi loại thì những gì đang chọn dở bị bỏ. */
@Composable
internal fun TvScreenContent(screen: TvScreen, version: String?, onAction: (TvAction) -> Unit) = TvTheme {
    when (screen) {
        is TvScreen.Setup -> SetupScreen(screen)
        is TvScreen.Pick -> PickScreen(screen, onAction, version)
        is TvScreen.Waiting -> WaitingScreen(screen, onAction)
        is TvScreen.ParentCode -> ParentCodeScreen(screen, onAction)
        is TvScreen.TimeUp -> TimeUpScreen(screen, onAction)
        is TvScreen.Locked -> LockedScreen(screen, onAction)
        TvScreen.Bedtime -> BedtimeScreen(onAction)
        is TvScreen.Updating -> UpdatingScreen(screen)
    }
}
