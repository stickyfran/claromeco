package com.miclaro.manager.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Stores and retrieves the Mi Claro session cookies securely.
 */
class SessionManager(context: Context) {
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "claro_secure_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun saveCookies(cookieHeader: String) {
        prefs.edit().putString(KEY_COOKIES, cookieHeader).apply()
    }

    fun getCookies(): String? = prefs.getString(KEY_COOKIES, null)

    fun hasSession(): Boolean = !getCookies().isNullOrBlank()

    fun clearSession() {
        prefs.edit().remove(KEY_COOKIES).apply()
    }

    companion object {
        private const val KEY_COOKIES = "session_cookies"
    }
}
