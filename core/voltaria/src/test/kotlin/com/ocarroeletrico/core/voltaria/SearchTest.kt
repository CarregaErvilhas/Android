package com.ocarroeletrico.core.voltaria

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SearchTest {
    private val bundle: VoltariaBundle by lazy {
        val file = listOf(
            File("../../apps/carro/src/main/assets/voltaria-bundle-v1.json.gz"),
            File("apps/carro/src/main/assets/voltaria-bundle-v1.json.gz"),
            File("../apps/carro/src/main/assets/voltaria-bundle-v1.json.gz"),
        ).first { it.isFile }
        VoltariaBundleReader.read(file)
    }

    @Test
    fun normalizeStripsAccentsAndCase() {
        assertEquals("eletrico", VoltariaSearch.normalize("Elétrico"))
        assertEquals("paineis solares", VoltariaSearch.normalize("  Painéis   SOLARES "))
        assertEquals("instalacao electrica", VoltariaSearch.normalize("Instalação Eléctrica"))
        assertEquals("acao", VoltariaSearch.normalize("ação"))
    }

    @Test
    fun searchIgnoresAccentsInQueryAndContent() {
        val hits = VoltariaSearch.search(bundle.skills, "eletrico")
        assertTrue(hits.isNotEmpty())
        val withoutAccent = VoltariaSearch.search(bundle.skills, "paineis solares")
        assertTrue(withoutAccent.any { it.skill.slug == "paineis-solares" })
        val accented = VoltariaSearch.search(bundle.skills, "painéis solares")
        assertEquals(withoutAccent.map { it.skill.slug }, accented.map { it.skill.slug })
    }

    @Test
    fun everyTokenMustMatchAndTitleWins() {
        val hits = VoltariaSearch.search(bundle.skills, "carregar em casa")
        assertTrue(hits.isNotEmpty())
        assertEquals("carregar-em-casa", hits.first().skill.slug)
        assertTrue(VoltariaSearch.search(bundle.skills, "palavraquenaoexiste").isEmpty())
        assertTrue(VoltariaSearch.search(bundle.skills, "   ").isEmpty())
    }

    @Test
    fun searchCanBeLimitedToAGroup() {
        val pro = VoltariaSearch.search(bundle, "tarifas", group = "pro")
        assertTrue(pro.isNotEmpty())
        assertTrue(pro.all { it.skill.group == "pro" })
        assertFalse(VoltariaSearch.search(bundle, "bateria", group = "pro").any { it.skill.slug == "baterias" })
    }

    @Test
    fun vehicleSearchFindsModelsByBrandOrName() {
        val catalogue = bundle.vehicles!!
        val zoe = VoltariaSearch.searchVehicles(catalogue, "zoe")
        assertTrue(zoe.any { it.brand == "Renault" && it.model == "Zoe" })
        val tesla = VoltariaSearch.searchVehicles(catalogue, "tesla model 3")
        assertTrue(tesla.any { it.brand == "Tesla" && it.model == "Model 3" })
        assertTrue(VoltariaSearch.searchVehicles(catalogue, "  ").isEmpty())
    }
}
