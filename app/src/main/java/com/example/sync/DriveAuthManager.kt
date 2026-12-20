package com.example.sync

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

sealed class DriveAuthOutcome {
    data class Authorized(val accessToken: String, val accountEmail: String?) : DriveAuthOutcome()
    data class ResolutionRequired(val pendingIntent: PendingIntent) : DriveAuthOutcome()
    data class Error(val message: String) : DriveAuthOutcome()
}

class DriveAuthManager(private val context: Context) {
    private val driveFileScope = Scope("https://www.googleapis.com/auth/drive.file")

    suspend fun requestDriveAuthorization(): DriveAuthOutcome =
        suspendCancellableCoroutine { cont ->
            try {
                val request = AuthorizationRequest.builder()
                    .setRequestedScopes(listOf(driveFileScope))
                    .build()

                Identity.getAuthorizationClient(context)
                    .authorize(request)
                    .addOnSuccessListener { result ->
                        if (cont.isActive) {
                            cont.resume(mapResult(result))
                        }
                    }
                    .addOnFailureListener { e ->
                        if (cont.isActive) {
                            cont.resume(
                                DriveAuthOutcome.Error(
                                    e.localizedMessage
                                        ?: "Google Play Services authorization unavailable on this device."
                                )
                            )
                        }
                    }
            } catch (e: Exception) {
                if (cont.isActive) {
                    cont.resume(
                        DriveAuthOutcome.Error(
                            e.localizedMessage ?: "Failed to launch Google Drive OAuth flow."
                        )
                    )
                }
            }
        }

    fun parseAuthorizationIntent(data: Intent?): DriveAuthOutcome {
        return try {
            val result = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
            mapResult(result)
        } catch (e: Exception) {
            DriveAuthOutcome.Error(e.localizedMessage ?: "Google Drive sign-in was cancelled.")
        }
    }

    private fun mapResult(result: AuthorizationResult): DriveAuthOutcome {
        return if (result.hasResolution() && result.pendingIntent != null) {
            DriveAuthOutcome.ResolutionRequired(result.pendingIntent!!)
        } else if (!result.accessToken.isNullOrBlank()) {
            DriveAuthOutcome.Authorized(
                accessToken = result.accessToken!!,
                accountEmail = result.toGoogleSignInAccount()?.email ?: "Google Drive Connected"
            )
        } else {
            DriveAuthOutcome.Error("No Google Drive access token was returned.")
        }
    }
}
