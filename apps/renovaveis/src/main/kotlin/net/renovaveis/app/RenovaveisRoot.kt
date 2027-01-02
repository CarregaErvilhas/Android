package net.renovaveis.app

import android.app.Activity
import android.app.Application
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.LocaleList
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ocarroeletrico.core.common.AgentPrompts
import com.ocarroeletrico.core.common.CacheJanitor
import com.ocarroeletrico.core.common.EtagClient
import com.ocarroeletrico.core.common.JvmHttpTransport
import com.ocarroeletrico.core.common.PromptMode
import com.ocarroeletrico.core.voltaria.RefreshResult
import com.ocarroeletrico.core.voltaria.VoltariaBundle
import com.ocarroeletrico.core.voltaria.VoltariaStore
import com.ocarroeletrico.core.voltaria.VoltariaUpdater
import com.ocarroeletrico.uikit.AgentIntents
import com.ocarroeletrico.uikit.AgentLauncherSheet
import com.ocarroeletrico.uikit.BrandNavigationSuite
import com.ocarroeletrico.uikit.BrandPalette
import com.ocarroeletrico.uikit.BrandTheme
import com.ocarroeletrico.uikit.LocalBrandColors
import com.ocarroeletrico.uikit.Mascot
import com.ocarroeletrico.uikit.MascotImage
import com.ocarroeletrico.uikit.MascotSize
import com.ocarroeletrico.uikit.NavDest
import com.ocarroeletrico.uikit.ThemeChoice
import com.ocarroeletrico.uikit.applyThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Renováveis' small graph: guides, theme and the weekly Voltaria refresh. No location, no pricing clients. */
class RenovaveisGraph(val app: Application) {
    val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val cache = CacheJanitor(File(app.cacheDir, "janitor"))
    val transport = JvmHttpTransport("Renovaveis-Android/${BuildConfig.VERSION_NAME}")
    val etagClient = EtagClient(transport)
    /** The app identity in its Voltaria bundle; a bundle for another app is refused. */
    val appId: String = "renovaveis"
    // Android's aapt2 strips `.gz` and decompresses `assets/*.gz` into `*.json` inside the APK.
    private val seed: ByteArray by lazy {
        runCatching { app.assets.open("voltaria-bundle-v1.json").use { it.readBytes() } }
            .getOrElse { app.assets.open("voltaria-bundle-v1.json.gz").use { it.readBytes() } }
    }
    val store: VoltariaStore by lazy { VoltariaStore(File(app.filesDir, "voltaria"), seed, expectedApp = appId) }
    val updater: VoltariaUpdater by lazy { VoltariaUpdater(store, etagClient, appId) }
    val state: RenovaveisState by lazy { RenovaveisState(this, app) }

    fun loadBundle(): VoltariaBundle = store.load()
    fun refresh(): RefreshResult = updater.refreshIfDue()
}

class RenovaveisState(val graph: RenovaveisGraph, private val context: Context) {
    var theme by mutableStateOf(graph.prefs.getString("theme", null)?.let { runCatching { ThemeChoice.valueOf(it) }.getOrNull() } ?: ThemeChoice.System)
    var highContrast by mutableStateOf(graph.prefs.getBoolean("highContrast", false))
    var language by mutableStateOf<String?>(readLanguageTag())
    var bundle by mutableStateOf(VoltariaBundle.empty(graph.appId))
    var diskLoaded by mutableStateOf(false)
    var aiQuestion by mutableStateOf("")
    var aiContext by mutableStateOf<String?>(null)
    var aiMode by mutableStateOf(PromptMode.Eli5)
    var aiOpen by mutableStateOf(false)

    /** From Android 13 the system's per-app language is authoritative (it can be changed in Android settings). */
    fun readLanguageTag(): String? {
        if (Build.VERSION.SDK_INT >= 33) {
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            return if (locales == null || locales.isEmpty) null else locales[0].toLanguageTag()
        }
        return graph.prefs.getString("language", null)
    }

    fun lang(): String {
        val l = language ?: java.util.Locale.getDefault().language
        return if (l.lowercase().startsWith("pt")) "pt" else "en"
    }

    fun bcp47(): String = if (lang() == "pt") "pt-PT" else "en-GB"
    fun prompt(defaultQuestion: String): String = AgentPrompts.prompt(aiMode, aiQuestion.ifBlank { defaultQuestion }, bcp47(), aiContext)

    // Names differ from the property setters (setTheme/setHighContrast), which would clash on the JVM.
    fun updateTheme(value: ThemeChoice) {
        theme = value
        graph.prefs.edit().putString("theme", value.name).apply()
        applyThemeMode(context, value)
    }

    fun updateHighContrast(value: Boolean) {
        highContrast = value
        graph.prefs.edit().putBoolean("highContrast", value).apply()
    }

    fun updateLanguage(context: Context, tag: String?) {
        language = tag
        graph.prefs.edit().putString("language", tag).apply()
        if (Build.VERSION.SDK_INT >= 33) {
            val manager = context.getSystemService(LocaleManager::class.java)
            manager.applicationLocales = if (tag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
        }
    }
}

private fun findActivity(context: Context): Activity? {
    var current: Context? = context
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RenovaveisRoot(graph: RenovaveisGraph) {
    val context = LocalContext.current
    val configLocales = LocalConfiguration.current.locales
    val state = graph.state
    LaunchedEffect(configLocales) {
        state.language = state.readLanguageTag()
    }
    val lang = state.lang()

    BrandTheme(theme = state.theme, highContrast = state.highContrast) {
        val brand = LocalBrandColors.current
        // Resolved in composable scope so the click callback never reads resources from a stale context.
        val defaultQuestion = stringResource(R.string.ai_default_question)
        // Saveable: rotating the phone keeps the tab and the guide being read.
        var tab by rememberSaveable { mutableStateOf("guias") }
        var sheet by remember { mutableStateOf<String?>(null) }
        var openGuide by rememberSaveable { mutableStateOf<String?>(null) }

        LaunchedEffect(Unit) {
            if (!state.diskLoaded) {
                state.bundle = withContext(Dispatchers.IO) {
                    runCatching { graph.loadBundle() }.getOrElse { VoltariaBundle.empty(graph.appId) }
                }
                state.diskLoaded = true
            }
            withContext(Dispatchers.IO) {
                when (val result = runCatching { graph.refresh() }.getOrNull()) {
                    is RefreshResult.Updated -> state.bundle = result.bundle
                    else -> Unit
                }
            }
        }

        BrandNavigationSuite(
            destinations = listOf(
                NavDest("guias", stringResource(R.string.tab_guias), R.drawable.ic_nav_solar),
                NavDest("apoios", stringResource(R.string.tab_apoios), R.drawable.ic_nav_tariff),
                NavDest("sobre", stringResource(R.string.tab_sobre), R.drawable.ic_nav_battery),
            ),
            currentId = tab,
            onSelect = { tab = it; openGuide = null },
            modifier = Modifier.fillMaxSize().background(brand.appBackground),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(brand.appBackground)
                    .safeDrawingPadding(),
            ) {
                // Top bar: mascot, title, Ask AI and Settings. No vehicle chip: this app is about the home.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(brand.appBackground)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MascotImage(Mascot.Renovaveis, MascotSize.Small, decorative = true)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, color = brand.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(R.string.app_subtitle), style = MaterialTheme.typography.labelMedium, color = brand.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(
                        onClick = {
                            state.aiQuestion = defaultQuestion
                            state.aiContext = null
                            state.aiMode = PromptMode.Eli5
                            state.aiOpen = true
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp, minWidth = 48.dp),
                    ) { Text(stringResource(R.string.ask_ai), fontWeight = FontWeight.Bold, maxLines = 1) }
                }
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp, minWidth = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(brand.subtle)
                            .clickable(role = Role.Button) { sheet = "settings" }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) { Text(stringResource(R.string.settings), style = MaterialTheme.typography.labelLarge, color = brand.ink) }
                }
                Column(Modifier.fillMaxWidth().weight(1f)) {
                    when (tab) {
                        "guias" -> RenovaveisGuias(state, lang, openGuide, onOpen = { openGuide = it })
                        "apoios" -> RenovaveisApoios(state, lang, onOpenUrl = { url -> AgentIntents.openWeb(context, url) })
                        else -> RenovaveisSobre(state, lang, onOpenUrl = { url -> AgentIntents.openWeb(context, url) })
                    }
                }
            }
        }

        if (sheet == "settings") {
            ModalBottomSheet(onDismissRequest = { sheet = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.settings), style = MaterialTheme.typography.titleLarge, color = brand.ink)
                    Text(stringResource(R.string.theme), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                    val themes = listOf(
                        ThemeChoice.System to R.string.theme_system,
                        ThemeChoice.Light to R.string.theme_light,
                        ThemeChoice.Dark to R.string.theme_dark,
                    )
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        themes.forEachIndexed { index, (value, label) ->
                            SegmentedButton(
                                selected = state.theme == value,
                                onClick = { state.updateTheme(value) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = themes.size),
                            ) { Text(stringResource(label), maxLines = 1) }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.high_contrast), style = MaterialTheme.typography.titleMedium, color = brand.ink, modifier = Modifier.weight(1f))
                        Switch(checked = state.highContrast, onCheckedChange = { state.updateHighContrast(it) })
                    }
                    Text(stringResource(R.string.language), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        val languages = listOf("pt-PT" to "PT", "en-GB" to "EN")
                        languages.forEachIndexed { index, (tag, label) ->
                            SegmentedButton(
                                selected = state.bcp47() == tag,
                                onClick = {
                                    state.updateLanguage(context, tag)
                                    // On Android 13+ MainActivity handles locale|layoutDirection in-place;
                                    // older APIs still need recreate() to swap string resources.
                                    if (Build.VERSION.SDK_INT < 33) {
                                        sheet = null
                                        findActivity(context)?.recreate()
                                    }
                                },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = languages.size),
                            ) { Text(label, maxLines = 1) }
                        }
                    }
                    OutlinedButton(onClick = { sheet = null }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.close)) }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }

        if (state.aiOpen) {
            val currentPrompt = state.prompt(defaultQuestion)
            AgentLauncherSheet(
                prompt = currentPrompt,
                mode = state.aiMode,
                onModeChange = { state.aiMode = it },
                onDismiss = { state.aiOpen = false },
                onLaunch = { app ->
                    if (!AgentIntents.launch(context, app, currentPrompt)) AgentIntents.copy(context, currentPrompt)
                    state.aiOpen = false
                },
                onShare = {
                    if (!AgentIntents.shareChooser(context, currentPrompt)) AgentIntents.copy(context, currentPrompt)
                    state.aiOpen = false
                },
                onCopy = {
                    AgentIntents.copy(context, currentPrompt)
                    state.aiOpen = false
                },
            )
        }
    }
}
