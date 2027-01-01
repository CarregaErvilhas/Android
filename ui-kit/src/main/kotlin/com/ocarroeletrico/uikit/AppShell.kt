package com.ocarroeletrico.uikit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffold
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.material3.adaptive.navigationsuite.ExperimentalMaterial3AdaptiveNavigationSuiteApi
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ocarroeletrico.core.pricing.Vehicle

/** One bottom-bar / rail destination: an id, a visible label and a monochrome icon drawable. */
data class NavDest(val id: String, val label: String, val icon: Int)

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
    NavigationSuiteScaffold(
        modifier = modifier,
        navigationSuiteItems = {
            destinations.forEach { dest ->
                item(
                    selected = dest.id == currentId,
                    onClick = { onSelect(dest.id) },
                    icon = { Icon(painterResource(dest.icon), contentDescription = null) },
                    label = { Text(dest.label, maxLines = 1) },
                )
            }
        },
        content = content,
    )
}

/**
 * `ListDetailPaneScaffold`: list/map on the left and the station sheet, Voltaria article or CEME
 * simulator on the right, side by side on tablets and foldables, one pane at a time on a phone.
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
    val navigator = rememberListDetailPaneScaffoldNavigator<Any>()
    LaunchedEffect(detailOpen) {
        if (detailOpen) {
            if (navigator.currentDestination?.pane != ListDetailPaneScaffoldRole.Detail) {
                navigator.navigateTo(ListDetailPaneScaffoldRole.Detail)
            }
        } else if (
            navigator.currentDestination?.pane != ListDetailPaneScaffoldRole.List &&
            navigator.canNavigateBack(BackNavigationBehavior.PopUntilCurrentDestinationChange)
        ) {
            // PopUntilCurrentDestinationChange, not the default visibility guard: in a two-pane
            // layout both panes stay visible, and the detail destination must still become List.
            navigator.navigateBack(BackNavigationBehavior.PopUntilCurrentDestinationChange)
        }
    }
    BackHandler(enabled = detailOpen) { onBack() }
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
    vehicles: List<Vehicle>,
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
