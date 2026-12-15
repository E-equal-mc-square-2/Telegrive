package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.domain.model.StorageChannelState
import com.example.domain.model.TelegramAuthStep
import com.example.domain.model.TelegriveConstants
import com.example.security.BiometricHelper
import com.example.ui.components.GlassCard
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
    modifier: Modifier = Modifier
) {
    val scroll = rememberScrollState()
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        MaterialTheme.colorScheme.background
                    )
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(20.dp)
                .widthIn(max = 540.dp)
                .align(Alignment.TopCenter),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            Image(
                painter = painterResource(id = R.drawable.img_hero_vault_1797270022653),
                contentDescription = "Telegrive Private Cloud Illustration",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
                    .clip(RoundedCornerShape(24.dp)),
                contentScale = ContentScale.Crop
            )
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = "Telegrive",
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Your Telegram. Your Private Cloud.",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(20.dp))

            when (authStep) {
                is TelegramAuthStep.ConfigurationRequired -> {
                    GlassCard(highlighted = true, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Info, contentDescription = null, tint = StatusAmber)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Telegram API Configuration Needed",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = authStep.reason,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No developer-owned servers or dummy logins are used. Add TELEGRAM_API_ID and TELEGRAM_API_HASH in AI Studio Secrets to connect directly via TDLib MTProto.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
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
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("Starting TDLib MTProto session…", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                TelegramAuthStep.WaitPhoneOrQr -> {
                    var phone by remember { mutableStateOf("") }
                    GlassCard(highlighted = true, modifier = Modifier.fillMaxWidth()) {
                        Text("Sign in with Telegram", style = MaterialTheme.typography.titleLarge)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "No separate Telegrive account or password needed. Your Telegram session stays strictly on this device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Phone number (e.g. +959...)") },
                            leadingIcon = { Icon(Icons.Filled.Phone, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_phone_input")
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { onSubmitPhone(phone) },
                            enabled = phone.isNotBlank() && !isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_phone_submit")
                        ) {
                            Text(if (isBusy) "Connecting…" else "Continue with Phone")
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = onRequestQr,
                            enabled = !isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_qr_button")
                        ) {
                            Icon(Icons.Filled.QrCode2, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sign in with QR Code")
                        }
                    }
                }

                is TelegramAuthStep.WaitQrCode -> {
                    val qrBitmap: Bitmap? = remember(authStep.loginLink) {
                        Formatters.generateQrBitmap(authStep.loginLink, 520)
                    }
                    GlassCard(highlighted = true, modifier = Modifier.fillMaxWidth()) {
                        Text("Scan with Telegram", style = MaterialTheme.typography.titleLarge)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Open Telegram on another device → Settings → Devices → Link Desktop Device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        if (qrBitmap != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.White)
                                    .padding(12.dp)
                            ) {
                                Image(
                                    bitmap = qrBitmap.asImageBitmap(),
                                    contentDescription = "Telegram Login QR Code",
                                    modifier = Modifier.size(220.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        TextButton(
                            onClick = onRequestQr,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text("Refresh QR Code")
                        }
                    }
                }

                is TelegramAuthStep.WaitCode -> {
                    var code by remember { mutableStateOf("") }
                    GlassCard(highlighted = true, modifier = Modifier.fillMaxWidth()) {
                        Text("Verification Code", style = MaterialTheme.typography.titleLarge)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "${authStep.deliveryHint} (${authStep.phoneNumber})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it },
                            label = { Text("${authStep.codeLength}-digit code") },
                            leadingIcon = { Icon(Icons.Filled.Sms, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_code_input")
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { onSubmitCode(code) },
                            enabled = code.isNotBlank() && !isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_code_submit")
                        ) {
                            Text("Verify Code")
                        }
                        TextButton(
                            onClick = onResendCode,
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("Resend Code")
                        }
                    }
                }

                is TelegramAuthStep.WaitEmailAddress -> {
                    var email by remember { mutableStateOf("") }
                    GlassCard(highlighted = true, modifier = Modifier.fillMaxWidth()) {
                        Text("Email Verification", style = MaterialTheme.typography.titleLarge)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(authStep.hint, style = MaterialTheme.typography.bodyMedium)
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text("Email address") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { onSubmitEmail(email) },
                            enabled = email.isNotBlank() && !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Send Verification Email")
                        }
                    }
                }

                is TelegramAuthStep.WaitEmailCode -> {
                    var emailCode by remember { mutableStateOf("") }
                    GlassCard(highlighted = true, modifier = Modifier.fillMaxWidth()) {
                        Text("Check Your Email", style = MaterialTheme.typography.titleLarge)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Enter the ${authStep.codeLength}-digit code sent to ${authStep.emailPattern}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = emailCode,
                            onValueChange = { emailCode = it },
                            label = { Text("Email code") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { onSubmitEmailCode(emailCode) },
                            enabled = emailCode.isNotBlank() && !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Verify Email Code")
                        }
                    }
                }

                is TelegramAuthStep.WaitPassword -> {
                    var password by remember { mutableStateOf("") }
                    GlassCard(highlighted = true, modifier = Modifier.fillMaxWidth()) {
                        Text("Two-Step Verification", style = MaterialTheme.typography.titleLarge)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Enter your Telegram cloud password directly inside Telegram's official TDLib flow. Telegrive never stores this password.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (authStep.passwordHint.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Hint: ${authStep.passwordHint}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Telegram 2FA Password") },
                            leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_password_input")
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { onSubmitPassword(password) },
                            enabled = password.isNotEmpty() && !isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_password_submit")
                        ) {
                            Text("Verify Password")
                        }
                    }
                }

                is TelegramAuthStep.Ready -> {
                    when (channelState) {
                        StorageChannelState.UNKNOWN, StorageChannelState.CHECKING -> {
                            GlassCard(modifier = Modifier.fillMaxWidth()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp))
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text("Locating your private Telegrive storage channel…")
                                }
                            }
                        }
                        StorageChannelState.NEEDS_CREATION_CONSENT -> {
                            GlassCard(highlighted = true, modifier = Modifier.fillMaxWidth()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.CloudQueue, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text("Create Your Private Cloud Channel", style = MaterialTheme.typography.titleLarge)
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Welcome, ${authStep.user.displayName} (ID ${authStep.user.userId}).\n\n" +
                                        "No existing '${TelegriveConstants.STORAGE_CHANNEL_TITLE}' channel was found. " +
                                        "With your permission, Telegrive will create one private Telegram channel on your own account to store your files and folder sync metadata. " +
                                        "Only you control this channel.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = onApproveChannelCreation,
                                    enabled = !isBusy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("create_channel_consent_button")
                                ) {
                                    Text(if (isBusy) "Creating Channel…" else "Allow & Create Private Channel")
                                }
                            }
                        }
                        StorageChannelState.CONNECTED -> Unit
                    }
                }

                is TelegramAuthStep.Error -> {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Authentication Issue", style = MaterialTheme.typography.titleMedium, color = StatusCoral)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(authStep.message, style = MaterialTheme.typography.bodyMedium)
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(onClick = onRequestQr, modifier = Modifier.fillMaxWidth()) {
                            Text("Retry with QR Login")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Filled.Security,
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        GlassCard(
            highlighted = true,
            modifier = Modifier.widthIn(max = 420.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = "Telegrive Locked",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text("Telegrive is Locked", style = MaterialTheme.typography.headlineMedium)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "App Lock protects local access on this device. Telegram cloud files remain governed by your Telegram account security and optional client-side Private Space encryption.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = {
                        pin = it.filter { ch -> ch.isDigit() }
                        errorMsg = null
                    },
                    label = { Text("Enter PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("app_lock_pin_input")
                )
                if (errorMsg != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(errorMsg!!, color = StatusCoral, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(modifier = Modifier.height(14.dp))
                Button(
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
                    OutlinedButton(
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
                        Icon(Icons.Filled.Fingerprint, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Use Biometrics")
                    }
                }
            }
        }
    }
}
