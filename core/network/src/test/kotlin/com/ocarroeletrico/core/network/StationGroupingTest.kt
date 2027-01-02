package com.ocarroeletrico.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StationGroupingTest {
    private fun site(
        id: String,
        operator: String? = "Powerdot, S.A",
        address: String? = "Rua dos Campeões Europeus",
        city: String? = "Porto",
        lat: Double = 41.16100,
        lon: Double = -8.58300,
        dc: Boolean = false,
        kw: Double? = 22.0,
    ) = ChargerSite(
        id = id,
        code = id,
        lat = lat,
        lon = lon,
        region = "Norte",
        city = city,
        address = address,
        operator = operator,
        operatorId = "HRZ",
        website = null,
        payment = emptyList(),
        points = listOf(ChargerPoint("1", kw, if (dc) "CCS" else "T2", dc, null, null, null)),
    )

    @Test
    fun groupsThreeOrMoreIdenticalColocatedStationsAndKeepsTwoSeparate() {
        val sites = listOf(
            site("HRZ-PRT-00350", lat = 41.16100, lon = -8.58300, dc = false, kw = 22.0),
            site("HRZ-PRT-00355", lat = 41.16101, lon = -8.58301, dc = true, kw = 200.0),
            site("HRZ-PRT-00351", lat = 41.16102, lon = -8.58302, dc = false, kw = 22.0),
            site("HRZ-PRT-00356", lat = 41.16103, lon = -8.58303, dc = true, kw = 200.0),
            site("HRZ-PRT-00352", lat = 41.16104, lon = -8.58304, dc = false, kw = 22.0),
            site("HRZ-PRT-00354", lat = 41.16105, lon = -8.58305, dc = false, kw = 22.0),
        )

        val items = groupColocatedStations(sites)

        // 1 group of 4 AC 22 kW stations (placed at index 0, its lead member's slot) + 2 individual DC 200 kW cards.
        assertEquals(3, items.size)
        val group = items[0] as StationListItem.Group
        assertEquals("Powerdot, S.A", group.operator)
        assertEquals(false, group.dc)
        assertEquals(22, group.maxKw)
        assertEquals(listOf("HRZ-PRT-00350", "HRZ-PRT-00351", "HRZ-PRT-00352", "HRZ-PRT-00354"), group.sites.map { it.id })

        assertEquals("HRZ-PRT-00355", (items[1] as StationListItem.Single).site.id)
        assertEquals("HRZ-PRT-00356", (items[2] as StationListItem.Single).site.id)
    }

    @Test
    fun fallsBackToProximityWhenAddressIsBlank() {
        val sites = listOf(
            site("S1", address = null, lat = 38.72000, lon = -9.14000),
            site("S2", address = "  ", lat = 38.72040, lon = -9.14020),
            site("S3", address = null, lat = 38.72050, lon = -9.14030),
            // > 120 m away: stays separate.
            site("S4", address = null, lat = 38.72500, lon = -9.14000),
        )

        val items = groupColocatedStations(sites)
        assertEquals(2, items.size)
        assertEquals(3, (items[0] as StationListItem.Group).sites.size)
        assertEquals("S4", (items[1] as StationListItem.Single).site.id)
    }

    @Test
    fun doesNotGroupDifferentOperatorsOrDistantHubsOnSameLongStreet() {
        val sites = listOf(
            site("A1", operator = "Powerdot", address = "Avenida da Boavista", lat = 41.1580, lon = -8.6290),
            site("A2", operator = "EDP", address = "Avenida da Boavista", lat = 41.1580, lon = -8.6290),
            site("A3", operator = "Powerdot", address = "Avenida da Boavista", lat = 41.1581, lon = -8.6291),
            // Same street name and operator, but > 2 km away: must NOT merge into the first hub.
            site("A4", operator = "Powerdot", address = "Avenida da Boavista", lat = 41.1680, lon = -8.6600),
        )

        val items = groupColocatedStations(sites)
        assertEquals(4, items.size)
        assertTrue(items.all { it is StationListItem.Single })
    }

    @Test
    fun preservesExactOrderForUngroupedPairs() {
        val sites = listOf(
            site("FIRST", operator = "OpA", lat = 38.7200, lon = -9.1400),
            site("MIDDLE", operator = "OpB", lat = 38.7300, lon = -9.1500),
            site("SECOND", operator = "OpA", lat = 38.7201, lon = -9.1401),
        )

        val items = groupColocatedStations(sites)
        assertEquals(listOf("FIRST", "MIDDLE", "SECOND"), items.map { (it as StationListItem.Single).site.id })
    }

    @Test
    fun groupsMixedBlankAndPopulatedAddressesWithinProximity() {
        val sites = listOf(
            site("M1", address = null, lat = 38.72000, lon = -9.14000),
            site("M2", address = "Rua A", lat = 38.72030, lon = -9.14010),
            site("M3", address = "Rua B", lat = 38.72040, lon = -9.14020),
        )

        val items = groupColocatedStations(sites)
        assertEquals(1, items.size)
        assertEquals(3, (items[0] as StationListItem.Group).sites.size)
    }

    @Test
    fun handlesNationalScaleStationListQuickly() {
        // 9,000 sites across 3,000 distinct locations (3 per hub) for the same operator and power.
        val sites = ArrayList<ChargerSite>(9000)
        for (hub in 0 until 3000) {
            val lat = 37.0 + (hub / 60) * 0.05
            val lon = -9.2 + (hub % 60) * 0.05
            for (k in 0 until 3) {
                sites += site(
                    id = "NAT-$hub-$k",
                    address = "Rua $hub",
                    city = "Cidade ${hub % 50}",
                    lat = lat + k * 0.00005,
                    lon = lon + k * 0.00005,
                )
            }
        }
        val items = groupColocatedStations(sites)
        assertEquals(3000, items.size)
        assertTrue(items.all { it is StationListItem.Group && it.sites.size == 3 })
    }
}
