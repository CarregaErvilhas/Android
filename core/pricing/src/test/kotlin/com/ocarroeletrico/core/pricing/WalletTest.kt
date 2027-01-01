package com.ocarroeletrico.core.pricing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletTest {
    @Test
    fun walletKeepsCardsAndSendsOnlyMarkedCemeTariffs() {
        val wallet = Wallet()
        wallet.add(WalletCard("edp", "Cartão EDP", CardKind.Ceme, "edp-mt-x"))
        wallet.add(WalletCard("galp", "Galp Electric", CardKind.Ceme, "galp-mt-y", mine = false))
        wallet.add(WalletCard("mobi", "Multibanco no posto", CardKind.Adhoc))
        wallet.add(WalletCard("tesla", "Tesla Supercharger", CardKind.Direct))
        assertEquals(listOf("edp-mt-x"), wallet.myTariffIds())
        assertTrue(wallet.setMine("galp", true))
        assertEquals(listOf("edp-mt-x", "galp-mt-y"), wallet.myTariffIds())
        assertTrue(wallet.rename("edp", "EDP Mobilidade"))
        assertTrue(wallet.remove("mobi"))
        assertEquals(3, wallet.size)

        val restored = Wallet.fromJson(wallet.toJson())
        assertEquals(wallet.all, restored.all)
        assertEquals(wallet.myTariffIds(), restored.myTariffIds())
    }

    @Test
    fun walletSplitsYoursFromOtherOptionsAndFlagsSaving() {
        val options = listOf(
            option("edp-mt-x", "ceme", 5.20, yours = true),
            option("galp-mt-y", "ceme", 4.10, yours = false, notYours = true),
            option("adhoc", "adhoc", 6.00, yours = false),
        )
        val split = splitOptions(options, listOf("edp-mt-x"))
        assertEquals(listOf("edp-mt-x"), split.yours.map { it.tariffId })
        assertEquals(listOf("galp-mt-y", "adhoc"), split.others.map { it.tariffId })
        assertEquals("galp-mt-y", split.savingOutside?.tariffId)
        assertEquals(1.10, split.savingEur, 0.0001)

        // When the wallet already has the cheapest, there is no saving to flag.
        val cheapMine = listOf(option("edp-mt-x", "ceme", 3.00, yours = true), option("galp-mt-y", "ceme", 4.10, yours = false))
        val noSaving = splitOptions(cheapMine, listOf("edp-mt-x"))
        assertNull(noSaving.savingOutside)
        assertEquals(0.0, noSaving.savingEur, 0.0)
    }

    @Test
    fun withoutServerTagsWalletTariffIdsDecide() {
        val options = listOf(option("edp-mt-x", "ceme", 5.0, yours = null), option("galp-mt-y", "ceme", 4.0, yours = null))
        val split = splitOptions(options, listOf("edp-mt-x"))
        assertEquals(listOf("edp-mt-x"), split.yours.map { it.tariffId })
        assertEquals(listOf("galp-mt-y"), split.others.map { it.tariffId })
    }

    @Test
    fun walletCapsTariffIdsAt20() {
        val wallet = Wallet((1..30).map { WalletCard("c$it", "Cartão $it", CardKind.Ceme, "tariff-$it") })
        assertEquals(20, wallet.myTariffIds().size)
        assertFalse(wallet.myTariffIds().contains("tariff-21"))
    }

    private fun option(tariffId: String, kind: String, total: Double, yours: Boolean? = null, notYours: Boolean? = null): QuoteOption {
        val fields = mutableListOf<String>()
        fields += "\"tariffId\":\"$tariffId\""
        fields += "\"kind\":\"$kind\""
        fields += "\"total\":$total"
        if (yours != null) fields += "\"yours\":$yours"
        if (notYours != null) fields += "\"notYours\":$notYours"
        return QuoteOption(kotlinx.serialization.json.Json.parseToJsonElement("{" + fields.joinToString(",") + "}") as kotlinx.serialization.json.JsonObject)
    }
}
