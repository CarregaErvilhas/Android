package com.ocarroeletrico.uikit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The two interfaces over the same data: Modo Simples (ELI5) and Modo Completo. */
enum class AppMode { Simple, Complete }

/**
 * First start: an illustrated choice between Modo Simples and Modo Completo, with the mascots that
 * speak for each. Nothing is hidden for good: the profile sheet switches mode at any time.
 */
@Composable
fun ModeOnboarding(onChosen: (AppMode) -> Unit, modifier: Modifier = Modifier) {
    val brand = LocalBrandColors.current
    // Saveable: rotating the phone on the first screen keeps the mode the person picked.
    var chosen by rememberSaveable { mutableStateOf(AppMode.Simple) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(brand.appBackground)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MascotImage(Mascot.Lince, MascotSize.Large, decorative = true)
            Spacer(Modifier.width(8.dp))
            Column {
                Text(stringResource(R.string.uikit_onboarding_title), style = MaterialTheme.typography.headlineSmall, color = brand.ink)
                Text("O Carro Elétrico", style = MaterialTheme.typography.titleSmall, color = brand.inkMuted)
            }
        }
        if (!brand.highContrast) {
            // Continuous 8-colour spectrum ribbon (not dots, so it never reads as carousel pagination).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(999.dp)),
            ) {
                for (accent in listOf(
                    BrandPalette.carro,
                    BrandPalette.ohmigo,
                    BrandPalette.voltaria,
                    BrandPalette.nap,
                    BrandPalette.oop,
                    BrandPalette.ceme,
                    BrandPalette.cabosolto,
                    BrandPalette.ampere,
                )) {
                    Box(Modifier.weight(1f).fillMaxSize().background(accent.colour))
                }
            }
        }
        ModeCard(
            mode = AppMode.Simple,
            selected = chosen == AppMode.Simple,
            mascot = Mascot.Ohmigo,
            title = stringResource(R.string.uikit_onboarding_simple),
            description = stringResource(R.string.uikit_onboarding_simple_desc),
            onSelect = { chosen = AppMode.Simple },
        )
        ModeCard(
            mode = AppMode.Complete,
            selected = chosen == AppMode.Complete,
            mascot = Mascot.Carro,
            title = stringResource(R.string.uikit_onboarding_complete),
            description = stringResource(R.string.uikit_onboarding_complete_desc),
            onSelect = { chosen = AppMode.Complete },
        )
        Button(
            onClick = { onChosen(chosen) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Text(stringResource(R.string.uikit_onboarding_continue), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ModeCard(mode: AppMode, selected: Boolean, mascot: Mascot, title: String, description: String, onSelect: () -> Unit) {
    val brand = LocalBrandColors.current
    Card(
        colors = CardDefaults.cardColors(containerColor = if (selected) brand.wash(mascot.accent) else brand.card),
        border = BorderStroke(if (selected) 3.dp else 1.dp, if (selected) brand.ink(mascot.accent) else brand.line),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            MascotImage(mascot, MascotSize.Large, decorative = true)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleLarge, color = brand.ink)
                Text(description, style = MaterialTheme.typography.bodyMedium, color = brand.inkMuted)
            }
        }
    }
}

/**
 * One-line mode switch for the profile sheet: `SingleChoiceSegmentedButtonRow` never wraps into a
 * two-line top bar. The top bar only shows the current mode as a chip that opens the profile sheet.
 */
@Composable
fun ModeSwitcher(mode: AppMode, onChange: (AppMode) -> Unit, modifier: Modifier = Modifier) {
    val options = listOf(AppMode.Simple to R.string.uikit_mode_simple, AppMode.Complete to R.string.uikit_mode_complete)
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = mode == value,
                onClick = { onChange(value) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
            ) {
                Text(stringResource(label), maxLines = 1)
            }
        }
    }
}

/** The profile sheet: mode, theme, high contrast, language and the link to "Sobre / O grupo". */
@Composable
fun ProfileSheetContent(
    mode: AppMode,
    onModeChange: (AppMode) -> Unit,
    theme: ThemeChoice,
    onThemeChange: (ThemeChoice) -> Unit,
    highContrast: Boolean,
    onHighContrastChange: (Boolean) -> Unit,
    language: String,
    onLanguageChange: (String) -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val brand = LocalBrandColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(stringResource(R.string.uikit_mode_label), style = MaterialTheme.typography.titleMedium, color = brand.ink)
        ModeSwitcher(mode, onModeChange)

        Text(stringResource(R.string.uikit_theme), style = MaterialTheme.typography.titleMedium, color = brand.ink)
        val themes = listOf(
            ThemeChoice.System to R.string.uikit_theme_system,
            ThemeChoice.Light to R.string.uikit_theme_light,
            ThemeChoice.Dark to R.string.uikit_theme_dark,
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            themes.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = theme == value,
                    onClick = { onThemeChange(value) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = themes.size),
                ) {
                    Text(stringResource(label), maxLines = 1)
                }
            }
        }

        // The whole row is the switch for TalkBack: the label names it, and the child switch
        // passes clicks up (onCheckedChange = null) so the label is tappable too.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = highContrast, role = Role.Switch, onValueChange = onHighContrastChange),
        ) {
            Text(stringResource(R.string.uikit_high_contrast), style = MaterialTheme.typography.titleMedium, color = brand.ink, modifier = Modifier.weight(1f))
            Switch(checked = highContrast, onCheckedChange = null)
        }

        Text(stringResource(R.string.uikit_language), style = MaterialTheme.typography.titleMedium, color = brand.ink)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            val languages = listOf("pt-PT" to "PT", "en-GB" to "EN")
            languages.forEachIndexed { index, (tag, label) ->
                SegmentedButton(
                    selected = language == tag,
                    onClick = { onLanguageChange(tag) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = languages.size),
                ) {
                    Text(label, maxLines = 1)
                }
            }
        }

        TextButton(onClick = onOpenAbout, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.uikit_about), fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
    }
}
