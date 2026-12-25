package com.example.data.update

import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.File
import java.io.FileInputStream

sealed interface PackageInstallEvent {
    data object Succeeded : PackageInstallEvent
    data class Failed(val message: String) : PackageInstallEvent
}

object InstallResultBus {
    private val _events = MutableSharedFlow<PackageInstallEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<PackageInstallEvent> = _events.asSharedFlow()

    fun emit(event: PackageInstallEvent) {
        _events.tryEmit(event)
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                InstallResultBus.emit(PackageInstallEvent.Succeeded)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                InstallResultBus.emit(PackageInstallEvent.Failed("Update installation was canceled."))
            }
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    ?: "Android PackageInstaller failed (status $status)."
                InstallResultBus.emit(PackageInstallEvent.Failed(msg))
            }
        }
    }
}

class ApkInstaller(private val context: Context) {

    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun promptInstallPermission(): Result<Unit> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    /**
     * Future-proof seam for Device Owner / managed-device silent self-update.
     * Normal sideloaded installs always fall back to user-confirmed PackageInstaller sessions.
     */
    fun isDeviceOwnerSilentInstallCapable(): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return false
        return runCatching { dpm.isDeviceOwnerApp(context.packageName) }.getOrDefault(false)
    }

    /**
     * Keeps a copy of the currently installed APK for emergency manual rollback / recovery
     * if a newly installed version crashes on first launch.
     */
    fun archiveInstalledApkForRollback(currentVersionName: String, currentVersionCode: Int): File? {
        return runCatching {
            val sourceDir = context.applicationInfo.sourceDir?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val sourceApk = File(sourceDir)
            if (!sourceApk.exists() || sourceApk.length() <= 0L) return@runCatching null
            val rollbackDir = File(context.filesDir, "kiloodrive_rollback").apply { mkdirs() }
            rollbackDir.listFiles()?.forEach { runCatching { it.delete() } }
            val dest = File(rollbackDir, "KilooDrive_prev_v${currentVersionName}_${currentVersionCode}.apk")
            sourceApk.copyTo(dest, overwrite = true)
            dest
        }.getOrNull()
    }

    fun getRollbackApk(): File? {
        val rollbackDir = File(context.filesDir, "kiloodrive_rollback")
        return rollbackDir.listFiles()?.firstOrNull { it.extension.equals("apk", ignoreCase = true) && it.length() > 0L }
    }

    fun startInstallation(apkFile: File): Result<Unit> = runCatching {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            error("Cannot install update: APK file does not exist.")
        }

        val canSilentInstall = isDeviceOwnerSilentInstallCapable()
        if (!canSilentInstall && !canInstallPackages()) {
            promptInstallPermission().getOrThrow()
            error("Installation permission required. Allow 'Install unknown apps' for KilooDrive and tap Install again.")
        }

        val packageInstaller = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apkFile.length())
            if (canSilentInstall && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }

        val sessionId = packageInstaller.createSession(params)
        val session = packageInstaller.openSession(sessionId)

        try {
            session.openWrite("telegrive_update.apk", 0, apkFile.length()).use { out ->
                FileInputStream(apkFile).use { input ->
                    val buffer = ByteArray(65_536)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        out.write(buffer, 0, read)
                    }
                    session.fsync(out)
                }
            }

            val callbackIntent = Intent(context, InstallResultReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, flags)
            session.commit(pendingIntent.intentSender)
        } catch (t: Throwable) {
            runCatching { session.abandon() }
            throw t
        }
    }
}
