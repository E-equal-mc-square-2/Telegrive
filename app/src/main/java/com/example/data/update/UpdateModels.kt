package com.example.data.update

import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class UpdateMetadata(
    val version: String,
    val versionCode: Int,
    val releaseName: String,
    val releaseNotes: String,
    val downloadUrl: String = "",
    val sha256: String = "",
    val mandatoryUpdate: Boolean = false,
    val minimumSupportedVersionCode: Int = 1,
    val publishedAt: String = "",
    val releaseId: String = "",
    val apkSizeBytes: Long = 0L,
    val updatesEnabled: Boolean = true
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class UpdateAvailable(val metadata: UpdateMetadata) : UpdateState
    data class Downloading(
        val metadata: UpdateMetadata,
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateState
    data object Verifying : UpdateState
    data class ReadyToInstall(
        val metadata: UpdateMetadata,
        val apkFile: File
    ) : UpdateState
    data object InstallationPending : UpdateState
    data class Failed(
        val errorMessage: String,
        val canRetry: Boolean = true
    ) : UpdateState
}
