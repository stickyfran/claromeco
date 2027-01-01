package com.miclaro.manager.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class UpdateCheckResult(
    val hasUpdate: Boolean,
    val latestTag: String,
    val message: String
)

object AppUpdater {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun getCurrentVersionName(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    suspend fun checkAndInstallLatest(
        context: Context,
        onStatus: (String) -> Unit
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        onStatus("Consultando último release...")
        val currentVer = getCurrentVersionName(context).removePrefix("v")
        val userAgent = "MiClaroManager/$currentVer (Android)"

        // Primary: GitHub REST API (with required User-Agent). Fallback: releases/latest 302 redirect (no API rate limit).
        val (tagName, apkUrl) = resolveLatestFromApi(userAgent)
            ?: resolveLatestFromRedirect(userAgent)
            ?: return@withContext UpdateCheckResult(
                false,
                "",
                "No se pudo consultar el último release en GitHub"
            )

        val latestVer = tagName.removePrefix("v")
        if (compareVersions(latestVer, currentVer) <= 0) {
            return@withContext UpdateCheckResult(
                hasUpdate = false,
                latestTag = tagName,
                message = "Ya tenés la última versión ($tagName)"
            )
        }

        onStatus("Descargando $tagName...")
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, "app-release.apk")

        val dlReq = Request.Builder()
            .url(apkUrl)
            .header("User-Agent", userAgent)
            .build()
        client.newCall(dlReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                return@withContext UpdateCheckResult(false, tagName, "Error ${resp.code} al descargar APK")
            }
            resp.body?.byteStream()?.use { input ->
                apkFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }

        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(installIntent)
        }

        UpdateCheckResult(true, tagName, "Instalando $tagName...")
    }

    private fun resolveLatestFromApi(userAgent: String): Pair<String, String>? {
        return runCatching {
            val req = Request.Builder()
                .url("https://api.github.com/repos/$REPO/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", userAgent)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return null
                val root = JSONObject(body)
                val tagName = root.optString("tag_name").trim()
                if (tagName.isBlank()) return null
                val assets = root.optJSONArray("assets") ?: return null
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    if (a.optString("name").endsWith(".apk")) {
                        val url = a.optString("browser_download_url")
                        if (url.isNotBlank()) return tagName to url
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun resolveLatestFromRedirect(userAgent: String): Pair<String, String>? {
        return runCatching {
            val noRedirectClient = client.newBuilder().followRedirects(false).build()
            val req = Request.Builder()
                .url("https://github.com/$REPO/releases/latest")
                .header("User-Agent", userAgent)
                .build()
            noRedirectClient.newCall(req).execute().use { resp ->
                val loc = resp.header("Location").orEmpty()
                val marker = "/releases/tag/"
                if (!loc.contains(marker)) return null
                val tag = loc.substringAfter(marker).substringBefore("?").substringBefore("#").trim()
                if (tag.isBlank()) return null
                tag to "https://github.com/$REPO/releases/download/$tag/app-release.apk"
            }
        }.getOrNull()
    }

    private const val REPO = "stickyfran/claromeco"

    private fun compareVersions(a: String, b: String): Int {
        val pa = a.split(".").map { it.toIntOrNull() ?: 0 }
        val pb = b.split(".").map { it.toIntOrNull() ?: 0 }
        val max = maxOf(pa.size, pb.size)
        for (i in 0 until max) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
