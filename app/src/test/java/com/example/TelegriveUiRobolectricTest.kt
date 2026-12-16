package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
    fun `owner control screen displays google sign in button when signed out`() {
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
        var signInClicked = false

        composeTestRule.setContent {
            TelegriveTheme {
                com.example.ui.screens.OwnerControlScreen(
                    firebaseUser = null,
                    ownerRepository = ownerRepo,
                    pricingTiers = DefaultPricingCatalog.initialTiers,
                    backendBaseUrl = "https://example.invalid",
                    onSaveBackendBaseUrl = {},
                    onGoogleSignIn = { signInClicked = true },
                    onSignOut = {},
                    onSendPasswordReset = {},
                    onCopySensitive = { _, _ -> },
                    onNotify = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("owner_google_signin_button").assertIsDisplayed().performClick()
        assertTrue(signInClicked)
    }
}
