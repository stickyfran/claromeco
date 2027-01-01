package com.miclaro.manager.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Native OkHttp client using Mi Claro Argentina's exact verified endpoints and headers.
 */
class ClaroApiClient(private val sessionManager: SessionManager) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    private fun createSimpleClient(): OkHttpClient {
        val jarMap = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, Cookie>>()
        return OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addNetworkInterceptor { chain ->
                val resp = chain.proceed(chain.request())
                val loc = resp.header("Location")
                if (resp.isRedirect && loc != null && loc.startsWith("http://", ignoreCase = true) &&
                    loc.contains("claro.com.ar", ignoreCase = true)
                ) {
                    resp.newBuilder()
                        .header("Location", upgradeClaroHttps(loc))
                        .build()
                } else {
                    resp
                }
            }
            .cookieJar(object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    val hostMap = jarMap.getOrPut(url.host) { java.util.concurrent.ConcurrentHashMap() }
                    val now = System.currentTimeMillis()
                    cookies.forEach { cookie ->
                        if (cookie.expiresAt < now) hostMap.remove(cookie.name)
                        else hostMap[cookie.name] = cookie
                    }
                }

                override fun loadForRequest(url: HttpUrl): List<Cookie> {
                    val now = System.currentTimeMillis()
                    return jarMap[url.host]?.values
                        ?.filter { it.expiresAt >= now }
                        .orEmpty()
                }
            })
            .build()
    }

    private val callLog: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
    private val mimoSessionId = java.util.UUID.randomUUID().toString()
    private val rulesManager = ClaroRulesManager(sessionManager)
    private var rules: ClaroRules = ClaroRules.DEFAULT

    private fun newRequest(url: String, extraHeaders: Map<String, String> = emptyMap()): Request.Builder {
        val cookies = sessionManager.getCookies()
            ?: throw SessionExpiredException()
        val builder = Request.Builder()
            .url(url)
            .header("Cookie", cookies)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "es-AR,es;q=0.9")
            .header("Referer", "$BASE_URL/")
            .header("x-mimo-canal", "MIMO")
            .header("X-Mimo-Session-Id", mimoSessionId)

        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        return builder
    }

    private fun getJson(url: String, headers: Map<String, String> = emptyMap()): String? {
        return try {
            client.newCall(newRequest(url, headers).build()).execute().use { resp ->
                val shortUrl = url.substringAfter(BASE_URL)
                if (resp.code == 401) {
                    callLog.add("401 $shortUrl")
                    throw SessionExpiredException()
                }
                val loc = resp.header("Location").orEmpty()
                if (resp.isRedirect && (loc.contains("oauth2") || loc.contains("ingreso.claro"))) {
                    callLog.add("${resp.code} $shortUrl -> $loc")
                    throw SessionExpiredException()
                }
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    callLog.add("${resp.code} $shortUrl")
                    if (body.isNotBlank()) {
                        sessionManager.saveCapturedPayload(url, body)
                        return body
                    }
                } else {
                    callLog.add("${resp.code} $shortUrl: ${body.take(120)}")
                }
                null
            }
        } catch (e: SessionExpiredException) {
            throw e
        } catch (e: Exception) {
            callLog.add("ERR ${url.substringAfter(BASE_URL)}: ${e.message}")
            null
        }
    }

    suspend fun fetchLinesAndConsumptions(forceCatalog: Boolean = false): List<ClaroLine> = withContext(Dispatchers.IO) {
        callLog.clear()
        rules = rulesManager.getRules(forceRefresh = forceCatalog)
        val marcoVersion = rules.mimoVersion("marco")
        val consumptionVersion = rules.mimoVersion("myconsumption")

        val now = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val cachedByLine = sessionManager.getCachedLines().associateBy { it.lineNumber }
        val catalogExpired = (System.currentTimeMillis() - sessionManager.getLastCatalogSyncMs()) > 6 * 60 * 60 * 1000L
        val schemaOutdated = sessionManager.getCatalogVersion() < CATALOG_SCHEMA_VERSION
        val catalogIncomplete = cachedByLine.isEmpty() || cachedByLine.values.any { it.availablePacks.size <= 2 }
        val shouldFetchCatalog = forceCatalog || catalogExpired || schemaOutdated || catalogIncomplete

        // 1. Validate session against /marco/back/usuario/detalle
        val detalleJson = getJson(
            "$BASE_URL/marco/back/usuario/detalle",
            mapOf("x-mimo-version" to marcoVersion)
        ) ?: return@withContext emptyList()

        val root = JSONObject(detalleJson)
        val vinculados = root.optJSONArray("productosVinculados") ?: JSONArray()
        val lines = mutableListOf<ClaroLine>()

        for (i in 0 until vinculados.length()) {
            val item = vinculados.optJSONObject(i) ?: continue
            val billNumber = item.optString("billNumber").takeIf { it.isNotBlank() && it != "null" } ?: continue
            val rawAlias = item.optString("alias").takeIf { it.isNotBlank() && it != "null" }
            val alias = rawAlias ?: "Línea $billNumber"
            val negocio = item.optString("negocioClave", "pp").uppercase()
            val status = item.optString("estado", "ACTIVO")

            // Call /marco/back/perfil with double-URL-encoded base64(billNumber)
            val b64 = Base64.encodeToString(billNumber.toByteArray(), Base64.NO_WRAP)
            val doubleEncoded = URLEncoder.encode(URLEncoder.encode(b64, "UTF-8"), "UTF-8")
            getJson(
                "$BASE_URL/marco/back/perfil?billNumber=$doubleEncoded",
                mapOf("x-mimo-version" to marcoVersion)
            )

            val consumptionHeaders = mapOf(
                "x-mimo-producto" to billNumber,
                "x-mimo-version" to consumptionVersion
            )

            // 2. Real balance & expiration
            val recInfoJson = getJson(
                "$BASE_URL/myconsumption/back/producto/rechargeInformation",
                consumptionHeaders + mapOf("operation" to "BALANCES_CREDITS", "packagetype" to "RECHARGE")
            )
            var balance = "$0"
            var balanceExp = ""
            if (!recInfoJson.isNullOrBlank()) {
                val rObj = JSONObject(recInfoJson)
                val amt = rObj.optString("amount").takeIf { it.isNotBlank() && it != "null" }
                val unit = rObj.optString("amountUnit", "$")
                if (amt != null) balance = "$unit$amt"
                balanceExp = rObj.optString("expirationDate").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
            }

            // 3. Accumulated data (GB/MB total)
            val accDataJson = getJson(
                "$BASE_URL/myconsumption/back/producto/accumulatedData",
                consumptionHeaders
            )
            val consumptions = mutableListOf<ConsumptionItem>()
            if (!accDataJson.isNullOrBlank()) {
                val aObj = JSONObject(accDataJson)
                val formatted = aObj.optString("formattedAmount").takeIf { it.isNotBlank() && it != "null" }
                val unit = aObj.optString("unit", "MB")
                if (formatted != null) {
                    consumptions.add(
                        ConsumptionItem(
                            label = "Datos acumulados",
                            usedText = "",
                            totalText = "$formatted $unit",
                            remainingText = "$formatted $unit",
                            progress = 1f,
                            type = ConsumptionType.DATA
                        )
                    )
                }
            }

            // 4. DATA, VOICE, SMS packages (MB/GB + expiration dates)
            val packs = mutableListOf<ActivePack>()
            val dataPkgJson = getJson(
                "$BASE_URL/myconsumption/back/producto/packageConsumption",
                consumptionHeaders + mapOf("businesstype" to negocio, "packagetype" to "DATA")
            )
            if (!dataPkgJson.isNullOrBlank()) {
                parsePackages(dataPkgJson, ConsumptionType.DATA, consumptions, packs)
            }

            val voicePkgJson = getJson(
                "$BASE_URL/myconsumption/back/producto/packageConsumption",
                consumptionHeaders + mapOf("businesstype" to negocio, "packagetype" to "VOICE")
            )
            if (!voicePkgJson.isNullOrBlank()) {
                parsePackages(voicePkgJson, ConsumptionType.MINUTES, consumptions, packs)
            }

            val smsPkgJson = getJson(
                "$BASE_URL/myconsumption/back/producto/packageConsumption",
                consumptionHeaders + mapOf("businesstype" to negocio, "packagetype" to "SMS")
            )
            if (!smsPkgJson.isNullOrBlank()) {
                parsePackages(smsPkgJson, ConsumptionType.SMS, consumptions, packs)
            }

            // 5. WhatsApp benefit status
            val benJson = getJson(
                "$BASE_URL/myconsumption/back/producto/benefitsStatus",
                consumptionHeaders + mapOf("packagetype" to "BENEFITS", "service" to "SERVICE_WHATSAPP")
            )
            if (!benJson.isNullOrBlank()) {
                val bArr = JSONObject(benJson).optJSONArray("lineBenefits") ?: JSONArray()
                for (bIdx in 0 until bArr.length()) {
                    val b = bArr.optJSONObject(bIdx) ?: continue
                    val exp = b.optString("expirationDate").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
                    val st = b.optInt("status", 0)
                    if (st == 1) {
                        packs.add(
                            ActivePack(
                                name = "WhatsApp Gratis",
                                remaining = "Activo",
                                expiresAt = exp,
                                progress = 1f
                            )
                        )
                    }
                }
            }

            // 6. Full pack catalog + recharge offers (cached for 6h)
            val (availablePacks, rechargeOffers) = if (shouldFetchCatalog) {
                fetchAvailablePacksAndRecharges(billNumber)
            } else {
                val cached = cachedByLine[billNumber]
                (cached?.availablePacks.orEmpty()) to (cached?.rechargeOffers.orEmpty())
            }

            lines.add(
                ClaroLine(
                    lineNumber = billNumber,
                    alias = alias,
                    planName = if (negocio == "PP") "Prepago" else negocio,
                    balance = balance,
                    balanceExpiration = balanceExp,
                    status = status,
                    consumptions = consumptions,
                    activePacks = packs,
                    availablePacks = availablePacks,
                    rechargeOffers = rechargeOffers,
                    lastUpdated = now
                )
            )
        }

        if (shouldFetchCatalog && lines.any { it.availablePacks.isNotEmpty() }) {
            sessionManager.setLastCatalogSyncMs(System.currentTimeMillis())
            sessionManager.setCatalogVersion(CATALOG_SCHEMA_VERSION)
        }
        if (lines.isNotEmpty()) {
            sessionManager.saveCachedLines(lines)
        }

        lines
    }

    suspend fun buyPackWithBalance(billNumber: String, pack: AvailablePack): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val lineSimpleClient = createSimpleClient()
                // 1. Authenticate isolated client for this exact line via SSO handoff
                val ssoUrl = resolveSsoUrl(billNumber, "/inicio/?sessionOrigin=mimoPdc")
                lineSimpleClient.newCall(
                    Request.Builder()
                        .url(ssoUrl)
                        .header(
                            "User-Agent",
                            "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                        )
                        .build()
                ).execute().close()

                // 2. Execute native POST /inicio/buy/pack with paymentType = "SALDO"
                val payload = JSONObject().apply {
                    put("packId", pack.packId)
                    put("packOfferType", pack.offerType.ifBlank { JSONObject.NULL })
                    put("packageDescription", pack.description)
                    put("packageFamily", pack.family)
                    put("packageValue", pack.priceText)
                    put("packageValueAmount", pack.priceAmount)
                    put("hasCashback", pack.hasCashbackFlag)
                    put("isRenewable", pack.isRenewable)
                    put("isNightPack", pack.isNightPack)
                    put("loanAmount", JSONObject.NULL)
                    put("paymentType", "SALDO")
                    put("pixelTransactionId", java.util.UUID.randomUUID().toString())
                    put("mcc", JSONObject.NULL)
                    put("roamingOfferApplies", pack.hasRoaming)
                }.toString()

                val postReq = Request.Builder()
                    .url("https://simple.claro.com.ar/inicio/buy/pack?sessionOrigin=mimoPdc")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .header("Referer", "https://simple.claro.com.ar/inicio/compra-pack?packId=${pack.packId}&sessionOrigin=mimoPdc")
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                    )
                    .build()

                lineSimpleClient.newCall(postReq).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Error HTTP ${resp.code} al comprar pack")
                    }
                    val ok = body.trimStart().startsWith("{") && JSONObject(body).optBoolean("success", false)
                    if (!ok) {
                        throw IllegalStateException("Claro rechazó la compra: ${body.take(150)}")
                    }
                    "¡Pack '${pack.description}' activado con saldo para $billNumber!"
                }
            }
        }

    suspend fun resolveChatUrl(billNumber: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("s1_origin", "O.MICLAROWEB")
                put("origen", "O.MICLAROWEB")
            }.toString()

            val req = newRequest(
                "$BASE_URL/marco/back/producto/datosChat",
                mapOf(
                    "x-mimo-producto" to billNumber,
                    "x-mimo-version" to rulesManager.getRules().mimoVersion("marco")
                )
            )
                .post(payload.toRequestBody("application/json".toMediaType()))
                .header("Content-Type", "application/json")
                .build()

            client.newCall(req).execute().use { resp ->
                if (resp.code == 401) throw SessionExpiredException()
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Error ${resp.code} al abrir el chat")
                }
                val chatData = JSONObject(body).optString("chatData")
                if (chatData.isBlank()) {
                    throw IllegalStateException("No se recibió chatData")
                }
                "https://functions.botmaker.com/rest/public_code_actions/claroarmasivo/ventana_nueva_v3?autosubmit=1&enc_data=$chatData"
            }
        }
    }

    suspend fun resolveSsoUrl(billNumber: String, targetPath: String): String = withContext(Dispatchers.IO) {
        try {
            val encodedTarget = URLEncoder.encode(targetPath, "UTF-8")
            val redirectResp = getJson(
                "$BASE_URL/portal-de-compras/back/producto/portal/redirect-url?redirectTo=$encodedTarget",
                mapOf("x-mimo-producto-bn" to billNumber)
            )
            val ssoUrl = if (!redirectResp.isNullOrBlank()) {
                if (redirectResp.trimStart().startsWith("{")) {
                    JSONObject(redirectResp).optString("url").ifBlank {
                        JSONObject(redirectResp).optString("redirectUrl")
                    }
                } else {
                    redirectResp.trim().trim('"')
                }
            } else null

            if (!ssoUrl.isNullOrBlank() && ssoUrl.startsWith("http")) {
                return@withContext upgradeClaroHttps(ssoUrl)
            }
        } catch (_: Exception) {
        }
        "https://simple.claro.com.ar$targetPath"
    }

    private fun fetchAvailablePacksAndRecharges(billNumber: String): Pair<List<AvailablePack>, List<RechargeOffer>> {
        val packMap = linkedMapOf<String, AvailablePack>()
        val rechargeOffers = mutableListOf<RechargeOffer>()
        var ssoDoc: Document? = null
        val catalogRules = rules.catalog
        val lineSimpleClient = createSimpleClient()

        // Try SSO handoff to simple.claro.com.ar to get full SSR catalog (all data-*-packs attrs)
        try {
            val encodedTarget = URLEncoder.encode("/inicio/?sessionOrigin=mimoPdc", "UTF-8")
            val redirectResp = getJson(
                "$BASE_URL/portal-de-compras/back/producto/portal/redirect-url?redirectTo=$encodedTarget",
                mapOf("x-mimo-producto-bn" to billNumber)
            )
            val ssoUrl = if (!redirectResp.isNullOrBlank()) {
                if (redirectResp.trimStart().startsWith("{")) {
                    JSONObject(redirectResp).optString("url").ifBlank {
                        JSONObject(redirectResp).optString("redirectUrl")
                    }
                } else {
                    redirectResp.trim().trim('"')
                }
            } else null

            if (!ssoUrl.isNullOrBlank() && ssoUrl.startsWith("http")) {
                val safeSsoUrl = upgradeClaroHttps(ssoUrl)
                val req = Request.Builder()
                    .url(safeSsoUrl)
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                    )
                    .build()
                lineSimpleClient.newCall(req).execute().use { resp ->
                    val ssoHtml = resp.body?.string().orEmpty()
                    if (resp.isSuccessful && ssoHtml.isNotBlank()) {
                        val doc = Jsoup.parse(ssoHtml)
                        ssoDoc = doc
                        val parsedCounts = mutableListOf<String>()
                        val homeLinks = doc.selectFirst(catalogRules.homeLinksSelector)
                        val attrsToScan = buildSet {
                            add(catalogRules.gprsAttr)
                            add(catalogRules.smsAttr)
                            homeLinks?.attributes()?.forEach { attr ->
                                if (attr.key.startsWith("data-") && attr.key.contains("pack", ignoreCase = true)) {
                                    add(attr.key)
                                }
                            }
                        }
                        attrsToScan.forEach { attr ->
                            val family = when {
                                attr.contains("sms", true) -> "SMS"
                                attr.contains("voice", true) || attr.contains("voz", true) -> "VOICE"
                                attr.contains("combo", true) -> "COMBO"
                                else -> "INTERNET"
                            }
                            val parsed = parseSimpleCatalogAttr(doc, attr, family)
                            if (parsed.isNotEmpty()) {
                                parsed.forEach { mergePack(packMap, it) }
                                parsedCounts.add("$attr=${parsed.size}")
                            }
                        }
                        callLog.add(
                            "SSO ${resp.code} (${ssoHtml.length}b) ${resp.request.url.encodedPath}: ${parsedCounts.joinToString(",").ifEmpty { "0 packs" }}"
                        )
                    } else {
                        callLog.add(
                            "SSO ${resp.code} (${ssoHtml.length}b) ${resp.request.url.encodedPath}"
                        )
                    }
                }

                // Fetch real recharge amounts & benefits from simple.claro.com.ar
                val amountsReq = Request.Builder()
                    .url("https://simple.claro.com.ar/inicio/recharge-with-credit-card/amounts-offer?sessionOrigin=mimoPdc")
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                    )
                    .build()
                lineSimpleClient.newCall(amountsReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val raw = resp.body?.string().orEmpty()
                        if (raw.trimStart().startsWith("{")) {
                            val arr = JSONObject(raw).optJSONArray("amounts") ?: JSONArray()
                            for (i in 0 until arr.length()) {
                                val a = arr.optJSONObject(i) ?: continue
                                val id = a.optString("id").takeIf { it.isNotBlank() } ?: continue
                                val amount = a.optDouble("amount", 0.0)
                                val fmt = a.optString("formattedAmount", "$${amount.toInt()}")
                                val bArr = a.optJSONArray("benefits") ?: JSONArray()
                                val bList = mutableListOf<String>()
                                var cb: String? = null
                                for (j in 0 until bArr.length()) {
                                    val b = bArr.optJSONObject(j) ?: continue
                                    val desc = b.optString("description").takeIf { it.isNotBlank() && it != "null" }
                                    if (b.optBoolean("cashback", false)) {
                                        cb = desc
                                    } else if (desc != null) {
                                        bList.add(desc)
                                    }
                                }
                                rechargeOffers.add(
                                    RechargeOffer(
                                        id = id,
                                        amount = amount,
                                        formattedAmount = fmt,
                                        benefitsText = bList.joinToString(" • ").takeIf { it.isNotBlank() },
                                        cashbackText = cb
                                    )
                                )
                            }
                        }
                    }
                }
            } else {
                callLog.add("SSO missing/invalid redirect-url for $billNumber")
            }
        } catch (e: Exception) {
            callLog.add("SSO ERR $billNumber: ${e.javaClass.simpleName}: ${e.message}")
        }

        // Also merge recommended packs from /portal-de-compras/back/producto/packs/recommended
        val recJson = getJson(
            "$BASE_URL/portal-de-compras/back/producto/packs/recommended",
            mapOf("x-mimo-producto-bn" to billNumber)
        )
        if (!recJson.isNullOrBlank()) {
            val recPacks = parsePacksArrayJson(JSONObject(recJson).optJSONArray("packs"))
            recPacks.forEach { mergePack(packMap, it) }
            callLog.add("REC packs=${recPacks.size} total=${packMap.size}")
        }

        // Enrich every pack from SSR HTML cards (ÉPICO!, Roaming incluido, alt="5GB exclusivos")
        val doc = ssoDoc
        if (doc != null) {
            packMap.keys.toList().forEach { id ->
                val cur = packMap[id] ?: return@forEach
                packMap[id] = enrichPackFromHtml(cur, doc, catalogRules)
            }
        }

        return packMap.values.toList() to rechargeOffers
    }

    private fun mergePack(map: MutableMap<String, AvailablePack>, incoming: AvailablePack) {
        val existing = map[incoming.packId]
        if (existing == null) {
            map[incoming.packId] = incoming
            return
        }
        val combinedExtra = listOfNotNull(existing.extraDetails, incoming.extraDetails)
            .flatMap { it.split(" • ") }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" • ")
            .takeIf { it.isNotBlank() }

        map[incoming.packId] = existing.copy(
            priceText = incoming.priceText.ifBlank { existing.priceText },
            cashbackText = incoming.cashbackText ?: existing.cashbackText,
            canBuyWithCredit = existing.canBuyWithCredit || incoming.canBuyWithCredit,
            isEpic = existing.isEpic || incoming.isEpic,
            hasRoaming = existing.hasRoaming || incoming.hasRoaming,
            extraDetails = combinedExtra
        )
    }

    private fun enrichPackFromHtml(pack: AvailablePack, doc: Document, catalogRules: CatalogRules): AvailablePack {
        val card = doc.getElementById("${catalogRules.packCardIdPrefix}${pack.packId}")
            ?: doc.selectFirst("[data-package-id=\"${pack.packId}\"]")
            ?: return pack

        // Include the card's text and direct alt/title attributes for badges that may be icon-only.
        val cardText = card.text()
        val isEpic = pack.isEpic || catalogRules.epicKeywords.any { kw ->
            cardText.contains(kw, ignoreCase = true)
        }
        val hasRoaming = pack.hasRoaming || catalogRules.roamingKeywords.any { kw ->
            cardText.contains(kw, ignoreCase = true)
        }

        val extras = mutableListOf<String>()
        pack.extraDetails?.split(" • ")?.forEach { if (it.isNotBlank()) extras.add(it.trim()) }

        val benefitRegex = runCatching {
            Regex(catalogRules.benefitAltRegex, RegexOption.IGNORE_CASE)
        }.getOrElse {
            Regex("""(exclusiv|redes|música|musica|video|whatsapp|gratis)""", RegexOption.IGNORE_CASE)
        }

        card.select("img, svg, [aria-label], [title]").forEach { el ->
            val attrs = sequenceOf(el.attr("alt"), el.attr("aria-label"), el.attr("title"))
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .toList()
            val filename = el.attr("src").substringBefore("?").substringAfterLast("/").trim()
            val matched = attrs.firstOrNull { benefitRegex.containsMatchIn(it) }
            if (matched != null) {
                extras.add(matched)
            } else {
                val blob = (attrs + filename).joinToString(" ")
                extras.addAll(rules.detectAppNames(blob))
            }
        }

        return pack.copy(
            isEpic = isEpic,
            hasRoaming = hasRoaming,
            extraDetails = extras.distinct().joinToString(" • ").takeIf { it.isNotBlank() }
        )
    }

    private fun parseSimpleCatalogAttr(doc: Document, attrName: String, family: String): List<AvailablePack> {
        val container = doc.selectFirst(rules.catalog.homeLinksSelector)
            ?: doc.selectFirst("[$attrName]")
            ?: return emptyList()
        val raw = container.attr(attrName).trim()
        if (raw.isBlank()) return emptyList()
        return try {
            // Jsoup automatically unescapes HTML entities when reading element attributes.
            parsePacksArrayJson(JSONArray(raw), family)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parsePacksArrayJson(arr: JSONArray?, defaultFamily: String = "INTERNET"): List<AvailablePack> {
        if (arr == null) return emptyList()
        val list = mutableListOf<AvailablePack>()
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            val packId = p.optString("packId").takeIf { it.isNotBlank() } ?: continue
            val desc = p.optString("description", packId)
            val priceObj = p.optJSONObject("price")
            val priceText = priceObj?.optString("valueToShow").orEmpty()
            val priceAmount = priceObj?.optDouble("amount", 0.0) ?: 0.0
            val offerType = p.optString("offerType").takeIf { it != "null" }.orEmpty()
            val hasCashback = p.optBoolean("hasCashback", false)
            val isRenewable = p.optBoolean("isRenewable", false)
            val isNightPack = p.optBoolean("isNightPack", false)
            val cbPct = p.optString("cashbackPercentageToShow").takeIf { it.isNotBlank() && it != "null" }
            val canCredit = p.optBoolean("canBeBoughtWithCredit", false)
            val family = p.optString("packageFamily", defaultFamily)
            val isEpic = p.optBoolean("isEpicPack", false)
            val hasRoaming = p.optBoolean("hasRoamingIncluded", false)
            val extraList = mutableListOf<String>()
            listOf("subDescription", "additionalDescription", "clarification", "detail", "subtitle").forEach { key ->
                val v = p.optString(key).takeIf { it.isNotBlank() && it != "null" }
                if (v != null) extraList.add(v)
            }
            val benefitsArr = p.optJSONArray("benefits")
            if (benefitsArr != null) {
                for (b in 0 until benefitsArr.length()) {
                    val bObj = benefitsArr.optJSONObject(b)
                    val bDesc = bObj?.optString("description")?.takeIf { it.isNotBlank() && it != "null" }
                        ?: benefitsArr.optString(b).takeIf { it.isNotBlank() && it != "null" && !it.startsWith("{") }
                    if (bDesc != null) extraList.add(bDesc)
                }
            }
            if (isEpic && extraList.none { it.contains("exclusiv", true) }) {
                extraList.add("Incluye GB exclusivos de redes/apps")
            }

            list.add(
                AvailablePack(
                    packId = packId,
                    description = desc,
                    priceText = priceText,
                    priceAmount = priceAmount,
                    offerType = offerType,
                    hasCashbackFlag = hasCashback,
                    isRenewable = isRenewable,
                    isNightPack = isNightPack,
                    cashbackText = if (hasCashback && cbPct != null) "$cbPct% cashback" else null,
                    canBuyWithCredit = canCredit,
                    family = family,
                    isEpic = isEpic,
                    hasRoaming = hasRoaming,
                    extraDetails = extraList.distinct().joinToString(" • ").takeIf { it.isNotBlank() }
                )
            )
        }
        return list
    }

    private fun parsePackages(
        rawJson: String,
        type: ConsumptionType,
        consumptionsOut: MutableList<ConsumptionItem>,
        packsOut: MutableList<ActivePack>
    ) {
        val root = JSONObject(rawJson)
        val arr = root.optJSONArray("packages") ?: return
        for (i in 0 until arr.length()) {
            val pkg = arr.optJSONObject(i) ?: continue
            val additional = pkg.optJSONObject("additionalInfo")
            val rawTitle = additional?.optString("description")?.takeIf { it.isNotBlank() && it != "null" }
                ?: pkg.optString("title", "Pack")
            val title = rules.resolvePackName(rawTitle)
            val pct = pkg.optString("availablePercentage", "0").toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f) ?: 0f
            val avail = pkg.optString("available").takeIf { it.isNotBlank() && it != "null" }
            val availUnit = pkg.optString("availableUnit", "")
            val incl = pkg.optString("included").takeIf { it.isNotBlank() && it != "null" }
            val inclUnit = pkg.optString("includedUnit", "")
            val endDate = pkg.optString("endDate").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
            val unlimited = pkg.optBoolean("unlimited", false)
            val inactive = pkg.optBoolean("inactive", false)
            val depleted = pkg.optBoolean("depleted", false)

            val remainingText = when {
                unlimited -> "Ilimitado"
                avail != null -> "$avail $availUnit".trim()
                else -> if (depleted) "Agotado" else "Activo"
            }
            val totalText = when {
                unlimited -> "Ilimitado"
                incl != null -> "$incl $inclUnit".trim()
                else -> remainingText
            }

            if (!inactive && !depleted) {
                consumptionsOut.add(
                    ConsumptionItem(
                        label = title,
                        usedText = "",
                        totalText = totalText,
                        remainingText = remainingText,
                        progress = pct,
                        type = type
                    )
                )
            }

            val subItems = pkg.optJSONArray("packagesItems")
            if (subItems != null && subItems.length() > 0) {
                for (j in 0 until subItems.length()) {
                    val sub = subItems.optJSONObject(j) ?: continue
                    val subDepleted = sub.optBoolean("depleted", false)
                    if (subDepleted) continue
                    val subPct = sub.optString("availablePercentage", "0").toFloatOrNull()?.div(100f)?.coerceIn(0f, 1f) ?: 0f
                    val subAvail = sub.optString("available").takeIf { it.isNotBlank() && it != "null" } ?: "0"
                    val subUnit = sub.optString("availableUnit", "")
                    val subEnd = sub.optString("endDate").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
                    packsOut.add(
                        ActivePack(
                            name = title,
                            remaining = "$subAvail $subUnit".trim(),
                            expiresAt = subEnd,
                            progress = subPct,
                            isInactive = inactive
                        )
                    )
                }
            } else if (!depleted) {
                packsOut.add(
                    ActivePack(
                        name = title,
                        remaining = remainingText,
                        expiresAt = endDate,
                        progress = pct,
                        isInactive = inactive
                    )
                )
            }
        }
    }

    fun getDiagnosticSummary(): String {
        val payloads = sessionManager.getCapturedPayloads()
        val logSnapshot = synchronized(callLog) { callLog.toList() }
        return buildString {
            appendLine("Cookies: ${if (sessionManager.hasSession()) "OK" else "Faltan"}")
            appendLine("Últimas llamadas (${logSnapshot.size}):")
            logSnapshot.take(25).forEach { appendLine(" - $it") }
            appendLine()
            appendLine("Payloads (${payloads.size}):")
            payloads.entries.take(6).forEach { (u, b) ->
                appendLine("* ${u.substringAfter(BASE_URL)} -> ${b.take(220)}")
            }
        }
    }

    companion object {
        const val CATALOG_SCHEMA_VERSION = 6
        const val BASE_URL = "https://m-miclaro.claro.com.ar"
        const val HOME_URL = "$BASE_URL/home"
        const val PACKS_URL = "https://simple.claro.com.ar/inicio/?sessionOrigin=mimoPdc"
        const val RECHARGE_URL = "https://simple.claro.com.ar/inicio/fe/recharge-amounts-view?skipLineSelectionPage=false&sessionOrigin=mimoPdc"
        fun buyPackUrl(packId: String) =
            "https://simple.claro.com.ar/inicio/compra-pack?packId=$packId&sessionOrigin=mimoPdc"

        fun upgradeClaroHttps(url: String): String {
            return if (url.startsWith("http://", ignoreCase = true) &&
                url.contains("claro.com.ar", ignoreCase = true)
            ) {
                "https://" + url.substring(7)
            } else {
                url
            }
        }

        /**
         * Parses Argentine/US currency strings such as "$12.500,50", "$ 9.000", or "12500.5".
         */
        fun parseCurrencyAmount(raw: String): Double? {
            val cleaned = raw.replace(Regex("""[^\d.,]"""), "").trim()
            if (cleaned.isEmpty()) return null
            val normalized = when {
                cleaned.contains(",") && cleaned.contains(".") -> {
                    if (cleaned.lastIndexOf(",") > cleaned.lastIndexOf(".")) {
                        cleaned.replace(".", "").replace(",", ".")
                    } else {
                        cleaned.replace(",", "")
                    }
                }
                cleaned.contains(",") -> {
                    val afterComma = cleaned.substringAfterLast(",")
                    if (afterComma.length == 2) cleaned.replace(",", ".") else cleaned.replace(",", "")
                }
                else -> {
                    val parts = cleaned.split(".")
                    if (parts.size > 2 || (parts.size == 2 && parts[1].length == 3)) {
                        cleaned.replace(".", "")
                    } else {
                        cleaned
                    }
                }
            }
            return normalized.toDoubleOrNull()
        }
    }
}
