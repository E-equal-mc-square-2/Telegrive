package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.devanta.AiActionLogEntry
import com.example.data.devanta.AiChatMessage
import com.example.data.devanta.AiModelInfo
import com.example.data.devanta.AiPermissionScope
import com.example.data.devanta.DeVantaDefaults
import com.example.data.devanta.PendingDestructiveAction
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidDivider
import com.example.ui.components.LiquidGlassDialog
import com.example.ui.components.LiquidPillBadge
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidSegmentedControl
import com.example.ui.components.LiquidTextField
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.theme.StatusEmerald
import com.example.ui.util.Formatters

@Composable
fun DeVantaAiScreen(
    enabled: Boolean,
    hasSavedApiKey: Boolean,
    baseUrl: String,
    selectedModelId: String,
    permissionScope: AiPermissionScope,
    models: List<AiModelInfo>,
    messages: List<AiChatMessage>,
    isBusy: Boolean,
    errorMessage: String?,
    actionLog: List<AiActionLogEntry>,
    pendingDestructiveAction: PendingDestructiveAction?,
    onSelectModel: (String) -> Unit,
    onRefreshModels: () -> Unit,
    onSendPrompt: (String) -> Unit,
    onStopStream: () -> Unit,
    onCopyMessage: (String) -> Unit,
    onClearChat: () -> Unit,
    onSaveSettings: (baseUrl: String, apiKeyInput: String, scope: AiPermissionScope, enabled: Boolean) -> Unit,
    onSelectScope: (AiPermissionScope) -> Unit,
    onDeleteApiKey: () -> Unit,
    onKillSwitch: () -> Unit,
    onClearActionLog: () -> Unit,
    onConfirmPendingAction: () -> Unit,
    onDismissPendingAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Chat, 1 = Connector Settings

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "De Vanta AI",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = if (hasSavedApiKey && enabled) {
                        "Connected • Scope: ${permissionScope.label}"
                    } else {
                        "Bring your own key • Nothing is sent while Off"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            LiquidPillBadge(
                text = if (hasSavedApiKey && enabled) "Ready" else "Off",
                color = if (hasSavedApiKey && enabled) StatusEmerald else StatusAmber
            )
        }

        Spacer(Modifier.height(10.dp))

        LiquidSegmentedControl(
            options = listOf(0, 1),
            selectedOption = activeTab,
            labelProvider = { if (it == 0) "Chat" else "Connector Settings" },
            onSelect = { activeTab = it }
        )

        Spacer(Modifier.height(10.dp))

        if (activeTab == 0) {
            DeVantaChatPane(
                enabled = enabled,
                hasSavedApiKey = hasSavedApiKey,
                selectedModelId = selectedModelId,
                models = models,
                messages = messages,
                isBusy = isBusy,
                errorMessage = errorMessage,
                onSelectModel = onSelectModel,
                onRefreshModels = onRefreshModels,
                onSendPrompt = onSendPrompt,
                onStopStream = onStopStream,
                onCopyMessage = onCopyMessage,
                onClearChat = onClearChat,
                onOpenSettings = { activeTab = 1 },
                modifier = Modifier.weight(1f)
            )
        } else {
            DeVantaSettingsPane(
                enabled = enabled,
                hasSavedApiKey = hasSavedApiKey,
                initialBaseUrl = baseUrl,
                permissionScope = permissionScope,
                modelsCount = models.size,
                actionLog = actionLog,
                onSaveSettings = onSaveSettings,
                onSelectScope = onSelectScope,
                onRefreshModels = onRefreshModels,
                onDeleteApiKey = onDeleteApiKey,
                onKillSwitch = onKillSwitch,
                onClearActionLog = onClearActionLog,
                modifier = Modifier.weight(1f)
            )
        }
    }

    if (pendingDestructiveAction != null) {
        LiquidGlassDialog(
            onDismissRequest = onDismissPendingAction,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = StatusCoral
                    )
                    Text(pendingDestructiveAction.title, style = MaterialTheme.typography.titleLarge)
                }
            },
            dismissButton = {
                LiquidSecondaryButton(
                    onClick = onDismissPendingAction,
                    modifier = Modifier.testTag("devanta_cancel_destructive_button")
                ) {
                    Text("Cancel")
                }
            },
            confirmButton = {
                LiquidPrimaryButton(
                    onClick = onConfirmPendingAction,
                    modifier = Modifier.testTag("devanta_confirm_destructive_button")
                ) {
                    Text("Confirm")
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = pendingDestructiveAction.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (pendingDestructiveAction.affectedFileNames.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            pendingDestructiveAction.affectedFileNames.take(8).forEach { name ->
                                Text(
                                    text = "• $name",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            if (pendingDestructiveAction.affectedFileNames.size > 8) {
                                Text(
                                    text = "...and ${pendingDestructiveAction.affectedFileNames.size - 8} more",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                Text(
                    text = "Even in Full mode, destructive actions always ask for confirmation.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DeVantaChatPane(
    enabled: Boolean,
    hasSavedApiKey: Boolean,
    selectedModelId: String,
    models: List<AiModelInfo>,
    messages: List<AiChatMessage>,
    isBusy: Boolean,
    errorMessage: String?,
    onSelectModel: (String) -> Unit,
    onRefreshModels: () -> Unit,
    onSendPrompt: (String) -> Unit,
    onStopStream: () -> Unit,
    onCopyMessage: (String) -> Unit,
    onClearChat: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, messages.lastOrNull()?.content?.length) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Model picker row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            models.forEach { model ->
                FilterChip(
                    selected = model.id == selectedModelId,
                    onClick = { onSelectModel(model.id) },
                    label = { Text(model.displayName, maxLines = 1) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
            }
            IconButton(
                onClick = onRefreshModels,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("devanta_refresh_models_button")
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh AI models")
            }
            if (messages.isNotEmpty()) {
                IconButton(
                    onClick = onClearChat,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("devanta_clear_chat_button")
                ) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear chat history")
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        if (!hasSavedApiKey || !enabled) {
            GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (!hasSavedApiKey) "Add your De Vanta API key" else "Connector is paused",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "No master key is bundled in KilooDrive. Enter your own key to chat with De Vanta AI or use local drive commands like \"Find duplicates\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                LiquidPrimaryButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("devanta_open_connector_settings_button")
                ) {
                    Text("Configure Connector")
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (!errorMessage.isNullOrBlank()) {
            Surface(
                color = StatusCoral.copy(alpha = 0.14f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.8.dp, StatusCoral.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            ) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusCoral,
                    modifier = Modifier.padding(12.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        // Quick command chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "Find duplicates",
                "Recent files",
                "Storage stats",
                "Retry failed uploads"
            ).forEach { cmd ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    onClick = { onSendPrompt(cmd) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text(
                        text = cmd,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Message list
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = "Ask in English or Burmese",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Try \"Find duplicates\", \"Storage stats\", or ask about your files.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(messages, key = { it.id }) { msg ->
                    ChatBubble(message = msg, onCopy = { onCopyMessage(msg.content) })
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Input row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LiquidTextField(
                value = input,
                onValueChange = { input = it },
                label = "Message De Vanta AI",
                placeholder = "Ask or run a drive command...",
                singleLine = false,
                modifier = Modifier
                    .weight(1f)
                    .testTag("devanta_chat_input")
            )
            if (isBusy) {
                IconButton(
                    onClick = onStopStream,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(StatusCoral.copy(alpha = 0.16f))
                        .testTag("devanta_stop_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = "Stop generating",
                        tint = StatusCoral
                    )
                }
            } else {
                IconButton(
                    onClick = {
                        val trimmed = input.trim()
                        if (trimmed.isNotEmpty()) {
                            onSendPrompt(trimmed)
                            input = ""
                        }
                    },
                    enabled = input.isNotBlank(),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = if (input.isNotBlank()) 0.18f else 0.08f))
                        .testTag("devanta_send_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send message",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(
    message: AiChatMessage,
    onCopy: () -> Unit
) {
    val isUser = message.role == "user"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = when {
                message.isError -> StatusCoral.copy(alpha = 0.14f)
                isUser -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceVariant
            },
            modifier = Modifier
                .fillMaxWidth(if (isUser) 0.84f else 0.92f)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isUser) "You" else (message.modelId ?: "De Vanta AI"),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!message.emotionTag.isNullOrBlank()) {
                            LiquidPillBadge(
                                text = message.emotionTag,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (!isUser && message.content.isNotBlank()) {
                        IconButton(
                            onClick = onCopy,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy response",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = message.content.ifBlank { "..." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (message.isError) StatusCoral else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun DeVantaSettingsPane(
    enabled: Boolean,
    hasSavedApiKey: Boolean,
    initialBaseUrl: String,
    permissionScope: AiPermissionScope,
    modelsCount: Int,
    actionLog: List<AiActionLogEntry>,
    onSaveSettings: (baseUrl: String, apiKeyInput: String, scope: AiPermissionScope, enabled: Boolean) -> Unit,
    onSelectScope: (AiPermissionScope) -> Unit,
    onRefreshModels: () -> Unit,
    onDeleteApiKey: () -> Unit,
    onKillSwitch: () -> Unit,
    onClearActionLog: () -> Unit,
    modifier: Modifier = Modifier
) {
    var baseUrlDraft by remember(initialBaseUrl) {
        mutableStateOf(initialBaseUrl.ifBlank { DeVantaDefaults.BASE_URL })
    }
    var apiKeyDraft by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Endpoint & Encrypted API Key", style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Your API key is encrypted with Android Keystore on this device. No key is ever bundled inside KilooDrive.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                LiquidTextField(
                    value = baseUrlDraft,
                    onValueChange = { baseUrlDraft = it },
                    label = "OpenAI-Compatible Base URL",
                    placeholder = DeVantaDefaults.BASE_URL,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("devanta_base_url_input")
                )
                Spacer(Modifier.height(8.dp))
                LiquidTextField(
                    value = apiKeyDraft,
                    onValueChange = { apiKeyDraft = it },
                    label = if (hasSavedApiKey) "Replace API Key (saved securely)" else "De Vanta API Key",
                    placeholder = if (hasSavedApiKey) "••••••••••••" else "Enter your API key",
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("devanta_api_key_input")
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidPrimaryButton(
                        onClick = {
                            onSaveSettings(baseUrlDraft.trim(), apiKeyDraft.trim(), permissionScope, true)
                            apiKeyDraft = ""
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("devanta_save_settings_button")
                    ) {
                        Text("Save & Enable")
                    }
                    LiquidSecondaryButton(
                        onClick = onRefreshModels,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Load Models ($modelsCount)")
                    }
                }
                if (hasSavedApiKey) {
                    Spacer(Modifier.height(8.dp))
                    LiquidSecondaryButton(
                        onClick = onDeleteApiKey,
                        tint = StatusCoral,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("devanta_delete_key_button")
                    ) {
                        Text("Delete Saved API Key")
                    }
                }
            }
        }

        item {
            GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Text("Permission Scope", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = permissionScope.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                LiquidSegmentedControl(
                    options = AiPermissionScope.entries,
                    selectedOption = permissionScope,
                    labelProvider = { scope ->
                        when (scope) {
                            AiPermissionScope.OFF -> "Off"
                            AiPermissionScope.READ_ONLY -> "Read"
                            AiPermissionScope.READ_WRITE -> "R/W"
                            AiPermissionScope.FULL_WITH_CONFIRM -> "Full*"
                        }
                    },
                    onSelect = onSelectScope
                )
                Spacer(Modifier.height(10.dp))
                LiquidSecondaryButton(
                    onClick = onKillSwitch,
                    tint = StatusCoral,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("devanta_kill_switch_button")
                ) {
                    Text(if (enabled) "Disconnect AI (Kill Switch)" else "Reset & Wipe AI Connection")
                }
            }
        }

        item {
            GlassCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Action Log (${actionLog.size})", style = MaterialTheme.typography.titleSmall)
                    if (actionLog.isNotEmpty()) {
                        TextButton(onClick = onClearActionLog) {
                            Text("Clear Log")
                        }
                    }
                }
                if (actionLog.isEmpty()) {
                    Text(
                        text = "No AI tool actions logged yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        actionLog.take(25).forEachIndexed { idx, entry ->
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = entry.toolName,
                                        style = MonoCodeStyle,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    LiquidPillBadge(
                                        text = entry.outcome,
                                        color = when (entry.outcome) {
                                            "ALLOWED", "CONFIRMED" -> StatusEmerald
                                            "CONFIRM_REQUIRED" -> StatusAmber
                                            else -> StatusCoral
                                        }
                                    )
                                }
                                Text(
                                    text = "${entry.message} (${Formatters.formatDateTime(entry.timestampMs)})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (idx < actionLog.take(25).lastIndex) {
                                LiquidDivider(insetStart = 0.dp, insetEnd = 0.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}
