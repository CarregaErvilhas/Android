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
        // Renault Zoe versions carry both a usable battery and a DC power in Voltaria.
        val zoe = catalogue.modelsOf("Renault").first { it.model == "Zoe" }
        val version = zoe.versions.first { it.batteryKwh != null && it.dcKw != null }
        assertTrue(version.batteryKwh!! > 20)
        assertTrue(version.dcKw!! > 20)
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
        VoltariaBundleReader.parseJson("{\"schema\":2,\"app\":\"carro\",\"skills\":[],\"groups\":[],\"incentives\":{\"entries\":[]}}")
    }

    @Test
    fun incompleteBundleIsRefused() {
        try {
            VoltariaBundleReader.parseJson("{\"schema\":1}")
            throw AssertionError("accepted a bundle with no app, skills, groups or incentives")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        try {
            VoltariaBundleReader.parseJson("{\"schema\":1,\"app\":\"carro\",\"groups\":[],\"skills\":[],\"incentives\":{\"entries\":[]}}")
            throw AssertionError("accepted a bundle with no skills")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun bundleForAnotherAppIsRefused() {
        val carro = asset("carro")
        try {
            VoltariaBundleReader.read(carro, expectedApp = "renovaveis")
            throw AssertionError("accepted the carro bundle for renovaveis")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        assertEquals("carro", VoltariaBundleReader.read(carro, expectedApp = "carro").app)
    }

    @Test
    fun incentivesKnowTheirTextAndState() {
        val bundle = VoltariaBundleReader.read(asset("carro"))
        val entry = bundle.incentives.first { it.text("pt").isNotEmpty() && it.text("en").isNotEmpty() }
        assertTrue(entry.text("pt") != entry.text("en"))
        val dated = bundle.incentives.first { it.state("2999-01-01") == "fechado" }
        assertEquals("fechado", dated.state("2999-01-01"))
        val current = bundle.incentives.first { it.state("2026-01-01") == "aberto" }
        assertEquals("aberto", current.state("2026-01-01"))
        val announced = bundle.incentives.firstOrNull { it.status == "anunciado" }
        if (announced != null) assertEquals("anunciado", announced.state("2026-01-01"))
    }

    @Test
    fun storeLoadsBothGzippedAndAaptDecompressedJsonSeeds() {
        val gzBytes = asset("carro").readBytes()
        val jsonBytes = java.util.zip.GZIPInputStream(gzBytes.inputStream()).use { it.readBytes() }
        val tmpDir1 = kotlin.io.path.createTempDirectory("voltaria-gz").toFile()
        val tmpDir2 = kotlin.io.path.createTempDirectory("voltaria-json").toFile()
        try {
            val fromGz = VoltariaStore(tmpDir1, gzBytes, expectedApp = "carro").load()
            val fromPlainJson = VoltariaStore(tmpDir2, jsonBytes, expectedApp = "carro").load()
            assertEquals(fromGz.skills.size, fromPlainJson.skills.size)
            assertTrue(fromPlainJson.skills.isNotEmpty())
            assertTrue((fromPlainJson.vehicles?.models?.size ?: 0) > 0)
        } finally {
            tmpDir1.deleteRecursively()
            tmpDir2.deleteRecursively()
        }
    }
}
