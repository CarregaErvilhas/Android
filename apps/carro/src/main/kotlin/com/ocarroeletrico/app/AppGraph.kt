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
import com.ocarroeletrico.uikit.VaultRead
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId

/** One hour OMIE price: hour of the Europe/Lisbon day (0..23) and €/MWh. */
data class HourPrice(val hour: Int, val price: Double)

/** What the "Boa Hora?" and "Preços & OMIE" screens show, read from the CEME OMIE endpoints. */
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
class AppSettings(private val context: Context) {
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

    /**
     * BCP 47 tag: "pt-PT" or "en-GB". Null follows the phone. From Android 13 the system's
     * per-app language is authoritative (the person can change it in Android settings too).
     */
    var language: String?
        get() {
            if (Build.VERSION.SDK_INT >= 33) {
                val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
                return if (locales == null || locales.isEmpty) null else locales[0].toLanguageTag()
            }
            return prefs.getString("language", null)
        }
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
        prefs.edit().putString("language", tag).apply()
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
    val streetMap: StreetMapStore by lazy { StreetMapStore(app) }

    // Android's aapt2 strips `.gz` and decompresses `assets/*.gz` into `*.json` inside the APK.
    private val seed: ByteArray by lazy {
        runCatching { app.assets.open("voltaria-bundle-v1.json").use { it.readBytes() } }
            .getOrElse { app.assets.open("voltaria-bundle-v1.json.gz").use { it.readBytes() } }
    }
    val store: VoltariaStore by lazy { VoltariaStore(File(app.filesDir, "voltaria"), seed, expectedApp = APP_ID) }
    val updater: VoltariaUpdater by lazy { VoltariaUpdater(store, etagClient, APP_ID) }
    val directUpdater: DirectUpdater by lazy {
        DirectUpdater(app, "carro", BuildConfig.VERSION_NAME, UpdateSchedule(settings.installedAt(BuildConfig.VERSION_NAME)), etagClient)
    }
    /** Process-scoped UI state so configuration changes (rotation, foldables) keep RAM-only state. */
    val state: CarroState by lazy { CarroState(this) }

    @Volatile
    private var chargers: ChargerSet? = null
    // Guarded until the initial vault read succeeds so premature or failed loads never overwrite saved data.
    @Volatile
    private var garageVaultUnavailable: Boolean = true
    @Volatile
    private var walletVaultUnavailable: Boolean = true

    val hasVaultError: Boolean get() = garageVaultUnavailable || walletVaultUnavailable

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

    fun loadGarage(): Garage = when (val read = vault.read("garage")) {
        is VaultRead.Found -> {
            garageVaultUnavailable = false
            runCatching { Garage.fromJson(read.value) }.getOrElse { Garage() }
        }
        VaultRead.Missing -> {
            garageVaultUnavailable = false
            Garage()
        }
        VaultRead.Error -> {
            garageVaultUnavailable = true
            Garage()
        }
    }

    /** Returns false when the encrypted write failed or the vault could not be unlocked on read. */
    fun saveGarage(garage: Garage): Boolean {
        if (garageVaultUnavailable) return false
        return runCatching { vault.put("garage", garage.toJson()) }.isSuccess
    }

    fun loadWallet(): Wallet = when (val read = vault.read("wallet")) {
        is VaultRead.Found -> {
            walletVaultUnavailable = false
            runCatching { Wallet.fromJson(read.value) }.getOrElse { Wallet() }
        }
        VaultRead.Missing -> {
            walletVaultUnavailable = false
            Wallet()
        }
        VaultRead.Error -> {
            walletVaultUnavailable = true
            Wallet()
        }
    }

    /** Returns false when the encrypted write failed or the vault could not be unlocked on read. */
    fun saveWallet(wallet: Wallet): Boolean {
        if (walletVaultUnavailable) return false
        return runCatching { vault.put("wallet", wallet.toJson()) }.isSuccess
    }

    /** Cache sweep on app open (before anything reads the cache). */
    fun sweepCache() {
        cache.sweep()
        streetMap.sweepExpired()
    }

    companion object {
        /** The app identity in its Voltaria bundle; a bundle for another app is refused. */
        const val APP_ID = "carro"
        val LISBON_ZONE: ZoneId = ZoneId.of("Europe/Lisbon")

        private fun JsonObject.obj(key: String) = this[key] as? JsonObject
        private fun JsonObject.arr(key: String) = this[key] as? JsonArray
        private fun JsonObject.num(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull

        /**
         * Reads `current.price`, `cards.*.value`, `recent` quarters and futures from the CEME payloads.
         * Timestamps are converted to `Europe/Lisbon` so summer time (WEST) matches local charging hours,
         * and yesterday's evening prices never land in today's hourly chart.
         */
        fun parseOmie(stats: JsonObject, futures: JsonObject?): OmieSnapshot {
            val cards = stats.obj("cards")
            data class Row(val date: String, val epochHour: Long, val hour: Int, val price: Double)
            val rows = stats.arr("recent")?.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val price = o.num("price") ?: return@mapNotNull null
                val utc = (o["utc"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val zoned = runCatching { Instant.parse(utc).atZone(LISBON_ZONE) }.getOrNull()
                    ?: runCatching { OffsetDateTime.parse(utc).atZoneSameInstant(LISBON_ZONE) }.getOrNull()
                if (zoned != null) {
                    Row(zoned.toLocalDate().toString(), zoned.toInstant().epochSecond / 3600L, zoned.hour, price)
                } else {
                    val date = utc.substringBefore('T').takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val hour = utc.substringAfter('T').take(2).toIntOrNull() ?: ((o.num("min") ?: 0.0) / 60.0).toInt()
                    Row(date, hour.toLong(), hour, price)
                }
            }.orEmpty()
            val todayList = if (rows.isEmpty()) emptyList() else {
                // One price per epoch hour (preserving repeated local hours on autumn DST change) for the latest day.
                val day = rows.last().date
                val byHour = LinkedHashMap<Long, HourPrice>()
                for (row in rows) if (row.date == day) byHour[row.epochHour] = HourPrice(row.hour, row.price)
                byHour.entries.sortedBy { it.key }.map { it.value }
            }
            val todayValue = cards?.obj("today")?.num("value") ?: todayList.map { it.price }.takeIf { it.isNotEmpty() }?.average()
            val tomorrow = cards?.obj("tomorrow")?.num("value")
            // Prefer the next-month OMIP monthly future ("FPB M ...") for M+1, falling back to daily futures.
            val monthlyFutures = futures?.arr("rows")?.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val contract = (o["contrato"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                if (!contract.startsWith("FPB M ")) return@mapNotNull null
                o.num("valor")
            }.orEmpty()
            val dailyFutures = futures?.arr("daily")?.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val date = (o["date"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val value = o.num("value") ?: return@mapNotNull null
                date to value
            }.orEmpty()
            val nextMonthFuture = monthlyFutures.getOrNull(1) ?: monthlyFutures.firstOrNull() ?: dailyFutures.firstOrNull()?.second
            return OmieSnapshot(
                current = stats.obj("current")?.num("price"),
                today = todayValue,
                tomorrow = tomorrow,
                last30 = cards?.obj("last30")?.num("value"),
                // Only a real OMIP future: tomorrow's spot price is a different product.
                futures = nextMonthFuture,
                hourlyToday = todayList,
                hourlyTomorrow = emptyList(),
            )
        }
    }
}
