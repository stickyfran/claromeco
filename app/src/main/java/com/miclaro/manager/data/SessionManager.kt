package com.miclaro.manager.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * Stores and retrieves the Mi Claro session cookies, Bearer token (if any),
 * discovered API endpoints, and captured payloads securely.
 */
class SessionManager(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = createEncryptedPrefs(appContext)

    private fun createEncryptedPrefs(ctx: Context): android.content.SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(ctx)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                ctx,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            // Recover gracefully if Android Keystore key was invalidated (e.g. backup/restore).
            runCatching { ctx.deleteSharedPreferences(PREFS_NAME) }
            runCatching {
                val masterKey = MasterKey.Builder(ctx)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    ctx,
                    PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            }.getOrElse {
                ctx.getSharedPreferences("${PREFS_NAME}_fallback", Context.MODE_PRIVATE)
            }
        }
    }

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
        synchronized(capturedPayloadsMemory) {
            capturedPayloadsMemory.clear()
        }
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
        synchronized(capturedPayloadsMemory) {
            if (capturedPayloadsMemory.size >= MAX_CAPTURED_ENTRIES && !capturedPayloadsMemory.containsKey(url)) {
                val oldestKey = capturedPayloadsMemory.keys.firstOrNull()
                if (oldestKey != null) capturedPayloadsMemory.remove(oldestKey)
            }
            capturedPayloadsMemory[url] = body.take(MAX_CAPTURED_CHARS)
        }
        addDiscoveredApiUrl(url)
    }

    fun getCapturedPayloads(): Map<String, String> = synchronized(capturedPayloadsMemory) {
        capturedPayloadsMemory.toMap()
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

    fun saveLineOrder(order: List<String>) {
        prefs.edit().putString(KEY_LINE_ORDER, order.joinToString(",")).apply()
    }

    fun getLineOrder(): List<String> {
        val raw = prefs.getString(KEY_LINE_ORDER, null) ?: return emptyList()
        return raw.split(",").filter { it.isNotBlank() }
    }

    fun savePrimaryPhoneLine(lineNumber: String?) {
        if (lineNumber.isNullOrBlank()) {
            prefs.edit().remove(KEY_PRIMARY_PHONE_LINE).apply()
        } else {
            prefs.edit().putString(KEY_PRIMARY_PHONE_LINE, lineNumber).apply()
        }
    }

    fun getPrimaryPhoneLine(): String? = prefs.getString(KEY_PRIMARY_PHONE_LINE, null)

    fun setDarkMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_MODE, enabled).apply()
    }

    fun isDarkMode(): Boolean = prefs.getBoolean(KEY_DARK_MODE, true)

    fun saveCachedLines(lines: List<ClaroLine>) {
        val arr = JSONArray()
        lines.forEach { line ->
            val obj = JSONObject().apply {
                put("lineNumber", line.lineNumber)
                put("alias", line.alias)
                put("planName", line.planName)
                put("balance", line.balance)
                put("balanceExpiration", line.balanceExpiration)
                put("status", line.status)
                put("lastUpdated", line.lastUpdated)
                put("consumptions", JSONArray().apply {
                    line.consumptions.forEach { c ->
                        put(JSONObject().apply {
                            put("label", c.label)
                            put("usedText", c.usedText)
                            put("totalText", c.totalText)
                            put("remainingText", c.remainingText)
                            put("progress", c.progress.toDouble())
                            put("type", c.type.name)
                        })
                    }
                })
                put("activePacks", JSONArray().apply {
                    line.activePacks.forEach { p ->
                        put(JSONObject().apply {
                            put("name", p.name)
                            put("remaining", p.remaining)
                            put("expiresAt", p.expiresAt)
                            put("progress", p.progress.toDouble())
                            put("isInactive", p.isInactive)
                        })
                    }
                })
                put("availablePacks", JSONArray().apply {
                    line.availablePacks.forEach { a ->
                        put(JSONObject().apply {
                            put("packId", a.packId)
                            put("description", a.description)
                            put("priceText", a.priceText)
                            put("priceAmount", a.priceAmount)
                            put("offerType", a.offerType)
                            put("hasCashbackFlag", a.hasCashbackFlag)
                            put("isRenewable", a.isRenewable)
                            put("isNightPack", a.isNightPack)
                            put("cashbackText", a.cashbackText ?: "")
                            put("canBuyWithCredit", a.canBuyWithCredit)
                            put("family", a.family)
                            put("isEpic", a.isEpic)
                            put("hasRoaming", a.hasRoaming)
                            put("extraDetails", a.extraDetails ?: "")
                        })
                    }
                })
                put("rechargeOffers", JSONArray().apply {
                    line.rechargeOffers.forEach { r ->
                        put(JSONObject().apply {
                            put("id", r.id)
                            put("amount", r.amount)
                            put("formattedAmount", r.formattedAmount)
                            put("benefitsText", r.benefitsText ?: "")
                            put("cashbackText", r.cashbackText ?: "")
                        })
                    }
                })
            }
            arr.put(obj)
        }
        prefs.edit().putString(KEY_STRUCTURED_LINES, arr.toString()).apply()
    }

    fun getCachedLines(): List<ClaroLine> {
        val raw = prefs.getString(KEY_STRUCTURED_LINES, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<ClaroLine>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val consumptions = mutableListOf<ConsumptionItem>()
                val cArr = obj.optJSONArray("consumptions") ?: JSONArray()
                for (j in 0 until cArr.length()) {
                    val c = cArr.getJSONObject(j)
                    consumptions.add(
                        ConsumptionItem(
                            label = c.optString("label"),
                            usedText = c.optString("usedText"),
                            totalText = c.optString("totalText"),
                            remainingText = c.optString("remainingText"),
                            progress = c.optDouble("progress", 0.0).toFloat(),
                            type = runCatching { ConsumptionType.valueOf(c.optString("type")) }
                                .getOrDefault(ConsumptionType.OTHER)
                        )
                    )
                }
                val activePacks = mutableListOf<ActivePack>()
                val pArr = obj.optJSONArray("activePacks") ?: JSONArray()
                for (j in 0 until pArr.length()) {
                    val p = pArr.getJSONObject(j)
                    activePacks.add(
                        ActivePack(
                            name = p.optString("name"),
                            remaining = p.optString("remaining"),
                            expiresAt = p.optString("expiresAt"),
                            progress = p.optDouble("progress", 0.0).toFloat(),
                            isInactive = p.optBoolean("isInactive", false)
                        )
                    )
                }
                val availablePacks = mutableListOf<AvailablePack>()
                val aArr = obj.optJSONArray("availablePacks") ?: JSONArray()
                for (j in 0 until aArr.length()) {
                    val a = aArr.getJSONObject(j)
                    availablePacks.add(
                        AvailablePack(
                            packId = a.optString("packId"),
                            description = a.optString("description"),
                            priceText = a.optString("priceText"),
                            priceAmount = a.optDouble("priceAmount", 0.0),
                            offerType = a.optString("offerType"),
                            hasCashbackFlag = a.optBoolean("hasCashbackFlag", false),
                            isRenewable = a.optBoolean("isRenewable", false),
                            isNightPack = a.optBoolean("isNightPack", false),
                            cashbackText = a.optString("cashbackText").takeIf { it.isNotBlank() },
                            canBuyWithCredit = a.optBoolean("canBuyWithCredit", false),
                            family = a.optString("family", "INTERNET"),
                            isEpic = a.optBoolean("isEpic", false),
                            hasRoaming = a.optBoolean("hasRoaming", false),
                            extraDetails = a.optString("extraDetails").takeIf { it.isNotBlank() }
                        )
                    )
                }
                val rechargeOffers = mutableListOf<RechargeOffer>()
                val rArr = obj.optJSONArray("rechargeOffers") ?: JSONArray()
                for (j in 0 until rArr.length()) {
                    val r = rArr.getJSONObject(j)
                    rechargeOffers.add(
                        RechargeOffer(
                            id = r.optString("id"),
                            amount = r.optDouble("amount", 0.0),
                            formattedAmount = r.optString("formattedAmount"),
                            benefitsText = r.optString("benefitsText").takeIf { it.isNotBlank() },
                            cashbackText = r.optString("cashbackText").takeIf { it.isNotBlank() }
                        )
                    )
                }
                list.add(
                    ClaroLine(
                        lineNumber = obj.optString("lineNumber"),
                        alias = obj.optString("alias"),
                        planName = obj.optString("planName"),
                        balance = obj.optString("balance"),
                        balanceExpiration = obj.optString("balanceExpiration"),
                        status = obj.optString("status"),
                        consumptions = consumptions,
                        activePacks = activePacks,
                        availablePacks = availablePacks,
                        rechargeOffers = rechargeOffers,
                        lastUpdated = obj.optString("lastUpdated")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getLastCatalogSyncMs(): Long = prefs.getLong(KEY_CATALOG_SYNC_MS, 0L)

    fun setLastCatalogSyncMs(ts: Long) {
        prefs.edit().putLong(KEY_CATALOG_SYNC_MS, ts).apply()
    }

    fun getCatalogVersion(): Int = prefs.getInt(KEY_CATALOG_VERSION, 1)

    fun setCatalogVersion(v: Int) {
        prefs.edit().putInt(KEY_CATALOG_VERSION, v).apply()
    }

    fun getRemoteRulesJson(): String? = prefs.getString(KEY_REMOTE_RULES_JSON, null)

    fun saveRemoteRulesJson(json: String) {
        prefs.edit().putString(KEY_REMOTE_RULES_JSON, json).apply()
    }

    fun getLastRulesSyncMs(): Long = prefs.getLong(KEY_REMOTE_RULES_SYNC_MS, 0L)

    fun setLastRulesSyncMs(ts: Long) {
        prefs.edit().putLong(KEY_REMOTE_RULES_SYNC_MS, ts).apply()
    }

    fun getPublicCatalogJson(): String? = prefs.getString(KEY_PUBLIC_CATALOG_JSON, null)

    fun savePublicCatalogJson(json: String) {
        prefs.edit().putString(KEY_PUBLIC_CATALOG_JSON, json).apply()
    }

    fun getLastPublicCatalogSyncMs(): Long = prefs.getLong(KEY_PUBLIC_CATALOG_SYNC_MS, 0L)

    fun setLastPublicCatalogSyncMs(ts: Long) {
        prefs.edit().putLong(KEY_PUBLIC_CATALOG_SYNC_MS, ts).apply()
    }

    fun wasNotifiedToday(alertKey: String): Boolean {
        val today = LocalDate.now().toString()
        return prefs.getString("notif_$alertKey", null) == today
    }

    fun markNotifiedToday(alertKey: String) {
        val today = LocalDate.now().toString()
        prefs.edit().putString("notif_$alertKey", today).apply()
    }

    companion object {
        private const val PREFS_NAME = "claro_secure_prefs"
        private const val MAX_CAPTURED_ENTRIES = 12
        private const val MAX_CAPTURED_CHARS = 16_000
        private val capturedPayloadsMemory = LinkedHashMap<String, String>()

        private const val KEY_COOKIES = "session_cookies"
        private const val KEY_BEARER_TOKEN = "bearer_token"
        private const val KEY_CAPTURED_MAP = "captured_payloads_map"
        private const val KEY_DISCOVERED_URLS = "discovered_api_urls"
        private const val KEY_DOM_SNAPSHOT = "dom_snapshot"
        private const val KEY_USERNAME = "saved_username"
        private const val KEY_PASSWORD = "saved_password"
        private const val KEY_LINE_ORDER = "line_order"
        private const val KEY_PRIMARY_PHONE_LINE = "primary_phone_line"
        private const val KEY_DARK_MODE = "dark_mode"
        private const val KEY_STRUCTURED_LINES = "structured_lines_cache"
        private const val KEY_CATALOG_SYNC_MS = "catalog_sync_ms"
        private const val KEY_CATALOG_VERSION = "catalog_version"
        private const val KEY_REMOTE_RULES_JSON = "remote_rules_json"
        private const val KEY_REMOTE_RULES_SYNC_MS = "remote_rules_sync_ms"
        private const val KEY_PUBLIC_CATALOG_JSON = "public_catalog_json"
        private const val KEY_PUBLIC_CATALOG_SYNC_MS = "public_catalog_sync_ms"
    }
}
