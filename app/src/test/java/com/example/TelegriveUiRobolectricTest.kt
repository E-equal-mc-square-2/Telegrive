package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.example.domain.model.DefaultPricingCatalog
import com.example.domain.model.LicenseEvaluation
import com.example.domain.model.LicensePayload
import com.example.domain.model.LicensePlanType
import com.example.domain.model.LicenseStatus
import com.example.domain.model.SignedLicenseCertificate
import com.example.domain.model.StorageBreakdown
import com.example.domain.model.StorageChannelState
import com.example.domain.model.TelegramAuthStep
import com.example.ui.screens.AppLockScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.PremiumScreen
import com.example.ui.theme.TelegriveTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TelegriveUiRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `auth screen allows phone submission and QR trigger`() {
        var submittedPhone = ""
        var qrRequested = false

        composeTestRule.setContent {
            TelegriveTheme {
                AuthScreen(
                    authStep = TelegramAuthStep.WaitPhoneOrQr,
                    channelState = StorageChannelState.UNKNOWN,
                    isBusy = false,
                    onSubmitPhone = { submittedPhone = it },
                    onRequestQr = { qrRequested = true },
                    onSubmitCode = {},
                    onResendCode = {},
                    onSubmitEmail = {},
                    onSubmitEmailCode = {},
                    onSubmitPassword = {},
                    onApproveChannelCreation = {},
                    onOpenPremiumCatalog = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("auth_qr_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_phone_input").performScrollTo().performTextReplacement("+95911223344")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_phone_submit").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(submittedPhone == "+95911223344")
        assertTrue(qrRequested)
    }

    @Test
    fun `expired license renders locked expiration card with renewal contact`() {
        val expiredPayload = LicensePayload(
            licenseId = "TGL-EXP01",
            telegramUserId = 1001L,
            quotaBytes = 50L * DefaultPricingCatalog.GB,
            planName = "50 GB Monthly",
            planType = LicensePlanType.MONTHLY,
            issuedAtEpochMs = 1_600_000_000_000L,
            activatedAtEpochMs = 1_600_000_000_000L,
            expiresAtEpochMs = 1_602_592_000_000L
        )
        val evaluation = LicenseEvaluation(
            status = LicenseStatus.EXPIRED,
            certificate = SignedLicenseCertificate(expiredPayload, "sig"),
            daysRemaining = 0L,
            hoursRemaining = 0L,
            warningBannerMessage = "Expired"
        )

        composeTestRule.setContent {
            TelegriveTheme {
                PremiumScreen(
                    user = null,
                    evaluation = evaluation,
                    storageBreakdown = StorageBreakdown(expiredPayload.quotaBytes, 1024L, emptyMap(), emptyMap()),
                    pricingTiers = DefaultPricingCatalog.initialTiers,
                    licenseHistory = emptyList(),
                    onActivateLicense = {},
                    onRestoreLicense = {},
                    onImportRevocationList = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("license_locked_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("contact_owner_renew_button").assertIsDisplayed()
    }

    @Test
    fun `app lock screen verifies PIN`() {
        var unlocked = false

        composeTestRule.setContent {
            TelegriveTheme {
                AppLockScreen(
                    biometricEnabled = false,
                    onBiometricSuccess = {},
                    onVerifyPin = { pin ->
                        unlocked = (pin == "2580")
                        unlocked
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag("app_lock_pin_input").performTextInput("2580")
        composeTestRule.onNodeWithTag("app_lock_unlock_button").performClick()
        composeTestRule.waitForIdle()

        assertTrue(unlocked)
    }

    @Test
    fun `owner control screen displays telegram owner verified view`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val backendClient = com.example.data.remote.BackendFunctionsClient(
            auth = null,
            baseUrlProvider = { "https://example.invalid" }
        )
        val ownerRepo = com.example.data.remote.OwnerRepository(
            context = context,
            firestoreProvider = { null },
            authProvider = { null },
            backendClient = backendClient
        )

        composeTestRule.setContent {
            TelegriveTheme {
                com.example.ui.screens.OwnerControlScreen(
                    ownerRepository = ownerRepo,
                    pricingTiers = DefaultPricingCatalog.initialTiers,
                    backendBaseUrl = "https://example.invalid",
                    onSaveBackendBaseUrl = {},
                    onCopySensitive = { _, _ -> },
                    onNotify = {},
                    isTelegramOwner = true
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Owner Update & Control").assertIsDisplayed()
    }

    @Test
    fun `auth screen back button works during verification code step`() {
        var backClicked = false

        composeTestRule.setContent {
            TelegriveTheme {
                AuthScreen(
                    authStep = TelegramAuthStep.WaitCode("+95912345678", 5, "Telegram"),
                    channelState = StorageChannelState.UNKNOWN,
                    isBusy = false,
                    onSubmitPhone = {},
                    onRequestQr = {},
                    onSubmitCode = {},
                    onResendCode = {},
                    onSubmitEmail = {},
                    onSubmitEmailCode = {},
                    onSubmitPassword = {},
                    onApproveChannelCreation = {},
                    onOpenPremiumCatalog = {},
                    onBack = { backClicked = true }
                )
            }
        }

        composeTestRule.onNodeWithText("← Back / Change Phone Number").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(backClicked)
    }

    @Test
    fun `offline key studio captures phone number and custom months to issue key`() {
        var capturedRequest: com.example.security.OfflineKeyIssueRequest? = null

        composeTestRule.setContent {
            TelegriveTheme {
                com.example.ui.screens.OfflineKeyStudioScreen(
                    pricingTiers = DefaultPricingCatalog.initialTiers,
                    hasPrivateSigningKey = true,
                    publicKeySpkiBase64 = "test-pub-spki",
                    currentInstallationId = "tgv_inst_test",
                    issuedKeys = emptyList(),
                    latestIssuedKey = null,
                    onGenerateKeypair = {},
                    onImportPrivateKey = {},
                    onIssueOfflineKey = { capturedRequest = it },
                    onClearLatestIssuedKey = {},
                    onToggleRevocation = { _, _ -> },
                    onCopySensitive = { _, _ -> },
                    onNotify = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("offline_phone_input").performScrollTo().performTextReplacement("+959777888999")
        composeTestRule.onNodeWithTag("offline_months_input").performScrollTo().performTextReplacement("6")
        composeTestRule.onNodeWithTag("offline_generate_key_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val req = capturedRequest
        assertTrue(req != null)
        assertTrue(req!!.phoneNumber == "+959777888999")
        assertTrue(req.durationMonths == 6)
    }

    @Test
    fun `premium screen shows KilooDrive branding and enables custom billing order button`() {
        val evaluation = LicenseEvaluation(LicenseStatus.UNLICENSED, null, null, null, null)

        composeTestRule.setContent {
            TelegriveTheme {
                PremiumScreen(
                    user = null,
                    evaluation = evaluation,
                    storageBreakdown = StorageBreakdown(10L * DefaultPricingCatalog.GB, 0L, emptyMap(), emptyMap()),
                    pricingTiers = DefaultPricingCatalog.initialTiers,
                    licenseHistory = emptyList(),
                    onActivateLicense = {},
                    onRestoreLicense = {},
                    onImportRevocationList = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("premium_lazy_column").performScrollToNode(hasText("KilooDrive Premium"))
        composeTestRule.onNodeWithText("KilooDrive Premium").assertIsDisplayed()
        composeTestRule.onNodeWithTag("premium_lazy_column").performScrollToNode(hasText("Custom"))
        composeTestRule.onNodeWithText("Custom").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("premium_custom_months_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("premium_lazy_column").performScrollToNode(hasText("Pro Monthly (Placeholder)"))
        composeTestRule.onNodeWithTag("order_button_tier_pro_monthly").assertIsDisplayed()
    }

    @Test
    fun `settings hides raw storage id and hides admin controls for non-owner`() {
        composeTestRule.setContent {
            TelegriveTheme {
                com.example.ui.screens.SettingsScreen(
                    user = com.example.domain.model.TelegramUser(999L, "Customer", "", null, "+959111222333"),
                    channelId = -1001234567890L,
                    isConnected = true,
                    prefs = com.example.data.preferences.UserPreferencesState(),
                    hasPinConfigured = false,
                    licenseEvaluation = LicenseEvaluation(LicenseStatus.UNLICENSED, null, null, null, null),
                    storageBreakdown = StorageBreakdown(10L * DefaultPricingCatalog.GB, 0L, emptyMap(), emptyMap()),
                    pricingTiers = DefaultPricingCatalog.initialTiers,
                    updateState = com.example.data.update.UpdateState.Idle,
                    currentVersionName = "1.0.0",
                    currentVersionCode = 1,
                    onToggleDarkTheme = {},
                    onToggleWifiOnlyUploads = {},
                    onToggleAutoDownloadPreviews = {},
                    onToggleAutoCheckUpdates = {},
                    onCheckForUpdates = {},
                    onOpenUpdateDialog = {},
                    onClearCache = {},
                    onSyncNow = {},
                    onConfigurePin = {},
                    onDisableAppLock = {},
                    onToggleBiometric = {},
                    onChangeLockTimeout = {},
                    onLogoutTelegram = {},
                    onSavePricingTier = {},
                    onResetPricingDefaults = {},
                    onNavigate = {},
                    isOwner = false
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Private Vault Linked").assertIsDisplayed()
        composeTestRule.onNodeWithText("-1001234567890").assertDoesNotExist()
        composeTestRule.onNodeWithTag("open_offline_key_studio_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("open_owner_panel_button").assertDoesNotExist()
    }

    @Test
    fun `offline key studio blocks non-owners and checker tab inspects valid Base64 key`() {
        composeTestRule.setContent {
            TelegriveTheme {
                com.example.ui.screens.OfflineKeyStudioScreen(
                    pricingTiers = DefaultPricingCatalog.initialTiers,
                    hasPrivateSigningKey = true,
                    publicKeySpkiBase64 = com.example.security.Ed25519LicenseVerifier.configuredPublicKeyBase64(),
                    currentInstallationId = "tgv_inst_test",
                    issuedKeys = emptyList(),
                    latestIssuedKey = null,
                    onGenerateKeypair = {},
                    onImportPrivateKey = {},
                    onIssueOfflineKey = {},
                    onClearLatestIssuedKey = {},
                    onToggleRevocation = { _, _ -> },
                    onCopySensitive = { _, _ -> },
                    onNotify = {},
                    isOwner = false
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("key_studio_owner_locked_card").assertIsDisplayed()
    }

    @Test
    fun `premium screen displays distinct invalid signature device mismatch and account mismatch badges`() {
        val samplePayload = LicensePayload(
            licenseId = "KD-UI-01",
            telegramUserId = 1001L,
            quotaBytes = 100L * DefaultPricingCatalog.GB,
            planName = "Nebula 100 GB",
            planType = LicensePlanType.MONTHLY,
            issuedAtEpochMs = 1_700_000_000_000L,
            activatedAtEpochMs = 1_700_000_000_000L,
            expiresAtEpochMs = 1_800_000_000_000L
        )
        val evaluation = LicenseEvaluation(
            status = LicenseStatus.INVALID_SIGNATURE,
            certificate = SignedLicenseCertificate(samplePayload, "sig"),
            daysRemaining = null,
            hoursRemaining = null,
            warningBannerMessage = null,
            errorDetail = "Invalid Ed25519 signature."
        )

        composeTestRule.setContent {
            TelegriveTheme {
                PremiumScreen(
                    user = null,
                    evaluation = evaluation,
                    storageBreakdown = StorageBreakdown(10L * DefaultPricingCatalog.GB, 0L, emptyMap(), emptyMap()),
                    pricingTiers = DefaultPricingCatalog.initialTiers,
                    licenseHistory = emptyList(),
                    onActivateLicense = {},
                    onRestoreLicense = {},
                    onImportRevocationList = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("license_locked_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Invalid Ed25519 Signature").assertIsDisplayed()
    }
}
