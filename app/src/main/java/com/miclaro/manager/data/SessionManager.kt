package com.miclaro.manager.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONObject

/**
 * Stores and retrieves the Mi Claro session cookies, Bearer token (if any),
 * discovered API endpoints, and captured payloads securely.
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

    fun saveBearerToken(token: String) {
        prefs.edit().putString(KEY_BEARER_TOKEN, token).apply()
    }

    fun getBearerToken(): String? = prefs.getString(KEY_BEARER_TOKEN, null)

    fun saveCredentials(username: String, password: String) {
        if (username.isNotBlank() && password.isNotBlank()) {
            prefs.edit()
                .putString(KEY_USERNAME, username)
                .putString(KEY_PASSWORD, password)
                .apply()
        }
    }

    fun saveUsernameTemp(username: String) {
        if (username.isNotBlank()) {
            prefs.edit().putString(KEY_USERNAME, username).apply()
        }
    }

    fun getSavedUsername(): String? = prefs.getString(KEY_USERNAME, null)

    fun getSavedPassword(): String? = prefs.getString(KEY_PASSWORD, null)

    fun hasCredentials(): Boolean =
        !getSavedUsername().isNullOrBlank() && !getSavedPassword().isNullOrBlank()

    fun clearSession() {
        prefs.edit()
            .remove(KEY_COOKIES)
            .remove(KEY_BEARER_TOKEN)
            .remove(KEY_CAPTURED_MAP)
            .remove(KEY_DISCOVERED_URLS)
            .remove(KEY_DOM_SNAPSHOT)
            .apply()
    }

    fun clearAllOnLogout() {
        clearSession()
        prefs.edit()
            .remove(KEY_USERNAME)
            .remove(KEY_PASSWORD)
            .apply()
    }

    fun saveCapturedPayload(url: String, body: String) {
        val current = getCapturedPayloads().toMutableMap()
        current[url] = body.take(150_000) // keep within reasonable prefs size
        val json = JSONObject()
        current.forEach { (k, v) -> json.put(k, v) }
        prefs.edit().putString(KEY_CAPTURED_MAP, json.toString()).apply()
        addDiscoveredApiUrl(url)
    }

    fun getCapturedPayloads(): Map<String, String> {
        val raw = prefs.getString(KEY_CAPTURED_MAP, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = mutableMapOf<String, String>()
            obj.keys().forEach { key -> map[key] = obj.optString(key) }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun addDiscoveredApiUrl(url: String) {
        val current = getDiscoveredApiUrls().toMutableSet()
        if (current.add(url)) {
            prefs.edit().putStringSet(KEY_DISCOVERED_URLS, current).apply()
        }
    }

    fun getDiscoveredApiUrls(): Set<String> =
        prefs.getStringSet(KEY_DISCOVERED_URLS, emptySet()) ?: emptySet()

    fun saveDomSnapshot(text: String) {
        prefs.edit().putString(KEY_DOM_SNAPSHOT, text.take(50_000)).apply()
    }

    fun getDomSnapshot(): String? = prefs.getString(KEY_DOM_SNAPSHOT, null)

    fun savePinnedLine(lineNumber: String?) {
        if (lineNumber.isNullOrBlank()) {
            prefs.edit().remove(KEY_PINNED_LINE).apply()
        } else {
            prefs.edit().putString(KEY_PINNED_LINE, lineNumber).apply()
        }
    }

    fun getPinnedLine(): String? = prefs.getString(KEY_PINNED_LINE, null)

    fun setDarkMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_MODE, enabled).apply()
    }

    fun isDarkMode(): Boolean = prefs.getBoolean(KEY_DARK_MODE, true)

    companion object {
        private const val KEY_COOKIES = "session_cookies"
        private const val KEY_BEARER_TOKEN = "bearer_token"
        private const val KEY_CAPTURED_MAP = "captured_payloads_map"
        private const val KEY_DISCOVERED_URLS = "discovered_api_urls"
        private const val KEY_DOM_SNAPSHOT = "dom_snapshot"
        private const val KEY_USERNAME = "saved_username"
        private const val KEY_PASSWORD = "saved_password"
        private const val KEY_PINNED_LINE = "pinned_line"
        private const val KEY_DARK_MODE = "dark_mode"
    }
}
