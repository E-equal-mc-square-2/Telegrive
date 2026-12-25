package com.example.data.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

class ApkChecksumVerifier(private val context: Context) {

    fun calculateSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(8192)
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyApk(
        apkFile: File,
        metadata: UpdateMetadata,
        currentVersionCode: Int
    ): Result<Unit> = runCatching {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            error("Downloaded APK file is empty or missing.")
        }

        // 1. Require and verify SHA-256 checksum strictly before allowing install
        val expectedSha = metadata.sha256.trim()
        if (expectedSha.isBlank()) {
            error("Update rejected: missing SHA-256 checksum in release manifest.")
        }
        if (expectedSha.length != 64 || !expectedSha.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            error("Update rejected: invalid SHA-256 checksum format in release manifest.")
        }
        val calculated = calculateSha256(apkFile)
        if (!calculated.equals(expectedSha, ignoreCase = true)) {
            error("SHA-256 checksum mismatch! Expected: $expectedSha, Actual: $calculated")
        }

        // 2. Parse APK package archive info
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

        val archiveInfo: PackageInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: error("Invalid or corrupted Android package archive (.apk).")

        // 3. Verify exact Package Identity
        val expectedPackage = "com.kiloodrive.mm.app"
        if (archiveInfo.packageName != expectedPackage) {
            error("Package name mismatch! Expected: $expectedPackage, Found: ${archiveInfo.packageName}")
        }

        // 4. Verify Version Code and prevent downgrades
        val apkVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            archiveInfo.versionCode
        }

        if (apkVersionCode != metadata.versionCode && metadata.versionCode > 0) {
            error("Version code mismatch! Metadata: ${metadata.versionCode}, APK: $apkVersionCode")
        }

        if (apkVersionCode <= currentVersionCode) {
            error("Cannot install downgrade or identical version ($apkVersionCode <= installed $currentVersionCode).")
        }

        // 5. Verify Signing Certificate compatibility where practical
        verifySigningCompatibility(pm, archiveInfo)
    }

    private fun verifySigningCompatibility(pm: PackageManager, archiveInfo: PackageInfo) {
        val installedInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
            }
        }.getOrNull() ?: return // Not yet installed or running under Robolectric/isolated test

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val installedSignatures = installedInfo.signingInfo?.apkContentsSigners
            val newSignatures = archiveInfo.signingInfo?.apkContentsSigners
            if (installedSignatures != null && newSignatures != null) {
                val matches = installedSignatures.any { inst ->
                    newSignatures.any { newSig -> inst == newSig }
                }
                if (!matches) {
                    error("Signing certificate mismatch! The update is signed with a different key and cannot update the installed app.")
                }
            }
        } else {
            @Suppress("DEPRECATION")
            val installedSignatures = installedInfo.signatures
            @Suppress("DEPRECATION")
            val newSignatures = archiveInfo.signatures
            if (installedSignatures != null && newSignatures != null) {
                val matches = installedSignatures.any { inst ->
                    newSignatures.any { newSig -> inst == newSig }
                }
                if (!matches) {
                    error("Signing signature mismatch! Update signature is incompatible with the installed app.")
                }
            }
        }
    }

    fun extractSigningCertSha256(archiveInfo: PackageInfo): String {
        val rawCertBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            archiveInfo.signatures?.firstOrNull()?.toByteArray()
        } ?: return ""
        val digest = MessageDigest.getInstance("SHA-256").digest(rawCertBytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
