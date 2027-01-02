package com.ocarroeletrico.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import com.ocarroeletrico.core.common.AgentPrompts
import com.ocarroeletrico.core.common.Point
import com.ocarroeletrico.core.common.PromptMode
import com.ocarroeletrico.core.network.ChargerSet
import com.ocarroeletrico.core.network.GridCell15km
import com.ocarroeletrico.core.oop.CommentPage
import com.ocarroeletrico.core.oop.Place
import com.ocarroeletrico.core.pricing.Garage
import com.ocarroeletrico.core.pricing.QuoteCar
import com.ocarroeletrico.core.pricing.QuoteResponse
import com.ocarroeletrico.core.pricing.SimulateResponse
import com.ocarroeletrico.core.pricing.SiteQuote
import com.ocarroeletrico.core.pricing.Wallet
import com.ocarroeletrico.core.voltaria.VoltariaBundle
import com.ocarroeletrico.uikit.AgentIntents
import com.ocarroeletrico.uikit.AgentLauncherSheet
import com.ocarroeletrico.uikit.AppMode
import com.ocarroeletrico.uikit.AppThemePalette
import com.ocarroeletrico.uikit.AppUpdate
import com.ocarroeletrico.uikit.BrandNavigationSuite
import com.ocarroeletrico.uikit.BrandTheme
import com.ocarroeletrico.uikit.BrandTopBar
import com.ocarroeletrico.uikit.InstallResults
import com.ocarroeletrico.uikit.LocalBrandColors
import com.ocarroeletrico.uikit.Mascot
import com.ocarroeletrico.uikit.ModeOnboarding
import com.ocarroeletrico.uikit.NavDest
import com.ocarroeletrico.uikit.ProfileSheetContent
import com.ocarroeletrico.uikit.VehicleChipItem
import com.ocarroeletrico.uikit.applyThemeMode
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** All UI state of the driver app. Position and live data stay in memory, never in preferences. */
class CarroState(val graph: AppGraph) {
    var mode by mutableStateOf(graph.settings.mode)
    var theme by mutableStateOf(graph.settings.theme)
    var highContrast by mutableStateOf(graph.settings.highContrast)
    var language by mutableStateOf(graph.settings.language)
    var bundle by mutableStateOf(VoltariaBundle.empty(AppGraph.APP_ID))
    var garage by mutableStateOf(Garage())
    var wallet by mutableStateOf(Wallet())
    var diskLoaded by mutableStateOf(false)
    var vaultError by mutableStateOf(false)
    var vaultReloadRequest by mutableStateOf(0)
    var saveFailed by mutableStateOf(false)

    // RAM only: the position never touches disk.
    var position by mutableStateOf<Point?>(null)
    var locating by mutableStateOf(false)
    var chargers by mutableStateOf<ChargerSet?>(null)
    var chargersTried by mutableStateOf(false)
    var chargersLoading by mutableStateOf(false)
    var chargersRequest by mutableStateOf(0)

    var quotesById by mutableStateOf<Map<String, SiteQuote>>(emptyMap())
    var quotedCells by mutableStateOf<Set<GridCell15km>>(emptySet())
    var quoteLoadingCells by mutableStateOf<Set<GridCell15km>>(emptySet())
    var quoteFailedCells by mutableStateOf<Set<GridCell15km>>(emptySet())
    var quotedChunks by mutableStateOf<Set<String>>(emptySet())
    var quoteLoadingChunks by mutableStateOf<Set<String>>(emptySet())
    var quoteFailedChunks by mutableStateOf<Set<String>>(emptySet())
    var quoteLoadingSiteId by mutableStateOf<String?>(null)
    var quoteFailedSiteIds by mutableStateOf<Set<String>>(emptySet())
    var browseCell by mutableStateOf<GridCell15km?>(null)
    var quoteParamsKey by mutableStateOf<String?>(null)
    var quoteRequest by mutableStateOf(0)

    var omie by mutableStateOf(OmieSnapshot())
    var omieTried by mutableStateOf(false)
    var omieLoading by mutableStateOf(false)
    var omieRequest by mutableStateOf(0)
    var simKwh by mutableStateOf(38)
    var sim by mutableStateOf<SimulateResponse?>(null)

    var missions by mutableStateOf<List<Place>?>(null)
    var missionsTried by mutableStateOf(false)
    var missionsLoading by mutableStateOf(false)
    var missionsWanted by mutableStateOf(false)
    var missionsRequest by mutableStateOf(0)
    var selectedStationId by mutableStateOf<String?>(null)
    var stationTab by mutableStateOf("precos")
    var comments by mutableStateOf<Map<String, CommentPage?>>(emptyMap())
    var commentErrors by mutableStateOf<Set<String>>(emptySet())
    var openGuideSlug by mutableStateOf<String?>(null)
    var update by mutableStateOf(AppUpdate())

    var aiQuestion by mutableStateOf("")
    var aiContext by mutableStateOf<String?>(null)
    var aiMode by mutableStateOf(PromptMode.Eli5)
    var aiOpen by mutableStateOf(false)

    fun lang(): String = languageTagOf(language)
    fun bcp47(): String = bcp47Of(language)
    fun prompt(): String = AgentPrompts.prompt(aiMode, aiQuestion, bcp47(), aiContext)

    fun ask(question: String, mode: PromptMode, context: String? = null) {
        aiQuestion = question
        aiContext = context
        aiMode = mode
        aiOpen = true
    }

    /** Retries failed cell and station-chunk quotes without needing a new position. */
    fun retryQuote() {
        quoteFailedCells = emptySet()
        quoteFailedChunks = emptySet()
        quoteFailedSiteIds = emptySet()
        quoteRequest++
    }

    fun retryChargers() {
        chargersTried = false
        chargersRequest++
    }

    fun retryOmie() {
        omieTried = false
        omieRequest++
    }

    fun retryMissions() {
        missionsTried = false
        missionsRequest++
    }

    fun retryVault() {
        vaultReloadRequest++
    }

    fun requestMissions() {
        missionsWanted = true
    }

    fun retryComments(id: String) {
        comments = comments - id
        commentErrors = commentErrors - id
    }

    /** Saves the garage encrypted and swaps in a fresh instance so Compose recomposes the selection. */
    fun commitGarage(): Boolean {
        if (!diskLoaded || vaultError) {
            saveFailed = true
            return false
        }
        val ok = graph.saveGarage(garage)
        if (ok) garage = Garage(garage.all, garage.selectedId)
        saveFailed = !ok
        return ok
    }

    fun commitWallet() {
        if (!diskLoaded || vaultError) {
            saveFailed = true
            return
        }
        val ok = graph.saveWallet(wallet)
        if (ok) wallet = Wallet(wallet.all)
        saveFailed = !ok
    }
}

private const val LOCATION_MAX_AGE_MS = 5 * 60_000L

private fun hasLocation(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/**
 * The newest cached position across Android's own providers, ignoring fixes older than
 * [maxAgeMs]. Never stored, never sent. Null when there is no fresh enough fix.
 */
@SuppressLint("MissingPermission") // guarded by hasLocation() just below
private fun lastKnown(context: Context, maxAgeMs: Long = LOCATION_MAX_AGE_MS, now: Long = System.currentTimeMillis()): Point? {
    if (!hasLocation(context)) return null
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    var best: android.location.Location? = null
    for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)) {
        val location = runCatching { manager.getLastKnownLocation(provider) }.getOrNull() ?: continue
        if (now - location.time > maxAgeMs) continue
        if (best == null || location.time > best.time) best = location
    }
    return best?.let { Point(it.latitude, it.longitude) }
}

/**
 * One foreground location fix from the platform (no Play Services), with the permission already
 * granted. Used when the cached position is missing or too old.
 */
@SuppressLint("MissingPermission") // guarded by hasLocation() just below
private fun requestFreshLocation(context: Context, onResult: (Point?) -> Unit) {
    if (!hasLocation(context)) {
        onResult(null)
        return
    }
    val manager = context.getSystemService(LocationManager::class.java)
    if (manager == null) {
        onResult(null)
        return
    }
    val provider = when {
        runCatching { manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false) -> LocationManager.NETWORK_PROVIDER
        runCatching { manager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false) -> LocationManager.GPS_PROVIDER
        else -> null
    }
    if (provider == null) {
        onResult(null)
        return
    }
    val signal = CancellationSignal()
    runCatching {
        LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) { location ->
            onResult(location?.let { Point(it.latitude, it.longitude) })
        }
    }.onFailure { onResult(null) }
}

private fun findActivity(context: Context): Activity? {
    var current: Context? = context
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private data class DiskState(
    val bundle: VoltariaBundle,
    val garage: Garage,
    val wallet: Wallet,
    val update: AppUpdate,
)

/** Identity of the quote parameters (car, wallet, language, charger catalogue); changing it clears cached cell quotes. */
private fun quoteParamsKeyOf(car: QuoteCar, chargers: ChargerSet?, wallet: Wallet, lang: String): String? {
    if (chargers == null) return null
    return listOf(chargers.sites.size, car, wallet.myTariffIds(), lang).joinToString("|")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CarroRoot(graph: AppGraph) {
    val state = graph.state
    val context = LocalContext.current
    val configLocales = LocalConfiguration.current.locales
    val scope = rememberCoroutineScope()
    LaunchedEffect(configLocales) {
        state.language = graph.settings.language
    }
    val lang = state.lang()

    BrandTheme(theme = state.theme, highContrast = state.highContrast, palette = AppThemePalette.Carro) {
        if (state.mode == null) {
            ModeOnboarding(onChosen = { chosen ->
                state.mode = chosen
                graph.settings.mode = chosen
            })
            return@BrandTheme
        }
        val brand = LocalBrandColors.current
        val mode = state.mode ?: AppMode.Simple
        var tab by rememberSaveable { mutableStateOf(if (mode == AppMode.Simple) "carregar" else "postos") }
        var postosViewMode by rememberSaveable { mutableStateOf("list") }
        var drillOrigin by rememberSaveable { mutableStateOf<String?>(null) }
        var sheet by remember { mutableStateOf<String?>(null) }
        var showAbout by rememberSaveable { mutableStateOf(false) }

        // Location is asked only when the person taps "Perto de mim".
        fun applyExplicitPosition(point: Point) {
            state.position = point
            state.browseCell = null
        }
        fun fetchFresh() {
            state.locating = true
            requestFreshLocation(context) { point ->
                if (point != null) applyExplicitPosition(point)
                state.locating = false
            }
        }
        val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants.values.any { it }) {
                lastKnown(context)?.let(::applyExplicitPosition)
                fetchFresh()
            }
        }
        fun locate() {
            if (!hasLocation(context)) {
                permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                return
            }
            // A recent cached fix answers at once; otherwise (or as well) ask for a fresh foreground fix.
            lastKnown(context)?.let(::applyExplicitPosition)
            fetchFresh()
        }

        // On open (or explicit vault retry): load bundle/vault off the main thread, then refresh weekly/update schedule.
        LaunchedEffect(Unit, state.vaultReloadRequest) {
            if (!state.diskLoaded || state.vaultError) {
                val loaded = withContext(Dispatchers.IO) {
                    DiskState(
                        bundle = if (state.diskLoaded) state.bundle else runCatching { graph.loadBundle() }.getOrElse { VoltariaBundle.empty(AppGraph.APP_ID) },
                        garage = runCatching { graph.loadGarage() }.getOrElse { Garage() },
                        wallet = runCatching { graph.loadWallet() }.getOrElse { Wallet() },
                        update = if (state.diskLoaded) state.update else runCatching { graph.directUpdater.state }.getOrElse { AppUpdate() },
                    )
                }
                state.bundle = loaded.bundle
                state.garage = loaded.garage
                state.wallet = loaded.wallet
                state.update = loaded.update
                state.vaultError = graph.hasVaultError
                if (!state.vaultError) state.saveFailed = false
                state.diskLoaded = true
            }
            if (state.vaultReloadRequest == 0) {
                withContext(Dispatchers.IO) {
                    runCatching { graph.settings.installedAt(BuildConfig.VERSION_NAME) }
                    when (val result = runCatching { graph.refreshVoltaria() }.getOrNull()) {
                        is com.ocarroeletrico.core.voltaria.RefreshResult.Updated -> state.bundle = result.bundle
                        else -> Unit
                    }
                    runCatching { graph.directUpdater.checkOnOpen() }.getOrNull()?.let { state.update = it }
                }
            }
        }

        // Android's installer answers come back through InstallResults (kept while no listener is attached).
        DisposableEffect(Unit) {
            val listener: (Intent) -> Unit = { intent ->
                graph.directUpdater.answer(intent)
                state.update = graph.directUpdater.state
            }
            InstallResults.attach(listener)
            onDispose { InstallResults.detach(listener) }
        }
        val confirm = state.update.confirm
        LaunchedEffect(confirm) {
            if (confirm != null) {
                val started = runCatching { context.startActivity(confirm) }.isSuccess
                if (started) graph.directUpdater.asked() else graph.directUpdater.confirmFailed()
                state.update = graph.directUpdater.state
            }
        }

        // Chargers: downloaded whole into RAM on open regardless of mode or GPS so maps, search
        // and station details never depend on location permission.
        LaunchedEffect(state.chargersRequest, state.chargersLoading) {
            if (state.chargers == null && !state.chargersTried && !state.chargersLoading) {
                state.chargersLoading = true
                try {
                    val loaded = withContext(Dispatchers.IO) { graph.loadChargers() }
                    state.chargers = loaded
                    state.chargersTried = true
                } finally {
                    state.chargersLoading = false
                }
            }
        }

        // Canonical 15 km cell quoting — works with zero GPS (from opened station, map viewport or
        // search) and with an empty garage (using QuoteCar.DEFAULT). Always sends canonical 25-site
        // chunks from GridCell15km.batches, never coordinates or an isolated station id.
        val activeQuoteCar = state.garage.selectedVehicle?.quoteCar() ?: QuoteCar.DEFAULT
        val paramsKey = quoteParamsKeyOf(activeQuoteCar, state.chargers, state.wallet, lang)
        val inFlightChunks = remember { mutableMapOf<String, Deferred<QuoteResponse?>>() }
        val cellLoadingOwners = remember { mutableMapOf<GridCell15km, Long>() }
        val siteLoadingOwner = remember { longArrayOf(0L) }
        val loadSeq = remember { longArrayOf(0L) }

        fun syncQuoteParams(key: String?) {
            if (key != state.quoteParamsKey) {
                inFlightChunks.values.forEach { it.cancel() }
                inFlightChunks.clear()
                cellLoadingOwners.clear()
                siteLoadingOwner[0] = 0L
                state.quoteParamsKey = key
                state.quotesById = emptyMap()
                state.quotedCells = emptySet()
                state.quoteLoadingCells = emptySet()
                state.quoteFailedCells = emptySet()
                state.quotedChunks = emptySet()
                state.quoteLoadingChunks = emptySet()
                state.quoteFailedChunks = emptySet()
                state.quoteLoadingSiteId = null
                state.quoteFailedSiteIds = emptySet()
            }
        }
        LaunchedEffect(paramsKey) {
            syncQuoteParams(paramsKey)
        }

        fun chunkKeyOf(cell: GridCell15km, chunk: List<String>): String =
            "${cell.x}:${cell.y}:${chunk.first()}"

        suspend fun quoteCanonicalChunk(
            cell: GridCell15km,
            chunk: List<String>,
            keySnapshot: String,
            siteIdForUi: String? = null,
        ): Boolean {
            if (chunk.isEmpty()) return true
            val ck = chunkKeyOf(cell, chunk)
            if (ck in state.quotedChunks) return true
            val flightKey = "$keySnapshot|$ck"
            val existing = inFlightChunks[flightKey]
            val deferred = if (existing != null && existing.isActive) {
                existing
            } else {
                state.quoteLoadingChunks = state.quoteLoadingChunks + ck
                lateinit var job: Deferred<QuoteResponse?>
                job = scope.async(Dispatchers.IO) {
                    var reply: QuoteResponse? = null
                    try {
                        reply = graph.quoteFor(chunk, activeQuoteCar, state.wallet, lang)
                        reply
                    } finally {
                        withContext(NonCancellable + Dispatchers.Main.immediate) {
                            if (inFlightChunks[flightKey] === job) {
                                inFlightChunks.remove(flightKey)
                                if (state.quoteParamsKey == keySnapshot) {
                                    state.quoteLoadingChunks = state.quoteLoadingChunks - ck
                                    val done = reply
                                    if (done != null) {
                                        if (done.sites.isNotEmpty()) {
                                            val merged = HashMap<String, SiteQuote>(state.quotesById.size + done.sites.size)
                                            merged.putAll(state.quotesById)
                                            for (s in done.sites) merged[s.siteId] = s
                                            state.quotesById = merged
                                        }
                                        state.quotedChunks = state.quotedChunks + ck
                                        state.quoteFailedChunks = state.quoteFailedChunks - ck
                                    } else {
                                        state.quoteFailedChunks = state.quoteFailedChunks + ck
                                    }
                                }
                            }
                        }
                    }
                }
                inFlightChunks[flightKey] = job
                job
            }
            val siteToken = if (siteIdForUi != null) {
                val t = ++loadSeq[0]
                siteLoadingOwner[0] = t
                state.quoteLoadingSiteId = siteIdForUi
                state.quoteFailedSiteIds = state.quoteFailedSiteIds - siteIdForUi
                t
            } else {
                0L
            }
            return try {
                val reply = deferred.await()
                if (state.quoteParamsKey != keySnapshot) return false
                if (reply != null) {
                    true
                } else {
                    if (siteIdForUi != null) state.quoteFailedSiteIds = state.quoteFailedSiteIds + siteIdForUi
                    false
                }
            } finally {
                if (siteIdForUi != null && siteLoadingOwner[0] == siteToken && state.quoteParamsKey == keySnapshot) {
                    state.quoteLoadingSiteId = null
                }
            }
        }

        // Priority 1: immediately quote the canonical 25-site chunk of any opened station detail,
        // even in dense Lisbon/Porto cells that have more than 8 chunks (>200 stations).
        LaunchedEffect(state.selectedStationId, paramsKey, state.quoteRequest) {
            val siteId = state.selectedStationId ?: return@LaunchedEffect
            val chargers = state.chargers ?: return@LaunchedEffect
            val keySnapshot = paramsKey ?: return@LaunchedEffect
            syncQuoteParams(keySnapshot)
            if (siteId in state.quotesById || siteId in state.quoteFailedSiteIds) return@LaunchedEffect
            val site = chargers.site(siteId) ?: return@LaunchedEffect
            val cell = GridCell15km.of(site.at)
            val chunk = GridCell15km.batches(chargers.sites, cell).firstOrNull { siteId in it } ?: return@LaunchedEffect
            quoteCanonicalChunk(cell, chunk, keySnapshot, siteIdForUi = siteId)
        }

        // Priority 2: progressively quote up to 8 canonical 25-site chunks for the active cell
        // (browsed map/search, optional GPS, or opened station's cell), awaiting shared in-flight chunks
        // and marking the cell complete only when every intended chunk succeeds.
        val selectedSiteCell = state.selectedStationId?.let { state.chargers?.site(it)?.at }?.let { GridCell15km.of(it) }
        val areaCell = state.browseCell ?: state.position?.let { GridCell15km.of(it) } ?: selectedSiteCell
        LaunchedEffect(areaCell, paramsKey, state.quoteRequest) {
            val cell = areaCell ?: return@LaunchedEffect
            val chargers = state.chargers ?: return@LaunchedEffect
            val keySnapshot = paramsKey ?: return@LaunchedEffect
            syncQuoteParams(keySnapshot)
            if (cell in state.quotedCells || cell in state.quoteFailedCells) return@LaunchedEffect
            val batches = GridCell15km.batches(chargers.sites, cell).take(8)
            if (batches.isEmpty()) {
                state.quotedCells = state.quotedCells + cell
                return@LaunchedEffect
            }
            val cellToken = ++loadSeq[0]
            cellLoadingOwners[cell] = cellToken
            state.quoteLoadingCells = state.quoteLoadingCells + cell
            try {
                var allOk = true
                for (chunk in batches) {
                    if (!quoteCanonicalChunk(cell, chunk, keySnapshot)) {
                        allOk = false
                    }
                }
                if (state.quoteParamsKey != keySnapshot) return@LaunchedEffect
                if (allOk) {
                    state.quotedCells = state.quotedCells + cell
                    state.quoteFailedCells = state.quoteFailedCells - cell
                } else {
                    state.quoteFailedCells = state.quoteFailedCells + cell
                }
            } finally {
                if (cellLoadingOwners[cell] == cellToken) {
                    cellLoadingOwners.remove(cell)
                    if (state.quoteParamsKey == keySnapshot) {
                        state.quoteLoadingCells = state.quoteLoadingCells - cell
                    }
                }
            }
        }

        // OMIE only when its screens are open.
        LaunchedEffect(tab, state.omieRequest, state.omieLoading) {
            if ((tab == "boa_hora" || tab == "precos") && !state.omieTried && !state.omieLoading) {
                state.omieLoading = true
                try {
                    val loaded = withContext(Dispatchers.IO) { graph.loadOmie() }
                    state.omie = loaded
                    state.omieTried = true
                } finally {
                    state.omieLoading = false
                }
            }
        }
        // Simulator: debounced while the slider moves, so dragging starts one request, not dozens.
        LaunchedEffect(tab, state.simKwh) {
            if (tab == "precos") {
                delay(300)
                state.sim = withContext(Dispatchers.IO) { graph.simulate(state.simKwh) }
            }
        }

        // Community: missions load only when the Community tab or the mission filter is opened.
        LaunchedEffect(tab, state.missionsWanted, state.missionsRequest, state.missionsLoading) {
            if ((tab == "comunidade" || state.missionsWanted) && !state.missionsTried && !state.missionsLoading) {
                state.missionsLoading = true
                try {
                    val loaded = withContext(Dispatchers.IO) { graph.missions() }
                    state.missions = loaded
                    state.missionsTried = true
                } finally {
                    state.missionsLoading = false
                }
            }
        }
        // Station comments load only when the comments tab is opened; failures are kept apart from loading.
        LaunchedEffect(tab, state.selectedStationId, state.stationTab, state.comments, state.commentErrors) {
            val id = state.selectedStationId
            if (tab == "postos" && id != null && state.stationTab == "comentarios" && id !in state.comments && id !in state.commentErrors) {
                val page = withContext(Dispatchers.IO) { graph.comments(id) }
                state.comments = state.comments + (id to page)
                if (page == null) state.commentErrors = state.commentErrors + id
            }
        }

        val destinations = if (mode == AppMode.Simple) {
            listOf(
                NavDest("carregar", stringResource(R.string.tab_carregar), R.drawable.ic_nav_charge, Mascot.Ohmigo),
                NavDest("boa_hora", stringResource(R.string.tab_boa_hora), R.drawable.ic_nav_time, Mascot.Ceme),
                NavDest("duvidas", stringResource(R.string.tab_duvidas), R.drawable.ic_nav_help, Mascot.Voltaria),
            )
        } else {
            listOf(
                NavDest("postos", stringResource(R.string.tab_postos), R.drawable.ic_nav_map, Mascot.Nap),
                NavDest("precos", stringResource(R.string.tab_precos), R.drawable.ic_nav_omie, Mascot.Ceme),
                NavDest("guias", stringResource(R.string.tab_guias), R.drawable.ic_nav_book, Mascot.Voltaria),
                NavDest("comunidade", stringResource(R.string.tab_comunidade), R.drawable.ic_nav_community, Mascot.Oop),
            )
        }

        val walletLabels = state.wallet.all.joinToString(", ") { it.label }
        val defaultAiQuestion = when (tab) {
            "precos" -> if (walletLabels.isNotBlank()) {
                stringResource(R.string.ai_q_wallet, walletLabels, state.simKwh)
            } else {
                stringResource(R.string.ai_q_simulador, state.simKwh)
            }
            else -> stringResource(defaultQuestionRes(tab))
        }
        val defaultAiContext = if (tab == "precos") stringResource(R.string.ai_context_omie) else null
        val defaultCarName = stringResource(com.ocarroeletrico.uikit.R.string.uikit_vehicle_default)
        val vehicleChips = state.garage.all.map { VehicleChipItem(it.id, it.displayName(defaultCarName), "${it.startPct}→${it.targetPct}%") }

        BackHandler(enabled = showAbout) { showAbout = false }
        BackHandler(enabled = !showAbout && mode == AppMode.Simple && drillOrigin != null) {
            tab = drillOrigin ?: "carregar"
            drillOrigin = null
            state.selectedStationId = null
            state.openGuideSlug = null
        }

        if (showAbout) {
            Box(Modifier.fillMaxSize().background(brand.appBackground).safeDrawingPadding()) {
                AboutScreen(
                    lang = lang,
                    version = BuildConfig.VERSION_NAME,
                    onBack = { showAbout = false },
                    onOpenUrl = { url -> AgentIntents.openWeb(context, url) },
                )
            }
        } else {
            val activeNavId = if (mode == AppMode.Simple && drillOrigin != null) drillOrigin!! else tab
            BrandNavigationSuite(
                destinations = destinations,
                currentId = activeNavId,
                onSelect = { next ->
                    tab = next
                    drillOrigin = null
                    state.openGuideSlug = null
                    if (next != "postos") state.selectedStationId = null
                },
                modifier = Modifier.fillMaxSize().background(brand.appBackground),
            ) {
                // BrandNavigationSuite consumes the exact pixels occupied by the bottom bar or side
                // rail, so safeDrawingPadding() here keeps bottom content clear of system bars in
                // rail layout and shrinks scroll viewports to the top edge of the IME without
                // leaving a blank gap above the keyboard.
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(brand.appBackground)
                        .safeDrawingPadding(),
                ) {
                    BrandTopBar(
                        title = stringResource(R.string.app_name),
                        subtitle = stringResource(R.string.app_subtitle),
                        mascot = Mascot.Lince,
                        askAiLabel = stringResource(R.string.ask_ai),
                        onAskAi = { state.ask(defaultAiQuestion, state.aiMode, defaultAiContext) },
                        vehicles = vehicleChips,
                        selectedVehicleId = state.garage.selectedId,
                        onSelectVehicle = { id -> if (state.garage.select(id)) state.commitGarage() },
                        onOpenGarage = { sheet = "garage" },
                        modeLabel = stringResource(if (mode == AppMode.Simple) R.string.mode_simple_label else R.string.mode_complete_label),
                        onOpenProfile = { sheet = "profile" },
                    )
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        when (tab) {
                            "carregar" -> CarregarScreen(
                                state,
                                onLocate = ::locate,
                                onRetryQuote = { state.retryQuote() },
                                onOpenStation = { id ->
                                    drillOrigin = "carregar"
                                    state.selectedStationId = id
                                    state.stationTab = "precos"
                                    tab = "postos"
                                },
                                onOpenPostos = {
                                    drillOrigin = "carregar"
                                    postosViewMode = "map"
                                    tab = "postos"
                                },
                                onOpenGarage = { sheet = "garage" },
                            )
                            "boa_hora" -> BoaHoraScreen(state, onOpenPrecos = { drillOrigin = "boa_hora"; tab = "precos" })
                            "duvidas" -> DuvidasScreen(state, onOpenGuide = { slug -> drillOrigin = "duvidas"; tab = "guias"; state.openGuideSlug = slug })
                            "postos" -> PostosScreen(
                                state,
                                viewMode = postosViewMode,
                                onViewModeChange = { postosViewMode = it },
                                onLocate = ::locate,
                            )
                            "precos" -> PrecosOmieScreen(state)
                            "guias" -> GuiasScreen(state, lang)
                            "comunidade" -> ComunidadeScreen(state, onOpenPhoto = { sheet = "photo" }, onOpenUrl = { url -> AgentIntents.openWeb(context, url) })
                        }
                    }
                }
            }
        }

        // Update banner: only when versions.json has a newer version and the person did not say "not now".
        val updateVersion = state.update.version
        if (updateVersion != null && !state.update.later && !showAbout) {
            AlertDialog(
                onDismissRequest = {
                    graph.directUpdater.later(true)
                    state.update = graph.directUpdater.state
                },
                title = { Text(stringResource(R.string.update_available, updateVersion)) },
                text = { Text(stringResource(if (state.update.failed) R.string.update_failed else R.string.app_subtitle)) },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { runCatching { graph.directUpdater.install() } }
                            state.update = graph.directUpdater.state
                        }
                    }) { Text(stringResource(R.string.update_install)) }
                },
                dismissButton = {
                    TextButton(onClick = {
                        graph.directUpdater.later(true)
                        state.update = graph.directUpdater.state
                    }) { Text(stringResource(R.string.update_later)) }
                },
            )
        }

        when (sheet) {
            "profile" -> ModalBottomSheet(onDismissRequest = { sheet = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                ProfileSheetContent(
                    mode = mode,
                    onModeChange = { chosen ->
                        state.mode = chosen
                        graph.settings.mode = chosen
                        tab = if (chosen == AppMode.Simple) "carregar" else "postos"
                        drillOrigin = null
                        state.openGuideSlug = null
                        state.selectedStationId = null
                    },
                    theme = state.theme,
                    onThemeChange = { value ->
                        state.theme = value
                        graph.settings.theme = value
                        applyThemeMode(context, value)
                    },
                    highContrast = state.highContrast,
                    onHighContrastChange = { value -> state.highContrast = value; graph.settings.highContrast = value },
                    language = bcp47Of(state.language),
                    onLanguageChange = { tag ->
                        state.language = tag
                        graph.settings.applyLanguage(context, tag)
                        // On Android 13+ MainActivity handles locale|layoutDirection in-place with
                        // zero recreation flash; older APIs still need recreate() to swap strings.
                        if (Build.VERSION.SDK_INT < 33) {
                            sheet = null
                            findActivity(context)?.recreate()
                        }
                    },
                    onOpenAbout = { sheet = null; showAbout = true },
                )
            }
            "garage" -> ModalBottomSheet(onDismissRequest = { sheet = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                GarageSheet(state, onClose = { sheet = null })
            }
            "photo" -> ModalBottomSheet(onDismissRequest = { sheet = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                PhotoSheet(state, onOpenUrl = { url -> AgentIntents.openWeb(context, url) })
            }
        }

        if (state.aiOpen) {
            AgentLauncherSheet(
                prompt = state.prompt(),
                mode = state.aiMode,
                onModeChange = { state.aiMode = it },
                onDismiss = { state.aiOpen = false },
                onLaunch = { app ->
                    if (!AgentIntents.launch(context, app, state.prompt())) AgentIntents.copy(context, state.prompt())
                    state.aiOpen = false
                },
                onShare = {
                    if (!AgentIntents.shareChooser(context, state.prompt())) AgentIntents.copy(context, state.prompt())
                    state.aiOpen = false
                },
                onCopy = {
                    AgentIntents.copy(context, state.prompt())
                    state.aiOpen = false
                },
            )
        }
    }
}

private fun defaultQuestionRes(tab: String): Int = when (tab) {
    "carregar" -> R.string.ai_q_carregar
    "boa_hora" -> R.string.ai_q_boa_hora
    "duvidas" -> R.string.ai_q_duvidas
    "precos" -> R.string.ai_q_precos
    "guias" -> R.string.ai_q_guias
    "comunidade" -> R.string.ai_q_comunidade
    else -> R.string.ai_q_default
}
