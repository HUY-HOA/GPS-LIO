package com.huyhoa.gpslio.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

object GoogleSignInHelper {
    suspend fun getIdToken(context: Context, nonce: String): String {
        require(nonce.isNotBlank()) { "Thiếu mã xác thực đăng nhập từ máy chủ" }
        val serverClientId = context.getString(
            com.huyhoa.gpslio.R.string.default_web_client_id
        )
        require(
            serverClientId.isNotBlank() &&
                !serverClientId.startsWith("THAY_BANG_")
        ) {
            "Chưa nhập Google Web Client ID trong strings.xml"
        }

        val googleOption = GetGoogleIdOption.Builder()
            .setServerClientId(serverClientId)
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .setNonce(nonce)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleOption)
            .build()

        val result = CredentialManager.create(context).getCredential(
            context = context,
            request = request
        )

        val credential = result.credential
        if (
            credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            return GoogleIdTokenCredential.createFrom(credential.data).idToken
        }

        throw IllegalStateException("Google không trả về ID token hợp lệ")
    }
}
