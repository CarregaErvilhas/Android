package com.ocarroeletrico.core.voltaria

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.GZIPInputStream

/** The only bundle layout this version of the app reads. A newer schema is ignored in safety. */
const val BUNDLE_SCHEMA = 1

/** The largest bundle the app accepts (gzip and raw), so a bad download cannot fill the phone. */
const val MAX_BUNDLE_GZIP_BYTES = 2 shl 20
const val MAX_BUNDLE_RAW_BYTES = 16 shl 20

class UnsupportedSchemaException(val schema: Int) : Exception("unsupported Voltaria bundle schema $schema")

data class BundleSource(val commit: String, val date: String)

data class SkillFile(val path: String, val text: String)

data class Skill(
    val name: String,
    val slug: String,
    val group: String,
    val area: String,
    val title: String,
    val description: String,
    val body: String,
    val sha256: String,
    val files: List<SkillFile> = emptyList(),
) {
    /** A guide is a "pro" guide when it lives in the technical group (Modo Completo only). */
    val technical: Boolean get() = group == "pro"
}

data class Group(val id: String, val skills: List<String>)

/** One dated incentive or law entry, kept as JSON so new fields from Voltaria pass through. */
class Incentive(val raw: JsonObject) {
    val id: String get() = (raw["id"] as? JsonPrimitive)?.contentOrNull.orEmpty()
    val kind: String get() = (raw["kind"] as? JsonPrimitive)?.contentOrNull.orEmpty()
    val validFrom: String? get() = (raw["validFrom"] as? JsonPrimitive)?.contentOrNull
    val validTo: String? get() = (raw["validTo"] as? JsonPrimitive)?.contentOrNull
    val status: String? get() = (raw["status"] as? JsonPrimitive)?.contentOrNull

    /** The text in "pt" or "en"; falls back to the other language. */
    fun text(lang: String): String {
        val texts = raw["text"] as? JsonObject ?: return ""
        val primary = texts[if (lang.startsWith("pt")) "pt" else "en"] as? JsonPrimitive
        val other = texts[if (lang.startsWith("pt")) "en" else "pt"] as? JsonPrimitive
        return primary?.contentOrNull ?: other?.contentOrNull.orEmpty()
    }

    fun sourceUrl(): String? = ((raw["source"] as? JsonObject)?.get("url") as? JsonPrimitive)?.contentOrNull

    /** aberto, anunciado, fechado or futuro on [today] (YYYY-MM-DD), as `fact_state` in oce.py. */
    fun state(today: String): String {
        if (status == "anunciado") return "anunciado"
        if (!validTo.isNullOrEmpty() && validTo!! < today) return "fechado"
        if (!validFrom.isNullOrEmpty() && validFrom!! > today) return "futuro"
        return "aberto"
    }
}

data class CurvePoint(val soc: Double, val kw: Double)

data class VehicleVersion(
    val id: String,
    val name: String,
    val yearFrom: Int?,
    val yearTo: Int?,
    val market: String,
    val usableKwh: Double?,
    val grossKwh: Double?,
    val statedKwh: Double?,
    val nominalVolts: Int?,
    val acKw: Double?,
    val dcKw: Double?,
    val dc10to80Minutes: Double?,
    val wltpKm: Int?,
    val seats: Int?,
    val connectors: List<String>,
    val curve: List<CurvePoint>,
) {
    /** What a quote needs: usable, else gross, else stated capacity. */
    val batteryKwh: Double? get() = usableKwh ?: grossKwh ?: statedKwh

    /** Connectors ohmigo's API accepts (T1 is not in its list). */
    val quoteConnectors: List<String> get() = connectors.filter { it in QUOTE_CONNECTORS }

    companion object {
        val QUOTE_CONNECTORS = setOf("T2", "CCS", "CHADEMO", "iec60309x2single16")
    }
}

data class VehicleModel(
    val brand: String,
    val model: String,
    val category: String,
    val versions: List<VehicleVersion>,
) {
    /** "Tesla Model 3" */
    val displayName: String get() = "$brand $model"
}

/** The vehicle catalogue shipped in the driver app's bundle: field definitions and every model. */
data class VehicleCatalogue(val fields: JsonObject, val models: List<VehicleModel>) {
    fun brands(): List<String> = models.map { it.brand }.distinct().sorted()
    fun modelsOf(brand: String): List<VehicleModel> = models.filter { it.brand.equals(brand, ignoreCase = true) }
}

data class VoltariaBundle(
    val schema: Int,
    val app: String,
    val source: BundleSource,
    val groups: List<Group>,
    val skills: List<Skill>,
    val incentiveSchema: Int,
    val incentives: List<Incentive>,
    val vehicles: VehicleCatalogue?,
) {
    fun skill(slug: String): Skill? = skills.firstOrNull { it.slug == slug || it.name == slug }
    fun skillsIn(groupId: String): List<Skill> {
        val order = groups.firstOrNull { it.id == groupId }?.skills ?: return emptyList()
        return order.mapNotNull { slug -> skills.firstOrNull { it.slug == slug } }
    }

    companion object {
        fun empty(app: String): VoltariaBundle = VoltariaBundle(
            schema = BUNDLE_SCHEMA,
            app = app,
            source = BundleSource("", ""),
            groups = emptyList(),
            skills = emptyList(),
            incentiveSchema = 1,
            incentives = emptyList(),
            vehicles = null,
        )
    }
}

/**
 * Reads `voltaria-bundle-v1.json.gz`. Throws [UnsupportedSchemaException] for any schema but 1,
 * and [IllegalArgumentException] for an incomplete bundle or one built for another app.
 */
object VoltariaBundleReader {
    fun parseGzip(bytes: ByteArray, expectedApp: String? = null): VoltariaBundle {
        require(bytes.size <= MAX_BUNDLE_GZIP_BYTES) { "bundle too large" }
        return parseJson(gunzip(bytes), expectedApp)
    }

    /**
     * Reads either a gzipped bundle (`0x1f 0x8b`) or plain UTF-8 JSON. Android's `aapt2` strips
     * `.gz` and decompresses gzipped asset files when packaging an APK, so APK seeds arrive as raw
     * JSON while weekly HTTP refreshes arrive gzipped.
     */
    fun parseAuto(bytes: ByteArray, expectedApp: String? = null): VoltariaBundle =
        if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
            parseGzip(bytes, expectedApp)
        } else {
            require(bytes.size <= MAX_BUNDLE_RAW_BYTES) { "bundle too large" }
            parseJson(String(bytes, Charsets.UTF_8), expectedApp)
        }

    fun parseJson(json: String, expectedApp: String? = null): VoltariaBundle {
        require(json.length <= MAX_BUNDLE_RAW_BYTES) { "bundle too large" }
        val root = Json.parseToJsonElement(json) as? JsonObject ?: throw IllegalArgumentException("bundle is not an object")
        val schema = root.int("schema") ?: throw IllegalArgumentException("bundle has no schema")
        if (schema != BUNDLE_SCHEMA) throw UnsupportedSchemaException(schema)
        val app = root.str("app")?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("bundle has no app")
        require(expectedApp == null || app == expectedApp) { "bundle is for $app, not $expectedApp" }
        // The schema-1 fields the apps need. A bundle without them is refused, so an empty or
        // truncated download never replaces a working copy.
        val skillsArray = root["skills"] as? JsonArray ?: throw IllegalArgumentException("bundle has no skills")
        require(skillsArray.isNotEmpty()) { "bundle has no skills" }
        val groupsArray = root["groups"] as? JsonArray ?: throw IllegalArgumentException("bundle has no groups")
        require(groupsArray.isNotEmpty()) { "bundle has no groups" }
        val incentivesObj = root["incentives"] as? JsonObject ?: throw IllegalArgumentException("bundle has no incentives")
        val incentiveSchema = incentivesObj.int("schema") ?: 1
        require(incentiveSchema in 1..2) { "unsupported incentives schema $incentiveSchema" }
        val incentivesArray = incentivesObj["entries"] as? JsonArray ?: throw IllegalArgumentException("bundle incentives have no entries")
        require(incentivesArray.isNotEmpty()) { "bundle incentives are empty" }
        val source = (root["source"] as? JsonObject)?.let { BundleSource(it.str("commit").orEmpty(), it.str("date").orEmpty()) } ?: BundleSource("", "")
        val groups = groupsArray.map { g ->
            val o = g as? JsonObject ?: throw IllegalArgumentException("bundle group is not an object")
            val id = o.str("id")?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("bundle group has no id")
            val refs = (o["skills"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
            require(refs.isNotEmpty()) { "bundle group $id has no skills" }
            Group(id, refs)
        }
        val skills = skillsArray.map { e ->
            val s = e as? JsonObject ?: throw IllegalArgumentException("bundle skill is not an object")
            val name = s.str("name")?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("bundle skill has no name")
            Skill(
                name = name,
                slug = s.str("slug") ?: name,
                group = s.str("group").orEmpty(),
                area = s.str("area").orEmpty(),
                title = s.str("title")?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("skill $name has no title"),
                description = s.str("description").orEmpty(),
                body = s.str("body")?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("skill $name has no body"),
                sha256 = s.str("sha256").orEmpty(),
                files = s.objs("files").map { SkillFile(it.str("path").orEmpty(), it.str("text").orEmpty()) },
            )
        }
        val slugSet = skills.map { it.slug }.toSet()
        require(slugSet.size == skills.size) { "duplicate skill slug in bundle" }
        for (g in groups) {
            for (slug in g.skills) require(slug in slugSet) { "group ${g.id} references unknown skill $slug" }
        }
        val incentives = incentivesArray.mapNotNull { (it as? JsonObject)?.let(::Incentive) }
        require(incentives.isNotEmpty()) { "bundle incentives are empty" }
        val vehicles = (root["vehicles"] as? JsonObject)?.let { v ->
            val fields = (v["fields"] as? JsonObject) ?: JsonObject(emptyMap())
            val models = (v["models"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::parseModel) }.orEmpty()
            VehicleCatalogue(fields, models)
        }
        if (app == "carro") require(vehicles != null && vehicles.models.isNotEmpty()) { "carro bundle must carry vehicle models" }
        if (app == "renovaveis") require(vehicles == null) { "renovaveis bundle must not carry vehicles" }
        return VoltariaBundle(schema, app, source, groups, skills, incentiveSchema, incentives, vehicles)
    }

    fun read(file: File, expectedApp: String? = null): VoltariaBundle = parseGzip(file.readBytes(), expectedApp)

    private fun parseModel(o: JsonObject): VehicleModel? {
        val brand = o.str("brand") ?: return null
        val model = o.str("model") ?: return null
        val versions = (o["versions"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::parseVersion) }.orEmpty()
        return VehicleModel(brand, model, o.str("category").orEmpty(), versions)
    }

    private fun parseVersion(o: JsonObject): VehicleVersion? {
        val id = o.str("id") ?: return null
        val years = o["years"] as? JsonObject
        val battery = o["battery"] as? JsonObject
        val charging = o["charging"] as? JsonObject
        val range = o["range"] as? JsonObject
        val body = o["body"] as? JsonObject
        val curve = (charging?.get("dcCurve") as? JsonArray)?.mapNotNull { e ->
            val p = e as? JsonObject ?: return@mapNotNull null
            val soc = p.dbl("soc") ?: return@mapNotNull null
            val kw = p.dbl("kw") ?: return@mapNotNull null
            CurvePoint(soc, kw)
        }.orEmpty()
        return VehicleVersion(
            id = id,
            name = o.str("name") ?: id,
            yearFrom = years?.int("from"),
            yearTo = years?.int("to"),
            market = o.str("market").orEmpty(),
            usableKwh = battery?.dbl("usableKwh"),
            grossKwh = battery?.dbl("grossKwh"),
            statedKwh = battery?.dbl("statedKwh"),
            nominalVolts = battery?.int("nominalV"),
            acKw = charging?.dbl("acKw"),
            dcKw = charging?.dbl("dcKw"),
            dc10to80Minutes = charging?.dbl("dcMinutes10to80"),
            wltpKm = range?.int("wltpKm"),
            seats = body?.int("seats"),
            connectors = (charging?.get("connectors") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
            curve = curve,
        )
    }

    private fun gunzip(bytes: ByteArray): String =
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                require(total <= MAX_BUNDLE_RAW_BYTES) { "bundle too large" }
                out.write(buf, 0, n)
            }
            out.toString(Charsets.UTF_8.name())
        }

    private fun JsonObject.str(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.int(key: String): Int? = (get(key) as? JsonPrimitive)?.intOrNull
    private fun JsonObject.dbl(key: String): Double? = (get(key) as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.objs(key: String): List<JsonObject> = (get(key) as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
}
