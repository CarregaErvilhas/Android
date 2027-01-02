package com.ocarroeletrico.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ocarroeletrico.core.common.PromptMode
import com.ocarroeletrico.core.voltaria.Incentive
import com.ocarroeletrico.core.voltaria.Skill
import com.ocarroeletrico.core.voltaria.VoltariaSearch
import com.ocarroeletrico.uikit.AgentIntents
import com.ocarroeletrico.uikit.BrandCard
import com.ocarroeletrico.uikit.BrandPalette
import com.ocarroeletrico.uikit.BrandSearchField
import com.ocarroeletrico.uikit.LocalBrandColors
import com.ocarroeletrico.uikit.Mascot
import com.ocarroeletrico.uikit.MascotBanner
import com.ocarroeletrico.uikit.SectionHeading
import com.ocarroeletrico.uikit.StatusPill

private fun groupLabel(id: String): Int? = when (id) {
    "casa" -> R.string.group_casa
    "rua" -> R.string.group_rua
    "carro" -> R.string.group_carro
    "dinheiro" -> R.string.group_dinheiro
    "pro" -> R.string.group_pro
    "ponte" -> R.string.group_ponte
    else -> null
}

/** Complete mode, tab 3: the Voltaria guides shipped in the APK, searched offline. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuiasScreen(state: CarroState, lang: String) {
    val bundle = state.bundle
    val brand = LocalBrandColors.current
    // Declared before the detail branch so the search and the chosen group survive opening a guide.
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    val open = state.openGuideSlug
    if (open != null) {
        val skill = bundle.skill(open)
        if (skill != null) {
            GuideDetail(state, skill, lang)
            return
        }
    }
    // The date moves on at midnight: the incentive states follow it.
    var today by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            today = java.time.LocalDate.now().toString()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MascotBanner(Mascot.Voltaria, stringResource(R.string.guias_banner_who), stringResource(R.string.guias_banner_line))
        SectionHeading(
            stringResource(R.string.guias_title),
            if (bundle.source.date.isNotBlank()) stringResource(R.string.guia_updated, bundle.source.date) else null,
        )
        BrandSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.guias_search),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(selected = group == null, onClick = { group = null }, label = { Text(stringResource(R.string.group_all, bundle.skills.size)) })
            for (g in bundle.groups) {
                val label = groupLabel(g.id)?.let { stringResource(it) } ?: g.id
                FilterChip(selected = group == g.id, onClick = { group = g.id }, label = { Text(label) })
            }
        }

        val selectedGroup = group
        val results: List<Skill> = if (query.isBlank()) {
            if (selectedGroup == null) {
                bundle.groups.flatMap { g -> g.skills.mapNotNull { slug -> bundle.skill(slug) } }.distinctBy { it.slug }
            } else bundle.skillsIn(selectedGroup)
        } else {
            VoltariaSearch.search(bundle, query, selectedGroup, limit = 30).map { it.skill }
        }

        if (results.isEmpty()) {
            Text(stringResource(R.string.guias_no_results), color = brand.inkMuted)
        } else {
            for (skill in results) {
                GuideRow(skill, lang) { state.openGuideSlug = skill.slug }
            }
        }

        if (query.isBlank() && selectedGroup == null) {
            SectionHeading(stringResource(R.string.guia_incentives_title))
            if (bundle.incentives.isEmpty()) {
                Text(stringResource(R.string.guia_incentives_empty), color = brand.inkMuted)
            } else {
                for (entry in bundle.incentives.take(12)) IncentiveCard(entry, lang, today)
            }
        }
        Spacer(Modifier.height(24.dp))
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.ime))
    }
}

@Composable
private fun GuideRow(skill: Skill, lang: String, onClick: () -> Unit) {
    val brand = LocalBrandColors.current
    BrandCard(Modifier.clickable(onClick = onClick)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                groupLabel(skill.group)?.let { StatusPill(stringResource(it), BrandPalette.voltaria) }
                if (skill.technical) StatusPill(stringResource(R.string.group_pro), BrandPalette.ampere)
            }
            Text(skill.title, style = MaterialTheme.typography.titleMedium, color = brand.ink)
            Text(skill.description, style = MaterialTheme.typography.bodySmall, color = brand.inkMuted, maxLines = 3)
        }
    }
}

@Composable
private fun IncentiveCard(entry: Incentive, lang: String, today: String) {
    val brand = LocalBrandColors.current
    val context = LocalContext.current
    val state = entry.state(today)
    val stateLabel = when (state) {
        "aberto" -> R.string.incentive_state_aberto
        "anunciado" -> R.string.incentive_state_anunciado
        "fechado" -> R.string.incentive_state_fechado
        else -> R.string.incentive_state_futuro
    }
    val accent = when (state) {
        "aberto" -> BrandPalette.ohmigo
        "anunciado", "futuro" -> BrandPalette.oop
        else -> BrandPalette.ampere
    }
    BrandCard {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(stringResource(stateLabel), accent)
                entry.validTo?.takeIf { it.isNotBlank() }?.let {
                    Text(stringResource(R.string.incentive_valid_until, it), style = MaterialTheme.typography.labelSmall, color = brand.inkMuted)
                }
            }
            Text(entry.text(lang), style = MaterialTheme.typography.bodySmall, color = brand.ink)
            entry.sourceUrl()?.let { url ->
                TextButton(onClick = { AgentIntents.openWeb(context, url) }) {
                    Text(url, style = MaterialTheme.typography.labelSmall, color = brand.ink(BrandPalette.voltaria), maxLines = 2)
                }
            }
        }
    }
}

@Composable
private fun GuideDetail(state: CarroState, skill: Skill, lang: String) {
    val brand = LocalBrandColors.current
    BackHandler { state.openGuideSlug = null }
    val eli5Hint = stringResource(R.string.guia_ai_eli5_hint)
    val fullHint = stringResource(R.string.guia_ai_full_hint)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TextButton(onClick = { state.openGuideSlug = null }) { Text("← " + stringResource(R.string.back)) }
        groupLabel(skill.group)?.let { StatusPill(stringResource(it), BrandPalette.voltaria) }
        Text(skill.title, style = MaterialTheme.typography.headlineSmall, color = brand.ink)
        Text(skill.description, style = MaterialTheme.typography.bodyMedium, color = brand.inkMuted)
        val guideContext = listOf(skill.title, skill.description, skill.body.take(1200)).filter { it.isNotBlank() }.joinToString(" — ")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = {
                state.ask("${skill.title}. $eli5Hint", PromptMode.Eli5, guideContext)
            }) { Text(stringResource(R.string.guia_ai_eli5_button), fontWeight = FontWeight.Bold) }
            TextButton(onClick = {
                state.ask("${skill.title}. $fullHint", PromptMode.Completo, guideContext)
            }) { Text(stringResource(R.string.guia_ask_ai), fontWeight = FontWeight.Bold) }
        }
        BrandCard {
            Column(Modifier.padding(14.dp)) {
                Text(skill.body, style = MaterialTheme.typography.bodyMedium, color = brand.ink)
            }
        }
        if (skill.files.isNotEmpty()) {
            SectionHeading(stringResource(R.string.guia_read_files))
            for (file in skill.files) {
                BrandCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(file.path, style = MaterialTheme.typography.titleSmall, color = brand.ink)
                        Text(file.text, style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                    }
                }
            }
        }
        if (state.bundle.source.date.isNotBlank()) {
            Text(stringResource(R.string.guia_updated, state.bundle.source.date), style = MaterialTheme.typography.labelSmall, color = brand.inkMuted)
        }
        Spacer(Modifier.height(24.dp))
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.ime))
    }
}
