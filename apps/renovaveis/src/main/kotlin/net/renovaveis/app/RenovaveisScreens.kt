package net.renovaveis.app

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ocarroeletrico.core.common.PromptMode
import com.ocarroeletrico.core.voltaria.Incentive
import com.ocarroeletrico.core.voltaria.Skill
import com.ocarroeletrico.core.voltaria.VoltariaSearch
import com.ocarroeletrico.uikit.BrandCard
import com.ocarroeletrico.uikit.BrandPalette
import com.ocarroeletrico.uikit.BrandSearchField
import com.ocarroeletrico.uikit.LocalBrandColors
import com.ocarroeletrico.uikit.Mascot
import com.ocarroeletrico.uikit.MascotBanner
import com.ocarroeletrico.uikit.MascotImage
import com.ocarroeletrico.uikit.MascotSize
import com.ocarroeletrico.uikit.SectionHeading
import com.ocarroeletrico.uikit.StatusPill

private fun renovaveisGroupLabel(id: String): Int? = when (id) {
    "casa" -> R.string.group_casa
    "calor" -> R.string.group_calor
    "tarifas" -> R.string.group_tarifas
    "partilha" -> R.string.group_partilha
    "agua" -> R.string.group_agua
    "baterias" -> R.string.group_baterias
    "centrais" -> R.string.group_centrais
    else -> null
}

/** The 25 energy guides of the Renováveis selection, searched offline. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RenovaveisGuias(state: RenovaveisState, lang: String, openGuide: String?, onOpen: (String?) -> Unit) {
    val bundle = state.bundle
    val brand = LocalBrandColors.current
    // Declared before the detail branch so the search and the chosen group survive opening a guide.
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    if (openGuide != null) {
        val skill = bundle.skill(openGuide)
        if (skill != null) {
            GuideDetail(state, skill, onBack = { onOpen(null) })
            return
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MascotBanner(Mascot.Renovaveis, stringResource(R.string.banner_who), stringResource(R.string.banner_line))
        if (bundle.source.date.isNotBlank()) {
            Text(stringResource(R.string.updated, bundle.source.date), style = MaterialTheme.typography.labelSmall, color = brand.inkMuted)
        }
        BrandSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.search),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(selected = group == null, onClick = { group = null }, label = { Text(stringResource(R.string.group_all, bundle.skills.size)) })
            for (g in bundle.groups) {
                val label = renovaveisGroupLabel(g.id)?.let { stringResource(it) } ?: g.id
                FilterChip(selected = group == g.id, onClick = { group = g.id }, label = { Text(label) })
            }
        }
        val selectedGroup = group
        val results: List<Skill> = if (query.isBlank()) {
            if (selectedGroup == null) bundle.groups.flatMap { g -> g.skills.mapNotNull { slug -> bundle.skill(slug) } }.distinctBy { it.slug }
            else bundle.skillsIn(selectedGroup)
        } else {
            VoltariaSearch.search(bundle, query, selectedGroup, limit = 30).map { it.skill }
        }
        if (results.isEmpty()) {
            Text(stringResource(R.string.no_results), color = brand.inkMuted)
        } else {
            for (skill in results) {
                BrandCard(Modifier.clickable { onOpen(skill.slug) }) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        renovaveisGroupLabel(skill.group)?.let { StatusPill(stringResource(it), BrandPalette.renovaveis) }
                        Text(skill.title, style = MaterialTheme.typography.titleMedium, color = brand.ink)
                        Text(skill.description, style = MaterialTheme.typography.bodySmall, color = brand.inkMuted, maxLines = 3)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.ime))
    }
}

@Composable
private fun GuideDetail(state: RenovaveisState, skill: Skill, onBack: () -> Unit) {
    val brand = LocalBrandColors.current
    BackHandler { onBack() }
    val eli5Hint = stringResource(R.string.guide_ai_eli5_hint)
    val fullHint = stringResource(R.string.guide_ai_full_hint)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TextButton(onClick = onBack) { Text("← " + stringResource(R.string.back)) }
        renovaveisGroupLabel(skill.group)?.let { StatusPill(stringResource(it), BrandPalette.renovaveis) }
        Text(skill.title, style = MaterialTheme.typography.headlineSmall, color = brand.ink)
        Text(skill.description, style = MaterialTheme.typography.bodyMedium, color = brand.inkMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val guideContext = listOf(skill.title, skill.description, skill.body.take(1200)).filter { it.isNotBlank() }.joinToString(" — ")
            TextButton(onClick = {
                state.aiQuestion = "${skill.title}. $eli5Hint"
                state.aiContext = guideContext
                state.aiMode = PromptMode.Eli5
                state.aiOpen = true
            }) { Text(stringResource(R.string.guide_ai_eli5), fontWeight = FontWeight.Bold) }
            TextButton(onClick = {
                state.aiQuestion = "${skill.title}. $fullHint"
                state.aiContext = guideContext
                state.aiMode = PromptMode.Completo
                state.aiOpen = true
            }) { Text(stringResource(R.string.guide_ai_full), fontWeight = FontWeight.Bold) }
        }
        BrandCard {
            Column(Modifier.padding(14.dp)) { Text(skill.body, style = MaterialTheme.typography.bodyMedium, color = brand.ink) }
        }
        if (skill.files.isNotEmpty()) {
            SectionHeading(stringResource(R.string.guide_files))
            for (file in skill.files) {
                BrandCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(file.path, style = MaterialTheme.typography.titleSmall, color = brand.ink)
                        Text(file.text, style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.ime))
    }
}

/** Incentives and deadlines from `knowledge/incentives.json`, dated against today. */
@Composable
fun RenovaveisApoios(state: RenovaveisState, lang: String, onOpenUrl: (String) -> Unit) {
    val brand = LocalBrandColors.current
    // The date moves on at midnight: deadline states and ordering follow it.
    var today by remember { mutableStateOf(java.time.LocalDate.now().toString()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            today = java.time.LocalDate.now().toString()
        }
    }
    val entries = state.bundle.incentives.sortedWith(compareBy<Incentive> { if (it.state(today) == "aberto") 0 else 1 }.thenByDescending { it.validFrom ?: "" })
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MascotBanner(Mascot.Renovaveis, stringResource(R.string.tab_apoios), stringResource(R.string.banner_line))
        SectionHeading(stringResource(R.string.incentives_title))
        if (entries.isEmpty()) {
            Text(stringResource(R.string.incentives_empty), color = brand.inkMuted)
        } else {
            for (entry in entries) {
                val st = entry.state(today)
                val label = when (st) {
                    "aberto" -> R.string.state_aberto
                    "anunciado" -> R.string.state_anunciado
                    "fechado" -> R.string.state_fechado
                    else -> R.string.state_futuro
                }
                val accent = when (st) {
                    "aberto" -> BrandPalette.ohmigo
                    "anunciado", "futuro" -> BrandPalette.oop
                    else -> BrandPalette.ampere
                }
                BrandCard {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(stringResource(label), accent)
                            entry.validTo?.takeIf { it.isNotBlank() }?.let {
                                Text(stringResource(R.string.valid_until, it), style = MaterialTheme.typography.labelSmall, color = brand.inkMuted)
                            }
                        }
                        Text(entry.text(lang), style = MaterialTheme.typography.bodySmall, color = brand.ink)
                        entry.sourceUrl()?.let { url ->
                            TextButton(onClick = { onOpenUrl(url) }) {
                                Text(url, style = MaterialTheme.typography.labelSmall, color = brand.ink(BrandPalette.renovaveis), maxLines = 2)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.ime))
    }
}

/** About: privacy, community licence and the mascot note. */
@Composable
fun RenovaveisSobre(state: RenovaveisState, lang: String, onOpenUrl: (String) -> Unit) {
    val brand = LocalBrandColors.current
    val pt = lang == "pt"
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MascotImage(Mascot.Renovaveis, MascotSize.Large, decorative = true)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, color = brand.ink)
                Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.labelMedium, color = brand.inkMuted)
            }
        }
        Text(stringResource(R.string.about_lead), style = MaterialTheme.typography.bodyMedium, color = brand.ink)
        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.about_privacy_title), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                Row {
                    Text("✓ ", color = brand.ink(BrandPalette.renovaveis), fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.about_p1), style = MaterialTheme.typography.bodySmall, color = brand.ink)
                }
                Row {
                    Text("✓ ", color = brand.ink(BrandPalette.renovaveis), fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.about_p2), style = MaterialTheme.typography.bodySmall, color = brand.ink)
                }
            }
        }
        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.about_licence_title), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                Text(stringResource(R.string.about_licence_notice), style = MaterialTheme.typography.bodyMedium, color = brand.ink)
                Button(onClick = { onOpenUrl(if (pt) "https://ocarroeletrico.com/licenciamento/" else "https://ocarroeletrico.com/en/licensing/") }) {
                    Text(stringResource(R.string.about_licence_cta))
                }
            }
        }
        Text(stringResource(R.string.about_mascot), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
        Spacer(Modifier.height(24.dp))
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.ime))
    }
}
