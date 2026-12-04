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
        prefs.edit()
            .remove(KEY_COOKIES)
            .remove(KEY_LINES_JSON)
            .remove(KEY_DISCOVERED_URLS)
            .apply()
    }

    fun saveCachedLinesJson(json: String) {
        prefs.edit().putString(KEY_LINES_JSON, json).apply()
    }

    fun getCachedLinesJson(): String? = prefs.getString(KEY_LINES_JSON, null)

    fun addDiscoveredApiUrl(url: String) {
        val current = getDiscoveredApiUrls().toMutableSet()
        if (current.add(url)) {
            prefs.edit().putStringSet(KEY_DISCOVERED_URLS, current).apply()
        }
    }

    fun getDiscoveredApiUrls(): Set<String> =
        prefs.getStringSet(KEY_DISCOVERED_URLS, emptySet()) ?: emptySet()

    companion object {
        private const val KEY_COOKIES = "session_cookies"
        private const val KEY_LINES_JSON = "cached_lines_json"
        private const val KEY_DISCOVERED_URLS = "discovered_api_urls"
    }
}
