package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.update.ApkChecksumVerifier
import com.example.data.update.UpdateManifestParser
import com.example.data.update.UpdateMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutoUpdateSecurityTest {

    private lateinit var context: Context
    private lateinit var verifier: ApkChecksumVerifier

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        verifier = ApkChecksumVerifier(context)
    }

    @Test
    fun manifestParser_acceptsCompactAndLegacySchemas() {
        val validSha = "a".repeat(64)
        val compact = """
            {
              "versionCode": 42,
              "versionName": "2.4.0",
              "apkUrl": "https://updates.example.com/kiloodrive-2.4.0.apk",
              "sha256": "$validSha",
              "changelog": "Lag fix and filename recovery",
              "mandatory": true,
              "minSupportedVersion": 40,
              "sizeBytes": 12345678
            }
        """.trimIndent()

        val compactMeta = UpdateManifestParser.parse(compact, channel = "STABLE").getOrThrow()
        assertEquals(42, compactMeta.versionCode)
        assertEquals("2.4.0", compactMeta.version)
        assertEquals("https://updates.example.com/kiloodrive-2.4.0.apk", compactMeta.downloadUrl)
        assertEquals(validSha, compactMeta.sha256)
        assertEquals("Lag fix and filename recovery", compactMeta.releaseNotes)
        assertTrue(compactMeta.mandatoryUpdate)
        assertEquals(40, compactMeta.minimumSupportedVersionCode)
        assertEquals(12345678L, compactMeta.apkSizeBytes)
        assertEquals("STABLE", compactMeta.channel)

        val legacy = """
            {
              "versionCode": 43,
              "version": "2.5.0-beta.1",
              "downloadUrl": "https://updates.example.com/kiloodrive-beta.apk",
              "sha256": "${validSha.uppercase()}",
              "releaseNotes": "Beta build",
              "mandatoryUpdate": false,
              "minimumSupportedVersionCode": 41,
              "apkSizeBytes": 99999
            }
        """.trimIndent()

        val legacyMeta = UpdateManifestParser.parse(legacy, channel = "BETA").getOrThrow()
        assertEquals(43, legacyMeta.versionCode)
        assertEquals("2.5.0-beta.1", legacyMeta.version)
        assertEquals(validSha, legacyMeta.sha256)
        assertFalse(legacyMeta.mandatoryUpdate)
        assertEquals("BETA", legacyMeta.channel)
    }

    @Test
    fun manifestParser_rejectsHttpUrlMissingShaAndInvalidSha() {
        val validSha = "b".repeat(64)

        val httpJson = """
            {
              "versionCode": 50,
              "versionName": "3.0.0",
              "apkUrl": "http://insecure.example.com/app.apk",
              "sha256": "$validSha"
            }
        """.trimIndent()
        assertTrue(UpdateManifestParser.parse(httpJson).isFailure)

        val missingSha = """
            {
              "versionCode": 50,
              "versionName": "3.0.0",
              "apkUrl": "https://secure.example.com/app.apk"
            }
        """.trimIndent()
        assertTrue(UpdateManifestParser.parse(missingSha).isFailure)

        val shortSha = """
            {
              "versionCode": 50,
              "versionName": "3.0.0",
              "apkUrl": "https://secure.example.com/app.apk",
              "sha256": "deadbeef"
            }
        """.trimIndent()
        assertTrue(UpdateManifestParser.parse(shortSha).isFailure)

        val badCharsSha = """
            {
              "versionCode": 50,
              "versionName": "3.0.0",
              "apkUrl": "https://secure.example.com/app.apk",
              "sha256": "${"z".repeat(64)}"
            }
        """.trimIndent()
        assertTrue(UpdateManifestParser.parse(badCharsSha).isFailure)
    }

    @Test
    fun checksumVerifier_rejectsBlankAndMismatchedChecksums() {
        val tempApk = File(context.cacheDir, "fake_update_test.apk").apply {
            writeText("not-a-real-apk-payload")
        }
        try {
            val blankShaMeta = UpdateMetadata(
                version = "9.9.9",
                versionCode = 999,
                releaseName = "Test",
                releaseNotes = "",
                sha256 = ""
            )
            val blankResult = verifier.verifyApk(tempApk, blankShaMeta, currentVersionCode = 1)
            assertTrue(blankResult.isFailure)
            assertTrue(blankResult.exceptionOrNull()?.message.orEmpty().contains("missing SHA-256", ignoreCase = true))

            val wrongShaMeta = blankShaMeta.copy(sha256 = "0".repeat(64))
            val mismatchResult = verifier.verifyApk(tempApk, wrongShaMeta, currentVersionCode = 1)
            assertTrue(mismatchResult.isFailure)
            assertTrue(mismatchResult.exceptionOrNull()?.message.orEmpty().contains("mismatch", ignoreCase = true))
        } finally {
            tempApk.delete()
        }
    }
}
