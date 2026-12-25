package com.example.data.share

import com.example.data.local.CloudFileEntity
import com.example.data.local.ShareLinkDao
import com.example.data.local.ShareLinkEntity
import kotlinx.coroutines.flow.Flow
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

enum class ShareExpiryPreset(val label: String, val durationMs: Long?) {
    ONE_HOUR("1 hour", 60L * 60L * 1000L),
    ONE_DAY("1 day", 24L * 60L * 60L * 1000L),
    SEVEN_DAYS("7 days", 7L * 24L * 60L * 60L * 1000L),
    NEVER("Never", null)
}

sealed interface ShareAccessResult {
    data class Allowed(val link: ShareLinkEntity, val viewOnly: Boolean) : ShareAccessResult
    data class Denied(val reason: String) : ShareAccessResult
}

/**
 * Two-level URL Sharing System for KilooDrive:
 * - Level 1: Telegram bot deep link (`https://t.me/<bot>?start=<token>`) — works without hosting.
 * - Level 2: Optional real web share page (`https://<domain>/s/<token>`) when configured.
 * Security guarantees:
 * - Private vault or client-encrypted files can NEVER be shared by URL.
 * - Unguessable 128-bit+ tokens generated with SecureRandom.
 * - Passwords stored only as salted SHA-256 hashes and verified in constant time.
 * - Expiry, max downloads, view-only flag, and instant revocation enforced.
 */
class ShareLinkManager(
    private val shareLinkDao: ShareLinkDao
) {
    val allLinks: Flow<List<ShareLinkEntity>> = shareLinkDao.observeAllLinks()

    fun generateSecureToken(): String {
        val bytes = ByteArray(24) // 192 bits of entropy (>128-bit requirement)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    suspend fun createShareLink(
        file: CloudFileEntity,
        expiryPreset: ShareExpiryPreset,
        password: String = "",
        maxDownloads: Int = 0,
        viewOnly: Boolean = false,
        botUsername: String = "",
        webShareBaseUrl: String = ""
    ): Result<ShareLinkEntity> = runCatching {
        require(!file.isPrivateSpace && !file.isEncryptedClientSide) {
            "Private vault files can never be shared by URL."
        }
        val cleanWeb = webShareBaseUrl.trim().trimEnd('/')
        if (cleanWeb.isNotBlank()) {
            require(cleanWeb.startsWith("https://", ignoreCase = true)) {
                "Web share URL domain must use HTTPS."
            }
        }
        val cleanBot = botUsername.trim().removePrefix("@")
        val now = System.currentTimeMillis()
        val expiresAt = expiryPreset.durationMs?.let { now + it }
        val cleanPassword = password.trim()
        val salt = if (cleanPassword.isNotEmpty()) generateSalt() else ""
        val hash = if (cleanPassword.isNotEmpty()) hashPassword(cleanPassword, salt) else ""

        val link = ShareLinkEntity(
            id = "shr_${UUID.randomUUID()}",
            token = generateSecureToken(),
            fileId = file.id,
            fileName = file.displayName(),
            sizeBytes = file.sizeBytes,
            mimeType = file.mimeType,
            botUsername = cleanBot,
            webShareBaseUrl = cleanWeb,
            createdAtMs = now,
            expiresAtMs = expiresAt,
            passwordHash = hash,
            passwordSalt = salt,
            maxDownloads = maxDownloads.coerceAtLeast(0),
            downloadCount = 0,
            viewOnly = viewOnly,
            isRevoked = false
        )
        shareLinkDao.upsert(link)
        link
    }

    fun formatShareUrl(link: ShareLinkEntity): String {
        val cleanWeb = link.webShareBaseUrl.trim().trimEnd('/')
        if (cleanWeb.startsWith("https://", ignoreCase = true)) {
            return "$cleanWeb/s/${link.token}"
        }
        val bot = link.botUsername.trim().removePrefix("@").ifBlank { "KilooDriveBot" }
        return "https://t.me/$bot?start=${link.token}"
    }

    suspend fun evaluateAccess(
        token: String,
        providedPassword: String = "",
        nowMs: Long = System.currentTimeMillis(),
        recordDownload: Boolean = false
    ): ShareAccessResult {
        val link = shareLinkDao.getByToken(token.trim())
            ?: return ShareAccessResult.Denied("Share link not found.")
        if (link.isRevoked) {
            return ShareAccessResult.Denied("This share link has been revoked.")
        }
        val exp = link.expiresAtMs
        if (exp != null && nowMs >= exp) {
            return ShareAccessResult.Denied("This share link has expired.")
        }
        if (link.maxDownloads > 0 && link.downloadCount >= link.maxDownloads) {
            return ShareAccessResult.Denied("Download limit reached for this link.")
        }
        if (link.passwordHash.isNotBlank()) {
            val candidate = hashPassword(providedPassword.trim(), link.passwordSalt)
            val ok = MessageDigest.isEqual(
                link.passwordHash.toByteArray(Charsets.UTF_8),
                candidate.toByteArray(Charsets.UTF_8)
            )
            if (!ok) {
                return ShareAccessResult.Denied("Incorrect password for this share link.")
            }
        }
        if (recordDownload && !link.viewOnly) {
            shareLinkDao.incrementDownloadCount(link.id)
        }
        return ShareAccessResult.Allowed(link, viewOnly = link.viewOnly)
    }

    suspend fun syncRenamedFile(fileId: String, newDisplayName: String) {
        shareLinkDao.updateFileNameForFile(fileId, newDisplayName)
    }

    suspend fun revokeLink(linkId: String) {
        shareLinkDao.revokeById(linkId)
    }

    suspend fun revokeAllForFile(fileId: String) {
        shareLinkDao.revokeAllForFile(fileId)
    }

    suspend fun deleteLink(linkId: String) {
        shareLinkDao.deleteById(linkId)
    }

    private fun generateSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun hashPassword(password: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest("$salt:$password".toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
