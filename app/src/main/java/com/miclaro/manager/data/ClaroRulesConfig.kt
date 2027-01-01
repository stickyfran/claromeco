package com.miclaro.manager.data

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AppIconPattern(
    val name: String,
    val regex: String
)

data class CatalogRules(
    val homeLinksSelector: String = "#home-links",
    val gprsAttr: String = "data-gprs-packs",
    val smsAttr: String = "data-sms-packs",
    val packCardIdPrefix: String = "pack",
    val epicKeywords: List<String> = listOf("ÉPICO", "EPICO"),
    val roamingKeywords: List<String> = listOf("Roaming incluido"),
    val benefitAltRegex: String = "(exclusiv|redes|música|musica|video|whatsapp|gratis)"
)

data class ClaroRules(
    val schemaVersion: Int = 2,
    val mimoVersions: Map<String, String> = DEFAULT_MIMO_VERSIONS,
    val packCodeNames: Map<String, String> = DEFAULT_PACK_CODE_NAMES,
    val appIconPatterns: List<AppIconPattern> = DEFAULT_APP_ICON_PATTERNS,
    val catalog: CatalogRules = CatalogRules()
) {
    fun mimoVersion(service: String): String =
        mimoVersions[service] ?: DEFAULT_MIMO_VERSIONS[service] ?: "1.0.0"

    fun resolvePackName(rawTitle: String): String =
        packCodeNames[rawTitle] ?: DEFAULT_PACK_CODE_NAMES[rawTitle] ?: rawTitle

    fun detectAppNames(blob: String): List<String> {
        if (blob.isBlank()) return emptyList()
        val found = mutableListOf<String>()
        appIconPatterns.forEach { pattern ->
            val matched = runCatching {
                Regex(pattern.regex, RegexOption.IGNORE_CASE).containsMatchIn(blob)
            }.getOrDefault(false)
            if (matched && pattern.name !in found) {
                found.add(pattern.name)
            }
        }
        return found
    }

    companion object {
        val DEFAULT_MIMO_VERSIONS = mapOf(
            "marco" to "3.0.0",
            "myconsumption" to "7.6.0",
            "myplan" to "2.25.1",
            "factura" to "8.7.0",
            "simmanagement" to "6.4.0",
            "claims" to "2.1.1"
        )

        val DEFAULT_PACK_CODE_NAMES = mapOf(
            "PACKS_VOICE_MIX_PLUS" to "Llamadas Ilimitadas",
            "PACKS_DATA_DAILY" to "Internet por día",
            "PACKS_DATA_ADD_BENEFITS_NIGHT" to "Noches Libres"
        )

        val DEFAULT_APP_ICON_PATTERNS = listOf(
            AppIconPattern("WhatsApp", """whatsapp|\bwsp\b|\bwa\b"""),
            AppIconPattern("Instagram", """instagram|\big\b"""),
            AppIconPattern("TikTok", """tik\s*tok"""),
            AppIconPattern("Facebook", """facebook|\bfb\b"""),
            AppIconPattern("X / Twitter", """twitter|icono[\s_-]*x\b|\blogo[\s_-]*x\b"""),
            AppIconPattern("Spotify", """spotify"""),
            AppIconPattern("YouTube", """youtube"""),
            AppIconPattern("Prime Video", """prime\s*video"""),
            AppIconPattern("Disney+", """disney"""),
            AppIconPattern("Claro Video", """claro\s*video"""),
            AppIconPattern("Claro Música", """claro\s*m[uú]sica"""),
            AppIconPattern("Free Fire", """free[\s_-]*fire"""),
            AppIconPattern("Redes sociales", """redes\s*sociales|\brrss\b"""),
            AppIconPattern("Roaming", """roaming|planeta"""),
            AppIconPattern("Noches Libres", """noches?\s*libres?""")
        )

        val DEFAULT = ClaroRules()

        fun fromJson(raw: String): ClaroRules {
            val root = JSONObject(raw)
            val versionsObj = root.optJSONObject("mimoVersions")
            val versions = DEFAULT_MIMO_VERSIONS.toMutableMap()
            versionsObj?.keys()?.forEach { key ->
                val value = versionsObj.optString(key).trim()
                if (value.isNotEmpty() && value != "null") versions[key] = value
            }

            val codeNamesObj = root.optJSONObject("packCodeNames")
            val codeNames = DEFAULT_PACK_CODE_NAMES.toMutableMap()
            codeNamesObj?.keys()?.forEach { key ->
                val value = codeNamesObj.optString(key).trim()
                if (value.isNotEmpty() && value != "null") codeNames[key] = value
            }

            val appPatternsArr = root.optJSONArray("appIconPatterns")
            val appPatterns = if (appPatternsArr != null) {
                val parsed = mutableListOf<AppIconPattern>()
                for (i in 0 until appPatternsArr.length()) {
                    val obj = appPatternsArr.optJSONObject(i) ?: continue
                    val name = obj.optString("name").trim()
                    val regex = obj.optString("regex").trim()
                    if (name.isNotEmpty() && regex.isNotEmpty() && isValidRegex(regex)) {
                        parsed.add(AppIconPattern(name, regex))
                    }
                }
                parsed.ifEmpty { DEFAULT_APP_ICON_PATTERNS }
            } else {
                DEFAULT_APP_ICON_PATTERNS
            }

            val catObj = root.optJSONObject("catalog")
            val defaults = CatalogRules()
            val catalog = if (catObj != null) {
                CatalogRules(
                    homeLinksSelector = catObj.optString("homeLinksSelector")
                        .takeIf { it.isNotBlank() && it != "null" } ?: defaults.homeLinksSelector,
                    gprsAttr = catObj.optString("gprsAttr")
                        .takeIf { it.isNotBlank() && it != "null" } ?: defaults.gprsAttr,
                    smsAttr = catObj.optString("smsAttr")
                        .takeIf { it.isNotBlank() && it != "null" } ?: defaults.smsAttr,
                    packCardIdPrefix = catObj.optString("packCardIdPrefix")
                        .takeIf { it.isNotBlank() && it != "null" } ?: defaults.packCardIdPrefix,
                    epicKeywords = catObj.optJSONArray("epicKeywords").toStringList()
                        .ifEmpty { defaults.epicKeywords },
                    roamingKeywords = catObj.optJSONArray("roamingKeywords").toStringList()
                        .ifEmpty { defaults.roamingKeywords },
                    benefitAltRegex = catObj.optString("benefitAltRegex")
                        .takeIf { it.isNotBlank() && it != "null" && isValidRegex(it) }
                        ?: defaults.benefitAltRegex
                )
            } else {
                defaults
            }

            return ClaroRules(
                schemaVersion = root.optInt("schemaVersion", 2),
                mimoVersions = versions,
                packCodeNames = codeNames,
                appIconPatterns = appPatterns,
                catalog = catalog
            )
        }

        private fun JSONArray?.toStringList(): List<String> {
            if (this == null) return emptyList()
            val out = mutableListOf<String>()
            for (i in 0 until length()) {
                val s = optString(i).trim()
                if (s.isNotEmpty() && s != "null") out.add(s)
            }
            return out
        }

        private fun isValidRegex(pattern: String): Boolean =
            runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.isSuccess
    }
}

/**
 * Loads remote parser/API rules from GitHub Raw with a 6-hour cache and safe built-in defaults.
 * Never fails or blocks app usage when offline.
 */
class ClaroRulesManager(private val sessionManager: SessionManager) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    fun getRules(forceRefresh: Boolean = false): ClaroRules {
        val now = System.currentTimeMillis()
        val cacheValid = (now - sessionManager.getLastRulesSyncMs()) < CACHE_TTL_MS
        val cachedRaw = sessionManager.getRemoteRulesJson()

        if (!forceRefresh && cacheValid && !cachedRaw.isNullOrBlank()) {
            return runCatching { ClaroRules.fromJson(cachedRaw) }.getOrDefault(ClaroRules.DEFAULT)
        }

        val fetched = runCatching {
            val req = Request.Builder()
                .url(REMOTE_RULES_URL)
                .header("Accept", "application/json")
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string()?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull()

        if (!fetched.isNullOrBlank()) {
            val parsed = runCatching { ClaroRules.fromJson(fetched) }.getOrNull()
            if (parsed != null) {
                sessionManager.saveRemoteRulesJson(fetched)
                sessionManager.setLastRulesSyncMs(now)
                return parsed
            }
        }

        return if (!cachedRaw.isNullOrBlank()) {
            runCatching { ClaroRules.fromJson(cachedRaw) }.getOrDefault(ClaroRules.DEFAULT)
        } else {
            ClaroRules.DEFAULT
        }
    }

    companion object {
        const val REMOTE_RULES_URL =
            "https://raw.githubusercontent.com/stickyfran/claromeco/main/config/claro-rules.json"
        private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
    }
}
