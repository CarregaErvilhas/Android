package com.ocarroeletrico.uikit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffold
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.material3.adaptive.navigationsuite.ExperimentalMaterial3AdaptiveNavigationSuiteApi
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private data class ConsumedPx(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0)

/** One bottom-bar / rail destination: an id, a visible label, a monochrome fallback icon and an optional mascot. */
data class NavDest(val id: String, val label: String, val icon: Int, val mascot: Mascot? = null)

/**
 * `NavigationSuiteScaffold`: a bottom `NavigationBar` on phones, a side `NavigationRail` (or drawer)
 * on foldables, tablets and landscape, chosen by the window size class. Labels are always shown;
 * the selected item is marked by the Material indicator and TalkBack state, never by colour alone.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class, ExperimentalMaterial3AdaptiveNavigationSuiteApi::class)
@Composable
fun BrandNavigationSuite(
    destinations: List<NavDest>,
    currentId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val highContrast = LocalBrandColors.current.highContrast
    NavigationSuiteScaffold(
        modifier = modifier,
        navigationSuiteItems = {
            destinations.forEach { dest ->
                val selected = dest.id == currentId
                item(
                    selected = selected,
                    onClick = { onSelect(dest.id) },
                    icon = {
                        val mascot = dest.mascot
                        if (mascot != null && !highContrast) {
                            Image(
                                painter = painterResource(mascot.res),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .size(26.dp)
                                    .alpha(if (selected) 1f else 0.72f),
                            )
                        } else {
                            Icon(painterResource(dest.icon), contentDescription = null)
                        }
                    },
                    label = {
                        Text(
                            dest.label,
                            maxLines = 2,
                            textAlign = TextAlign.Center,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        },
        content = {
            // Measure how much of each window edge the navigation chrome (bottom bar or side rail)
            // already occupies and consume those exact pixels so descendant safeDrawingPadding() /
            // imePadding() keeps bottom-bar / rail content clear of system bars without stacking
            // keyboard padding on top of the bottom NavigationBar.
            var consumedPx by remember { mutableStateOf(ConsumedPx()) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coords ->
                        val root = coords.findRootCoordinates()
                        val bounds = coords.boundsInRoot()
                        val next = ConsumedPx(
                            left = bounds.left.roundToInt().coerceAtLeast(0),
                            top = bounds.top.roundToInt().coerceAtLeast(0),
                            right = (root.size.width - bounds.right).roundToInt().coerceAtLeast(0),
                            bottom = (root.size.height - bounds.bottom).roundToInt().coerceAtLeast(0),
                        )
                        if (next != consumedPx) consumedPx = next
                    }
                    .consumeWindowInsets(
                        WindowInsets(
                            left = consumedPx.left,
                            top = consumedPx.top,
                            right = consumedPx.right,
                            bottom = consumedPx.bottom,
                        ),
                    ),
            ) {
                content()
            }
        },
    )
}

/**
 * Adaptive list/detail container: fills the full screen width with [list] while nothing is open
 * (so foldables and tablets never waste half the screen on an empty detail pane), and switches to
 * `ListDetailPaneScaffold` (side-by-side on wide screens, detail pane on phones) once [detailOpen]
 * is true. Callers with a scrollable list should hoist their `LazyListState` above this composable.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun BrandListDetail(
    detailOpen: Boolean,
    onBack: () -> Unit,
    list: @Composable () -> Unit,
    detail: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!detailOpen) {
        Box(modifier = modifier) { list() }
        return
    }
    val navigator = rememberListDetailPaneScaffoldNavigator<Any>()
    LaunchedEffect(Unit) {
        if (navigator.currentDestination?.pane != ListDetailPaneScaffoldRole.Detail) {
            navigator.navigateTo(ListDetailPaneScaffoldRole.Detail)
        }
    }
    BackHandler(enabled = true) { onBack() }
    ListDetailPaneScaffold(
        modifier = modifier,
        directive = navigator.scaffoldDirective,
        value = navigator.scaffoldValue,
        listPane = { AnimatedPane { list() } },
        detailPane = { AnimatedPane { detail() } },
    )
}

/**
 * The top bar: the app's mascot, its name, the "Perguntar à IA" button, and a second row with the
 * swipeable vehicle chip and the mode chip (which opens the profile sheet). The mode is never a
 * two-line switch here.
 */
@Composable
fun BrandTopBar(
    title: String,
    subtitle: String,
    mascot: Mascot,
    askAiLabel: String,
    onAskAi: () -> Unit,
    vehicles: List<VehicleChipItem>,
    selectedVehicleId: String?,
    onSelectVehicle: (String) -> Unit,
    onOpenGarage: () -> Unit,
    modeLabel: String,
    onOpenProfile: () -> Unit,
    modifier: Modifier = Modifier,
    showVehicleChip: Boolean = true,
) {
    val brand = LocalBrandColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(brand.appBackground)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            MascotImage(mascot, MascotSize.Small, decorative = true)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = brand.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = brand.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(
                onClick = onAskAi,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp, minWidth = 48.dp),
            ) {
                Text(askAiLabel, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (showVehicleChip) {
                VehicleChip(
                    vehicles = vehicles,
                    selectedId = selectedVehicleId,
                    onSelect = onSelectVehicle,
                    onOpenGarage = onOpenGarage,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp, minWidth = 48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(brand.subtle)
                    .clickable(role = Role.Button) { onOpenProfile() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(modeLabel, style = MaterialTheme.typography.labelLarge, color = brand.ink, maxLines = 1)
            }
        }
    }
}

/** A card with the brand's rounded corners and line; the standard container of every screen. */
@Composable
fun BrandCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val brand = LocalBrandColors.current
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = brand.card),
        border = BorderStroke(1.dp, brand.line),
    ) { content() }
}

/** A mascot with a speech bubble: the banner at the top of a section. */
@Composable
fun MascotBanner(mascot: Mascot, who: String, line: String, modifier: Modifier = Modifier) {
    val brand = LocalBrandColors.current
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = brand.wash(mascot.accent)),
        border = BorderStroke(1.dp, brand.line),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            MascotImage(mascot, MascotSize.Small, decorative = true)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(who, style = MaterialTheme.typography.labelMedium, color = brand.inkMuted)
                Text(line, style = MaterialTheme.typography.bodyMedium, color = brand.ink)
            }
        }
    }
}

/** A small status pill. Always carries a text or icon: colour alone never states anything. */
@Composable
fun StatusPill(text: String, accent: SiteAccent, modifier: Modifier = Modifier) {
    val brand = LocalBrandColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(brand.wash(accent))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = brand.ink(accent), fontWeight = FontWeight.Bold)
    }
}

/** Screen heading with an optional supporting line. */
@Composable
fun SectionHeading(title: String, supporting: String? = null, modifier: Modifier = Modifier) {
    val brand = LocalBrandColors.current
    Column(modifier = modifier.padding(vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = brand.ink)
        if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
    }
}

/** Single-line Material 3 pill search field with a leading search icon and a clear button. */
@Composable
fun BrandSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val brand = LocalBrandColors.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = brand.inkMuted) },
        trailingIcon = if (value.isNotEmpty()) {
            {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.uikit_clear_search), tint = brand.inkMuted)
                }
            }
        } else {
            null
        },
        singleLine = true,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier.fillMaxWidth(),
    )
}
