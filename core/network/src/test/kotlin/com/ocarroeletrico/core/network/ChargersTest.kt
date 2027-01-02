package com.ocarroeletrico.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargersTest {
    private val fixture = """
        {"schema":1,"generatedAt":"2026-12-31T10:00:00+00:00","sites":[
          {"id":"GLP-MOBI-LSB-00105","code":"MOBI-LSB-00105","lat":38.757183,"lon":-9.175313,"region":"CONT","city":"Lisboa",
           "address":"Rua Tomás da Fonseca","operator":"Galp Power OPC","operatorId":"GLPP","website":null,"payment":["apps","rfid"],
           "points":[{"id":"MOBI-LSB-00105-01","kw":3.7,"connector":"T2","dc":false,"phases":1,"level":"MT","regime":"mobie"}]},
          {"id":"EZC-AMD-00051","code":"EZC-AMD-00051","lat":38.720000,"lon":-9.140000,"region":"CONT","city":"Lisboa","operator":"EZCharge",
           "payment":[],"points":[{"id":"1","kw":22,"connector":"T2","dc":false},{"id":"2","kw":50,"connector":"CCS","dc":true}]},
          {"id":"FAR-001","lat":41.1579,"lon":-8.6291,"city":"Porto","points":[]},
          {"id":"BROKEN","lat":200,"lon":-8}
        ]}
    """.trimIndent()

    @Test
    fun parsesSchemaAndSites() {
        val set = Chargers.parse(fixture)
        assertEquals(1, set.schema)
        assertEquals("2026-12-31T10:00:00+00:00", set.generatedAt)
        assertEquals(3, set.sites.size)
        val lsb = set.site("GLP-MOBI-LSB-00105")!!
        assertEquals("Galp Power OPC", lsb.operator)
        assertEquals(listOf("apps", "rfid"), lsb.payment)
        assertEquals(1, lsb.points.size)
        assertFalse(lsb.points[0].dc)
        val ezc = set.siteByCode("EZC-AMD-00051")!!
        assertTrue(ezc.points[1].dc)
        assertEquals("CCS", ezc.points[1].connector)
        assertNull(set.site("BROKEN"))
    }

    @Test(expected = UnsupportedChargersSchemaException::class)
    fun refusesUnknownSchema() {
        Chargers.parse("""{"schema":3,"sites":[]}""")
    }

    @Test
    fun acceptsSchema2WithoutHubs() {
        val set = Chargers.parse("""{"schema":2,"generatedAt":"x","sites":[]}""")
        assertEquals(2, set.schema)
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesMissingSchema() {
        Chargers.parse("""{"sites":[]}""")
    }

    @Test
    fun nearSortsByDistanceLocally() {
        val set = Chargers.parse(fixture)
        val near = set.near(38.7369, -9.1427, 5_000.0)
        assertEquals(listOf("EZC-AMD-00051", "GLP-MOBI-LSB-00105"), near.map { it.first.id })
        assertTrue(near[0].second < near[1].second)
        assertTrue(set.near(38.7369, -9.1427, 500.0).isEmpty())
    }
}
