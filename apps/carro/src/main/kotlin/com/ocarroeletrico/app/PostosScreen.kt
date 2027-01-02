package com.ocarroeletrico.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ocarroeletrico.core.common.metresBetween
import com.ocarroeletrico.core.network.ChargerSite
import com.ocarroeletrico.core.network.GridCell15km
import com.ocarroeletrico.core.network.StationListItem
import com.ocarroeletrico.core.network.groupColocatedStations
import com.ocarroeletrico.core.oop.linksFor
import com.ocarroeletrico.core.pricing.QuoteOption
import com.ocarroeletrico.core.pricing.SiteQuote
import com.ocarroeletrico.core.voltaria.VoltariaSearch
import com.ocarroeletrico.uikit.AgentIntents
import com.ocarroeletrico.uikit.BrandCard
import com.ocarroeletrico.uikit.BrandListDetail
import com.ocarroeletrico.uikit.BrandPalette
import com.ocarroeletrico.uikit.BrandSearchField
import com.ocarroeletrico.uikit.LocalBrandColors
import com.ocarroeletrico.uikit.Mascot
import com.ocarroeletrico.uikit.MascotImage
import com.ocarroeletrico.uikit.MascotSize
import com.ocarroeletrico.uikit.StatusPill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private data class StationListModel(
    val totalCount: Int = 0,
    val items: List<StationListItem> = emptyList(),
    val searchLead: ChargerSite? = null,
    val ready: Boolean = false,
)

/** Complete mode, tab 1: stations from Postos PT, priced by ohmigo's single engine. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostosScreen(
    state: CarroState,
    viewMode: String,
    onViewModeChange: (String) -> Unit,
    onLocate: () -> Unit,
) {
    val lang = state.lang()
    var query by rememberSaveable { mutableStateOf("") }
    var sortCheapest by rememberSaveable { mutableStateOf(true) }
    var onlyFree by rememberSaveable { mutableStateOf(false) }
    var onlyDc by rememberSaveable { mutableStateOf(false) }
    var onlyQuest by rememberSaveable { mutableStateOf(false) }
    var expandedGroups by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val listState = rememberLazyListState()
    val mapState = rememberPostosMapState(state.position)
    val selectedId = state.selectedStationId

    val chargers = state.chargers
    val quoteById = state.quotesById
    val position = state.position
    val cell = remember(position) { position?.let { GridCell15km.of(it) } }
    val activeQuoteCell = state.browseCell ?: cell
    val activeQuoteFailed = activeQuoteCell != null && activeQuoteCell in state.quoteFailedCells
    val missionIds = remember(state.missions) { state.missions.orEmpty().map { it.id }.toSet() }
    val tokens = remember(query) { VoltariaSearch.tokens(query) }
    val searchIndex by produceState(initialValue = emptyMap<String, String>(), key1 = chargers) {
        value = if (chargers == null) {
            emptyMap()
        } else {
            withContext(Dispatchers.Default) {
                chargers.sites.associate { site ->
                    site.id to VoltariaSearch.normalize(
                        listOfNotNull(site.id, site.code, site.city, site.operator, site.address, site.region).joinToString(" ")
                    )
                }
            }
        }
    }
    val stationModel by produceState(
        initialValue = StationListModel(),
        keys = arrayOf(chargers, searchIndex, tokens, cell, sortCheapest, onlyFree, onlyDc, onlyQuest, quoteById, position, missionIds, viewMode),
    ) {
        if (chargers == null) {
            value = StationListModel(ready = false)
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            // In list mode with GPS and no search query, keep the list scoped to the active 15 km
            // cell. In map mode, keep all filtered stations across Portugal so panning or zooming
            // out reveals stations outside the GPS cell.
            var pool: List<ChargerSite> = when {
                tokens.isNotEmpty() -> chargers.sites.filter { site ->
                    val haystack = searchIndex[site.id].orEmpty()
                    tokens.all { haystack.contains(it) }
                }
                viewMode == "list" && cell != null -> chargers.sites.filter { cell.contains(it.lat, it.lon) }
                else -> chargers.sites
            }
            if (onlyDc) pool = pool.filter { site -> site.points.any { it.dc && (it.kw ?: 0.0) >= 50.0 } }
            if (onlyQuest) pool = pool.filter { it.id in missionIds }
            // Pick the search quote target before the quote-dependent availability filter runs,
            // so enabling "Livres agora" with no cached quotes still quotes the searched area.
            val searchLead = if (tokens.isNotEmpty()) {
                pool.minWithOrNull(
                    compareBy<ChargerSite> { site -> position?.let { metresBetween(it, site.at) } ?: Double.MAX_VALUE }
                        .thenBy { it.id }
                )
            } else {
                null
            }
            // Only confirmed availability: "unknown" is labelled Unknown elsewhere and is not "free now".
            if (onlyFree) pool = pool.filter { quoteById[it.id]?.status == "available" }
            val sorted = if (sortCheapest) {
                pool.sortedWith(
                    compareBy<ChargerSite> { quoteById[it.id]?.best?.total ?: Double.MAX_VALUE }
                        .thenBy { site -> position?.let { metresBetween(it, site.at) } ?: Double.MAX_VALUE }
                        .thenBy { it.id }
                )
            } else {
                pool.sortedWith(
                    compareBy<ChargerSite> { site -> position?.let { metresBetween(it, site.at) } ?: Double.MAX_VALUE }
                        .thenBy { it.id }
                )
            }
            StationListModel(totalCount = sorted.size, items = groupColocatedStations(sorted), searchLead = searchLead, ready = true)
        }
    }

    // When searching without GPS, automatically quote the canonical 15 km cell of the top
    // catalogue match so prices and live status populate even when "Livres agora" is active.
    LaunchedEffect(stationModel.searchLead?.id) {
        val lead = stationModel.searchLead ?: return@LaunchedEffect
        delay(450)
        state.browseCell = GridCell15km.of(lead.at)
    }

    BrandListDetail(
        detailOpen = selectedId != null,
        onBack = { state.selectedStationId = null },
        modifier = Modifier.fillMaxSize(),
        list = {
            if (viewMode == "map") {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val shortOrLargeFont = maxHeight < 560.dp || (LocalDensity.current.fontScale >= 1.5f && maxHeight < 720.dp)
                    val mapHeight = maxOf(260.dp, maxHeight * 0.78f)
                    val containerModifier = if (shortOrLargeFont) {
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    } else {
                        Modifier.fillMaxSize()
                    }
                    Column(containerModifier) {
                        PostosControls(
                            query = query,
                            onQueryChange = { query = it },
                            sortCheapest = sortCheapest,
                            onToggleCheapest = { sortCheapest = !sortCheapest },
                            onlyFree = onlyFree,
                            onToggleFree = { onlyFree = !onlyFree },
                            onlyDc = onlyDc,
                            onToggleDc = { onlyDc = !onlyDc },
                            onlyQuest = onlyQuest,
                            onToggleQuest = {
                                val next = !onlyQuest
                                onlyQuest = next
                                if (next) state.requestMissions()
                            },
                            viewMode = viewMode,
                            onViewModeChange = onViewModeChange,
                            hasPosition = state.position != null,
                            onLocate = onLocate,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                        PostosStatusBanners(
                            state = state,
                            hasChargers = chargers != null,
                            quoteFailed = activeQuoteFailed,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                        PostosMapPane(
                            state = state,
                            mapState = mapState,
                            items = stationModel.items,
                            quoteById = quoteById,
                            searchQuery = query,
                            lang = lang,
                            onLocate = onLocate,
                            onOpenStation = { id ->
                                state.selectedStationId = id
                                state.stationTab = "precos"
                            },
                            modifier = if (shortOrLargeFont) {
                                Modifier.fillMaxWidth().height(mapHeight)
                            } else {
                                Modifier.fillMaxWidth().weight(1f)
                            },
                        )
                        if (shortOrLargeFont) Spacer(Modifier.height(16.dp))
                    }
                }
            } else {
                // Keep controls inside LazyColumn so short landscape windows at 200% font scale
                // can always scroll past the header to reach station results.
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "controls") {
                        PostosControls(
                            query = query,
                            onQueryChange = { query = it },
                            sortCheapest = sortCheapest,
                            onToggleCheapest = { sortCheapest = !sortCheapest },
                            onlyFree = onlyFree,
                            onToggleFree = { onlyFree = !onlyFree },
                            onlyDc = onlyDc,
                            onToggleDc = { onlyDc = !onlyDc },
                            onlyQuest = onlyQuest,
                            onToggleQuest = {
                                val next = !onlyQuest
                                onlyQuest = next
                                if (next) state.requestMissions()
                            },
                            viewMode = viewMode,
                            onViewModeChange = onViewModeChange,
                            hasPosition = state.position != null,
                            onLocate = onLocate,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    if (chargers != null && activeQuoteFailed) {
                        item(key = "quote_error") {
                            QuoteErrorCard(onRetry = { state.retryQuote() })
                        }
                    }
                    if (chargers == null) {
                        item(key = "offline") {
                            ChargersOfflineCard(tried = state.chargersTried, onRetry = { state.retryChargers() })
                        }
                    } else if (!stationModel.ready) {
                        item(key = "computing") {
                            BrandCard {
                                Column(Modifier.padding(14.dp)) {
                                    Text(stringResource(R.string.postos_loading), color = LocalBrandColors.current.ink)
                                }
                            }
                        }
                    } else if (stationModel.totalCount == 0) {
                        item(key = "empty") {
                            BrandCard {
                                Column(Modifier.padding(14.dp)) {
                                    Text(
                                        stringResource(if (tokens.isNotEmpty()) R.string.station_no_results else R.string.station_cell_empty),
                                        color = LocalBrandColors.current.ink,
                                    )
                                }
                            }
                        }
                    } else {
                        item(key = "count") {
                            Text(stringResource(R.string.postos_count, stationModel.totalCount), style = MaterialTheme.typography.labelMedium, color = LocalBrandColors.current.inkMuted)
                        }
                        items(items = stationModel.items, key = { it.key }) { item ->
                            when (item) {
                                is StationListItem.Single -> StationRow(
                                    site = item.site,
                                    siteQuote = quoteById[item.site.id],
                                    distance = position?.let { metresBetween(it, item.site.at) },
                                    lang = lang,
                                    onClick = {
                                        state.selectedStationId = item.site.id
                                        state.stationTab = "precos"
                                    },
                                )
                                is StationListItem.Group -> StationGroupCard(
                                    group = item,
                                    expanded = item.key in expandedGroups,
                                    quoteById = quoteById,
                                    position = position,
                                    lang = lang,
                                    onToggle = {
                                        expandedGroups = if (item.key in expandedGroups) expandedGroups - item.key else expandedGroups + item.key
                                    },
                                    onSelectStation = { id ->
                                        state.selectedStationId = id
                                        state.stationTab = "precos"
                                    },
                                )
                            }
                        }
                    }
                    item(key = "footer") {
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        },
        detail = {
            if (selectedId != null) {
                StationDetailPane(state, selectedId)
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PostosControls(
    query: String,
    onQueryChange: (String) -> Unit,
    sortCheapest: Boolean,
    onToggleCheapest: () -> Unit,
    onlyFree: Boolean,
    onToggleFree: () -> Unit,
    onlyDc: Boolean,
    onToggleDc: () -> Unit,
    onlyQuest: Boolean,
    onToggleQuest: () -> Unit,
    viewMode: String,
    onViewModeChange: (String) -> Unit,
    hasPosition: Boolean,
    onLocate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val brand = LocalBrandColors.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.postos_title),
                style = MaterialTheme.typography.titleLarge,
                color = brand.ink,
                modifier = Modifier.weight(1f),
            )
            SingleChoiceSegmentedButtonRow {
                val views = listOf("list" to R.string.postos_view_list, "map" to R.string.postos_view_map)
                views.forEachIndexed { idx, (id, labelRes) ->
                    SegmentedButton(
                        selected = viewMode == id,
                        onClick = { onViewModeChange(id) },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = views.size),
                    ) { Text(stringResource(labelRes), maxLines = 1) }
                }
            }
        }
        BrandSearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = stringResource(R.string.postos_search),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(selected = sortCheapest, onClick = onToggleCheapest, label = { Text(stringResource(R.string.filter_cheapest)) })
            FilterChip(selected = onlyFree, onClick = onToggleFree, label = { Text(stringResource(R.string.filter_free)) })
            FilterChip(selected = onlyDc, onClick = onToggleDc, label = { Text(stringResource(R.string.filter_dc)) })
            FilterChip(selected = onlyQuest, onClick = onToggleQuest, label = { Text(stringResource(R.string.filter_quest)) })
        }
        if (onlyQuest) {
            BrandCard {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MascotImage(Mascot.Oop, MascotSize.Small, decorative = true)
                    Text(
                        stringResource(R.string.filter_quest_info),
                        style = MaterialTheme.typography.bodySmall,
                        color = brand.ink,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onLocate) { Text(stringResource(R.string.where_am_i)) }
            Text(
                stringResource(if (!hasPosition) R.string.location_denied else R.string.map_caption),
                style = MaterialTheme.typography.bodySmall,
                color = brand.inkMuted,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PostosStatusBanners(
    state: CarroState,
    hasChargers: Boolean,
    quoteFailed: Boolean,
    modifier: Modifier = Modifier,
) {
    val showQuoteError = hasChargers && quoteFailed
    val showChargersOffline = !hasChargers
    if (!showQuoteError && !showChargersOffline) return
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showQuoteError) QuoteErrorCard(onRetry = { state.retryQuote() })
        if (showChargersOffline) ChargersOfflineCard(tried = state.chargersTried, onRetry = { state.retryChargers() })
    }
}

@Composable
private fun QuoteErrorCard(onRetry: () -> Unit) {
    BrandCard {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.error_generic), style = MaterialTheme.typography.bodySmall, color = LocalBrandColors.current.ink, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
    }
}

@Composable
private fun ChargersOfflineCard(tried: Boolean, onRetry: () -> Unit) {
    BrandCard {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(if (tried) R.string.postos_offline else R.string.postos_loading),
                style = MaterialTheme.typography.bodySmall,
                color = LocalBrandColors.current.ink,
                modifier = Modifier.weight(1f),
            )
            if (tried) {
                OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StationGroupCard(
    group: StationListItem.Group,
    expanded: Boolean,
    quoteById: Map<String, SiteQuote>,
    position: com.ocarroeletrico.core.common.Point?,
    lang: String,
    onToggle: () -> Unit,
    onSelectStation: (String) -> Unit,
) {
    val brand = LocalBrandColors.current
    val lead = group.lead
    val nearest = position?.let { p -> group.sites.minOfOrNull { metresBetween(p, it.at) } }
    val bestQuote = group.sites.mapNotNull { quoteById[it.id]?.best }.filter { it.total != null }.minByOrNull { it.total!! }
    val anyAvailable = group.sites.any { quoteById[it.id]?.status == "available" }
    val stateLabel = stringResource(if (expanded) R.string.station_group_expanded else R.string.station_group_collapsed)

    BrandCard {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .semantics { stateDescription = stateLabel }
                    .clickable(role = Role.Button, onClick = onToggle),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(group.operator, style = MaterialTheme.typography.titleMedium, color = brand.ink)
                        Text(
                            listOfNotNull(lead.address, lead.city).joinToString(" · ").ifBlank { lead.id },
                            style = MaterialTheme.typography.bodySmall,
                            color = brand.inkMuted,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        val bestTotal = bestQuote?.total
                        if (bestTotal != null) {
                            Text(formatEur(bestTotal, lang), style = MaterialTheme.typography.titleMedium, color = brand.ink(BrandPalette.ohmigo), fontWeight = FontWeight.Bold)
                            bestQuote.label?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = brand.inkMuted) }
                        }
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusPill(stringResource(R.string.postos_count, group.sites.size), BrandPalette.carro)
                    if (nearest != null) {
                        StatusPill(
                            if (nearest < 1000) stringResource(R.string.simple_km_away_m, nearest.roundToInt())
                            else stringResource(R.string.simple_km_away, formatDecimal(nearest / 1000.0, 1, lang)),
                            BrandPalette.nap,
                        )
                    }
                    StatusPill(
                        stringResource(
                            if (group.dc) R.string.station_connector_dc else R.string.station_connector_ac,
                            "${group.maxKw} kW",
                        ),
                        if (group.dc) BrandPalette.nap else BrandPalette.voltaria,
                    )
                    if (anyAvailable) StatusPill(stringResource(R.string.status_available), BrandPalette.ohmigo)
                }
                Text(
                    if (expanded) stringResource(R.string.station_group_hide) else stringResource(R.string.station_group_show, group.sites.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = brand.ink(BrandPalette.carro),
                    fontWeight = FontWeight.Bold,
                )
            }
            if (expanded) {
                HorizontalDivider(color = brand.line)
                for (site in group.sites) {
                    val sq = quoteById[site.id]
                    val dist = position?.let { metresBetween(it, site.at) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable(role = Role.Button) { onSelectStation(site.id) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(site.id, style = MaterialTheme.typography.bodyMedium, color = brand.ink, fontWeight = FontWeight.Bold)
                            if (dist != null) {
                                Text(
                                    if (dist < 1000) stringResource(R.string.simple_km_away_m, dist.roundToInt())
                                    else stringResource(R.string.simple_km_away, formatDecimal(dist / 1000.0, 1, lang)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = brand.inkMuted,
                                )
                            }
                        }
                        sq?.status?.let { status ->
                            val (label, accent) = when (status) {
                                "available" -> R.string.status_available to BrandPalette.ohmigo
                                "unknown" -> R.string.status_unknown to BrandPalette.oop
                                "charging" -> R.string.status_charging to BrandPalette.voltaria
                                "outOfOrder", "inoperative" -> R.string.status_down to BrandPalette.carro
                                else -> R.string.status_other to BrandPalette.oop
                            }
                            StatusPill(stringResource(label), accent)
                        }
                        sq?.best?.total?.let { total ->
                            Text(formatEur(total, lang), style = MaterialTheme.typography.titleSmall, color = brand.ink(BrandPalette.ohmigo), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StationRow(site: ChargerSite, siteQuote: SiteQuote?, distance: Double?, lang: String, onClick: () -> Unit) {
    val brand = LocalBrandColors.current
    val maxDc = site.points.filter { it.dc }.maxOfOrNull { it.kw ?: 0.0 }
    val maxAc = site.points.filter { !it.dc }.maxOfOrNull { it.kw ?: 0.0 }
    BrandCard(Modifier.clickable(onClick = onClick)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(site.operator ?: stringResource(R.string.station_operator_unknown), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                    Text(
                        listOfNotNull(site.address, site.city).joinToString(" · ").ifBlank { site.id },
                        style = MaterialTheme.typography.bodySmall,
                        color = brand.inkMuted,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    val best = siteQuote?.best
                    val bestTotal = best?.total
                    if (bestTotal != null) {
                        Text(formatEur(bestTotal, lang), style = MaterialTheme.typography.titleMedium, color = brand.ink(BrandPalette.ohmigo), fontWeight = FontWeight.Bold)
                        best.label?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = brand.inkMuted) }
                    } else {
                        Text(site.id, style = MaterialTheme.typography.labelSmall, color = brand.inkMuted)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (distance != null) {
                    StatusPill(
                        if (distance < 1000) stringResource(R.string.simple_km_away_m, distance.roundToInt())
                        else stringResource(R.string.simple_km_away, formatDecimal(distance / 1000.0, 1, lang)),
                        BrandPalette.nap,
                    )
                }
                if (maxDc != null && maxDc > 0) StatusPill(stringResource(R.string.station_connector_dc, "${formatDecimal(maxDc, 0, lang)} kW"), BrandPalette.nap)
                if (maxAc != null && maxAc > 0) StatusPill(stringResource(R.string.station_connector_ac, "${formatDecimal(maxAc, 0, lang)} kW"), BrandPalette.voltaria)
                siteQuote?.status?.let { status ->
                    val (label, accent) = when (status) {
                        "available" -> R.string.status_available to BrandPalette.ohmigo
                        "unknown" -> R.string.status_unknown to BrandPalette.oop
                        "charging" -> R.string.status_charging to BrandPalette.voltaria
                        "outOfOrder", "inoperative" -> R.string.status_down to BrandPalette.carro
                        else -> R.string.status_other to BrandPalette.oop
                    }
                    StatusPill(stringResource(label), accent)
                }
            }
        }
    }
}

@Composable
private fun StationDetailPane(state: CarroState, siteId: String) {
    val lang = state.lang()
    val brand = LocalBrandColors.current
    val context = LocalContext.current
    val site = state.chargers?.site(siteId)
    val siteCell = remember(site) { site?.let { GridCell15km.of(it.at) } }
    val siteQuote = state.quotesById[siteId]
    val siteQuoteLoading = state.quoteLoadingSiteId == siteId || (siteCell != null && siteCell in state.quoteLoadingCells)
    val siteQuoteFailed = siteId in state.quoteFailedSiteIds || (siteCell != null && siteCell in state.quoteFailedCells)
    val position = state.position

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { state.selectedStationId = null }) { Text("← " + stringResource(R.string.back)) }
        }
        Text(site?.operator ?: stringResource(R.string.station_operator_unknown), style = MaterialTheme.typography.headlineSmall, color = brand.ink)
        Text(
            listOfNotNull(site?.address, site?.city, siteId).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = brand.inkMuted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (site != null && position != null) {
                val d = metresBetween(position, site.at)
                StatusPill(
                    if (d < 1000) stringResource(R.string.simple_km_away_m, d.roundToInt()) else stringResource(R.string.simple_km_away, formatDecimal(d / 1000.0, 1, lang)),
                    BrandPalette.nap,
                )
            }
            site?.points?.maxOfOrNull { it.kw ?: 0.0 }?.takeIf { it > 0 }?.let { kw ->
                StatusPill("${formatDecimal(kw, 0, lang)} kW", BrandPalette.nap)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = state.stationTab == "precos", onClick = { state.stationTab = "precos" }, label = { Text(stringResource(R.string.station_tab_prices)) })
            FilterChip(selected = state.stationTab == "comentarios", onClick = { state.stationTab = "comentarios" }, label = { Text(stringResource(R.string.station_tab_comments)) })
        }

        if (state.stationTab == "precos") {
            if (siteQuote == null && siteQuoteLoading) {
                BrandCard { Column(Modifier.padding(14.dp)) { Text(stringResource(R.string.loading), color = brand.ink) } }
            } else if (siteQuote == null && siteQuoteFailed) {
                BrandCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.error_generic), color = brand.ink)
                        OutlinedButton(onClick = { state.retryQuote() }) { Text(stringResource(R.string.retry)) }
                    }
                }
            } else if (siteQuote == null) {
                BrandCard { Column(Modifier.padding(14.dp)) { Text(stringResource(R.string.station_no_price), color = brand.ink) } }
            } else if (!siteQuote.found) {
                BrandCard { Column(Modifier.padding(14.dp)) { Text(stringResource(R.string.station_not_found), color = brand.ink) } }
            } else if (siteQuote.best == null) {
                BrandCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.station_no_price), color = brand.ink)
                        for (line in siteQuote.assumptions) Text(line, style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                    }
                }
            } else {
                val split = siteQuote.split(state.wallet.myTariffIds())
                BrandCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusPill(stringResource(R.string.simple_best_now), BrandPalette.ohmigo)
                            siteQuote.status?.let { status ->
                                StatusPill(
                                    stringResource(
                                        when (status) {
                                            "available" -> R.string.status_available
                                            "unknown" -> R.string.status_unknown
                                            "charging" -> R.string.status_charging
                                            "outOfOrder", "inoperative" -> R.string.status_down
                                            else -> R.string.status_other
                                        }
                                    ),
                                    BrandPalette.nap,
                                )
                            }
                        }
                        siteQuote.best?.total?.let { bestTotal ->
                            Text(formatEur(bestTotal, lang), style = MaterialTheme.typography.headlineMedium, color = brand.ink)
                        }
                        val minutes = (siteQuote.session?.get("minutes") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()?.roundToInt()
                        val kwh = (siteQuote.session?.get("kwhBilled") as? kotlinx.serialization.json.JsonPrimitive)?.content
                        if (minutes != null && kwh != null) {
                            Text(
                                stringResource(R.string.station_kwh_min, formatDecimal(kwh.toDoubleOrNull() ?: 0.0, 1, lang), minutes.toString()),
                                style = MaterialTheme.typography.bodyMedium,
                                color = brand.inkMuted,
                            )
                        }
                        siteQuote.best!!.label?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = brand.ink) }
                        if (state.garage.selectedVehicle == null) {
                            Text(stringResource(R.string.station_ref_car_note), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                        }
                        for (line in siteQuote.assumptions) Text(line, style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                    }
                }

                BrandCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.station_pay_with_wallet), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                        if (split.yours.isEmpty()) {
                            Text(stringResource(R.string.wallet_empty), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                        } else {
                            for (option in split.yours) OptionRow(option, lang, yours = true)
                        }
                    }
                }

                BrandCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.station_other_options), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                        split.savingOutside?.let {
                            StatusPill(stringResource(R.string.station_saving_outside, formatDecimal(split.savingEur, 2, lang)), BrandPalette.ohmigo)
                        }
                        for (option in split.others) OptionRow(option, lang, yours = false)
                        if (split.others.isEmpty() && split.yours.isEmpty()) {
                            for (option in siteQuote.options) OptionRow(option, lang, yours = false)
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = { AgentIntents.openWeb(context, linksFor(siteId, lang == "en").page) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.station_open_oop)) }
            val stationPriceSummary = listOfNotNull(siteQuote?.best?.label, siteQuote?.best?.total?.let { formatEur(it, lang) }).joinToString(" ")
            val stationQuestion = stringResource(R.string.ai_q_station, siteId, site?.city ?: "Portugal", stationPriceSummary).trim()
            val stationContext = stringResource(R.string.ai_context_station)
            TextButton(onClick = {
                state.ask(
                    stationQuestion,
                    com.ocarroeletrico.core.common.PromptMode.Completo,
                    stationContext,
                )
            }) { Text(stringResource(R.string.ask_ai)) }
        } else {
            val page = state.comments[siteId]
            if (page == null && siteId in state.commentErrors) {
                BrandCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.error_generic), color = brand.ink)
                        OutlinedButton(onClick = { state.retryComments(siteId) }) { Text(stringResource(R.string.retry)) }
                    }
                }
            } else if (page == null) {
                BrandCard { Column(Modifier.padding(14.dp)) { Text(stringResource(R.string.loading), color = brand.ink) } }
            } else if (page.comments.isEmpty()) {
                BrandCard { Column(Modifier.padding(14.dp)) { Text(stringResource(R.string.station_comments_none), color = brand.ink) } }
            } else {
                for (comment in page.comments) {
                    BrandCard {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(comment.author ?: "olh'o'posto", style = MaterialTheme.typography.titleSmall, color = brand.ink)
                            comment.createdAt?.let { Text(it.take(10), style = MaterialTheme.typography.labelSmall, color = brand.inkMuted) }
                            Text(comment.text, style = MaterialTheme.typography.bodyMedium, color = brand.ink)
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = { AgentIntents.openWeb(context, linksFor(siteId, lang == "en").page + "#comentarios") },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.station_open_oop)) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun OptionRow(option: QuoteOption, lang: String, yours: Boolean) {
    val brand = LocalBrandColors.current
    val kindLabel = when (option.kind) {
        "ceme" -> R.string.option_kind_ceme
        "adhoc" -> R.string.option_kind_adhoc
        "direct" -> R.string.option_kind_direct
        "opc_direct" -> R.string.option_kind_opc_direct
        else -> null
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(option.label ?: option.tariffId ?: option.offerId ?: "", style = MaterialTheme.typography.bodyMedium, color = brand.ink)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (kindLabel != null) Text(stringResource(kindLabel), style = MaterialTheme.typography.labelSmall, color = brand.inkMuted)
                if (yours || option.yours == true) StatusPill(stringResource(R.string.option_yours), BrandPalette.ohmigo)
            }
        }
        option.total?.let {
            Text(formatEur(it, lang), style = MaterialTheme.typography.titleSmall, color = brand.ink, fontWeight = FontWeight.Bold)
        }
    }
}
