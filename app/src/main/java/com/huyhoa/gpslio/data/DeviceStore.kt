package com.huyhoa.gpslio.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import java.security.MessageDigest
import java.util.UUID

object DeviceStore {
    private const val PREFS = "gps_lio_device"
    private const val ID_KEY_PREFIX = "installation_id_"
    private const val REGISTERED_KEY_PREFIX = "registered_"
    private const val INVALID_ANDROID_ID = "9774d56d682e549c"

    private fun accountKey(context: Context): String {
        val accountId = SessionStore.user(context)?.optString("id")
            ?.takeIf { !it.isNullOrBlank() } ?: "anonymous"
        return ID_KEY_PREFIX + accountId
    }

    fun id(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(accountKey(context), null)
        if (!saved.isNullOrBlank()) return saved

        val created = UUID.randomUUID().toString()
        prefs.edit().putString(accountKey(context), created).apply()
        return created
    }

    fun saveId(context: Context, id: String) {
        if (id.isBlank()) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(accountKey(context), id)
            .apply()
    }

    fun isRegistered(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(registeredKey(context), false)

    fun markRegistered(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(registeredKey(context), true)
            .apply()
    }

    private fun registeredKey(context: Context): String =
        REGISTERED_KEY_PREFIX + accountKey(context).removePrefix(ID_KEY_PREFIX)

    /**
     * Stable, app- and account-scoped pseudonymous key.
     * The raw Android ID is never sent to the server or stored by the app.
     */
    fun stableKey(context: Context): String? {
        val androidId = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID
        )?.takeIf { it.isNotBlank() && it != INVALID_ANDROID_ID } ?: return null
        val accountId = SessionStore.user(context)?.optString("id")
            ?.takeIf { !it.isNullOrBlank() } ?: return null
        val input = "gps-lio-device-v1|\u0000${context.packageName}|\u0000$accountId|\u0000$androidId"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    fun displayName(): String {
        val manufacturer = Build.MANUFACTURER
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.replaceFirstChar { character ->
                if (character.isLowerCase()) character.titlecase() else character.toString()
            }
            ?: "Android"
        val model = Build.MODEL?.trim().orEmpty()
        val looksLikeModelCode = model.length >= 5 &&
            !model.contains(' ') &&
            model.any(Char::isDigit) &&
            model.any(Char::isLetter)

        return when {
            model.isBlank() || looksLikeModelCode -> "Điện thoại $manufacturer"
            else -> model
        }
    }

    fun model(): String = listOf(Build.MANUFACTURER, Build.MODEL)
        .filterNotNull()
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(" ")
}
