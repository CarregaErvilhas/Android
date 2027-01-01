package com.ocarroeletrico.core.voltaria

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BundleTest {
    private fun asset(app: String): File {
        val candidates = listOf(
            File("../../apps/$app/src/main/assets/voltaria-bundle-v1.json.gz"),
            File("apps/$app/src/main/assets/voltaria-bundle-v1.json.gz"),
            File("../apps/$app/src/main/assets/voltaria-bundle-v1.json.gz"),
        )
        return candidates.firstOrNull { it.isFile } ?: error("missing bundle for $app (looked in ${candidates.map { it.absolutePath }})")
    }

    @Test
    fun carroSeedHasTheSeventeenGuidesAndVehicleCatalogue() {
        val bundle = VoltariaBundleReader.read(asset("carro"))
        assertEquals(BUNDLE_SCHEMA, bundle.schema)
        assertEquals("carro", bundle.app)
        assertEquals(17, bundle.skills.size)
        val slugs = bundle.skills.map { it.slug }.toSet()
        assertTrue("carregar-em-casa" in slugs)
        assertTrue("catalogo-ev" in slugs)
        assertTrue("paineis-solares" in slugs)
        assertTrue("instalar-paineis" in slugs)
        assertTrue("bateria-em-casa" in slugs)
        assertTrue("tarifas-de-eletricidade" in slugs)
        assertFalse("regime-2010" in slugs)
        assertFalse("mini-hidrica" in slugs)
        // The 4 technical guides live in the "pro" group and are hidden in Modo Simples.
        val pro = bundle.skillsIn("pro")
        assertEquals(setOf("afir", "afir-nap", "tarifas-de-acesso", "tecnologia-de-carregamento"), pro.map { it.slug }.toSet())
        assertTrue(pro.all { it.technical })
        assertEquals(4, bundle.skillsIn("ponte").size)
        assertTrue(bundle.skills.all { it.title.isNotBlank() && it.description.isNotBlank() && it.body.isNotBlank() && it.sha256.length == 64 })
        assertTrue(bundle.incentives.isNotEmpty())
        val catalogue = bundle.vehicles
        assertNotNull(catalogue)
        assertTrue(catalogue!!.models.size >= 300)
        assertTrue(catalogue.brands().contains("Tesla"))
        val model3 = catalogue.modelsOf("Tesla").first { it.model == "Model 3" }
        val version = model3.versions.first { it.batteryKwh != null && it.dcKw != null }
        assertTrue(version.batteryKwh!! > 20)
        assertTrue(version.dcKw!! > 50)
        assertTrue(catalogue.fields.containsKey("groups"))
    }

    @Test
    fun renovaveisSeedHasTheFullEnergySelectionAndNoVehicles() {
        val bundle = VoltariaBundleReader.read(asset("renovaveis"))
        assertEquals("renovaveis", bundle.app)
        assertEquals(25, bundle.skills.size)
        val slugs = bundle.skills.map { it.slug }.toSet()
        for (expected in listOf("paineis-solares", "bombas-de-calor", "tarifas-de-gas", "autoconsumo-coletivo", "geotermia", "centrais-solares", "metas-de-renovaveis")) {
            assertTrue(expected, expected in slugs)
        }
        assertFalse("carregar-em-casa" in slugs)
        assertNull(bundle.vehicles)
        assertTrue(bundle.incentives.isNotEmpty())
    }

    @Test(expected = UnsupportedSchemaException::class)
    fun unknownSchemaIsRefused() {
        VoltariaBundleReader.parseJson("{\"schema\":2,\"skills\":[]}")
    }

    @Test
    fun incentivesKnowTheirTextAndState() {
        val bundle = VoltariaBundleReader.read(asset("carro"))
        val entry = bundle.incentives.first { it.text("pt").isNotEmpty() && it.text("en").isNotEmpty() }
        assertTrue(entry.text("pt") != entry.text("en"))
        val dated = bundle.incentives.first { !it.validTo.isNullOrEmpty() }
        assertEquals("fechado", dated.state("2999-01-01"))
        val current = bundle.incentives.first { it.validFrom.isNullOrEmpty() || it.validFrom!! <= "2026-01-01" }
        assertEquals("aberto", current.state("2026-01-01"))
    }
}
