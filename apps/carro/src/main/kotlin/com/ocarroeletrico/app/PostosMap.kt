package com.ocarroeletrico.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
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
import com.ocarroeletrico.core.common.metresBetween
import com.ocarroeletrico.core.network.BaseMap
import com.ocarroeletrico.core.network.Centre
import com.ocarroeletrico.core.network.STREETS_M
import com.ocarroeletrico.core.network.StationListItem
import com.ocarroeletrico.core.network.Streets
import com.ocarroeletrico.core.pricing.SiteQuote
import com.ocarroeletrico.uikit.BrandCard
import com.ocarroeletrico.uikit.BrandPalette
import com.ocarroeletrico.uikit.LocalBrandColors
import com.ocarroeletrico.uikit.StatusPill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt

private const val DEFAULT_LAT = 39.65
private const val DEFAULT_LON = -8.10
private const val DEFAULT_NATIONAL_M = 180_000.0
private const val DEFAULT_LOCAL_M = 3_000.0
private const val MIN_RADIUS_M = 300.0
private const val MAX_RADIUS_M = 300_000.0
private const val MAX_STREETS_RADIUS_M = 5_000.0
private const val MAX_STREET_BLOCKS = 4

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

    fun project(lat: Double, lon: Double): Offset = Offset(
        x = widthPx / 2f + (centre.east(lon) * pxPerMetre).toFloat(),
        y = heightPx / 2f - (centre.north(lat) * pxPerMetre).toFloat(),
    )

    fun isVisible(at: Offset, marginPx: Float = 48f): Boolean =
        at.x >= -marginPx && at.x <= widthPx + marginPx && at.y >= -marginPx && at.y <= heightPx + marginPx
}

private data class RenderedMap(
    val viewport: MapViewport,
    val image: ImageBitmap,
)

private data class MapCluster(
    val at: Offset,
    val items: MutableList<StationListItem>,
    var sumLat: Double,
    var sumLon: Double,
    var totalSites: Int,
) {
    val centerLat get() = sumLat / items.size
    val centerLon get() = sumLon / items.size
}

private fun StationListItem.leadSite() = when (this) {
    is StationListItem.Single -> site
    is StationListItem.Group -> lead
}

private fun StationListItem.siteCount() = when (this) {
    is StationListItem.Single -> 1
    is StationListItem.Group -> sites.size
}

/**
 * Interactive PMTiles + BaseMap station map for `PostosScreen`.
 *
 * - Renders land, water, roads, streets and town labels off the main thread onto an [ImageBitmap].
 * - Requests only whole ~15 km PMTiles blocks (never individual tiles or exact GPS coordinates).
 * - Supports pan, pinch-to-zoom, accessible +/-/recenter controls, clustering and pin previews.
 */
@Composable
fun PostosMapPane(
    state: CarroState,
    items: List<StationListItem>,
    quoteById: Map<String, SiteQuote>,
    searchQuery: String,
    lang: String,
    onLocate: () -> Unit,
    onOpenStation: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val brand = LocalBrandColors.current
    val palette = when {
        brand.highContrast && brand.dark -> DarkHcMapPalette
        brand.highContrast -> LightHcMapPalette
        brand.dark -> DarkMapPalette
        else -> LightMapPalette
    }
    val position = state.position

    var centerLat by rememberSaveable { mutableDoubleStateOf(position?.lat ?: DEFAULT_LAT) }
    var centerLon by rememberSaveable { mutableDoubleStateOf(position?.lon ?: DEFAULT_LON) }
    var radiusMetres by rememberSaveable { mutableDoubleStateOf(if (position != null) DEFAULT_LOCAL_M else DEFAULT_NATIONAL_M) }
    var centeredOnPosition by rememberSaveable { mutableStateOf(position != null) }
    var selectedItemKey by rememberSaveable { mutableStateOf<String?>(null) }

    // Re-center once when the user first grants/fetches their location.
    LaunchedEffect(position) {
        if (position != null && !centeredOnPosition) {
            centerLat = position.lat
            centerLon = position.lon
            radiusMetres = DEFAULT_LOCAL_M
            centeredOnPosition = true
        }
    }

    // Center on the first matching result when the user searches by town/code on the map.
    LaunchedEffect(searchQuery, items) {
        if (searchQuery.isNotBlank() && items.isNotEmpty()) {
            val target = items.first().leadSite()
            centerLat = target.lat
            centerLon = target.lon
            if (radiusMetres > 8_000.0) radiusMetres = 4_000.0
        }
    }

    var baseMap by remember { mutableStateOf<BaseMap?>(null) }
    var around by remember { mutableStateOf(AroundStreets(emptyList(), missing = false)) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var rendered by remember { mutableStateOf<RenderedMap?>(null) }

    LaunchedEffect(Unit) {
        baseMap = state.graph.streetMap.baseMap()
    }

    // Fetch whole 15 km PMTiles blocks only when zoomed in close enough that streets are legible.
    LaunchedEffect(centerLat, centerLon, radiusMetres) {
        if (radiusMetres > MAX_STREETS_RADIUS_M) {
            around = AroundStreets(emptyList(), missing = false)
            return@LaunchedEffect
        }
        // Small debounce while panning/pinching so intermediate frames do not trigger network I/O.
        delay(180)
        val wanted = Streets.tiles(centerLat, centerLon, radiusMetres)
        val blocks = wanted.map { it.block }.distinct()
        if (blocks.size > MAX_STREET_BLOCKS) {
            around = AroundStreets(emptyList(), missing = false)
            return@LaunchedEffect
        }
        around = state.graph.streetMap.around(wanted, small = radiusMetres <= STREETS_M)
    }

    val viewport = remember(centerLat, centerLon, radiusMetres, canvasSize) {
        MapViewport(centerLat, centerLon, radiusMetres, canvasSize.width, canvasSize.height)
    }

    val density = LocalDensity.current
    val fontResolver = LocalFontFamilyResolver.current
    val townTextStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold)

    LaunchedEffect(viewport, baseMap, around, palette) {
        if (viewport.widthPx <= 0 || viewport.heightPx <= 0) return@LaunchedEffect
        val streetsList = around.streets
        val streetsMissing = around.missing
        val currentBase = baseMap
        rendered = withContext(Dispatchers.Default) {
            val ground = currentBase?.around(viewport.centerLat, viewport.centerLon, viewport.radiusMetres)?.let { bm ->
                if (streetsList.isEmpty() || streetsMissing) bm else BaseMap(bm.towns, emptyList())
            }
            renderMapBitmap(viewport, ground, streetsList, palette, density, fontResolver, townTextStyle)
        }
    }

    val clusterGapPx = with(density) { 34.dp.toPx() }
    val clusters = remember(items, viewport, clusterGapPx) {
        if (viewport.widthPx <= 0 || viewport.heightPx <= 0) {
            emptyList()
        } else {
            val cells = HashMap<Long, MapCluster>()
            for (item in items) {
                val lead = item.leadSite()
                val at = viewport.project(lead.lat, lead.lon)
                if (!viewport.isVisible(at)) continue
                val gx = floor(at.x / clusterGapPx).toInt()
                val gy = floor(at.y / clusterGapPx).toInt()
                val cellKey = (gx.toLong() shl 32) or (gy.toLong() and 0xffffffffL)
                val existing = cells[cellKey]
                if (existing != null) {
                    existing.items += item
                    existing.sumLat += lead.lat
                    existing.sumLon += lead.lon
                    existing.totalSites += item.siteCount()
                } else {
                    cells[cellKey] = MapCluster(at, mutableListOf(item), lead.lat, lead.lon, item.siteCount())
                }
            }
            cells.values.map { c ->
                if (c.items.size > 1) {
                    MapCluster(viewport.project(c.centerLat, c.centerLon), c.items, c.sumLat, c.sumLon, c.totalSites)
                } else {
                    c
                }
            }
        }
    }

    val latestClusters by rememberUpdatedState(clusters)
    val latestViewport by rememberUpdatedState(viewport)
    val tapRadiusPx = with(density) { 32.dp.toPx() }
    val measurer = rememberTextMeasurer()
    val pinTextStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold)
    val mapDesc = stringResource(R.string.map_desc)
    val selectedItem = remember(selectedItemKey, items) { items.firstOrNull { it.key == selectedItemKey } }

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
                .semantics { contentDescription = mapDesc }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val vp = latestViewport
                        if (vp.widthPx > 0 && vp.heightPx > 0) {
                            val dNorthM = pan.y / vp.pxPerMetre
                            val dEastM = -pan.x / vp.pxPerMetre
                            val cosLat = cos(Math.toRadians(centerLat)).coerceAtLeast(0.2)
                            centerLat = (centerLat + dNorthM / METRES_PER_DEGREE).coerceIn(32.0, 43.0)
                            centerLon = (centerLon + dEastM / (METRES_PER_DEGREE * cosLat)).coerceIn(-32.0, -5.0)
                            if (zoom != 1f && zoom.isFinite() && zoom > 0f) {
                                radiusMetres = (radiusMetres / zoom).coerceIn(MIN_RADIUS_M, MAX_RADIUS_M)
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
                            selectedItemKey = null
                        } else if (hit.items.size > 1 && radiusMetres > 500.0) {
                            // Zoom into a multi-location cluster so the driver can pick an exact station.
                            centerLat = hit.centerLat
                            centerLon = hit.centerLon
                            radiusMetres = (radiusMetres / 2.5).coerceAtLeast(400.0)
                            selectedItemKey = null
                        } else {
                            selectedItemKey = hit.items.first().key
                        }
                    }
                },
        ) {
            val pic = rendered
            if (pic != null && pic.viewport.widthPx == size.width.roundToInt() && pic.viewport.heightPx == size.height.roundToInt()) {
                drawImage(pic.image)
            }

            // Current position marker (when granted)
            if (position != null) {
                val me = viewport.project(position.lat, position.lon)
                if (viewport.isVisible(me)) {
                    drawCircle(Color.White, radius = 9.dp.toPx(), center = me)
                    drawCircle(BrandPalette.nap.colour, radius = 6.dp.toPx(), center = me)
                }
            }

            // Draw station pins & clusters (color + border + text, never color alone)
            for (cluster in clusters.asReversed()) {
                val isMultiLocation = cluster.items.size > 1
                val singleItem = if (!isMultiLocation) cluster.items.first() else null
                val isSelected = singleItem != null && (singleItem.key == selectedItemKey ||
                    (singleItem is StationListItem.Single && singleItem.site.id == state.selectedStationId))

                val lead = cluster.items.first().leadSite()
                val quote = quoteById[lead.id]
                val label = when {
                    isMultiLocation -> "${cluster.totalSites}"
                    singleItem is StationListItem.Group -> "×${singleItem.sites.size}"
                    quote?.best?.total != null -> "€${quote.best!!.total!!.roundToInt()}"
                    else -> {
                        val kw = lead.points.mapNotNull { it.kw }.maxOrNull()?.roundToInt()
                        if (kw != null && kw > 0) "${kw}kW" else "•"
                    }
                }
                val bgColor = when {
                    isMultiLocation -> BrandPalette.voltaria.colour
                    singleItem is StationListItem.Group -> BrandPalette.carro.colour
                    quote?.status == "available" -> BrandPalette.ohmigo.colour
                    quote?.status == "outOfOrder" || quote?.status == "inoperative" -> BrandPalette.carro.colour
                    else -> BrandPalette.nap.colour
                }
                val textColor = Color.White
                val layout = measurer.measure(label, pinTextStyle, maxLines = 1)
                val pillH = 24.dp.toPx()
                val pillW = maxOf(pillH, layout.size.width + 12.dp.toPx())
                val topLeft = cluster.at - Offset(pillW / 2f, pillH / 2f)
                val cr = CornerRadius(pillH / 2f)
                if (isSelected) {
                    drawRoundRect(
                        color = brand.ink,
                        topLeft = topLeft - Offset(3.dp.toPx(), 3.dp.toPx()),
                        size = Size(pillW + 6.dp.toPx(), pillH + 6.dp.toPx()),
                        cornerRadius = CornerRadius(pillH / 2f + 3.dp.toPx()),
                        style = Stroke(2.5.dp.toPx()),
                    )
                }
                drawRoundRect(color = bgColor, topLeft = topLeft, size = Size(pillW, pillH), cornerRadius = cr)
                drawRoundRect(color = Color.White, topLeft = topLeft, size = Size(pillW, pillH), cornerRadius = cr, style = Stroke(1.5.dp.toPx()))
                drawText(
                    layout,
                    color = textColor,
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
            val scaleLabel = if (radiusMetres < 1000.0) {
                stringResource(R.string.map_scale_m, radiusMetres.roundToInt())
            } else {
                stringResource(R.string.map_scale_km, formatDecimal(radiusMetres / 1000.0, if (radiusMetres < 10_000.0) 1 else 0, lang))
            }
            Surface(shape = RoundedCornerShape(999.dp), color = brand.card.copy(alpha = 0.92f)) {
                Text(
                    scaleLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = brand.ink,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            if (around.missing && radiusMetres <= MAX_STREETS_RADIUS_M) {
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
                onClick = { radiusMetres = (radiusMetres / 2.0).coerceAtLeast(MIN_RADIUS_M) },
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics { contentDescription = zoomInDesc },
            ) { Text("+", style = MaterialTheme.typography.titleMedium) }
            FilledTonalButton(
                onClick = { radiusMetres = (radiusMetres * 2.0).coerceAtMost(MAX_RADIUS_M) },
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics { contentDescription = zoomOutDesc },
            ) { Text("−", style = MaterialTheme.typography.titleMedium) }
            FilledTonalButton(
                onClick = {
                    if (position != null) {
                        centerLat = position.lat
                        centerLon = position.lon
                        radiusMetres = DEFAULT_LOCAL_M
                    } else {
                        onLocate()
                    }
                },
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .semantics { contentDescription = recenterDesc },
            ) { Text("◎", style = MaterialTheme.typography.titleMedium) }
        }

        // Bottom preview card when a pin/group is selected
        if (selectedItem != null) {
            val lead = selectedItem.leadSite()
            val quote = quoteById[lead.id]
            val dist = position?.let { metresBetween(it, lead.at) }
            BrandCard(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(10.dp)
                    .clickable { onOpenStation(lead.id) },
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                lead.operator ?: stringResource(R.string.station_operator_unknown),
                                style = MaterialTheme.typography.titleMedium,
                                color = brand.ink,
                            )
                            Text(
                                listOfNotNull(lead.address, lead.city).joinToString(" · ").ifBlank { lead.id },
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
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (selectedItem is StationListItem.Group) {
                            StatusPill(stringResource(R.string.postos_count, selectedItem.sites.size), BrandPalette.carro)
                        }
                        if (dist != null) {
                            StatusPill(
                                if (dist < 1000) stringResource(R.string.simple_km_away_m, dist.roundToInt())
                                else stringResource(R.string.simple_km_away, formatDecimal(dist / 1000.0, 1, lang)),
                                BrandPalette.nap,
                            )
                        }
                        Button(
                            onClick = { onOpenStation(lead.id) },
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.map_open_details), maxLines = 1) }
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
