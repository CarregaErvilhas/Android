package com.ocarroeletrico.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ocarroeletrico.core.common.PromptMode
import com.ocarroeletrico.core.pricing.CardKind
import com.ocarroeletrico.core.pricing.TariffResult
import com.ocarroeletrico.core.pricing.Wallet
import com.ocarroeletrico.core.pricing.WalletCard
import com.ocarroeletrico.uikit.BrandCard
import com.ocarroeletrico.uikit.BrandPalette
import com.ocarroeletrico.uikit.LocalBrandColors
import com.ocarroeletrico.uikit.Mascot
import com.ocarroeletrico.uikit.MascotBanner
import com.ocarroeletrico.uikit.SectionHeading
import com.ocarroeletrico.uikit.StatusPill
import kotlin.math.roundToInt

/** Complete mode, tab 2: "A Minha Carteira, Simulador CEME e OMIE". */
@Composable
fun PrecosOmieScreen(state: CarroState) {
    val lang = state.lang()
    val brand = LocalBrandColors.current
    val omie = state.omie
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MascotBanner(Mascot.Ceme, stringResource(R.string.omie_banner_who), stringResource(R.string.omie_banner_line))
        SectionHeading(stringResource(R.string.omie_title))

        // KPI row: now, 30-day average, next-month futures.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KpiCard(stringResource(R.string.omie_kpi_now), omie.current?.let { formatMwh(it, lang) } ?: "—", stringResource(R.string.omie_per_mwh), Modifier.weight(1f))
            KpiCard(stringResource(R.string.omie_kpi_avg), omie.last30?.let { formatMwh(it, lang) } ?: "—", stringResource(R.string.omie_per_mwh), Modifier.weight(1f))
            KpiCard(stringResource(R.string.omie_kpi_futures), omie.futures?.let { formatMwh(it, lang) } ?: "—", stringResource(R.string.omie_omip), Modifier.weight(1f))
        }

        // OMIE hourly bars: shorter bar = cheaper hour.
        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.omie_chart_title), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                val hourly = omie.hourlyToday.sortedBy { it.hour }
                if (hourly.isEmpty()) {
                    if (!state.omieTried) {
                        Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                    } else {
                        Text(stringResource(R.string.omie_no_data), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                        OutlinedButton(onClick = { state.retryOmie() }) { Text(stringResource(R.string.retry)) }
                    }
                } else {
                    val cheapest = hourly.minByOrNull { it.price }
                    val priciest = hourly.maxByOrNull { it.price }
                    val average = hourly.map { it.price }.average()
                    val summaryLine = "OMIE: ${omie.current?.let { formatMwh(it, lang) } ?: "—"} €/MWh · ${stringResource(R.string.omie_hourly_avg)}: ${formatMwh(average, lang)} €/MWh" +
                        (cheapest?.let { " · ${stringResource(R.string.omie_cheapest_hour)}: ${stringResource(R.string.semaforo_hour, it.hour)} (${formatMwh(it.price, lang)} €/MWh)" } ?: "")
                    val desc = stringResource(R.string.omie_chart_desc) + " " + summaryLine +
                        (priciest?.let { " · max ${stringResource(R.string.semaforo_hour, it.hour)} (${formatMwh(it.price, lang)} €/MWh)" } ?: "")
                    val barColour = MaterialTheme.colorScheme.primary
                    var nowHour by remember { mutableIntStateOf(java.time.Instant.now().atZone(AppGraph.LISBON_ZONE).hour) }
                    LaunchedEffect(Unit) {
                        while (true) {
                            delay(60_000)
                            nowHour = java.time.Instant.now().atZone(AppGraph.LISBON_ZONE).hour
                        }
                    }
                    val highlight = brand.ink(BrandPalette.ceme)
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .semantics { contentDescription = desc },
                    ) {
                        val max = hourly.maxOf { it.price }.coerceAtLeast(0.001)
                        val min = hourly.minOf { it.price }
                        val span = (max - min).coerceAtLeast(0.001)
                        val barW = size.width / hourly.size
                        for ((i, point) in hourly.withIndex()) {
                            val ratio = ((point.price - min) / span * 0.85 + 0.15).toFloat()
                            val h = size.height * ratio
                            drawRect(
                                color = if (point.hour == nowHour) highlight else barColour,
                                topLeft = Offset(i * barW + barW * 0.1f, size.height - h),
                                size = Size(barW * 0.8f, h),
                            )
                        }
                    }
                    val tickCount = minOf(7, hourly.size)
                    val tickIndices = if (tickCount <= 1) listOf(0) else (0 until tickCount).map { idx ->
                        idx * (hourly.size - 1) / (tickCount - 1)
                    }.distinct()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        for (idx in tickIndices) {
                            Text("%02dh".format(hourly[idx].hour), style = MaterialTheme.typography.labelSmall, color = brand.inkMuted)
                        }
                    }
                    Text(
                        summaryLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = brand.inkMuted,
                    )
                }
            }
        }

        // CEME simulator: the energy share, with the kWh slider.
        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.simulador_title), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                Text(
                    "${stringResource(R.string.simulador_region_cont)} · ${stringResource(R.string.simulador_kwh, state.simKwh)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = brand.inkMuted,
                )
                Slider(
                    value = state.simKwh.toFloat(),
                    onValueChange = { state.simKwh = it.roundToInt() },
                    valueRange = 10f..75f,
                    steps = 64,
                    modifier = Modifier.fillMaxWidth(),
                )
                // Only an answer for the amount currently on the slider: never show 10 kWh prices under 75 kWh.
                val sim = state.sim?.takeIf { it.kwh != null && kotlin.math.abs(it.kwh!! - state.simKwh) < 0.01 }
                val results = sim?.data.orEmpty().filter { it.totalEur != null }.sortedBy { it.totalEur }
                if (results.isEmpty()) {
                    Text(stringResource(R.string.simulador_no_data), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                } else {
                    for (tariff in results.take(8)) SimRow(tariff, lang)
                }
                Text(stringResource(R.string.simulador_breakdown), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                val simQuestion = stringResource(R.string.ai_q_simulador, state.simKwh)
                val omieContext = stringResource(R.string.ai_context_omie)
                TextButton(onClick = {
                    state.ask(simQuestion, PromptMode.Completo, omieContext)
                }) { Text(stringResource(R.string.simulador_ai)) }
            }
        }

        // My wallet: cards, apps and direct offers the person has.
        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.wallet_title), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                val cards = state.wallet.all
                if (cards.isEmpty()) {
                    Text(stringResource(R.string.wallet_empty), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                }
                for (card in cards) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(card.label, style = MaterialTheme.typography.bodyMedium, color = brand.ink, fontWeight = FontWeight.Bold)
                            val kind = when (card.kind) {
                                CardKind.Ceme -> R.string.wallet_kind_ceme
                                CardKind.Direct -> R.string.wallet_kind_direct
                                CardKind.Adhoc -> R.string.wallet_kind_adhoc
                            }
                            Text(
                                listOfNotNull(stringResource(kind), card.tariffId).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = brand.inkMuted,
                            )
                        }
                        Switch(
                            checked = card.mine,
                            onCheckedChange = { mine ->
                                state.wallet.setMine(card.id, mine)
                                state.commitWallet()
                            },
                        )
                        TextButton(onClick = {
                            state.wallet.remove(card.id)
                            state.commitWallet()
                        }) { Text(stringResource(R.string.wallet_remove)) }
                    }
                }
                AddCardForm(state)
                if (state.vaultError) {
                    Text(stringResource(R.string.wallet_save_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { state.retryVault() }) { Text(stringResource(R.string.retry)) }
                } else if (state.saveFailed) {
                    Text(stringResource(R.string.wallet_save_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Text(stringResource(R.string.wallet_note), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                val walletLabels = state.wallet.all.joinToString(", ") { it.label }
                val walletQuestion = if (walletLabels.isBlank()) {
                    stringResource(R.string.ai_q_wallet_empty)
                } else {
                    stringResource(R.string.ai_q_wallet, walletLabels)
                }
                val walletContext = stringResource(R.string.ai_context_wallet)
                TextButton(onClick = {
                    state.ask(walletQuestion, PromptMode.Completo, walletContext)
                }) { Text(stringResource(R.string.wallet_simulate_ai)) }
            }
        }
        Spacer(Modifier.height(24.dp))
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.ime))
    }
}

@Composable
private fun KpiCard(label: String, value: String, note: String, modifier: Modifier = Modifier) {
    val brand = LocalBrandColors.current
    BrandCard(modifier) {
        Column(Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = brand.inkMuted, maxLines = 2)
            Text(value, style = MaterialTheme.typography.titleLarge, color = brand.ink(BrandPalette.ceme), fontWeight = FontWeight.Bold)
            Text(note, style = MaterialTheme.typography.labelSmall, color = brand.inkMuted)
        }
    }
}

@Composable
private fun SimRow(tariff: TariffResult, lang: String) {
    val brand = LocalBrandColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tariff.name ?: tariff.id, style = MaterialTheme.typography.bodyMedium, color = brand.ink)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                tariff.ceme?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = brand.inkMuted) }
                tariff.voltage?.let {
                    Text(
                        stringResource(if (it == "MT") R.string.simulador_voltage_mt else R.string.simulador_voltage_bt),
                        style = MaterialTheme.typography.labelSmall,
                        color = brand.inkMuted,
                    )
                }
                if (tariff.popular) StatusPill(stringResource(R.string.simulador_popular), BrandPalette.ceme)
            }
        }
        tariff.totalEur?.let {
            Text(formatEur(it, lang), style = MaterialTheme.typography.titleSmall, color = brand.ink, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AddCardForm(state: CarroState) {
    var label by remember { mutableStateOf("") }
    var tariffId by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.wallet_add_card), style = MaterialTheme.typography.titleSmall, color = LocalBrandColors.current.ink)
        OutlinedTextField(
            value = label,
            onValueChange = { label = it },
            placeholder = { Text(stringResource(R.string.wallet_label_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = tariffId,
            onValueChange = { tariffId = it },
            placeholder = { Text(stringResource(R.string.wallet_tariff_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                val name = label.trim()
                if (name.isNotEmpty()) {
                    state.wallet.add(
                        WalletCard(
                            id = "card-${System.currentTimeMillis()}",
                            label = name,
                            kind = CardKind.Ceme,
                            tariffId = tariffId.trim().ifBlank { null },
                        )
                    )
                    state.commitWallet()
                    label = ""
                    tariffId = ""
                }
            },
            enabled = label.isNotBlank(),
        ) { Text(stringResource(R.string.wallet_add)) }
    }
}
