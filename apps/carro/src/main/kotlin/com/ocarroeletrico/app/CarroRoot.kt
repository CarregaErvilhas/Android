package com.ocarroeletrico.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.ocarroeletrico.core.common.AgentPrompts
import com.ocarroeletrico.core.common.Point
import com.ocarroeletrico.core.common.PromptMode
import com.ocarroeletrico.core.network.ChargerSet
import com.ocarroeletrico.core.network.GridCell15km
import com.ocarroeletrico.core.oop.CommentPage
import com.ocarroeletrico.core.oop.Place
import com.ocarroeletrico.core.pricing.QuoteResponse
import com.ocarroeletrico.core.pricing.SimulateResponse
import com.ocarroeletrico.core.pricing.Wallet
import com.ocarroeletrico.core.pricing.Garage
import com.ocarroeletrico.core.voltaria.VoltariaBundle
import com.ocarroeletrico.uikit.AgentIntents
import com.ocarroeletrico.uikit.AgentLauncherSheet
import com.ocarroeletrico.uikit.AppMode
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
import com.ocarroeletrico.uikit.ThemeChoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** All UI state of the driver app. Position and live data stay in memory, never in preferences. */
class CarroState(val graph: AppGraph) {
    var mode by mutableStateOf(graph.settings.mode)
    var theme by mutableStateOf(graph.settings.theme)
    var highContrast by mutableStateOf(graph.settings.highContrast)
    var language by mutableStateOf(graph.settings.language)
    var bundle by mutableStateOf(graph.loadBundle())
    var garage by mutableStateOf(graph.loadGarage())
    var wallet by mutableStateOf(graph.loadWallet())

    // RAM only: the position never touches disk.
    var position by mutableStateOf<Point?>(null)
    var chargers by mutableStateOf<ChargerSet?>(null)
    var chargersTried by mutableStateOf(false)
    var quote by mutableStateOf<QuoteResponse?>(null)
    var quoteTried by mutableStateOf(false)
    var quoteFailed by mutableStateOf(false)

    var omie by mutableStateOf(OmieSnapshot())
    var omieTried by mutableStateOf(false)
    var simKwh by mutableStateOf(38)
    var sim by mutableStateOf<SimulateResponse?>(null)
    var simTried by mutableStateOf(false)

    var missions by mutableStateOf<List<Place>?>(null)
    var missionsTried by mutableStateOf(false)
    var selectedStationId by mutableStateOf<String?>(null)
    var stationTab by mutableStateOf("precos")
    var comments by mutableStateOf<Map<String, CommentPage?>>(emptyMap())
    var openGuideSlug by mutableStateOf<String?>(null)
    var update by mutableStateOf(graph.directUpdater.state)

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

    fun saveGarage() = graph.saveGarage(garage)
    fun saveWallet() = graph.saveWallet(wallet)

    /** Saves and swaps in a fresh Garage instance so Compose recomposes the selection. */
    fun commitGarage() {
        saveGarage()
        garage = Garage(garage.all, garage.selectedId)
    }
}

private fun hasLocation(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/** Foreground last known position from Android's own LocationManager. Never stored, never sent. */
private fun lastKnown(context: Context): Point? {
    if (!hasLocation(context)) return null
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)) {
        val location = runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        if (location != null) return Point(location.latitude, location.longitude)
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CarroRoot(graph: AppGraph) {
    val state = remember { CarroState(graph) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lang = state.lang()

    BrandTheme(theme = state.theme, highContrast = state.highContrast) {
        if (state.mode == null) {
            ModeOnboarding(onChosen = { chosen ->
                state.mode = chosen
                graph.settings.mode = chosen
            })
            return@BrandTheme
        }
        val brand = LocalBrandColors.current
        val mode = state.mode ?: AppMode.Simple
        var tab by remember { mutableStateOf(if (mode == AppMode.Simple) "carregar" else "postos") }
        var sheet by remember { mutableStateOf<String?>(null) }
        var showAbout by remember { mutableStateOf(false) }

        // Location is asked only when the person taps "Onde estou".
        val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            if (grants.values.any { it }) state.position = lastKnown(context)
        }
        fun locate() {
            if (hasLocation(context)) {
                state.position = lastKnown(context)
                if (state.position == null) permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            } else {
                permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
        }

        // On open only: sweep the cache, refresh Voltaria weekly, check versions.json on schedule.
        LaunchedEffect(Unit) {
            withContext(Dispatchers.IO) {
                graph.settings.installedAt(BuildConfig.VERSION_NAME)
                when (val result = graph.refreshVoltaria()) {
                    is com.ocarroeletrico.core.voltaria.RefreshResult.Updated -> state.bundle = result.bundle
                    else -> Unit
                }
                state.update = graph.directUpdater.checkOnOpen()
            }
            if (hasLocation(context)) state.position = lastKnown(context)
        }

        // Android's installer answers come back through InstallResults.
        DisposableEffect(Unit) {
            InstallResults.listener = { intent ->
                graph.directUpdater.answer(intent)
                state.update = graph.directUpdater.state
            }
            onDispose { InstallResults.listener = null }
        }
        val confirm = state.update.confirm
        LaunchedEffect(confirm) {
            if (confirm != null) {
                runCatching { context.startActivity(confirm) }
                graph.directUpdater.asked()
                state.update = graph.directUpdater.state
            }
        }

        // Chargers: downloaded whole into RAM when the Complete mode or a location needs them.
        LaunchedEffect(mode, state.position) {
            if ((mode == AppMode.Complete || state.position != null) && state.chargers == null && !state.chargersTried) {
                state.chargersTried = true
                state.chargers = withContext(Dispatchers.IO) { graph.loadChargers() }
            }
        }

        // Quote for the canonical 15 km cell batch around the person (never the position itself).
        LaunchedEffect(state.position, state.chargers, state.garage.selectedId, state.garage.all, state.wallet.all, lang) {
            val pos = state.position ?: return@LaunchedEffect
            val chargers = state.chargers ?: return@LaunchedEffect
            val vehicle = state.garage.selectedVehicle ?: return@LaunchedEffect
            val batch = GridCell15km.batchFor(chargers.sites, pos.lat, pos.lon)
            if (batch.isEmpty()) {
                state.quote = null
                state.quoteTried = true
                return@LaunchedEffect
            }
            state.quoteTried = false
            val result = withContext(Dispatchers.IO) {
                graph.quoteFor(batch, vehicle.quoteCar(), state.wallet, lang)
            }
            state.quote = result
            state.quoteFailed = result == null
            state.quoteTried = true
        }

        // OMIE + simulator only when their screens are open.
        LaunchedEffect(tab) {
            if ((tab == "boa_hora" || tab == "precos") && !state.omieTried) {
                state.omieTried = true
                state.omie = withContext(Dispatchers.IO) { graph.loadOmie() }
            }
        }
        LaunchedEffect(tab, state.simKwh) {
            if (tab == "precos") {
                val result = withContext(Dispatchers.IO) { graph.simulate(state.simKwh) }
                state.sim = result
                state.simTried = true
            }
        }

        // Community: missions and station comments load only when opened.
        LaunchedEffect(tab) {
            if (tab == "comunidade" && !state.missionsTried) {
                state.missionsTried = true
                state.missions = withContext(Dispatchers.IO) { graph.missions() }
            }
        }
        LaunchedEffect(tab, state.selectedStationId, state.stationTab) {
            val id = state.selectedStationId
            if (tab == "postos" && id != null && state.stationTab == "comentarios" && id !in state.comments) {
                val page = withContext(Dispatchers.IO) { graph.comments(id) }
                state.comments = state.comments + (id to page)
            }
        }

        val destinations = if (mode == AppMode.Simple) {
            listOf(
                NavDest("carregar", stringResource(R.string.tab_carregar), R.drawable.ic_nav_charge),
                NavDest("boa_hora", stringResource(R.string.tab_boa_hora), R.drawable.ic_nav_time),
                NavDest("duvidas", stringResource(R.string.tab_duvidas), R.drawable.ic_nav_help),
            )
        } else {
            listOf(
                NavDest("postos", stringResource(R.string.tab_postos), R.drawable.ic_nav_map),
                NavDest("precos", stringResource(R.string.tab_precos), R.drawable.ic_nav_omie),
                NavDest("guias", stringResource(R.string.tab_guias), R.drawable.ic_nav_book),
                NavDest("comunidade", stringResource(R.string.tab_comunidade), R.drawable.ic_nav_community),
            )
        }

        if (showAbout) {
            AboutScreen(
                lang = lang,
                version = BuildConfig.VERSION_NAME,
                onBack = { showAbout = false },
                onOpenUrl = { url -> AgentIntents.openWeb(context, url) },
            )
        } else {
            BrandNavigationSuite(
                destinations = destinations,
                currentId = tab,
                onSelect = { next ->
                    tab = next
                    state.openGuideSlug = null
                    if (next != "postos") state.selectedStationId = null
                },
                modifier = Modifier.fillMaxSize().background(brand.appBackground),
            ) {
                Column(Modifier.fillMaxSize().background(brand.appBackground).safeDrawingPadding()) {
                    BrandTopBar(
                        title = stringResource(R.string.app_name),
                        subtitle = stringResource(R.string.app_subtitle),
                        mascot = Mascot.Carro,
                        askAiLabel = stringResource(R.string.ask_ai),
                        onAskAi = { state.ask(defaultQuestion(tab), state.aiMode, null) },
                        vehicles = state.garage.all,
                        selectedVehicleId = state.garage.selectedId,
                        onSelectVehicle = { id -> if (state.garage.select(id)) state.commitGarage() },
                        onOpenGarage = { sheet = "garage" },
                        modeLabel = stringResource(if (mode == AppMode.Simple) R.string.mode_simple_label else R.string.mode_complete_label),
                        onOpenProfile = { sheet = "profile" },
                    )
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        when (tab) {
                            "carregar" -> CarregarScreen(state, onLocate = ::locate, onOpenStation = { id -> state.selectedStationId = id; state.stationTab = "precos"; tab = "postos" }, onOpenGarage = { sheet = "garage" })
                            "boa_hora" -> BoaHoraScreen(state, onOpenPrecos = { tab = "precos" })
                            "duvidas" -> DuvidasScreen(state, onOpenGuide = { slug -> tab = "guias"; state.openGuideSlug = slug })
                            "postos" -> PostosScreen(state, onLocate = ::locate)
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
                onDismissRequest = { },
                title = { Text(stringResource(R.string.update_available, updateVersion)) },
                text = { Text(stringResource(R.string.app_subtitle)) },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { graph.directUpdater.install() }
                            state.update = graph.directUpdater.state
                            if (!ok) Unit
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
                        state.openGuideSlug = null
                        state.selectedStationId = null
                    },
                    theme = state.theme,
                    onThemeChange = { value -> state.theme = value; graph.settings.theme = value },
                    highContrast = state.highContrast,
                    onHighContrastChange = { value -> state.highContrast = value; graph.settings.highContrast = value },
                    language = bcp47Of(state.language),
                    onLanguageChange = { tag ->
                        state.language = tag
                        graph.settings.applyLanguage(context, tag)
                        sheet = null
                    },
                    onOpenAbout = { sheet = null; showAbout = true },
                )
            }
            "garage" -> ModalBottomSheet(onDismissRequest = { sheet = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                GarageSheet(state, onClose = { sheet = null })
            }
            "photo" -> ModalBottomSheet(onDismissRequest = { sheet = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                PhotoSheet(state)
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

private fun defaultQuestion(tab: String): String = when (tab) {
    "carregar" -> "Como escolho onde carregar o meu carro elétrico em Portugal?"
    "boa_hora" -> "Quando é que a eletricidade está mais barata para carregar o carro?"
    "duvidas" -> "O que preciso de saber para carregar um carro elétrico em casa e na rua?"
    "precos" -> "Qual é a diferença entre um tarifário CEME fixo e um indexado ao OMIE?"
    "guias" -> "O que diz a lei portuguesa sobre carregar um carro elétrico em casa?"
    "comunidade" -> "Como posso ajudar a comunidade olh'o'posto?"
    else -> "Ajuda-me com o meu carro elétrico em Portugal."
}
