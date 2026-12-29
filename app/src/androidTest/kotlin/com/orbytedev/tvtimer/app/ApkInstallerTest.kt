package com.orbytedev.tvtimer.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.orbytedev.tvtimer.app.update.PackageApkInstaller
import java.io.File
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Giao một file APK cho hệ thống và chờ hộp thoại cài hiện ra. Không bấm cài: cài đè app đang test sẽ
 * giết luôn tiến trình test.
 */
@RunWith(AndroidJUnit4::class)
class ApkInstallerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @After
    fun close() {
        EmulatorDevice.shell("input keyevent KEYCODE_HOME")
        val installer = context.packageManager.packageInstaller
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        EmulatorDevice.restoreSettings()
    }

    @Test
    fun theSystemAsksOnTheTvBeforeInstalling() {
        EmulatorDevice.enableService()
        EmulatorDevice.uncoverTheApp()
        val apk = File(context.cacheDir, "update.apk")
        File(context.applicationInfo.sourceDir).copyTo(apk, overwrite = true)

        PackageApkInstaller(context).install(apk)

        EmulatorDevice.await("the install dialog") {
            EmulatorDevice.shell("dumpsys window windows").lineSequence()
                .any { "mCurrentFocus" in it && "packageinstaller" in it }
        }
    }
}
