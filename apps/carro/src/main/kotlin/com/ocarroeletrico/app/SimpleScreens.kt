package com.ocarroeletrico.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ocarroeletrico.core.common.PromptMode
import com.ocarroeletrico.core.common.metresBetween
import com.ocarroeletrico.core.network.GridCell15km
import com.ocarroeletrico.core.network.isSameColocatedGroup
import com.ocarroeletrico.core.pricing.QuoteCar
import com.ocarroeletrico.core.pricing.QuoteOption
import com.ocarroeletrico.core.pricing.SiteQuote
import com.ocarroeletrico.uikit.BrandCard
import com.ocarroeletrico.uikit.BrandPalette
import com.ocarroeletrico.uikit.LocalBrandColors
import com.ocarroeletrico.uikit.Mascot
import com.ocarroeletrico.uikit.MascotBanner
import com.ocarroeletrico.uikit.SectionHeading
import com.ocarroeletrico.uikit.StatusPill
import kotlin.math.roundToInt

private fun SiteQuote.stationName(fallback: String): String =
    listOfNotNull(operator, address, city).firstOrNull { it.isNotBlank() } ?: fallback

private fun SiteQuote.minutes(): Int? = (session?.get("minutes") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()?.roundToInt()
private fun SiteQuote.kwhBilled(): String? = (session?.get("kwhBilled") as? kotlinx.serialization.json.JsonPrimitive)?.content

/** Modo Simples, tab 1: "Precisas de carregar agora?" — one clear answer, no acronyms. */
@Composable
fun CarregarScreen(
    state: CarroState,
    onLocate: () -> Unit,
    onRetryQuote: () -> Unit,
    onOpenStation: (String) -> Unit,
    onOpenPostos: () -> Unit,
    onOpenGarage: () -> Unit,
) {
    val lang = state.lang()
    val brand = LocalBrandColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MascotBanner(Mascot.Ohmigo, "ohmigo", stringResource(R.string.simple_carregar_sub))
        SectionHeading(stringResource(R.string.simple_carregar_title))

        val vehicle = state.garage.selectedVehicle
        val quoteCar = vehicle?.quoteCar() ?: QuoteCar.DEFAULT
        val pos = state.position
        val activeCell = state.browseCell ?: pos?.let { GridCell15km.of(it) }
        val chargers = state.chargers

        val activeQuotes = if (activeCell != null && chargers != null) {
            state.quotesById.values.filter { sq ->
                val site = chargers.site(sq.siteId)
                site != null && activeCell.contains(site.lat, site.lon)
            }
        } else {
            state.quotesById.values.toList()
        }
        val ranked = activeQuotes
            .filter { it.found && it.best?.total != null && it.status != "outOfOrder" && it.status != "inoperative" }
            .sortedBy { it.best!!.total!! }
        if (ranked.isEmpty()) {
            BrandCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        state.chargers == null && state.chargersTried -> {
                            Text(stringResource(R.string.postos_offline), color = brand.ink)
                            Button(onClick = { state.retryChargers() }) { Text(stringResource(R.string.retry)) }
                        }
                        activeCell != null && activeCell in state.quoteLoadingCells -> {
                            Text(stringResource(R.string.loading), color = brand.ink)
                        }
                        activeCell != null && activeCell in state.quoteFailedCells -> {
                            Text(stringResource(R.string.error_generic), color = brand.ink)
                            Button(onClick = onRetryQuote) { Text(stringResource(R.string.retry)) }
                        }
                        activeCell == null -> {
                            Text(stringResource(R.string.simple_no_quote_yet), color = brand.ink)
                            Text(stringResource(R.string.location_rationale_body), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = onOpenPostos, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.simple_browse_map), maxLines = 1) }
                                OutlinedButton(onClick = onLocate, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.where_am_i), maxLines = 1) }
                            }
                        }
                        else -> {
                            Text(stringResource(R.string.simple_no_quote_yet), color = brand.ink)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = onOpenPostos, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.simple_browse_map), maxLines = 1) }
                                OutlinedButton(onClick = onLocate, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.where_am_i), maxLines = 1) }
                            }
                        }
                    }
                }
            }
            return@Column
        }

        val bestSite = ranked.first()
        val bestSiteData = chargers?.site(bestSite.siteId)
        val distance = if (pos != null && bestSiteData != null) metresBetween(pos, bestSiteData.at) else null

        if (vehicle == null) {
            BrandCard {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.station_ref_car_note), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted, modifier = Modifier.weight(1f))
                    TextButton(onClick = onOpenGarage) { Text(stringResource(R.string.garagem_title), maxLines = 1) }
                }
            }
        }

        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(stringResource(R.string.simple_best_now), BrandPalette.ohmigo)
                    if (distance != null) {
                        Text(
                            if (distance < 1000) stringResource(R.string.simple_km_away_m, distance.roundToInt())
                            else stringResource(R.string.simple_km_away, formatDecimal(distance / 1000.0, 1, lang)),
                            style = MaterialTheme.typography.labelMedium,
                            color = brand.inkMuted,
                        )
                    }
                }
                Text(bestSite.stationName(bestSite.siteId), style = MaterialTheme.typography.titleLarge, color = brand.ink)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.simple_you_will_spend), style = MaterialTheme.typography.labelMedium, color = brand.inkMuted)
                        Text(formatEur(bestSite.best!!.total!!, lang), style = MaterialTheme.typography.headlineMedium, color = brand.ink(BrandPalette.ohmigo))
                        Text(stringResource(R.string.simple_from_to, quoteCar.startPct, quoteCar.targetPct), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.simple_time_stopped), style = MaterialTheme.typography.labelMedium, color = brand.inkMuted)
                        val minutes = bestSite.minutes()
                        Text(if (minutes != null) stringResource(R.string.simple_minutes, minutes) else "—", style = MaterialTheme.typography.headlineMedium, color = brand.ink)
                        bestSite.kwhBilled()?.let { kwh ->
                            Text("${formatDecimal(kwh.toDoubleOrNull() ?: 0.0, 1, lang)} kWh", style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                        }
                    }
                }
                val cheapest = bestSite.best!!
                val adhoc = bestSite.options.firstOrNull { it.kind == "adhoc" } ?: bestSite.options.firstOrNull { it.kind == "opc_direct" }
                PayRow(stringResource(R.string.simple_cheapest), cheapest.label ?: cheapest.tariffId ?: "", cheapest.total, highlight = true, lang = lang)
                if (adhoc != null && adhoc.total != null) {
                    PayRow(stringResource(R.string.simple_no_account), adhoc.label ?: "", adhoc.total, highlight = false, lang = lang)
                }
                Button(onClick = { onOpenStation(bestSite.siteId) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.simple_open_station), maxLines = 1)
                }
                val aiContextCharge = stringResource(R.string.ai_context_charge)
                TextButton(onClick = {
                    state.ask(
                        "${bestSite.stationName(bestSite.siteId)}: ${bestSite.minutes() ?: "?"} min, ${formatEur(bestSite.best!!.total!!, lang)}. ${bestSite.assumptions.joinToString(" ")}",
                        PromptMode.Eli5,
                        aiContextCharge,
                    )
                }) { Text(stringResource(R.string.simple_explain_ai)) }
            }
        }

        // Prefer distinct locations/powers for the secondary options so co-located identical posts
        // do not repeat the top recommendation three times.
        val distinctOthers = buildList {
            val chosen = mutableListOf(bestSite)
            for (candidate in ranked.drop(1)) {
                val candData = chargers?.site(candidate.siteId)
                val sameAsChosen = candData != null && chosen.any { picked ->
                    val pickedData = chargers.site(picked.siteId) ?: return@any false
                    isSameColocatedGroup(pickedData, candData)
                }
                if (!sameAsChosen) {
                    add(candidate)
                    chosen += candidate
                    if (size == 2) break
                }
            }
        }
        val otherOptions = if (distinctOthers.isNotEmpty()) distinctOthers else ranked.drop(1).take(2)
        if (otherOptions.isNotEmpty()) {
            SectionHeading(stringResource(R.string.simple_other_options))
            for (site in otherOptions) {
                BrandCard(Modifier.clickable { onOpenStation(site.siteId) }) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(site.stationName(site.siteId), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                            val d = if (pos != null) chargers?.site(site.siteId)?.let { metresBetween(pos, it.at) } else null
                            val meta = buildList {
                                if (d != null) add(if (d < 1000) stringResource(R.string.simple_km_away_m, d.roundToInt()) else stringResource(R.string.simple_km_away, formatDecimal(d / 1000.0, 1, lang)))
                                site.minutes()?.let { add(stringResource(R.string.simple_minutes, it)) }
                                site.best?.label?.let { add(it) }
                            }.joinToString(" · ")
                            Text(meta, style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                        }
                        Text(formatEur(site.best!!.total!!, lang), style = MaterialTheme.typography.titleMedium, color = brand.ink, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PayRow(label: String, who: String, total: Double?, highlight: Boolean, lang: String) {
    val brand = LocalBrandColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = brand.inkMuted)
            Text(who, style = MaterialTheme.typography.bodyMedium, color = brand.ink)
        }
        if (total != null) {
            Text(formatEur(total, lang), style = MaterialTheme.typography.titleMedium, color = if (highlight) brand.ink(BrandPalette.ohmigo) else brand.ink, fontWeight = FontWeight.Bold)
        }
    }
}

/** A light class for an OMIE price against today's average. Always paired with a word and a symbol. */
private enum class Light { Cheap, Fair, Pricey }

private fun classify(price: Double, average: Double): Light = when {
    price <= 0.0 -> Light.Cheap
    average <= 0.0 -> if (price <= 20.0) Light.Fair else Light.Pricey
    price <= average * 0.8 -> Light.Cheap
    price >= average * 1.2 -> Light.Pricey
    else -> Light.Fair
}

/** Modo Simples, tab 2: "É boa hora para carregar?" — the electricity traffic light. */
@Composable
fun BoaHoraScreen(state: CarroState, onOpenPrecos: () -> Unit) {
    val lang = state.lang()
    val brand = LocalBrandColors.current
    val omie = state.omie
    val current = omie.current
    val average = omie.today ?: omie.hourlyToday.map { it.price }.takeIf { it.isNotEmpty() }?.average()
    val light = if (current != null && average != null) classify(current, average) else null
    val title = when (light) {
        Light.Cheap -> stringResource(R.string.simple_hora_title_cheap)
        Light.Pricey -> stringResource(R.string.simple_hora_title_pricey)
        Light.Fair -> stringResource(R.string.simple_hora_title_fair)
        null -> stringResource(R.string.simple_hora_title_unknown)
    }
    val sub = when (light) {
        Light.Cheap -> stringResource(R.string.simple_hora_sub_cheap)
        Light.Pricey -> stringResource(R.string.simple_hora_sub_pricey)
        Light.Fair -> stringResource(R.string.simple_hora_sub_fair)
        null -> stringResource(R.string.simple_hora_sub_unknown)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MascotBanner(Mascot.Ceme, stringResource(R.string.semaforo_title), sub)
        SectionHeading(title)

        if (omie.hourlyToday.isEmpty() || average == null) {
            BrandCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!state.omieTried) {
                        Text(stringResource(R.string.loading), color = brand.ink)
                    } else {
                        Text(stringResource(R.string.simple_hora_sub_unknown), color = brand.ink)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { state.retryOmie() }) { Text(stringResource(R.string.retry)) }
                            OutlinedButton(onClick = onOpenPrecos) { Text(stringResource(R.string.tab_precos)) }
                        }
                    }
                }
            }
            return@Column
        }

        var nowHour by remember { mutableIntStateOf(java.time.Instant.now().atZone(AppGraph.LISBON_ZONE).hour) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(60_000)
                nowHour = java.time.Instant.now().atZone(AppGraph.LISBON_ZONE).hour
            }
        }
        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (block in omie.hourlyToday.sortedBy { it.hour }.chunked(3)) {
                    val blockAverage = block.map { it.price }.average()
                    val blockLight = classify(blockAverage, average)
                    val isNow = block.any { it.hour == nowHour }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val symbol = when (blockLight) {
                            Light.Cheap -> "▼"
                            Light.Fair -> "●"
                            Light.Pricey -> "▲"
                        }
                        val word = stringResource(
                            when (blockLight) {
                                Light.Cheap -> R.string.semaforo_green
                                Light.Fair -> R.string.semaforo_amber
                                Light.Pricey -> R.string.semaforo_red
                            }
                        )
                        val colour = when (blockLight) {
                            Light.Cheap -> BrandPalette.ohmigo
                            Light.Fair -> BrandPalette.oop
                            Light.Pricey -> BrandPalette.carro
                        }
                        Text(symbol, color = brand.ink(colour), fontWeight = FontWeight.Bold, modifier = Modifier.width(24.dp))
                        Column(Modifier.weight(1f)) {
                            val start = block.first().hour
                            val end = (block.last().hour + 1).coerceAtMost(24)
                            val range = if (end == 24) "${stringResource(R.string.semaforo_hour, start)}–24:00" else "${stringResource(R.string.semaforo_hour, start)}–${stringResource(R.string.semaforo_hour, end)}"
                            Text(range, style = MaterialTheme.typography.titleSmall, color = brand.ink)
                            Text("$word · ${stringResource(R.string.semaforo_price_mwh, formatMwh(blockAverage, lang))}", style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                        }
                        if (isNow) StatusPill(stringResource(R.string.semaforo_now), colour)
                    }
                }
            }
        }
        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.semaforo_legend), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                Text(stringResource(R.string.semaforo_fixed_tariff_note), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                val horaQuestion = stringResource(R.string.ai_q_boa_hora_fixed)
                val horaContext = stringResource(R.string.ai_context_hora)
                TextButton(onClick = {
                    state.ask(horaQuestion, PromptMode.Eli5, horaContext)
                }) { Text(stringResource(R.string.ai_cartoes)) }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Modo Simples, tab 3: "Dúvidas do dia a dia" — three one-sentence answers, no acronyms. */
@Composable
fun DuvidasScreen(state: CarroState, onOpenGuide: (String) -> Unit) {
    val brand = LocalBrandColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MascotBanner(Mascot.Voltaria, stringResource(R.string.duvidas_title), stringResource(R.string.duvidas_sub))
        // Strings are resolved here, in composable scope: the callbacks are plain lambdas.
        val q1 = stringResource(R.string.duvida1_q)
        val q2 = stringResource(R.string.duvida2_q)
        val q3 = stringResource(R.string.duvida3_q)
        val ctx1 = stringResource(R.string.ai_context_duvida_casa)
        val ctx2 = stringResource(R.string.ai_context_duvida_rua)
        val ctx3 = stringResource(R.string.ai_context_duvida_bateria)
        val readGuide = stringResource(R.string.read_guide)
        DuvidaCard(
            verdict = stringResource(R.string.duvida1_verdict),
            question = q1,
            answer = stringResource(R.string.duvida1_a),
            guideLabel = readGuide,
            onOpenGuide = { onOpenGuide("carregar-em-casa") },
            aiLabel = stringResource(R.string.ai_carta),
            onAsk = { state.ask(q1, PromptMode.Eli5, ctx1) },
        )
        DuvidaCard(
            verdict = stringResource(R.string.duvida2_verdict),
            question = q2,
            answer = stringResource(R.string.duvida2_a),
            guideLabel = readGuide,
            onOpenGuide = { onOpenGuide("carregamento-publico") },
            aiLabel = stringResource(R.string.ai_cartoes),
            onAsk = { state.ask(q2, PromptMode.Eli5, ctx2) },
        )
        DuvidaCard(
            verdict = stringResource(R.string.duvida3_verdict),
            question = q3,
            answer = stringResource(R.string.duvida3_a),
            guideLabel = readGuide,
            onOpenGuide = { onOpenGuide("baterias") },
            aiLabel = stringResource(R.string.ai_80),
            onAsk = { state.ask(q3, PromptMode.Eli5, ctx3) },
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun DuvidaCard(verdict: String, question: String, answer: String, guideLabel: String, onOpenGuide: () -> Unit, aiLabel: String, onAsk: () -> Unit) {
    val brand = LocalBrandColors.current
    BrandCard {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusPill(verdict, BrandPalette.voltaria)
            Text(question, style = MaterialTheme.typography.titleMedium, color = brand.ink)
            Text(answer, style = MaterialTheme.typography.bodyMedium, color = brand.inkMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onOpenGuide) { Text(guideLabel) }
            }
            TextButton(onClick = onAsk) { Text(aiLabel) }
        }
    }
}
