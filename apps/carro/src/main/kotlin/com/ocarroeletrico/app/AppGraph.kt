package com.ocarroeletrico.app

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.LocaleList
import android.app.LocaleManager
import com.ocarroeletrico.core.common.CacheJanitor
import com.ocarroeletrico.core.common.EtagClient
import com.ocarroeletrico.core.common.JvmHttpTransport
import com.ocarroeletrico.core.common.UpdateSchedule
import com.ocarroeletrico.core.network.CHARGERS_URL
import com.ocarroeletrico.core.network.ChargerSet
import com.ocarroeletrico.core.network.Chargers
import com.ocarroeletrico.core.network.LiveStatusStore
import com.ocarroeletrico.core.oop.CommentPage
import com.ocarroeletrico.core.oop.OopClient
import com.ocarroeletrico.core.oop.Place
import com.ocarroeletrico.core.pricing.CemeClient
import com.ocarroeletrico.core.pricing.Garage
import com.ocarroeletrico.core.pricing.OhmigoClient
import com.ocarroeletrico.core.pricing.QuoteCar
import com.ocarroeletrico.core.pricing.QuoteRequest
import com.ocarroeletrico.core.pricing.QuoteResponse
import com.ocarroeletrico.core.pricing.SimulateRequest
import com.ocarroeletrico.core.pricing.SimulateResponse
import com.ocarroeletrico.core.pricing.Wallet
import com.ocarroeletrico.core.voltaria.RefreshResult
import com.ocarroeletrico.core.voltaria.VoltariaBundle
import com.ocarroeletrico.core.voltaria.VoltariaStore
import com.ocarroeletrico.core.voltaria.VoltariaUpdater
import com.ocarroeletrico.uikit.AppMode
import com.ocarroeletrico.uikit.DirectUpdater
import com.ocarroeletrico.uikit.ThemeChoice
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.io.File

/** One quarter-hour OMIE price: hour of the UTC day (0..23) and €/MWh. */
data class HourPrice(val hour: Int, val price: Double)

/** What the "Boa Hora?" and "Preços & OMIE" screens show, read from CEME `/v1/omie/*`. */
data class OmieSnapshot(
    val current: Double? = null,
    val today: Double? = null,
    val tomorrow: Double? = null,
    val last30: Double? = null,
    val futures: Double? = null,
    val hourlyToday: List<HourPrice> = emptyList(),
    val hourlyTomorrow: List<HourPrice> = emptyList(),
) {
    val available: Boolean get() = current != null || hourlyToday.isNotEmpty()
}

/** User settings that are not secrets. The garage and the wallet are encrypted in the vault instead. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var mode: AppMode?
        get() = prefs.getString("mode", null)?.let { name -> runCatching { AppMode.valueOf(name) }.getOrNull() }
        set(value) = prefs.edit().putString("mode", value?.name).apply()

    var theme: ThemeChoice
        get() = prefs.getString("theme", null)?.let { name -> runCatching { ThemeChoice.valueOf(name) }.getOrNull() } ?: ThemeChoice.System
        set(value) = prefs.edit().putString("theme", value.name).apply()

    var highContrast: Boolean
        get() = prefs.getBoolean("highContrast", false)
        set(value) = prefs.edit().putBoolean("highContrast", value).apply()

    /** BCP 47 tag: "pt-PT" or "en-GB". Null follows the phone. */
    var language: String?
        get() = prefs.getString("language", null)
        set(value) = prefs.edit().putString("language", value).apply()

    /**
     * When this version was installed: reset whenever the running version changes, which starts
     * the 8 h -> 24 h -> 7 day update window of [UpdateSchedule] again.
     */
    fun installedAt(version: String, now: Long = System.currentTimeMillis()): Long {
        if (prefs.getString("version", null) != version) {
            prefs.edit().putString("version", version).putLong("installedAt", now).apply()
        }
        return prefs.getLong("installedAt", now)
    }

    /** Applies the in-app language choice: system per-app locale from Android 13, wrapped context before. */
    fun applyLanguage(context: Context, tag: String?) {
        language = tag
        if (Build.VERSION.SDK_INT >= 33) {
            val manager = context.getSystemService(LocaleManager::class.java)
            manager.applicationLocales = if (tag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
        }
    }
}

/**
 * Everything the driver app holds in memory: clients, encrypted stores, the Voltaria bundle and
 * the RAM-only live data (position, chargers, OMIE, quotes). Built once per process by [CarroApp].
 */
class AppGraph(val app: Application) {
    val settings = AppSettings(app)
    val cache = CacheJanitor(File(app.cacheDir, "janitor"))
    val vault = com.ocarroeletrico.uikit.KeystoreVault(app)
    val transport = JvmHttpTransport("OCarroEletrico-Android/${BuildConfig.VERSION_NAME}")
    val etagClient = EtagClient(transport)
    val ohmigo = OhmigoClient(transport)
    val ceme = CemeClient(transport)
    val oop = OopClient(transport, cache)
    val liveStatus = LiveStatusStore()

    private val seed: ByteArray by lazy { app.assets.open("voltaria-bundle-v1.json.gz").use { it.readBytes() } }
    val store: VoltariaStore by lazy { VoltariaStore(File(app.filesDir, "voltaria"), seed) }
    val updater: VoltariaUpdater by lazy { VoltariaUpdater(store, etagClient) }
    val directUpdater: DirectUpdater by lazy {
        DirectUpdater(app, "carro", BuildConfig.VERSION_NAME, UpdateSchedule(settings.installedAt(BuildConfig.VERSION_NAME)), etagClient)
    }

    @Volatile
    private var chargers: ChargerSet? = null

    fun loadBundle(): VoltariaBundle = store.load()

    /** Weekly ETag refresh; call from IO on app open. Returns the new bundle when one arrived. */
    fun refreshVoltaria(): RefreshResult = updater.refreshIfDue()

    /** The whole network model, downloaded once per process and kept in RAM. Null when offline. */
    fun loadChargers(): ChargerSet? {
        chargers?.let { return it }
        synchronized(this) {
            chargers?.let { return it }
            return runCatching {
                val reply = transport.get(CHARGERS_URL, maxBytes = 32 shl 20)
                if (reply.status != 200) return null
                Chargers.parse(reply.text)
            }.getOrNull()?.also { chargers = it }
        }
    }

    /** OMIE stats + futures from CEME. Null fields when the service cannot be reached. */
    fun loadOmie(): OmieSnapshot = runCatching {
        val stats = ceme.omieStats()
        val futures = runCatching { ceme.omieFutures() }.getOrNull()
        parseOmie(stats, futures)
    }.getOrElse { OmieSnapshot() }

    fun simulate(kwh: Int, at: String? = null): SimulateResponse? = runCatching {
        ceme.simulate(SimulateRequest(kwh = kwh.toDouble().coerceIn(1.0, 1000.0), at = at, region = "CONT", detail = false))
    }.getOrNull()

    fun quoteFor(siteIds: List<String>, car: QuoteCar, wallet: Wallet, lang: String): QuoteResponse? {
        if (siteIds.isEmpty()) return null
        return runCatching {
            ohmigo.quote(QuoteRequest(siteIds = siteIds, car = car, tariffIds = wallet.myTariffIds(), lang = lang))
        }.getOrNull()
    }

    fun missions(): List<Place>? = runCatching { oop.missions() }.getOrNull()

    fun comments(stationId: String): CommentPage? = runCatching { oop.comments(stationId) }.getOrNull()

    fun loadGarage(): Garage = vault.get("garage")?.let { runCatching { Garage.fromJson(it) }.getOrNull() } ?: Garage()

    fun saveGarage(garage: Garage) {
        runCatching { vault.put("garage", garage.toJson()) }
    }

    fun loadWallet(): Wallet = vault.get("wallet")?.let { runCatching { Wallet.fromJson(it) }.getOrNull() } ?: Wallet()

    fun saveWallet(wallet: Wallet) {
        runCatching { vault.put("wallet", wallet.toJson()) }
    }

    /** Cache sweep on app open (before anything reads the cache). */
    fun sweepCache() = cache.sweep()

    companion object {
        private fun JsonObject.obj(key: String) = this[key] as? JsonObject
        private fun JsonObject.arr(key: String) = this[key] as? JsonArray
        private fun JsonObject.num(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull

        /** Reads `current.price`, `cards.*.value`, `recent` quarters and futures from the CEME payloads. */
        fun parseOmie(stats: JsonObject, futures: JsonObject?): OmieSnapshot {
            val cards = stats.obj("cards")
            val recent = stats.arr("recent")?.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val price = o.num("price") ?: return@mapNotNull null
                val hour = (o["utc"] as? JsonPrimitive)?.contentOrNull?.substringAfter('T')?.substring(0, 2)?.toIntOrNull()
                    ?: ((o.num("min") ?: 0.0) / 60.0).toInt()
                hour to price
            }.orEmpty()
            // The recent tail holds today (and yesterday): keep the last 24 hours, one price per hour (the last quarter).
            val byHour = LinkedHashMap<Int, Double>()
            for ((hour, price) in recent.takeLast(96)) byHour[hour] = price
            val hourly = byHour.entries.sortedBy { it.key }.map { HourPrice(it.key, it.value) }
            val todayList = hourly.takeLast(24)
            val todayValue = cards?.obj("today")?.num("value") ?: todayList.map { it.price }.takeIf { it.isNotEmpty() }?.average()
            val tomorrow = cards?.obj("tomorrow")?.num("value")
            val dailyFutures = futures?.arr("daily")?.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val date = (o["date"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val value = o.num("value") ?: return@mapNotNull null
                date to value
            }.orEmpty()
            return OmieSnapshot(
                current = stats.obj("current")?.num("price"),
                today = todayValue,
                tomorrow = tomorrow,
                last30 = cards?.obj("last30")?.num("value"),
                futures = dailyFutures.firstOrNull()?.second ?: tomorrow,
                hourlyToday = todayList,
                hourlyTomorrow = if (tomorrow != null) listOf(HourPrice(12, tomorrow)) else emptyList(),
            )
        }
    }
}
