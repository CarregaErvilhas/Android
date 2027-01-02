package com.ocarroeletrico.core.pricing

import com.ocarroeletrico.core.voltaria.CurvePoint
import com.ocarroeletrico.core.voltaria.VehicleModel
import com.ocarroeletrico.core.voltaria.VehicleVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GarageTest {
    private val version = VehicleVersion(
        id = "rwd-2026", name = "Model 3 Tração traseira", yearFrom = 2026, yearTo = null, market = "PT",
        usableKwh = 58.0, grossKwh = 60.0, statedKwh = null, nominalVolts = 400,
        acKw = 11.0, dcKw = 175.0, dc10to80Minutes = 27.0, wltpKm = 572, seats = 5,
        connectors = listOf("T1", "T2", "CCS"), curve = listOf(CurvePoint(0.0, 170.0), CurvePoint(50.0, 100.0)),
    )
    private val model = VehicleModel("Tesla", "Model 3", "M1", listOf(version))

    @Test
    fun catalogueVehicleIsPreFilledAndEditable() {
        val vehicle = Garage.fromCatalogue(model, version, nickname = "Carro da Ana")!!
        assertEquals("cat:Tesla:Model 3:rwd-2026", vehicle.id)
        assertEquals(58.0, vehicle.batteryKwh, 0.0)
        assertEquals(400, vehicle.volts)
        assertEquals(11.0, vehicle.acKw!!, 0.0)
        assertEquals(175.0, vehicle.dcKw!!, 0.0)
        assertEquals(listOf("T2", "CCS"), vehicle.connectors)
        assertFalse(vehicle.custom)
        assertEquals("Carro da Ana", vehicle.displayName("Car"))

        // Every field can be changed, and a custom vehicle needs no catalogue at all.
        val edited = vehicle.copy(batteryKwh = 55.0, startPct = 10, targetPct = 90)
        assertEquals(55.0, edited.quoteCar().batteryKwh, 0.0)
        assertEquals(90, edited.quoteCar().targetPct)
        val custom = Vehicle(id = "custom-1", nickname = null, batteryKwh = 40.0, acKw = 7.4, connectors = listOf("T2", "T1"))
        assertTrue(custom.custom)
        assertEquals("Car", custom.displayName("Car"))
        assertEquals("Carro", custom.displayName("Carro"))
        assertEquals(listOf("T2"), custom.quoteCar().connectors)
    }

    @Test
    fun addingDuplicateCatalogueVehicleSelectsExistingEntry() {
        val garage = Garage()
        val first = garage.add(Garage.fromCatalogue(model, version, nickname = "Carro da Ana")!!)
        garage.add(Vehicle(id = "custom-1", batteryKwh = 40.0))
        garage.select("custom-1")
        assertEquals("custom-1", garage.selectedId)

        // Adding the same catalogue version again selects and returns the existing entry without throwing.
        val duplicate = garage.add(Garage.fromCatalogue(model, version)!!)
        assertEquals(2, garage.size)
        assertEquals(first, duplicate)
        assertEquals("Carro da Ana", duplicate.nickname)
        assertEquals(first.id, garage.selectedId)
    }

    @Test
    fun aVersionWithoutBatteryIsNotOffered() {
        val empty = version.copy(usableKwh = null, grossKwh = null, statedKwh = null)
        assertNull(Garage.fromCatalogue(model, empty))
        val stated = version.copy(usableKwh = null, grossKwh = null, statedKwh = 52.0)
        assertEquals(52.0, Garage.fromCatalogue(model, stated)!!.batteryKwh, 0.0)
    }

    @Test
    fun swipeNextAndPreviousWrapAround() {
        val garage = Garage()
        val a = garage.add(Vehicle(id = "a", batteryKwh = 40.0))
        val b = garage.add(Vehicle(id = "b", batteryKwh = 50.0))
        val c = garage.add(Vehicle(id = "c", batteryKwh = 60.0))
        assertEquals("a", garage.selectedId)
        assertEquals("b", garage.next()?.id)
        assertEquals("c", garage.next()?.id)
        assertEquals("a", garage.next()?.id)
        assertEquals("c", garage.previous()?.id)
        assertEquals("b", garage.previous()?.id)
        assertTrue(garage.select("c"))
        assertFalse(garage.select("nope"))
        assertEquals("c", garage.selectedId)
        assertEquals(a, garage.all.first())
        assertEquals(b, garage.all[1])
    }

    @Test
    fun removingTheSelectedVehicleSelectsAnother() {
        val garage = Garage(listOf(Vehicle(id = "a", batteryKwh = 40.0), Vehicle(id = "b", batteryKwh = 50.0)))
        assertTrue(garage.remove("a"))
        assertEquals("b", garage.selectedId)
        assertTrue(garage.remove("b"))
        assertNull(garage.selectedId)
        assertNull(garage.next())
        assertNull(garage.previous())
    }

    @Test
    fun jsonRoundTripKeepsNicknamesAndCustomVehicles() {
        val garage = Garage()
        garage.add(Garage.fromCatalogue(model, version, nickname = "Carro da Ana")!!)
        garage.add(Vehicle(id = "custom-1", nickname = "Van", batteryKwh = 75.0, volts = 800, startPct = 15, targetPct = 85, acKw = 22.0, dcKw = 120.0, dc10to80Minutes = 35.0, connectors = listOf("CCS"), curve = listOf(CurvePoint(10.0, 120.0), CurvePoint(80.0, 60.0))))
        val restored = Garage.fromJson(garage.toJson())
        assertEquals(2, restored.size)
        assertEquals("Carro da Ana", restored.all[0].nickname)
        assertNotNull(restored.all[0].catalogue)
        val van = restored.all[1]
        assertEquals("Van", van.nickname)
        assertTrue(van.custom)
        assertEquals(800, van.volts)
        assertEquals(15, van.startPct)
        assertEquals(2, van.curve.size)
        assertEquals(listOf("CCS"), van.connectors)
    }

    @Test
    fun quoteRequestNeverCarriesANickname() {
        val vehicle = Garage.fromCatalogue(model, version, nickname = "Carro da Ana")!!
        val request = QuoteRequest(siteIds = listOf("GLP-LRA-00156"), car = vehicle.quoteCar(), tariffIds = listOf("edp-mt-x"))
        val json = request.toJson().toString()
        assertFalse(json.contains("Carro da Ana"))
        assertFalse(json.contains("nickname"))
        assertFalse(json.contains("\"lat\"") || json.contains("\"lon\""))
        assertTrue(json.contains("\"batteryKwh\":58.0"))
        assertTrue(json.contains("\"targetPct\":80"))
    }
}
