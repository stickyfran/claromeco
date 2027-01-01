package com.miclaro.manager

import com.miclaro.manager.data.ClaroApiClient
import com.miclaro.manager.data.ClaroRules
import com.miclaro.manager.data.PublicCatalogSnapshot
import com.miclaro.manager.ui.AlarmHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ClaroParsingTest {

    @Test
    fun parseRulesConfig_readsVersionsCodesAndAppPatterns() {
        val raw = """
            {
              "schemaVersion": 2,
              "mimoVersions": { "marco": "3.1.0", "myconsumption": "7.7.0" },
              "packCodeNames": { "PACKS_TEST": "Pack Prueba" },
              "appIconPatterns": [
                { "name": "WhatsApp", "regex": "whatsapp|\\bwsp\\b" },
                { "name": "TikTok", "regex": "tik\\s*tok" },
                { "name": "Broken", "regex": "[unclosed" }
              ],
              "catalog": {
                "homeLinksSelector": "#home-links",
                "gprsAttr": "data-gprs-packs",
                "smsAttr": "data-sms-packs",
                "packCardIdPrefix": "pack",
                "epicKeywords": ["ÉPICO"],
                "roamingKeywords": ["Roaming"],
                "benefitAltRegex": "(exclusiv|whatsapp)"
              }
            }
        """.trimIndent()

        val rules = ClaroRules.fromJson(raw)
        assertEquals(2, rules.schemaVersion)
        assertEquals("3.1.0", rules.mimoVersion("marco"))
        assertEquals("7.7.0", rules.mimoVersion("myconsumption"))
        assertEquals("Pack Prueba", rules.resolvePackName("PACKS_TEST"))
        assertEquals("Unknown", rules.resolvePackName("Unknown"))
        assertEquals(2, rules.appIconPatterns.size) // invalid regex skipped safely
        val apps = rules.detectAppNames("icon-tiktok.svg WhatsApp gratis")
        assertTrue(apps.contains("WhatsApp"))
        assertTrue(apps.contains("TikTok"))
    }

    @Test
    fun parseCurrencyAmount_handlesArgentineAndUsFormats() {
        assertEquals(12500.50, ClaroApiClient.parseCurrencyAmount("$12.500,50")!!, 0.001)
        assertEquals(9000.0, ClaroApiClient.parseCurrencyAmount("$ 9.000")!!, 0.001)
        assertEquals(12500.5, ClaroApiClient.parseCurrencyAmount("12500.5")!!, 0.001)
        assertEquals(2000.0, ClaroApiClient.parseCurrencyAmount("$2000")!!, 0.001)
    }

    @Test
    fun parseExpirationDate_handlesMultipleFormats() {
        assertEquals(LocalDate.of(2027, 1, 15), AlarmHelper.parseExpirationDate("15/01/2027 23:59"))
        assertEquals(LocalDate.of(2027, 1, 15), AlarmHelper.parseExpirationDate("15/01/27"))
        assertEquals(LocalDate.of(2027, 1, 15), AlarmHelper.parseExpirationDate("2027-01-15"))
    }

    @Test
    fun parsePublicCatalogSnapshot_parsesPlansPacksAndTariffs() {
        val raw = """
            {
              "updatedAt": "2027-01-01T18:17:08Z",
              "planes": [
                {
                  "segment": "prepago",
                  "title": "Prepago EPICO",
                  "data": "5 GB",
                  "price": "$12000",
                  "benefits": ["WhatsApp"],
                  "apps": ["WhatsApp", "Spotify"],
                  "extraData": ["5 GB para Spotify y Redes"],
                  "isEpic": true,
                  "hasRoaming": true
                }
              ],
              "packs": [],
              "tariffs": [
                { "label": "SMS nacional", "value": "$154,8" }
              ]
            }
        """.trimIndent()

        val snap = PublicCatalogSnapshot.fromJson(raw)
        assertEquals(1, snap.planes.size)
        assertEquals("Prepago EPICO", snap.planes[0].title)
        assertTrue(snap.planes[0].isEpic)
        assertNotNull(snap.tariffs.firstOrNull())
        assertEquals("$154,8", snap.tariffs[0].value)
        assertTrue(snap.rechargePromos.any { it.hasBonusData && it.minAmount == 9000 })
    }

    @Test
    fun packValueRanker_placesEpicFirstAndEnrichesSilently() {
        val direct = listOf(
            com.miclaro.manager.data.AvailablePack(
                packId = "P1",
                description = "1 Giga x 3 días",
                priceText = "$2.490",
                priceAmount = 2490.0,
                canBuyWithCredit = true
            ),
            com.miclaro.manager.data.AvailablePack(
                packId = "EPIC10",
                description = "10 Gigas x 30 días",
                priceText = "$12.000",
                priceAmount = 12000.0,
                canBuyWithCredit = true,
                isEpic = true
            )
        )
        val publicPacks = listOf(
            com.miclaro.manager.data.PublicPlanItem(
                segment = "prepago",
                title = "10 Gigas • x 30 días",
                data = "10 Gigas",
                duration = "x 30 días",
                price = "$ 12.000",
                priceWithoutTax = "$ 9.918",
                discount = null,
                benefits = listOf("Spotify"),
                apps = listOf("WhatsApp", "Spotify", "Roaming"),
                extraData = listOf("5 GB exclusivos"),
                isEpic = true,
                hasRoaming = true
            ),
            com.miclaro.manager.data.PublicPlanItem(
                segment = "prepago",
                title = "10 Gigas • x 1 noche",
                data = "10 Gigas",
                duration = "x 1 noche",
                price = "$ 1.060",
                priceWithoutTax = null,
                discount = null,
                benefits = emptyList(),
                apps = listOf("WhatsApp"),
                extraData = emptyList(),
                isEpic = false,
                hasRoaming = false
            )
        )

        val ranked = com.miclaro.manager.data.PackValueRanker.mergeAndRank(
            directPacks = direct,
            publicPacks = publicPacks,
            linePlanName = "Prepago"
        )
        assertEquals(3, ranked.size)
        assertEquals("EPIC10", ranked[0].directPack?.packId)
        assertTrue(ranked[0].hasRoaming)
        assertTrue(ranked[0].apps.contains("Spotify"))
        assertEquals(1200.0, ranked[0].pricePerGb!!, 0.01)
    }

    @Test
    fun upgradeClaroHttps_upgradesHttpClaroUrlsOnly() {
        assertEquals(
            "https://simple.claro.com.ar/inicio/login/external-auth?x=1",
            ClaroApiClient.upgradeClaroHttps("http://simple.claro.com.ar/inicio/login/external-auth?x=1")
        )
        assertEquals(
            "https://simple.claro.com.ar/inicio/",
            ClaroApiClient.upgradeClaroHttps("https://simple.claro.com.ar/inicio/")
        )
        assertEquals(
            "http://example.com/test",
            ClaroApiClient.upgradeClaroHttps("http://example.com/test")
        )
    }
}
