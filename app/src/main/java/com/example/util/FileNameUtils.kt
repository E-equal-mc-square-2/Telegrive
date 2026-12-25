package com.example.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Normalizes, recovers, and formats human-readable file names while keeping
 * internal UUID-based storage keys separate from user-visible display names.
 */
object FileNameUtils {

    private val LEADING_INTERNAL_ID_REGEX = Regex(
        pattern = "^(?:(?:fil|backup|backup_tmp|dec)_)?[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}[_\\-]+(.+)$"
    )

    private val BARE_UUID_REGEX = Regex(
        pattern = "^(?:(?:fil|backup|backup_tmp|dec)_)?[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}(?:\\.[a-zA-Z0-9]{1,8})?$"
    )

    private val UUID_PREFIX_ONLY_REGEX = Regex(
        pattern = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
    )

    private val HEX_NOISE_REGEX = Regex("^[0-9a-fA-F]{24,}(?:\\.[a-zA-Z0-9]{1,8})?$")

    private val DATE_FORMATTER = ThreadLocal.withInitial {
        SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US)
    }

    /**
     * Strips internal UUID/staging prefixes such as
     * `8a1ae7ed-b3e1-4d2a-8b9a-1234567890ab_IMG_1234.jpg` or
     * `fil_<uuid>_test-photo.jpg` -> `IMG_1234.jpg` / `test-photo.jpg`.
     */
    fun stripInternalPrefix(rawName: String?): String {
        val trimmed = rawName?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        val cleaned = LEADING_INTERNAL_ID_REGEX.matchEntire(trimmed)?.groupValues?.getOrNull(1)?.trim()
        return if (!cleaned.isNullOrBlank()) cleaned else trimmed
    }

    /**
     * Returns true when the name looks like an auto-generated UUID or opaque hex storage identifier.
     */
    fun isUuidOrStorageName(rawName: String?): Boolean {
        val trimmed = rawName?.trim().orEmpty()
        if (trimmed.isEmpty()) return true
        return BARE_UUID_REGEX.matches(trimmed) ||
            UUID_PREFIX_ONLY_REGEX.matches(trimmed) ||
            HEX_NOISE_REGEX.matches(trimmed) ||
            trimmed.equals("file", ignoreCase = true) ||
            trimmed.startsWith("backup_tmp_", ignoreCase = true) && !trimmed.substringAfter("backup_tmp_").contains('_') ||
            trimmed.startsWith("backup_", ignoreCase = true) && BARE_UUID_REGEX.matches(trimmed.removePrefix("backup_"))
    }

    /**
     * Resolves the best human-readable file name from available candidates
     * (`originalName`, `name`, Telegram document `fileName`), falling back to
     * a friendly label like `Photo • 21 Dec 2026` if all candidates are UUIDs/blank.
     */
    fun resolveDisplayName(
        originalName: String?,
        fallbackName: String?,
        mimeType: String = "",
        createdAtMs: Long = 0L
    ): String {
        val candidates = listOfNotNull(originalName, fallbackName)
            .map { stripInternalPrefix(it) }
            .filter { it.isNotBlank() }

        for (candidate in candidates) {
            if (!isUuidOrStorageName(candidate)) {
                return candidate
            }
        }

        val firstNonBlank = candidates.firstOrNull().orEmpty()
        val ext = firstNonBlank.substringAfterLast('.', "")
            .takeIf { it.isNotBlank() && it.length <= 6 && it != firstNonBlank }
        return friendlyFallbackName(mimeType = mimeType, createdAtMs = createdAtMs, extension = ext)
    }

    /**
     * Resolves a safe export/download filename while preserving a real extension when possible.
     */
    fun resolveExportFileName(
        originalName: String?,
        fallbackName: String?,
        mimeType: String = "",
        createdAtMs: Long = 0L
    ): String {
        val display = resolveDisplayName(originalName, fallbackName, mimeType, createdAtMs)
        val hasExtension = display.contains('.') && display.substringAfterLast('.').length in 1..8
        val sanitized = display
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim()
            .ifBlank { "file" }
        if (hasExtension) return sanitized
        val inferredExt = extensionFromMime(mimeType)
        return if (inferredExt != null) "$sanitized.$inferredExt" else sanitized
    }

    /**
     * Sanitizes a user-supplied filename for storage as `originalName` without allowing path separators.
     */
    fun sanitizeOriginalName(rawName: String?, fallback: String): String {
        val stripped = stripInternalPrefix(rawName)
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[*?\"<>|\\p{Cntrl}]"), "_")
            .trim()
        return stripped.ifBlank { fallback }
    }

    fun friendlyFallbackName(
        mimeType: String,
        createdAtMs: Long,
        extension: String? = null
    ): String {
        val lowerMime = mimeType.lowercase(Locale.US)
        val lowerExt = extension?.lowercase(Locale.US).orEmpty()
        val label = when {
            lowerMime.startsWith("image/") || lowerExt in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif") -> "Photo"
            lowerMime.startsWith("video/") || lowerExt in setOf("mp4", "mov", "mkv", "webm", "avi", "3gp") -> "Video"
            lowerMime.startsWith("audio/") || lowerExt in setOf("mp3", "m4a", "aac", "wav", "flac", "ogg") -> "Audio"
            lowerMime == "application/pdf" || lowerExt == "pdf" -> "Document"
            lowerExt in setOf("zip", "rar", "7z", "tar", "gz") -> "Archive"
            else -> "File"
        }
        val dateText = if (createdAtMs > 0L) {
            DATE_FORMATTER.get()?.format(Date(createdAtMs)) ?: "Saved"
        } else {
            DATE_FORMATTER.get()?.format(Date()) ?: "Saved"
        }
        return if (!extension.isNullOrBlank()) "$label • $dateText.$extension" else "$label • $dateText"
    }

    fun extensionFromMime(mimeType: String): String? {
        return when (mimeType.lowercase(Locale.US).substringBefore(';').trim()) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/heic" -> "heic"
            "image/heif" -> "heif"
            "video/mp4" -> "mp4"
            "video/quicktime" -> "mov"
            "video/x-matroska" -> "mkv"
            "video/webm" -> "webm"
            "video/3gpp" -> "3gp"
            "audio/mpeg" -> "mp3"
            "audio/mp4", "audio/x-m4a" -> "m4a"
            "audio/wav", "audio/x-wav" -> "wav"
            "application/pdf" -> "pdf"
            "text/plain" -> "txt"
            "application/zip" -> "zip"
            else -> null
        }
    }
}
