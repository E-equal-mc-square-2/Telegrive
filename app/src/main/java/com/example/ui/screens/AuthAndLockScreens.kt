package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.domain.model.StorageChannelState
import com.example.domain.model.TelegramAuthStep
import com.example.security.BiometricHelper
import com.example.ui.components.GlassCard
import com.example.ui.components.LiquidGlassBackdrop
import com.example.ui.components.LiquidPrimaryButton
import com.example.ui.components.LiquidSecondaryButton
import com.example.ui.components.LiquidTextField
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCoral
import com.example.ui.util.Formatters

@Composable
fun AuthScreen(
    authStep: TelegramAuthStep,
    channelState: StorageChannelState,
    isBusy: Boolean,
    onSubmitPhone: (String) -> Unit,
    onRequestQr: () -> Unit,
    onSubmitCode: (String) -> Unit,
    onResendCode: () -> Unit,
    onSubmitEmail: (String) -> Unit,
    onSubmitEmailCode: (String) -> Unit,
    onSubmitPassword: (String) -> Unit,
    onApproveChannelCreation: () -> Unit,
    onOpenPremiumCatalog: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val scroll = rememberScrollState()
    val canStepBack = onBack != null &&
        authStep !is TelegramAuthStep.WaitPhoneOrQr &&
        authStep !is TelegramAuthStep.Initializing &&
        authStep !is TelegramAuthStep.ConfigurationRequired
    BackHandler(enabled = canStepBack) {
        onBack?.invoke()
    }
    Box(
        modifier = modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .widthIn(max = 520.dp)
                .align(Alignment.TopCenter),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .border(
                        width = 0.85.dp,
                        brush = Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.04f))
                        ),
                        shape = RoundedCornerShape(26.dp)
                    )
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_hero_vault_1797270022653),
                    contentDescription = "KilooDrive Private Cloud Illustration",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.72f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(18.dp)
                ) {
                    Text(
                        text = "KilooDrive",
                        style = MaterialTheme.typography.displayMedium,
                        color = Color(0xFFF5F3FA)
                    )
                    Text(
                        text = "Your Telegram. Your Private Cloud.",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            when (authStep) {
                is TelegramAuthStep.ConfigurationRequired -> {
                    GlassCard(highlighted = true, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = StatusAmber)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Telegram API Configuration Needed",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = authStep.reason,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "No developer-owned servers or dummy logins are used. Add TELEGRAM_API_ID and TELEGRAM_API_HASH in AI Studio Secrets to connect directly via TDLib MTProto.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        LiquidPrimaryButton(
                            onClick = onOpenPremiumCatalog,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("explore_plans_button")
                        ) {
                            Text("View Plans & Pricing")
                        }
                    }
                }

                TelegramAuthStep.Initializing -> {
                    GlassCard(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(strokeWidth = 2.5.dp)
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Starting TDLib MTProto session…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                TelegramAuthStep.WaitPhoneOrQr -> {
                    var phone by remember { mutableStateOf("") }
                    GlassCard(highlighted = true, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Sign in with Telegram",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "No separate KilooDrive account or password needed. Your Telegram session stays strictly on this device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        LiquidTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            inputTestTag = "auth_phone_input",
                            label = "Phone number",
                            placeholder = "+959...",
                            leadingIcon = Icons.Rounded.Phone,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        LiquidPrimaryButton(
                            onClick = { onSubmitPhone(phone) },
                            enabled = phone.isNotBlank() && !isBusy,
                            isLoading = isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_phone_submit")
                        ) {
                            Text(if (isBusy) "Connecting…" else "Continue with Phone")
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        LiquidSecondaryButton(
                            onClick = onRequestQr,
                            enabled = !isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_qr_button")
                        ) {
                            Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sign in with QR Code")
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(
                            onClick = onOpenPremiumCatalog,
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .testTag("auth_browse_plans_button")
                        ) {
                            Text("View Storage Plans & Offline Key Activation")
                        }
                    }
                }

                is TelegramAuthStep.WaitQrCode -> {
                    val qrBitmap: Bitmap? = remember(authStep.loginLink) {
                        Formatters.generateQrBitmap(authStep.loginLink, 520)
                    }
                    GlassCard(highlighted = true, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Scan with Telegram",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Open Telegram on another device → Settings → Devices → Link Desktop Device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        if (qrBitmap != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Color.White)
                                    .padding(14.dp)
                            ) {
                                Image(
                                    bitmap = qrBitmap.asImageBitmap(),
                                    contentDescription = "Telegram Login QR Code",
                                    modifier = Modifier.size(216.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(
                            onClick = onRequestQr,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text("Refresh QR Code")
                        }
                        if (onBack != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            TextButton(
                                onClick = onBack,
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text("← Back / Change Phone Number", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                is TelegramAuthStep.WaitCode -> {
                    var code by remember { mutableStateOf("") }
                    GlassCard(highlighted = true, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Verification Code",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "${authStep.deliveryHint} (${authStep.phoneNumber})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        LiquidTextField(
                            value = code,
                            onValueChange = { code = it },
                            inputTestTag = "auth_code_input",
                            label = "${authStep.codeLength}-digit code",
                            placeholder = "Enter code",
                            leadingIcon = Icons.Rounded.Sms,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        LiquidPrimaryButton(
                            onClick = { onSubmitCode(code) },
                            enabled = code.isNotBlank() && !isBusy,
                            isLoading = isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_code_submit")
                        ) {
                            Text("Verify Code")
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(
                            onClick = onResendCode,
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("Resend Code")
                        }
                        if (onBack != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            TextButton(
                                onClick = onBack,
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text("← Back / Change Phone Number", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                is TelegramAuthStep.WaitEmailAddress -> {
                    var email by remember { mutableStateOf("") }
                    GlassCard(highlighted = true, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Email Verification",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = authStep.hint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        LiquidTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = "Email address",
                            placeholder = "you@domain.com",
                            leadingIcon = Icons.Rounded.Email,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        LiquidPrimaryButton(
                            onClick = { onSubmitEmail(email) },
                            enabled = email.isNotBlank() && !isBusy,
                            isLoading = isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Send Verification Email")
                        }
                        if (onBack != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            TextButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .testTag("auth_back_button")
                            ) {
                                Text("← Back / Change Login", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                is TelegramAuthStep.WaitEmailCode -> {
                    var emailCode by remember { mutableStateOf("") }
                    GlassCard(highlighted = true, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Check Your Email",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Enter the ${authStep.codeLength}-digit code sent to ${authStep.emailPattern}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        LiquidTextField(
                            value = emailCode,
                            onValueChange = { emailCode = it },
                            label = "Email code",
                            leadingIcon = Icons.Rounded.Sms,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        LiquidPrimaryButton(
                            onClick = { onSubmitEmailCode(emailCode) },
                            enabled = emailCode.isNotBlank() && !isBusy,
                            isLoading = isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Verify Email Code")
                        }
                        if (onBack != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            TextButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .testTag("auth_back_button")
                            ) {
                                Text("← Back / Change Login", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                is TelegramAuthStep.WaitPassword -> {
                    var password by remember { mutableStateOf("") }
                    GlassCard(highlighted = true, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Two-Step Verification",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Enter your Telegram cloud password directly inside Telegram's official TDLib flow. KilooDrive never stores this password.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (authStep.passwordHint.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Hint: ${authStep.passwordHint}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        LiquidTextField(
                            value = password,
                            onValueChange = { password = it },
                            inputTestTag = "auth_password_input",
                            label = "Telegram 2FA Password",
                            leadingIcon = Icons.Rounded.Key,
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        LiquidPrimaryButton(
                            onClick = { onSubmitPassword(password) },
                            enabled = password.isNotEmpty() && !isBusy,
                            isLoading = isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_password_submit")
                        ) {
                            Text("Verify Password")
                        }
                        if (onBack != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            TextButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .testTag("auth_back_button")
                            ) {
                                Text("← Back / Change Account", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }

                is TelegramAuthStep.Ready -> {
                    when (channelState) {
                        StorageChannelState.UNKNOWN, StorageChannelState.CHECKING -> {
                            GlassCard(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = "Connecting to your secure cloud workspace…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        StorageChannelState.NEEDS_CREATION_CONSENT -> {
                            GlassCard(highlighted = true, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudQueue,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = "Create Your Private Cloud",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Welcome, ${authStep.user.displayName}.\n\n" +
                                        "With your permission, KilooDrive will create an auto-muted, archived private storage vault inside your own Telegram account so your main chat list stays clean.\n\n" +
                                        "No fragile recovery key is required for standard Drive files—signing back into Telegram on any phone automatically restores all your files and folders.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(18.dp))
                                LiquidPrimaryButton(
                                    onClick = onApproveChannelCreation,
                                    enabled = !isBusy,
                                    isLoading = isBusy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("create_channel_consent_button")
                                ) {
                                    Text(if (isBusy) "Creating Cloud…" else "Allow to create cloud")
                                }
                                if (onBack != null) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    TextButton(
                                        onClick = onBack,
                                        modifier = Modifier.align(Alignment.CenterHorizontally)
                                    ) {
                                        Text("← Switch Telegram Account", color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }

                        StorageChannelState.CONNECTED -> Unit
                    }
                }

                is TelegramAuthStep.Error -> {
                    GlassCard(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Authentication Issue",
                            style = MaterialTheme.typography.titleMedium,
                            color = StatusCoral
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = authStep.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        LiquidPrimaryButton(
                            onClick = onRequestQr,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Retry with QR Login")
                        }
                        if (onBack != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            TextButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .testTag("auth_back_button")
                            ) {
                                Text("← Back to Phone Login", color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Direct MTProto via TDLib • Zero developer file servers",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun AppLockScreen(
    biometricEnabled: Boolean,
    onBiometricSuccess: () -> Unit,
    onVerifyPin: (String) -> Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val canBiometric = remember { biometricEnabled && BiometricHelper.canAuthenticate(context) }

    LiquidGlassBackdrop(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            GlassCard(
                highlighted = true,
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier.widthIn(max = 420.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .border(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "KilooDrive Locked",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "KilooDrive is Locked",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "App Lock protects local access on this device. Your cloud files remain protected by Telegram security and optional Private Space encryption.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    LiquidTextField(
                        value = pin,
                        onValueChange = {
                            pin = it.filter { ch -> ch.isDigit() }
                            errorMsg = null
                        },
                        inputTestTag = "app_lock_pin_input",
                        label = "Enter PIN",
                        placeholder = "4+ digits",
                        isError = errorMsg != null,
                        errorText = errorMsg,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    LiquidPrimaryButton(
                        onClick = {
                            if (!onVerifyPin(pin)) {
                                errorMsg = "Incorrect PIN. Try again."
                            }
                        },
                        enabled = pin.length >= 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("app_lock_unlock_button")
                    ) {
                        Text("Unlock with PIN")
                    }
                    if (canBiometric) {
                        Spacer(modifier = Modifier.height(10.dp))
                        LiquidSecondaryButton(
                            onClick = {
                                val activity = context as? FragmentActivity
                                if (activity != null) {
                                    BiometricHelper.prompt(
                                        activity = activity,
                                        onSuccess = onBiometricSuccess,
                                        onError = { errorMsg = it }
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("app_lock_biometric_button")
                        ) {
                            Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Use Biometrics")
                        }
                    }
                }
            }
        }
    }
}
