package com.example.data.remote

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import android.content.Intent
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.BuildConfig
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class OperationType {
    CREATE,
    UPDATE,
    DELETE,
    LIST,
    GET,
    WRITE
}

@Serializable
data class FirestoreErrorInfo(
    val error: String,
    val operationType: String,
    val path: String?,
    val userId: String? = null,
    val emailVerified: Boolean? = null
)

private val errorJson = Json { encodeDefaults = true }

fun handleFirestoreError(
    error: Exception,
    operationType: OperationType,
    path: String?,
    auth: FirebaseAuth?
): Nothing {
    val user = runCatching { auth?.currentUser }.getOrNull()
    val info = FirestoreErrorInfo(
        error = error.message ?: error.javaClass.simpleName,
        operationType = operationType.name.lowercase(),
        path = path,
        userId = user?.uid,
        emailVerified = user?.isEmailVerified
    )
    val encoded = errorJson.encodeToString(info)
    Log.e("FirestoreError", encoded, error)
    throw IllegalStateException("Firestore error (${operationType.name.lowercase()} $path): ${error.localizedMessage ?: error.message}", error)
}

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private const val APP_CHECK_TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit required before DebugAppCheckProviderFactory initializes.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(APP_CHECK_TAG, "App Check debug secret configured successfully.")
            } else {
                Log.w(APP_CHECK_TAG, "No debug token found in Intent extra.")
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(APP_CHECK_TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val resId = context.resources.getIdentifier(RECAPTCHA_SITE_KEY_RES, "string", context.packageName)
            if (resId != 0) {
                val siteKey = context.getString(resId)
                if (siteKey.isNotBlank()) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    Log.d(APP_CHECK_TAG, "RecaptchaAppCheckProviderFactory installed.")
                } else {
                    Log.e(APP_CHECK_TAG, "recaptcha_site_key resource string is blank.")
                }
            } else {
                Log.e(APP_CHECK_TAG, "recaptcha_site_key string resource not found in package.")
            }
        }
    } catch (e: Exception) {
        Log.e(APP_CHECK_TAG, "Failed to initialize Firebase App Check", e)
    }
}

suspend fun fetchAppCheckTokenSafe(auth: FirebaseAuth?): String? {
    if (auth == null) return null
    return runCatching {
        val result = FirebaseAppCheck.getInstance().getAppCheckToken(false).await()
        result.token.takeIf { it.isNotBlank() }
    }.getOrNull()
}

sealed interface GoogleSignInOutcome {
    data class Success(val user: FirebaseUser) : GoogleSignInOutcome
    data object Canceled : GoogleSignInOutcome
    data class NoSavedAccount(val message: String) : GoogleSignInOutcome
    data class Error(val message: String) : GoogleSignInOutcome
}

suspend fun attemptAutoSignIn(
    context: Context,
    auth: FirebaseAuth,
    webClientId: String
): GoogleSignInOutcome {
    val activity = context.findActivity() ?: return GoogleSignInOutcome.Error("No active Activity found.")
    if (webClientId.isBlank()) return GoogleSignInOutcome.Error("Missing default_web_client_id.")
    val credentialManager = CredentialManager.create(activity)
    val option = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(webClientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(option)
        .build()

    return try {
        val result = credentialManager.getCredential(activity, request)
        val cred = result.credential
        if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val googleCred = GoogleIdTokenCredential.createFrom(cred.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
            val authResult = auth.signInWithCredential(firebaseCred).await()
            val user = authResult.user ?: return GoogleSignInOutcome.Error("Sign-in succeeded without user.")
            GoogleSignInOutcome.Success(user)
        } else {
            GoogleSignInOutcome.Error("Unsupported credential type.")
        }
    } catch (_: NoCredentialException) {
        GoogleSignInOutcome.NoSavedAccount("No previously authorized Google account found.")
    } catch (_: GetCredentialCancellationException) {
        GoogleSignInOutcome.Canceled
    } catch (e: CancellationException) {
        throw e
    } catch (e: GetCredentialException) {
        GoogleSignInOutcome.Error(e.localizedMessage ?: "Credential lookup failed.")
    } catch (e: Exception) {
        GoogleSignInOutcome.Error(e.localizedMessage ?: "Authentication failed.")
    }
}

suspend fun onGoogleSignInClicked(
    context: Context,
    auth: FirebaseAuth,
    webClientId: String
): GoogleSignInOutcome {
    val activity = context.findActivity()
        ?: return GoogleSignInOutcome.Error("Activity context unavailable for Google Sign-In.")
    if (webClientId.isBlank()) {
        return GoogleSignInOutcome.Error("Missing OAuth Web Client ID in google-services.json.")
    }
    val credentialManager = CredentialManager.create(activity)
    val signInOption = GetSignInWithGoogleOption.Builder(webClientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    return try {
        val result = credentialManager.getCredential(activity, request)
        val cred = result.credential
        if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val googleCred = GoogleIdTokenCredential.createFrom(cred.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
            val authResult = auth.signInWithCredential(firebaseCred).await()
            val user = authResult.user
                ?: return GoogleSignInOutcome.Error("Firebase sign-in returned no user.")
            GoogleSignInOutcome.Success(user)
        } else {
            GoogleSignInOutcome.Error("Unexpected credential returned from Google Sign-In.")
        }
    } catch (_: GetCredentialCancellationException) {
        GoogleSignInOutcome.Canceled
    } catch (e: CancellationException) {
        throw e
    } catch (e: NoCredentialException) {
        GoogleSignInOutcome.NoSavedAccount("No Google account is configured on this device.")
    } catch (e: GetCredentialException) {
        GoogleSignInOutcome.Error(e.localizedMessage ?: "Google Sign-In failed.")
    } catch (e: Exception) {
        GoogleSignInOutcome.Error(e.localizedMessage ?: "Failed to authenticate with Firebase.")
    }
}

suspend fun signOutGoogleAndFirebase(context: Context, auth: FirebaseAuth) {
    withContext(NonCancellable) {
        runCatching {
            val credentialManager = CredentialManager.create(context)
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
        }
        runCatching {
            auth.signOut()
        }
    }
}
