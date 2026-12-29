package com.orbytedev.tvtimer.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import com.orbytedev.tvtimer.app.AppGraph
import java.io.File

private const val TAG = "ApkInstaller"

/** Cài đè app này bằng một phiên của [PackageInstaller]. Hệ thống trả lời cho [InstallReceiver]. */
class PackageApkInstaller(private val context: Context) : ApkInstaller {
    override fun install(apk: File) {
        val installer = context.packageManager.packageInstaller
        // Phiên cũ còn chờ (bấm Home ở hộp thoại) không bao giờ tự mất.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("app.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val answer = Intent(context, InstallReceiver::class.java)
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val pending =
                PendingIntent.getBroadcast(context, id, answer, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
            session.commit(pending.intentSender)
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                try {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    Log.w(TAG, "Không mở được hộp thoại cài", e)
                    AppGraph.get(context).updater.onInstallFailed()
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> {
                Log.w(TAG, "Cài không được: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                // Phiên cũ vừa bỏ cũng báo về: lúc đó còn một phiên khác đang chờ.
                val sessions = context.packageManager.packageInstaller.mySessions
                if (sessions.all { it.sessionId == session }) AppGraph.get(context).updater.onInstallFailed()
            }
        }
    }
}
