package com.ocarroeletrico.core.pricing

import com.ocarroeletrico.core.voltaria.CurvePoint
import com.ocarroeletrico.core.voltaria.VehicleCatalogue
import com.ocarroeletrico.core.voltaria.VehicleModel
import com.ocarroeletrico.core.voltaria.VehicleVersion
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * What `POST /api/v1/quote` receives as `car`: only electrical parameters. There is no id and no
 * nickname here, by construction, so a vehicle's nickname can never be sent to the server.
 */
data class QuoteCar(
    val batteryKwh: Double,
    val volts: Int? = null,
    val startPct: Int = 20,
    val targetPct: Int = 80,
    val acKw: Double? = null,
    val dcKw: Double? = null,
    val dc10to80Minutes: Double? = null,
    val curve: List<CurvePoint> = emptyList(),
    val connectors: List<String> = emptyList(),
) {
    init {
        require(batteryKwh > 0.0 && batteryKwh <= 250.0) { "batteryKwh must be 1..250" }
        require(startPct in 0..100 && targetPct in 1..100 && targetPct > startPct) { "targetPct must be greater than startPct" }
        require(volts == null || volts in 200..1000) { "volts must be 200..1000" }
        require(acKw == null || acKw in 1.0..43.0) { "acKw must be 1..43" }
        require(dcKw == null || dcKw in 1.0..500.0) { "dcKw must be 1..500" }
        require(dc10to80Minutes == null || dc10to80Minutes > 0.0 && dc10to80Minutes <= 300.0) { "dc10to80Minutes out of range" }
    }

    companion object {
        /** Reference EV used for quoting before the driver adds a car to the garage. */
        val DEFAULT = QuoteCar(
            batteryKwh = 60.0,
            volts = 400,
            startPct = 20,
            targetPct = 80,
            acKw = 11.0,
            dcKw = 100.0,
        )
    }
}

/** Where a vehicle came from in the Voltaria catalogue; null for a 100% custom vehicle. */
data class CatalogueRef(val brand: String, val model: String, val versionId: String)

/**
 * A vehicle in the person's garage. [nickname] ("Carro da Ana") stays on the phone, encrypted,
 * and is never part of [quoteCar].
 */
data class Vehicle(
    val id: String,
    val nickname: String? = null,
    val batteryKwh: Double,
    val volts: Int? = null,
    val startPct: Int = 20,
    val targetPct: Int = 80,
    val acKw: Double? = null,
    val dcKw: Double? = null,
    val dc10to80Minutes: Double? = null,
    val curve: List<CurvePoint> = emptyList(),
    val connectors: List<String> = emptyList(),
    val catalogue: CatalogueRef? = null,
) {
    val custom: Boolean get() = catalogue == null
    fun displayName(fallback: String): String = nickname?.takeIf { it.isNotBlank() } ?: catalogue?.let { "${it.brand} ${it.model}" } ?: fallback

    /**
     * The only shape that leaves the phone. Values are clamped to what the API accepts, so a
     * catalogue oddity or an old stored entry can never make [QuoteCar]'s checks throw in the UI.
     */
    fun quoteCar(): QuoteCar {
        val start = startPct.coerceIn(0, 99)
        val target = targetPct.coerceIn(start + 1, 100)
        val battery = batteryKwh.takeIf { it.isFinite() && it > 0.0 }?.coerceAtMost(250.0) ?: 1.0
        return QuoteCar(
            batteryKwh = battery,
            volts = volts?.takeIf { it in 200..1000 },
            startPct = start,
            targetPct = target,
            acKw = acKw?.takeIf { it.isFinite() && it in 1.0..43.0 },
            dcKw = dcKw?.takeIf { it.isFinite() && it in 1.0..500.0 },
            dc10to80Minutes = dc10to80Minutes?.takeIf { it.isFinite() && it > 0.0 && it <= 300.0 },
            curve = curve.filter { it.soc in 0.0..100.0 && it.kw > 0.0 && it.kw <= 500.0 }.sortedBy { it.soc },
            connectors = connectors.filter { it in VehicleVersion.QUOTE_CONNECTORS }.distinct(),
        )
    }
}

/**
 * The garage: several vehicles, each pre-filled from the Voltaria catalogue or 100% custom,
 * with every field editable. One is selected; the top bar chip swipes to [next] / [previous].
 * Saved only through the encrypted store (ui-kit's KeystoreVault), never in plain preferences.
 */
class Garage(vehicles: List<Vehicle> = emptyList(), selectedId: String? = null) {
    private val list = vehicles.toMutableList()
    private var selected: String? = selectedId?.takeIf { id -> list.any { it.id == id } } ?: list.firstOrNull()?.id

    val all: List<Vehicle> get() = list.toList()
    val size: Int get() = list.size
    val selectedVehicle: Vehicle? get() = list.firstOrNull { it.id == selected } ?: list.firstOrNull()
    val selectedId: String? get() = selectedVehicle?.id

    /**
     * Adds [vehicle] to the garage. If a vehicle with the same id (for instance, the same
     * catalogue version) is already present, selects and returns the existing entry instead of
     * throwing or duplicating it.
     */
    fun add(vehicle: Vehicle): Vehicle {
        require(vehicle.id.isNotBlank()) { "vehicle id" }
        list.firstOrNull { it.id == vehicle.id }?.let { existing ->
            selected = existing.id
            return existing
        }
        require(list.size < MAX_VEHICLES) { "a garage holds at most $MAX_VEHICLES vehicles" }
        list += vehicle
        if (selected == null) selected = vehicle.id
        return vehicle
    }

    fun update(vehicle: Vehicle) {
        val i = list.indexOfFirst { it.id == vehicle.id }
        require(i >= 0) { "unknown vehicle ${vehicle.id}" }
        list[i] = vehicle
    }

    fun remove(id: String): Boolean {
        val removed = list.removeAll { it.id == id }
        if (removed && selected == id) selected = list.firstOrNull()?.id
        return removed
    }

    fun select(id: String): Boolean {
        if (list.none { it.id == id }) return false
        selected = id
        return true
    }

    /** The next vehicle, wrapping around. Null only when the garage is empty. */
    fun next(fromId: String? = selectedId): Vehicle? = step(fromId, +1)

    /** The previous vehicle, wrapping around. */
    fun previous(fromId: String? = selectedId): Vehicle? = step(fromId, -1)

    private fun step(fromId: String?, delta: Int): Vehicle? {
        if (list.isEmpty()) return null
        val at = list.indexOfFirst { it.id == fromId }
        val target = if (at < 0) 0 else Math.floorMod(at + delta, list.size)
        val vehicle = list[target]
        selected = vehicle.id
        return vehicle
    }

    fun toJson(): String = buildJsonObject {
        put("schema", 1)
        put("selected", selected)
        put("vehicles", buildJsonArray { for (v in list) add(encodeVehicle(v)) })
    }.toString()

    companion object {
        const val MAX_VEHICLES = 20

        fun fromJson(json: String): Garage {
            val root = Json.parseToJsonElement(json) as? JsonObject ?: return Garage()
            val vehicles = (root["vehicles"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::decodeVehicle) }.orEmpty()
            return Garage(vehicles, (root["selected"] as? JsonPrimitive)?.contentOrNull)
        }

        /** Stable id for a catalogue version: the same car selected twice is the same garage entry. */
        fun catalogueId(ref: CatalogueRef): String = "cat:${ref.brand}:${ref.model}:${ref.versionId}"

        /** Builds a garage vehicle from a Voltaria model version. Null when the version has no battery capacity. */
        fun fromCatalogue(model: VehicleModel, version: VehicleVersion, nickname: String? = null): Vehicle? {
            val battery = version.batteryKwh ?: return null
            if (battery <= 0.0 || battery > 250.0) return null
            val ref = CatalogueRef(model.brand, model.model, version.id)
            return Vehicle(
                id = catalogueId(ref),
                nickname = nickname,
                batteryKwh = battery,
                volts = version.nominalVolts?.takeIf { it in 200..1000 },
                acKw = version.acKw?.takeIf { it in 1.0..43.0 },
                dcKw = version.dcKw?.takeIf { it in 1.0..500.0 },
                dc10to80Minutes = version.dc10to80Minutes?.takeIf { it > 0.0 && it <= 300.0 },
                curve = version.curve,
                connectors = version.quoteConnectors,
                catalogue = ref,
            )
        }

        /** Every version in the catalogue that has enough data to pre-fill a vehicle. */
        fun catalogueVehicles(catalogue: VehicleCatalogue): List<Vehicle> =
            catalogue.models.flatMap { model -> model.versions.mapNotNull { fromCatalogue(model, it) } }

        private fun encodeVehicle(v: Vehicle): JsonObject = buildJsonObject {
            put("id", v.id)
            if (v.nickname != null) put("nickname", v.nickname) else put("nickname", JsonNull)
            put("batteryKwh", v.batteryKwh)
            if (v.volts != null) put("volts", v.volts) else put("volts", JsonNull)
            put("startPct", v.startPct)
            put("targetPct", v.targetPct)
            if (v.acKw != null) put("acKw", v.acKw) else put("acKw", JsonNull)
            if (v.dcKw != null) put("dcKw", v.dcKw) else put("dcKw", JsonNull)
            if (v.dc10to80Minutes != null) put("dc10to80Minutes", v.dc10to80Minutes) else put("dc10to80Minutes", JsonNull)
            put("connectors", buildJsonArray { for (c in v.connectors) add(JsonPrimitive(c)) })
            put("curve", buildJsonArray {
                for (p in v.curve) add(buildJsonObject { put("soc", p.soc); put("kw", p.kw) })
            })
            v.catalogue?.let { c ->
                put("catalogue", buildJsonObject { put("brand", c.brand); put("model", c.model); put("versionId", c.versionId) })
            }
        }

        private fun decodeVehicle(o: JsonObject): Vehicle? {
            val id = o.str("id") ?: return null
            val battery = o.dbl("batteryKwh") ?: return null
            if (battery <= 0.0) return null
            val cat = (o["catalogue"] as? JsonObject)?.let { c ->
                val brand = c.str("brand") ?: return@let null
                val model = c.str("model") ?: return@let null
                val versionId = c.str("versionId") ?: return@let null
                CatalogueRef(brand, model, versionId)
            }
            return Vehicle(
                id = id,
                nickname = o.str("nickname"),
                batteryKwh = battery,
                volts = o.int("volts"),
                startPct = o.int("startPct") ?: 20,
                targetPct = o.int("targetPct") ?: 80,
                acKw = o.dbl("acKw"),
                dcKw = o.dbl("dcKw"),
                dc10to80Minutes = o.dbl("dc10to80Minutes"),
                curve = (o["curve"] as? JsonArray)?.mapNotNull { e ->
                    val p = e as? JsonObject ?: return@mapNotNull null
                    CurvePoint(p.dbl("soc") ?: return@mapNotNull null, p.dbl("kw") ?: return@mapNotNull null)
                }.orEmpty(),
                connectors = (o["connectors"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
                catalogue = cat,
            )
        }

        private fun JsonObject.str(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        private fun JsonObject.int(key: String): Int? = (get(key) as? JsonPrimitive)?.intOrNull
        private fun JsonObject.dbl(key: String): Double? = (get(key) as? JsonPrimitive)?.doubleOrNull
    }
}
