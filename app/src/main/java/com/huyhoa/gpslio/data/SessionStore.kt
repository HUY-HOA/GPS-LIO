package com.huyhoa.gpslio.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object SessionStore {
    private const val PREFS = "gps_lio_secure_session"
    private const val KEY_ALIAS = "gps_lio_session_key"
    private const val TOKEN_KEY = "encrypted_token"
    private const val USER_KEY = "encrypted_user"
    private const val PENDING_LOGOUT_KEY = "encrypted_pending_logout_token"

    fun save(context: Context, token: String, user: JSONObject) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(TOKEN_KEY, encrypt(token))
            .putString(USER_KEY, encrypt(user.toString()))
            .apply()
    }

    fun token(context: Context): String? {
        val encrypted = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(TOKEN_KEY, null) ?: return null
        return runCatching { decrypt(encrypted) }.getOrNull()
    }

    fun user(context: Context): JSONObject? {
        val encrypted = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(USER_KEY, null) ?: return null
        return runCatching { JSONObject(decrypt(encrypted)) }.getOrNull()
    }

    fun queuePendingLogout(context: Context, token: String): Boolean {
        if (token.isBlank()) return false
        return runCatching {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val pending = pendingLogoutTokens(context).toMutableList()
            if (token !in pending) pending += token
            prefs.edit()
                .putString(PENDING_LOGOUT_KEY, encrypt(JSONArray(pending).toString()))
                .commit()
        }.getOrDefault(false)
    }

    fun pendingLogoutTokens(context: Context): List<String> {
        val encrypted = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(PENDING_LOGOUT_KEY, null) ?: return emptyList()
        return runCatching {
            val decoded = decrypt(encrypted)
            if (!decoded.trimStart().startsWith("[")) {
                listOf(decoded).filter { it.isNotBlank() }
            } else {
                val values = JSONArray(decoded)
                (0 until values.length())
                    .mapNotNull { index -> values.optString(index).takeIf { it.isNotBlank() } }
                    .distinct()
            }
        }.getOrDefault(emptyList())
    }

    fun clearPendingLogout(context: Context, token: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pending = pendingLogoutTokens(context).filterNot { it == token }
        val editor = prefs.edit()
        if (pending.isEmpty()) {
            editor.remove(PENDING_LOGOUT_KEY)
        } else {
            editor.putString(PENDING_LOGOUT_KEY, encrypt(JSONArray(pending).toString()))
        }
        editor.apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(TOKEN_KEY)
            .remove(USER_KEY)
            .apply()
    }

    /**
     * Encrypt queued GPS payloads with the same Android Keystore-backed AES-GCM key
     * used for the local session. The raw coordinates are not written to SQLite.
     */
    fun encryptQueuePayload(value: String): String = encrypt(value)

    /**
     * Decrypt queued GPS payloads. LocationQueueDb keeps a legacy plaintext fallback
     * only so rows created by older GPS-LIO versions can still be uploaded.
     */
    fun decryptQueuePayload(value: String): String = decrypt(value)

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(value: String): String {
        val combined = Base64.decode(value, Base64.NO_WRAP)
        require(combined.size > 12) { "Dữ liệu phiên không hợp lệ" }
        val iv = combined.copyOfRange(0, 12)
        val encrypted = combined.copyOfRange(12, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
