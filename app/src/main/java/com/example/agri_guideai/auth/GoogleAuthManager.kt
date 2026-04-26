package com.example.agri_guideai.auth

import android.content.Context
import android.content.Intent
import com.example.agri_guideai.R
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await

class GoogleAuthManager(private val context: Context) {

    private val webClientId: String = runCatching {
        context.getString(R.string.default_web_client_id)
    }.getOrDefault("868452368455-ra2ods357ctob0p2nna9d1hpudmc7emu.apps.googleusercontent.com")

    private val gso: GoogleSignInOptions = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
        .requestEmail()
        .requestIdToken(webClientId)
        .build()

    private val googleClient by lazy { GoogleSignIn.getClient(context, gso) }

    fun getSignInIntent(): Intent = googleClient.signInIntent

    fun getAccountFromIntent(data: Intent?): GoogleSignInAccount? {
        val task = GoogleSignIn.getSignedInAccountFromIntent(data)
        return task.getResult(ApiException::class.java)
    }

    suspend fun clearGoogleSession() {
        runCatching { googleClient.signOut().await() }
        runCatching { googleClient.revokeAccess().await() }
        FirebaseAuth.getInstance().signOut()
    }
}
