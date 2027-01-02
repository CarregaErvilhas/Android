package com.ocarroeletrico.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ocarroeletrico.core.common.METRES_PER_DEGREE
import com.ocarroeletrico.core.common.Point
import com.ocarroeletrico.core.common.metresBetween
import com.ocarroeletrico.core.network.BaseMap
import com.ocarroeletrico.core.network.Centre
import com.ocarroeletrico.core.network.ChargerSite
import com.ocarroeletrico.core.network.GridCell15km
import com.ocarroeletrico.core.network.STREETS_M
import com.ocarroeletrico.core.network.StationListItem
import com.ocarroeletrico.core.network.Streets
import com.ocarroeletrico.core.pricing.SiteQuote
import com.ocarroeletrico.uikit.AgentIntents
import com.ocarroeletrico.uikit.BrandCard
import com.ocarroeletrico.uikit.BrandPalette
import com.ocarroeletrico.uikit.LocalBrandColors
import com.ocarroeletrico.uikit.SiteAccent
import com.ocarroeletrico.uikit.StatusPill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

private const val DEFAULT_LAT = 39.65
private const val DEFAULT_LON = -8.10
private const val DEFAULT_NATIONAL_M = 180_000.0
private const val DEFAULT_LOCAL_M = 3_000.0
private const val MIN_RADIUS_M = 300.0
private const val MAX_RADIUS_M = 300_000.0
private const val MAX_STREETS_RADIUS_M = 5_000.0
private const val MAX_AUTO_QUOTE_RADIUS_M = 12_000.0
private const val MAX_STREET_BLOCKS = 4
private const val CLUSTER_ZOOM_THRESHOLD_M = 500.0
private const val MAX_A11Y_PIN_ACTIONS = 25
private const val OSM_COPYRIGHT_URL = "https://www.openstreetmap.org/copyright"
private const val OVERSCAN_FACTOR = 1.6f
private const val MAX_BITMAP_SIDE_PX = 2048

/**
 * Hoisted map camera and selection state so panning, zooming and active selection survive
 * opening and closing a station detail pane as well as configuration changes.
 */
@Stable
class PostosMapState(
    centerLat: Double,
    centerLon: Double,
    radiusMetres: Double,
    centeredOnPosition: Boolean,
    selectedSiteIds: List<String> = emptyList(),
    lastCenteredQuery: String = "",
) {
    var centerLat by mutableDoubleStateOf(centerLat)
    var centerLon by mutableDoubleStateOf(centerLon)
    var radiusMetres by mutableDoubleStateOf(radiusMetres)
    var centeredOnPosition by mutableStateOf(centeredOnPosition)
    var selectedSiteIds by mutableStateOf(selectedSiteIds)
    var lastCenteredQuery by mutableStateOf(lastCenteredQuery)

    companion object {
        val Saver = listSaver<PostosMapState, Any>(
            save = {
                listOf(
                    it.centerLat,
                    it.centerLon,
                    it.radiusMetres,
                    it.centeredOnPosition,
                    ArrayList(it.selectedSiteIds),
                    it.lastCenteredQuery,
                )
            },
            restore = { saved ->
                @Suppress("UNCHECKED_CAST")
                PostosMapState(
                    centerLat = saved[0] as Double,
                    centerLon = saved[1] as Double,
                    radiusMetres = saved[2] as Double,
                    centeredOnPosition = saved[3] as Boolean,
                    selectedSiteIds = (saved[4] as? List<String>).orEmpty(),
                    lastCenteredQuery = saved[5] as String,
                )
            },
        )
    }
}

@Composable
fun rememberPostosMapState(initialPosition: Point?): PostosMapState = rememberSaveable(saver = PostosMapState.Saver) {
    PostosMapState(
        centerLat = initialPosition?.lat ?: DEFAULT_LAT,
        centerLon = initialPosition?.lon ?: DEFAULT_LON,
        radiusMetres = if (initialPosition != null) DEFAULT_LOCAL_M else DEFAULT_NATIONAL_M,
        centeredOnPosition = initialPosition != null,
    )
}

private data class MapPalette(
    val land: Color,
    val water: Color,
    val motorway: Color,
    val road: Color,
    val street: Color,
    val townInk: Color,
)

private val LightMapPalette = MapPalette(
    land = Color(0xFFEDF1F9),
    water = Color(0xFFA9D3EE),
    motorway = Color(0xFF7C8CA3),
    road = Color(0xFFA5B1C2),
    street = Color(0xFFC6CEDA),
    townInk = Color(0xFF334155),
)

private val DarkMapPalette = MapPalette(
    land = Color(0xFF12161C),
    water = Color(0xFF123A56),
    motorway = Color(0xFF7F8DA0),
    road = Color(0xFF596577),
    street = Color(0xFF3B4552),
    townInk = Color(0xFFCBD5E1),
)

private val LightHcMapPalette = MapPalette(
    land = Color.White,
    water = Color(0xFFD0E8FF),
    motorway = Color.Black,
    road = Color(0xFF333333),
    street = Color(0xFF666666),
    townInk = Color.Black,
)

private val DarkHcMapPalette = MapPalette(
    land = Color.Black,
    water = Color(0xFF003366),
    motorway = Color.White,
    road = Color(0xFFCCCCCC),
    street = Color(0xFF888888),
    townInk = Color.White,
)

private data class MapViewport(
    val centerLat: Double,
    val centerLon: Double,
    val radiusMetres: Double,
    val widthPx: Int,
    val heightPx: Int,
) {
    val centre = Centre(centerLat, centerLon)
    private val minSide get() = minOf(widthPx, heightPx).coerceAtLeast(1).toFloat()
    val pxPerMetre get() = (minSide / 2f) / radiusMetres.toFloat()
    val halfWidthMetres: Double get() = (widthPx / 2.0) / pxPerMetre
    val halfHeightMetres: Double get() = (heightPx / 2.0) / pxPerMetre

    fun project(lat: Double, lon: Double): Offset = Offset(
        x = widthPx / 2f + (centre.east(lon) * pxPerMetre).toFloat(),
        y = heightPx / 2f - (centre.north(lat) * pxPerMetre).toFloat(),
    )

    fun isVisible(at: Offset, marginPx: Float = 48f): Boolean =
        at.x >= -marginPx && at.x <= widthPx + marginPx && at.y >= -marginPx && at.y <= heightPx + marginPx

    /** Larger viewport centered on this one so roads are pre-rendered beyond all four screen edges. */
    fun overscanned(): MapViewport {
        val targetW = (widthPx * OVERSCAN_FACTOR).roundToInt().coerceAtLeast(widthPx)
        val targetH = (heightPx * OVERSCAN_FACTOR).roundToInt().coerceAtLeast(heightPx)
        val capScale = minOf(
            1f,
            MAX_BITMAP_SIDE_PX.toFloat() / targetW.coerceAtLeast(1),
            MAX_BITMAP_SIDE_PX.toFloat() / targetH.coerceAtLeast(1),
        )
        return MapViewport(
            centerLat = centerLat,
            centerLon = centerLon,
            radiusMetres = radiusMetres * OVERSCAN_FACTOR,
            widthPx = (targetW * capScale).roundToInt().coerceAtLeast(1),
            heightPx = (targetH * capScale).roundToInt().coerceAtLeast(1),
        )
    }
}

private data class RenderedMap(
    val viewport: MapViewport,
    val image: ImageBitmap,
)

private data class MapRenderInput(
    val viewport: MapViewport,
    val baseMap: BaseMap?,
    val around: AroundStreets,
    val palette: MapPalette,
    val townStyle: TextStyle,
)

private data class WorldCluster(
    val key: Long,
    val items: MutableList<StationListItem>,
    var sumLat: Double,
    var sumLon: Double,
    var totalSites: Int,
) {
    val centerLat get() = sumLat / items.size
    val centerLon get() = sumLon / items.size
}

private data class MapCluster(
    val at: Offset,
    val items: List<StationListItem>,
    val centerLat: Double,
    val centerLon: Double,
    val totalSites: Int,
)

private fun StationListItem.leadSite(): ChargerSite = when (this) {
    is StationListItem.Single -> site
    is StationListItem.Group -> lead
}

private fun StationListItem.allSites(): List<ChargerSite> = when (this) {
    is StationListItem.Single -> listOf(site)
    is StationListItem.Group -> sites
}

private fun StationListItem.siteCount(): Int = when (this) {
    is StationListItem.Single -> 1
    is StationListItem.Group -> sites.size
}

private fun mapStatusLabelAndAccent(status: String): Pair<Int, SiteAccent> = when (status) {
    "available" -> R.string.status_available to BrandPalette.ohmigo
    "unknown" -> R.string.status_unknown to BrandPalette.oop
    "charging" -> R.string.status_charging to BrandPalette.voltaria
    "outOfOrder", "inoperative" -> R.string.status_down to BrandPalette.carro
    else -> R.string.status_other to BrandPalette.oop
}

/**
 * Interactive PMTiles + BaseMap station map for `PostosScreen`.
 *
 * - Renders land, water, roads, streets and town labels off the main thread onto an [ImageBitmap].
 * - Requests only whole ~15 km PMTiles blocks (never individual tiles or exact GPS coordinates),
 *   covering the full rectangular viewport on both axes.
 * - Supports pan, pinch-to-zoom, accessible +/-/recenter controls, TalkBack pin actions,
 *   clustering, group/cluster station choosers and OpenStreetMap attribution.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostosMapPane(
    state: CarroState,
    mapState: PostosMapState,
    items: List<StationListItem>,
    quoteById: Map<String, SiteQuote>,
    searchQuery: String,
    lang: String,
    onLocate: () -> Unit,
    onOpenStation: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val brand = LocalBrandColors.current
    val context = LocalContext.current
    val palette = when {
        brand.highContrast && brand.dark -> DarkHcMapPalette
        brand.highContrast -> LightHcMapPalette
        brand.dark -> DarkMapPalette
        else -> LightMapPalette
    }
    val position = state.position

    // Re-center once when the user first grants/fetches their location.
    LaunchedEffect(position) {
        if (position != null && !mapState.centeredOnPosition) {
            mapState.centerLat = position.lat
            mapState.centerLon = position.lon
            mapState.radiusMetres = DEFAULT_LOCAL_M
            mapState.centeredOnPosition = true
        }
    }

    // Center on the first matching result only when a new non-blank query is entered, so returning
    // from station details keeps the user's panned/zoomed view intact.
    LaunchedEffect(searchQuery, items) {
        if (searchQuery.isBlank()) {
            mapState.lastCenteredQuery = ""
        } else if (searchQuery != mapState.lastCenteredQuery && items.isNotEmpty()) {
            val target = items.first().leadSite()
            mapState.centerLat = target.lat
            mapState.centerLon = target.lon
            if (mapState.radiusMetres > 8_000.0) mapState.radiusMetres = 4_000.0
            mapState.lastCenteredQuery = searchQuery
        }
    }

    var baseMap by remember { mutableStateOf<BaseMap?>(null) }
    var around by remember { mutableStateOf(AroundStreets(emptyList(), missing = false)) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var rendered by remember { mutableStateOf<RenderedMap?>(null) }

    // Automatically quote the canonical 15 km cell at the map center when zoomed to town level so
    // prices and live status populate without requiring GPS.
    LaunchedEffect(mapState.centerLat, mapState.centerLon, mapState.radiusMetres) {
        if (mapState.radiusMetres <= MAX_AUTO_QUOTE_RADIUS_M) {
            delay(450)
            state.browseCell = GridCell15km.of(mapState.centerLat, mapState.centerLon)
        }
    }

    LaunchedEffect(Unit) {
        baseMap = state.graph.streetMap.baseMap()
    }

    val viewport = remember(mapState.centerLat, mapState.centerLon, mapState.radiusMetres, canvasSize) {
        MapViewport(mapState.centerLat, mapState.centerLon, mapState.radiusMetres, canvasSize.width, canvasSize.height)
    }

    val density = LocalDensity.current
    val fontResolver = LocalFontFamilyResolver.current
    val townTextStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold)

    val currentViewportState = rememberUpdatedState(viewport)
    val currentPaletteState = rememberUpdatedState(palette)
    val currentTownStyleState = rememberUpdatedState(townTextStyle)

    // Non-cancelling conflated street-tile loader: unpacks neighbouring 2 km tiles from already
    // cached 15 km blocks continuously during long drags without cancelling in-flight loads.
    LaunchedEffect(state.graph.streetMap) {
        snapshotFlow { currentViewportState.value }
            .conflate()
            .collect { vp ->
                if (vp.widthPx <= 0 || vp.heightPx <= 0 || vp.radiusMetres > MAX_STREETS_RADIUS_M) {
                    if (around.streets.isNotEmpty() || around.missing) {
                        around = AroundStreets(emptyList(), missing = false)
                    }
                    return@collect
                }
                val overscanVp = vp.overscanned()
                var wanted = Streets.tiles(
                    overscanVp.centerLat,
                    overscanVp.centerLon,
                    halfHeightMetres = overscanVp.halfHeightMetres,
                    halfWidthMetres = overscanVp.halfWidthMetres,
                )
                if (wanted.map { it.block }.distinct().size > MAX_STREET_BLOCKS) {
                    // Fall back to exact visible extents near the 5 km threshold before giving up.
                    wanted = Streets.tiles(
                        vp.centerLat,
                        vp.centerLon,
                        halfHeightMetres = vp.halfHeightMetres,
                        halfWidthMetres = vp.halfWidthMetres,
                    )
                    if (wanted.map { it.block }.distinct().size > MAX_STREET_BLOCKS) {
                        if (around.streets.isNotEmpty() || around.missing) {
                            around = AroundStreets(emptyList(), missing = false)
                        }
                        return@collect
                    }
                }
                around = state.graph.streetMap.around(wanted, small = vp.radiusMetres <= STREETS_M)
            }
    }

    // Non-cancelling conflated render loop: continuously renders 1.6x overscanned bitmaps off the
    // main thread even during long unbroken drags, so fresh roads stay ahead of the finger.
    LaunchedEffect(density, fontResolver) {
        snapshotFlow {
            MapRenderInput(
                viewport = currentViewportState.value,
                baseMap = baseMap,
                around = around,
                palette = currentPaletteState.value,
                townStyle = currentTownStyleState.value,
            )
        }
            .conflate()
            .collect { req ->
                if (req.viewport.widthPx <= 0 || req.viewport.heightPx <= 0) return@collect
                val renderVp = req.viewport.overscanned()
                val streetsList = req.around.streets
                val streetsMissing = req.around.missing
                val currentBase = req.baseMap
                val renderScale = (renderVp.pxPerMetre / req.viewport.pxPerMetre).coerceIn(0.25f, 1f)
                val renderDensity = if (renderScale < 0.999f) {
                    Density(density.density * renderScale, density.fontScale)
                } else {
                    density
                }
                rendered = withContext(Dispatchers.Default) {
                    val ground = currentBase?.around(
                        renderVp.centerLat,
                        renderVp.centerLon,
                        halfHeightMetres = renderVp.halfHeightMetres,
                        halfWidthMetres = renderVp.halfWidthMetres,
                        detailMetres = req.viewport.radiusMetres,
                    )?.let { bm ->
                        if (streetsList.isEmpty() || streetsMissing) bm else BaseMap(bm.towns, emptyList())
                    }
                    renderMapBitmap(renderVp, ground, streetsList, req.palette, renderDensity, fontResolver, req.townStyle)
                }
            }
    }

    // World-space clustering quantized to power-of-2 metre bands: clusters stay anchored to
    // geographic cells (never screen pixels) so pins never merge, split or flicker while panning.
    val clusterBandMetres = remember(mapState.radiusMetres) {
        val target = (mapState.radiusMetres / 5.0).coerceAtLeast(25.0)
        2.0.pow(floor(log2(target)))
    }
    val worldClusters = remember(items, clusterBandMetres) {
        val cosRef = cos(Math.toRadians(DEFAULT_LAT))
        val cells = HashMap<Long, WorldCluster>()
        for (item in items) {
            val lead = item.leadSite()
            val gx = floor(lead.lon * METRES_PER_DEGREE * cosRef / clusterBandMetres).toInt()
            val gy = floor(lead.lat * METRES_PER_DEGREE / clusterBandMetres).toInt()
            val cellKey = (gx.toLong() shl 32) or (gy.toLong() and 0xffffffffL)
            val existing = cells[cellKey]
            if (existing != null) {
                existing.items += item
                existing.sumLat += lead.lat
                existing.sumLon += lead.lon
                existing.totalSites += item.siteCount()
            } else {
                cells[cellKey] = WorldCluster(cellKey, mutableListOf(item), lead.lat, lead.lon, item.siteCount())
            }
        }
        cells.values.sortedWith(
            compareByDescending<WorldCluster> { it.centerLat }
                .thenBy { it.centerLon }
                .thenBy { it.key },
        )
    }
    val clusters = remember(worldClusters, viewport) {
        if (viewport.widthPx <= 0 || viewport.heightPx <= 0) {
            emptyList()
        } else {
            buildList {
                for (wc in worldClusters) {
                    val at = viewport.project(wc.centerLat, wc.centerLon)
                    if (viewport.isVisible(at)) {
                        add(MapCluster(at, wc.items, wc.centerLat, wc.centerLon, wc.totalSites))
                    }
                }
            }
        }
    }

    val siteById = remember(items) {
        buildMap {
            for (item in items) {
                for (site in item.allSites()) put(site.id, site)
            }
        }
    }
    val selectedSites = remember(mapState.selectedSiteIds, siteById) {
        mapState.selectedSiteIds.mapNotNull { siteById[it] }
    }
    val selectedIdSet = remember(selectedSites) { selectedSites.mapTo(HashSet()) { it.id } }

    fun selectCluster(hit: MapCluster) {
        if (hit.items.size > 1 && mapState.radiusMetres > CLUSTER_ZOOM_THRESHOLD_M) {
            // Zoom into a multi-location cluster so nearby stations separate cleanly.
            mapState.centerLat = hit.centerLat
            mapState.centerLon = hit.centerLon
            mapState.radiusMetres = (mapState.radiusMetres / 2.5).coerceAtLeast(400.0)
            mapState.selectedSiteIds = emptyList()
        } else {
            // Single station, grouped station, or inseparable co-located cluster at max zoom.
            val sites = hit.items.flatMap { it.allSites() }
            mapState.selectedSiteIds = sites.map { it.id }.distinct()
            sites.firstOrNull()?.let { state.browseCell = GridCell15km.of(it.at) }
        }
    }

    val latestClusters by rememberUpdatedState(clusters)
    val latestViewport by rememberUpdatedState(viewport)
    val tapRadiusPx = with(density) { 32.dp.toPx() }
    val measurer = rememberTextMeasurer()
    val pinTextStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold)
    val mapDesc = stringResource(R.string.map_desc)
    val unknownOperator = stringResource(R.string.station_operator_unknown)

    // Build TalkBack custom actions for visible pins/clusters using the same handler as tap gestures.
    val visibleCenter = Offset(viewport.widthPx / 2f, viewport.heightPx / 2f)
    val a11yClusters = remember(clusters, visibleCenter) {
        clusters
            .sortedBy { (it.at - visibleCenter).getDistance() }
            .take(MAX_A11Y_PIN_ACTIONS)
    }
    val a11yActions = a11yClusters.map { cluster ->
        val actionLabel = if (cluster.items.size > 1) {
            if (mapState.radiusMetres > CLUSTER_ZOOM_THRESHOLD_M) {
                stringResource(R.string.map_cluster_zoom_action, cluster.totalSites)
            } else {
                stringResource(R.string.map_cluster_choose_action, cluster.totalSites)
            }
        } else {
            val item = cluster.items.first()
            val lead = item.leadSite()
            val op = lead.operator ?: unknownOperator
            val quote = quoteById[lead.id]
            val parts = buildList {
                add(op)
                if (item is StationListItem.Group) {
                    add(stringResource(R.string.postos_count, item.sites.size))
                } else {
                    add(lead.id)
                }
                quote?.best?.total?.let { add(formatEur(it, lang)) }
                quote?.status?.let { add(stringResource(mapStatusLabelAndAccent(it).first)) }
            }
            parts.joinToString(" · ")
        }
        CustomAccessibilityAction(label = actionLabel) {
            selectCluster(cluster)
            true
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(18.dp))
                .background(palette.land)
                .onSizeChanged { canvasSize = it }
                .semantics {
                    contentDescription = mapDesc
                    customActions = a11yActions
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val vp = latestViewport
                        if (vp.widthPx > 0 && vp.heightPx > 0) {
                            val dNorthM = pan.y / vp.pxPerMetre
                            val dEastM = -pan.x / vp.pxPerMetre
                            val cosLat = cos(Math.toRadians(mapState.centerLat)).coerceAtLeast(0.2)
                            mapState.centerLat = (mapState.centerLat + dNorthM / METRES_PER_DEGREE).coerceIn(32.0, 43.0)
                            mapState.centerLon = (mapState.centerLon + dEastM / (METRES_PER_DEGREE * cosLat)).coerceIn(-32.0, -5.0)
                            if (zoom != 1f && zoom.isFinite() && zoom > 0f) {
                                mapState.radiusMetres = (mapState.radiusMetres / zoom).coerceIn(MIN_RADIUS_M, MAX_RADIUS_M)
                            }
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures { tap ->
                        val hit = latestClusters
                            .minByOrNull { (it.at - tap).getDistance() }
                            ?.takeIf { (it.at - tap).getDistance() <= tapRadiusPx }
                        if (hit == null) {
                            mapState.selectedSiteIds = emptyList()
                        } else {
                            selectCluster(hit)
                        }
                    }
                },
        ) {
            // Project the last rendered bitmap into the current viewport so roads never drift
            // away from pins while panning or pinch-zooming.
            val pic = rendered
            if (pic != null && pic.viewport.widthPx > 0 && pic.viewport.heightPx > 0) {
                val scale = viewport.pxPerMetre / pic.viewport.pxPerMetre
                if (scale.isFinite() && scale in 0.1f..20f) {
                    val picCenter = viewport.project(pic.viewport.centerLat, pic.viewport.centerLon)
                    val dstLeft = picCenter.x - (pic.image.width / 2f) * scale
                    val dstTop = picCenter.y - (pic.image.height / 2f) * scale
                    withTransform({
                        translate(left = dstLeft, top = dstTop)
                        scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
                    }) {
                        drawImage(pic.image)
                    }
                }
            }

            // Current position marker (when granted)
            if (position != null) {
                val me = viewport.project(position.lat, position.lon)
                if (viewport.isVisible(me)) {
                    drawCircle(Color.White, radius = 9.dp.toPx(), center = me)
                    drawCircle(BrandPalette.nap.colour, radius = 6.dp.toPx(), center = me)
                }
            }

            // Draw station pins & clusters in deterministic order (selected on top, never colour alone)
            val ordered = clusters.sortedBy { cluster ->
                cluster.items.any { item ->
                    item.allSites().any { it.id in selectedIdSet || it.id == state.selectedStationId }
                }
            }
            for (cluster in ordered) {
                val isMultiLocation = cluster.items.size > 1
                val singleItem = if (!isMultiLocation) cluster.items.first() else null
                val isSelected = cluster.items.any { item ->
                    item.allSites().any { it.id in selectedIdSet || it.id == state.selectedStationId }
                }

                val lead = cluster.items.first().leadSite()
                val quote = quoteById[lead.id]
                val status = if (!isMultiLocation && singleItem is StationListItem.Single) quote?.status else null
                val baseLabel = when {
                    isMultiLocation -> "${cluster.totalSites}"
                    singleItem is StationListItem.Group -> "×${singleItem.sites.size}"
                    quote?.best?.total != null -> "€${quote.best!!.total!!.roundToInt()}"
                    else -> {
                        val kw = lead.points.mapNotNull { it.kw }.maxOrNull()?.roundToInt()
                        if (kw != null && kw > 0) "${kw}kW" else "•"
                    }
                }
                val label = when (status) {
                    "available" -> "✓ $baseLabel"
                    "outOfOrder", "inoperative" -> "! $baseLabel"
                    "charging" -> "~ $baseLabel"
                    else -> baseLabel
                }
                val bgColor = when {
                    isMultiLocation -> BrandPalette.voltaria.colour
                    singleItem is StationListItem.Group -> BrandPalette.carro.colour
                    status == "available" -> BrandPalette.ohmigo.colour
                    status == "outOfOrder" || status == "inoperative" -> BrandPalette.carro.colour
                    status == "charging" -> BrandPalette.voltaria.colour
                    else -> BrandPalette.nap.colour
                }
                val layout = measurer.measure(label, pinTextStyle, maxLines = 1)
                val pillH = 24.dp.toPx()
                val pillW = maxOf(pillH, layout.size.width + 12.dp.toPx())
                val topLeft = cluster.at - Offset(pillW / 2f, pillH / 2f)
                // Distinct shape per status (squared badge for out-of-order, rounded rect for charging, pill otherwise).
                val corner = when (status) {
                    "outOfOrder", "inoperative" -> CornerRadius(4.dp.toPx())
                    "charging" -> CornerRadius(8.dp.toPx())
                    else -> CornerRadius(pillH / 2f)
                }
                if (isSelected) {
                    drawRoundRect(
                        color = brand.ink,
                        topLeft = topLeft - Offset(3.dp.toPx(), 3.dp.toPx()),
                        size = Size(pillW + 6.dp.toPx(), pillH + 6.dp.toPx()),
                        cornerRadius = CornerRadius(corner.x + 3.dp.toPx()),
                        style = Stroke(2.5.dp.toPx()),
                    )
                }
                drawRoundRect(color = bgColor, topLeft = topLeft, size = Size(pillW, pillH), cornerRadius = corner)
                drawRoundRect(color = Color.White, topLeft = topLeft, size = Size(pillW, pillH), cornerRadius = corner, style = Stroke(1.5.dp.toPx()))
                drawText(
                    layout,
                    color = Color.White,
                    topLeft = cluster.at - Offset(layout.size.width / 2f, layout.size.height / 2f),
                )
            }
        }

        // Top-left scale + status pills
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val scaleLabel = if (mapState.radiusMetres < 1000.0) {
                stringResource(R.string.map_scale_m, mapState.radiusMetres.roundToInt())
            } else {
                stringResource(R.string.map_scale_km, formatDecimal(mapState.radiusMetres / 1000.0, if (mapState.radiusMetres < 10_000.0) 1 else 0, lang))
            }
            Surface(shape = RoundedCornerShape(999.dp), color = brand.card.copy(alpha = 0.92f)) {
                Text(
                    scaleLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = brand.ink,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            if (around.missing && mapState.radiusMetres <= MAX_STREETS_RADIUS_M) {
                Surface(shape = RoundedCornerShape(999.dp), color = brand.card.copy(alpha = 0.92f)) {
                    Text(
                        stringResource(R.string.map_offline_tiles),
                        style = MaterialTheme.typography.labelSmall,
                        color = brand.inkMuted,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        // Top-right accessible zoom & recenter controls (min 48 dp targets)
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val zoomInDesc = stringResource(R.string.map_zoom_in)
            val zoomOutDesc = stringResource(R.string.map_zoom_out)
            val recenterDesc = stringResource(R.string.map_recenter)
            FilledTonalButton(
                onClick = { mapState.radiusMetres = (mapState.radiusMetres / 2.0).coerceAtLeast(MIN_RADIUS_M) },
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics { contentDescription = zoomInDesc },
            ) { Text("+", style = MaterialTheme.typography.titleMedium) }
            FilledTonalButton(
                onClick = { mapState.radiusMetres = (mapState.radiusMetres * 2.0).coerceAtMost(MAX_RADIUS_M) },
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics { contentDescription = zoomOutDesc },
            ) { Text("−", style = MaterialTheme.typography.titleMedium) }
            FilledTonalButton(
                onClick = {
                    if (position != null) {
                        mapState.centerLat = position.lat
                        mapState.centerLon = position.lon
                        mapState.radiusMetres = DEFAULT_LOCAL_M
                    } else {
                        onLocate()
                    }
                },
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics { contentDescription = recenterDesc },
            ) { Text("◎", style = MaterialTheme.typography.titleMedium) }
        }

        // Bottom overlay: always-visible OpenStreetMap ODbL attribution + optional preview/chooser card.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val osmLicenceDesc = stringResource(R.string.map_osm_licence_desc)
            Box(
                modifier = Modifier
                    .align(Alignment.End)
                    .defaultMinSize(minHeight = 48.dp)
                    .semantics { contentDescription = osmLicenceDesc }
                    .clickable(role = Role.Button) { AgentIntents.openWeb(context, OSM_COPYRIGHT_URL) },
                contentAlignment = Alignment.BottomEnd,
            ) {
                Surface(shape = RoundedCornerShape(999.dp), color = brand.card.copy(alpha = 0.92f)) {
                    Text(
                        stringResource(R.string.map_osm_attribution),
                        style = MaterialTheme.typography.labelSmall,
                        color = brand.inkMuted,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            if (selectedSites.size == 1) {
                val site = selectedSites.first()
                val quote = quoteById[site.id]
                val dist = position?.let { metresBetween(it, site.at) }
                BrandCard(
                    modifier = Modifier.clickable { onOpenStation(site.id) },
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    site.operator ?: unknownOperator,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = brand.ink,
                                )
                                Text(
                                    listOfNotNull(site.address, site.city).joinToString(" · ").ifBlank { site.id },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = brand.inkMuted,
                                )
                            }
                            quote?.best?.total?.let { total ->
                                Text(
                                    formatEur(total, lang),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = brand.ink(BrandPalette.ohmigo),
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            quote?.status?.let { status ->
                                val (statusRes, accent) = mapStatusLabelAndAccent(status)
                                StatusPill(stringResource(statusRes), accent)
                            }
                            if (dist != null) {
                                StatusPill(
                                    if (dist < 1000) stringResource(R.string.simple_km_away_m, dist.roundToInt())
                                    else stringResource(R.string.simple_km_away, formatDecimal(dist / 1000.0, 1, lang)),
                                    BrandPalette.nap,
                                )
                            }
                            site.points.mapNotNull { it.kw }.maxOrNull()?.takeIf { it > 0 }?.let { kw ->
                                StatusPill("${formatDecimal(kw, 0, lang)} kW", BrandPalette.voltaria)
                            }
                        }
                        Button(
                            onClick = { onOpenStation(site.id) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.map_open_details), maxLines = 1) }
                    }
                }
            } else if (selectedSites.size > 1) {
                val lead = selectedSites.first()
                BrandCard {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.map_cluster_title, selectedSites.size),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = brand.ink,
                                )
                                Text(
                                    listOfNotNull(lead.address, lead.city).joinToString(" · ").ifBlank { lead.operator ?: "" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = brand.inkMuted,
                                )
                            }
                            val closePreviewDesc = stringResource(R.string.map_close_preview)
                            IconButton(
                                onClick = { mapState.selectedSiteIds = emptyList() },
                                modifier = Modifier.semantics { contentDescription = closePreviewDesc },
                            ) {
                                Text("✕", style = MaterialTheme.typography.titleMedium, color = brand.inkMuted)
                            }
                        }
                        HorizontalDivider(color = brand.line)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            for (site in selectedSites) {
                                val quote = quoteById[site.id]
                                val maxKw = site.points.mapNotNull { it.kw }.maxOrNull()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clickable(role = Role.Button) { onOpenStation(site.id) }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            site.operator ?: unknownOperator,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = brand.ink,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            listOfNotNull(
                                                site.id,
                                                maxKw?.takeIf { it > 0 }?.let { "${formatDecimal(it, 0, lang)} kW" },
                                            ).joinToString(" · "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = brand.inkMuted,
                                        )
                                    }
                                    quote?.status?.let { status ->
                                        val (statusRes, accent) = mapStatusLabelAndAccent(status)
                                        StatusPill(stringResource(statusRes), accent)
                                    }
                                    quote?.best?.total?.let { total ->
                                        Text(
                                            formatEur(total, lang),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = brand.ink(BrandPalette.ohmigo),
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun renderMapBitmap(
    viewport: MapViewport,
    baseMap: BaseMap?,
    streets: List<Streets>,
    palette: MapPalette,
    density: Density,
    fonts: FontFamily.Resolver,
    townStyle: TextStyle,
): RenderedMap {
    val image = ImageBitmap(viewport.widthPx, viewport.heightPx)
    val measurer = TextMeasurer(fonts, density, LayoutDirection.Ltr, 0)
    CanvasDrawScope().draw(
        density = density,
        layoutDirection = LayoutDirection.Ltr,
        canvas = androidx.compose.ui.graphics.Canvas(image),
        size = Size(viewport.widthPx.toFloat(), viewport.heightPx.toFloat()),
    ) {
        drawRect(palette.land)
        fun Path.addLine(line: DoubleArray) {
            for (i in line.indices step 2) {
                val p = viewport.project(line[i + 1], line[i])
                if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
            }
        }
        // Water polygons
        if (streets.isNotEmpty()) {
            val waterPath = Path()
            for (s in streets) {
                for (rings in s.water) {
                    for (ring in rings) {
                        if (ring.size >= 4) {
                            waterPath.addLine(ring)
                            waterPath.close()
                        }
                    }
                }
            }
            drawPath(waterPath, palette.water)
        }
        // Roads: smallest first, motorways on top
        val allRoads = baseMap?.roads.orEmpty() + streets.flatMap { it.roads }
        for ((rank, group) in allRoads.groupBy { it.rank }.toSortedMap(reverseOrder())) {
            val strokeDp = when {
                rank == 0 -> 2.5.dp
                rank == 4 -> 1.1.dp
                streets.isEmpty() -> 1.5.dp
                else -> 2.0.dp
            }
            val color = when {
                rank == 0 -> palette.motorway
                rank == 4 -> palette.street
                else -> palette.road
            }
            val path = Path()
            for (r in group) {
                if (r.line.size >= 4) path.addLine(r.line)
            }
            drawPath(path, color, style = Stroke(strokeDp.toPx()))
        }
        // Town labels without overlap
        val taken = ArrayList<Rect>()
        val halo = Stroke(3.dp.toPx(), join = StrokeJoin.Round)
        var drawnTowns = 0
        for (town in baseMap?.towns.orEmpty().take(60)) {
            if (drawnTowns >= 10) break
            val pt = viewport.project(town.lat, town.lon)
            if (pt.x < 16f || pt.x > size.width - 16f || pt.y < 16f || pt.y > size.height - 16f) continue
            val layout: TextLayoutResult = measurer.measure(town.name, townStyle, maxLines = 1)
            val box = Rect(
                offset = Offset(pt.x - layout.size.width / 2f, pt.y - layout.size.height / 2f),
                size = Size(layout.size.width.toFloat(), layout.size.height.toFloat()),
            )
            if (taken.any { it.overlaps(box) }) continue
            taken += box
            drawText(layout, palette.land, box.topLeft, drawStyle = halo)
            drawText(layout, palette.townInk, box.topLeft, drawStyle = Fill)
            drawnTowns++
        }
    }
    return RenderedMap(viewport, image)
}
