package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidGlassDialog
import com.example.ui.components.LiquidPrimaryButton

private data class FaqEntry(val question: String, val answer: String)

private val HONEST_FAQ_ENTRIES = listOf(
    FaqEntry(
        question = "Isn't this just Telegram storage?",
        answer = "Yes — Telegram holds the files in your own private channel. KilooDrive turns that into a real cloud drive with folders, photo timeline, auto-backup, search, big-file splitting, previews, share links, and AI helpers."
    ),
    FaqEntry(
        question = "Why pay if Telegram is free?",
        answer = "You never pay for storage. Core storage, upload, download, and export are always free. Paid plans unlock convenience features like batch auto-backup rules, advanced tools, and Pro workflow upgrades."
    ),
    FaqEntry(
        question = "Can the developer see my files?",
        answer = "No. KilooDrive signs in directly to your own Telegram account and stores files in your own private channel. There are no developer file servers, and optional Private Space encryption wraps files with AES-256-GCM before upload."
    ),
    FaqEntry(
        question = "What if Telegram changes its rules?",
        answer = "KilooDrive always follows Telegram's own rules, file-size limits, and rate limits. We cannot guarantee Telegram will never change its policies, so keeping backups of critical files is always smart."
    ),
    FaqEntry(
        question = "What if the app shuts down?",
        answer = "Your files remain safely inside your own Telegram private channel and standard Telegram apps can still access them. Download and export are never locked behind a subscription."
    ),
    FaqEntry(
        question = "How do big files work?",
        answer = "Files larger than Telegram's standard 2 GB single-file limit are split on disk into safe 1.9 GB .part chunks with a JSON manifest and SHA-256 checksums, then rejoined and verified on download. Multi-part videos must be joined before playing in ExoPlayer."
    ),
    FaqEntry(
        question = "Does AI access my files automatically?",
        answer = "No. De Vanta AI starts Off with no bundled key. When you add your own key, the default scope is Read only. Write actions require Read & Write, and moving files to Trash always asks for confirmation even in Full mode."
    )
)

@Composable
fun HonestFaqDialog(onDismiss: () -> Unit) {
    LiquidGlassDialog(
        onDismissRequest = onDismiss,
        title = { Text("FAQ & Honest Storage Guide", style = MaterialTheme.typography.titleLarge) },
        confirmButton = {
            LiquidPrimaryButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HONEST_FAQ_ENTRIES.forEachIndexed { index, entry ->
                Column {
                    Text(
                        text = entry.question,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = entry.answer,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (index < HONEST_FAQ_ENTRIES.lastIndex) {
                    LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                }
            }
        }
    }
}
