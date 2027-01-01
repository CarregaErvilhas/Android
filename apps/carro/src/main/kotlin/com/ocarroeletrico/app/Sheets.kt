package com.ocarroeletrico.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ocarroeletrico.core.pricing.Garage
import com.ocarroeletrico.core.pricing.Vehicle
import com.ocarroeletrico.core.voltaria.VehicleModel
import com.ocarroeletrico.core.voltaria.VoltariaSearch
import com.ocarroeletrico.uikit.BrandCard
import com.ocarroeletrico.uikit.BrandPalette
import com.ocarroeletrico.uikit.LocalBrandColors
import com.ocarroeletrico.uikit.Mascot
import com.ocarroeletrico.uikit.MascotImage
import com.ocarroeletrico.uikit.MascotSize
import com.ocarroeletrico.uikit.SectionHeading
import com.ocarroeletrico.uikit.StatusPill

/** The Garage sheet: several vehicles, catalogue or 100% custom, every field editable. */
@Composable
fun GarageSheet(state: CarroState, onClose: () -> Unit) {
    val brand = LocalBrandColors.current
    val lang = state.lang()
    val catalogue = state.bundle.vehicles
    var editing by remember { mutableStateOf<Vehicle?>(null) }
    var isNew by remember { mutableStateOf(false) }
    var browsing by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var openModel by remember { mutableStateOf<VehicleModel?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MascotImage(Mascot.Carro, MascotSize.Small, decorative = true)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.garagem_title), style = MaterialTheme.typography.titleLarge, color = brand.ink)
        }
        Text(stringResource(R.string.garagem_hint), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)

        val current = editing
        if (current != null) {
            VehicleEditor(
                vehicle = current,
                isNew = isNew,
                lang = lang,
                onCancel = { editing = null; isNew = false },
                onSave = { updated ->
                    if (isNew && state.garage.all.none { it.id == updated.id }) state.garage.add(updated) else state.garage.update(updated)
                    state.commitGarage()
                    editing = null
                    isNew = false
                },
            )
            return@Column
        }

        val vehicles = state.garage.all
        if (vehicles.isEmpty()) {
            Text(stringResource(R.string.garagem_empty), color = brand.inkMuted)
        }
        for (vehicle in vehicles) {
            val selected = vehicle.id == state.garage.selectedId
            BrandCard(Modifier.clickable {
                state.garage.select(vehicle.id)
                state.commitGarage()
            }) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val defaultCar = stringResource(com.ocarroeletrico.uikit.R.string.uikit_vehicle_default)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(vehicle.displayName(defaultCar), style = MaterialTheme.typography.titleMedium, color = brand.ink, modifier = Modifier.weight(1f))
                        if (selected) StatusPill(stringResource(R.string.garagem_selected), BrandPalette.ohmigo)
                    }
                    Text(
                        listOfNotNull(
                            "${formatDecimal(vehicle.batteryKwh, 1, lang)} kWh",
                            vehicle.acKw?.let { "${formatDecimal(it, 1, lang)} kW AC" },
                            vehicle.dcKw?.let { "${formatDecimal(it, 0, lang)} kW DC" },
                            "${vehicle.startPct}→${vehicle.targetPct}%",
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = brand.inkMuted,
                    )
                    if (vehicle.connectors.isNotEmpty()) {
                        Text(
                            stringResource(R.string.garagem_connectors) + ": " + vehicle.connectors.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = brand.inkMuted,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { editing = vehicle; isNew = false }) { Text(stringResource(R.string.garagem_edit)) }
                        TextButton(onClick = {
                            state.garage.remove(vehicle.id)
                            state.commitGarage()
                        }) { Text(stringResource(R.string.garagem_remove)) }
                    }
                }
            }
        }

        val atCapacity = state.garage.size >= Garage.MAX_VEHICLES
        if (atCapacity) Text(stringResource(R.string.garagem_limit), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
        if (state.vaultError) {
            Text(stringResource(R.string.garagem_save_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = { state.retryVault() }) { Text(stringResource(R.string.retry)) }
        } else if (state.saveFailed) {
            Text(stringResource(R.string.garagem_save_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = {
                editing = Vehicle(id = "custom-${System.currentTimeMillis()}", nickname = null, batteryKwh = 50.0, startPct = 20, targetPct = 80, acKw = 11.0, dcKw = 100.0)
                isNew = true
            }, modifier = Modifier.weight(1f), enabled = !atCapacity) { Text(stringResource(R.string.garagem_add_custom), maxLines = 1) }
            OutlinedButton(onClick = { browsing = !browsing; openModel = null }, modifier = Modifier.weight(1f), enabled = catalogue != null && !atCapacity) {
                Text(stringResource(R.string.garagem_add_catalogue), maxLines = 1)
            }
        }

        if (browsing && catalogue != null) {
            SectionHeading(stringResource(R.string.garagem_add_catalogue))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.garagem_search_brand)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val models = if (query.isBlank()) catalogue.models.take(20) else VoltariaSearch.searchVehicles(catalogue, query, limit = 20)
            val opened = openModel
            if (opened != null) {
                Text(opened.displayName, style = MaterialTheme.typography.titleMedium, color = brand.ink)
                for (version in opened.versions) {
                    val vehicle = Garage.fromCatalogue(opened, version)
                    // Snapshot the nullable years: VehicleVersion is from another module, so no smart cast.
                    val from = version.yearFrom
                    val to = version.yearTo
                    val years = when {
                        from != null && to != null -> stringResource(R.string.garagem_year_range, from, to)
                        from != null -> stringResource(R.string.garagem_year_open, from)
                        else -> ""
                    }
                    val alreadyInGarage = vehicle != null && state.garage.all.any { it.id == vehicle.id }
                    val full = state.garage.size >= Garage.MAX_VEHICLES
                    BrandCard(Modifier.clickable(enabled = vehicle != null && (alreadyInGarage || !full)) {
                        if (vehicle != null) {
                            if (alreadyInGarage) {
                                state.garage.select(vehicle.id)
                            } else if (!full) {
                                state.garage.add(vehicle)
                                state.garage.select(vehicle.id)
                            }
                            state.commitGarage()
                            browsing = false
                            openModel = null
                            query = ""
                        }
                    }) {
                        Column(Modifier.padding(12.dp)) {
                            Text("${version.name} · $years · ${version.market}", style = MaterialTheme.typography.bodyMedium, color = brand.ink)
                            if (vehicle != null) {
                                Text(
                                    stringResource(
                                        R.string.garagem_specs,
                                        formatDecimal(vehicle.batteryKwh, 1, lang),
                                        vehicle.dcKw?.let { formatDecimal(it, 0, lang) } ?: "?",
                                        version.wltpKm?.toString() ?: "?",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = brand.inkMuted,
                                )
                            } else {
                                Text(stringResource(R.string.garagem_no_battery), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                            }
                        }
                    }
                }
                TextButton(onClick = { openModel = null }) { Text("← " + stringResource(R.string.back)) }
            } else {
                for (model in models) {
                    BrandCard(Modifier.clickable { openModel = model }) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(model.displayName, style = MaterialTheme.typography.bodyMedium, color = brand.ink, modifier = Modifier.weight(1f))
                            Text("${model.versions.size} ${stringResource(R.string.garagem_versions)}", style = MaterialTheme.typography.labelSmall, color = brand.inkMuted)
                        }
                    }
                }
            }
        }
        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.uikit_close)) }
        Spacer(Modifier.height(16.dp))
    }
}

/** Lossless text for an editable number: 99.5 stays "99.5", 100.0 becomes "100". */
private fun editableNumber(value: Double): String =
    if (value.isFinite() && value % 1.0 == 0.0) value.toLong().toString() else value.toString()

@Composable
private fun VehicleEditor(vehicle: Vehicle, isNew: Boolean, lang: String, onCancel: () -> Unit, onSave: (Vehicle) -> Unit) {
    val brand = LocalBrandColors.current
    var nickname by remember(vehicle.id) { mutableStateOf(vehicle.nickname.orEmpty()) }
    var battery by remember(vehicle.id) { mutableStateOf(editableNumber(vehicle.batteryKwh)) }
    var ac by remember(vehicle.id) { mutableStateOf(vehicle.acKw?.let(::editableNumber).orEmpty()) }
    var dc by remember(vehicle.id) { mutableStateOf(vehicle.dcKw?.let(::editableNumber).orEmpty()) }
    var volts by remember(vehicle.id) { mutableStateOf(vehicle.volts?.toString().orEmpty()) }
    var start by remember(vehicle.id) { mutableStateOf(vehicle.startPct.toString()) }
    var target by remember(vehicle.id) { mutableStateOf(vehicle.targetPct.toString()) }
    var error by remember(vehicle.id) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            vehicle.catalogue?.let { "${it.brand} ${it.model} · ${it.versionId}" } ?: stringResource(R.string.garagem_custom_name),
            style = MaterialTheme.typography.titleMedium,
            color = brand.ink,
        )
        OutlinedTextField(value = nickname, onValueChange = { nickname = it }, label = { Text(stringResource(R.string.garagem_nickname)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = battery, onValueChange = { battery = it }, label = { Text(stringResource(R.string.garagem_battery)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = ac, onValueChange = { ac = it }, label = { Text(stringResource(R.string.garagem_ac)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = dc, onValueChange = { dc = it }, label = { Text(stringResource(R.string.garagem_dc)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = volts, onValueChange = { volts = it }, label = { Text(stringResource(R.string.garagem_volts)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = start, onValueChange = { start = it }, label = { Text(stringResource(R.string.garagem_start)) }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = target, onValueChange = { target = it }, label = { Text(stringResource(R.string.garagem_target)) }, singleLine = true, modifier = Modifier.weight(1f))
        }
        if (error) Text(stringResource(R.string.garagem_invalid), color = MaterialTheme.colorScheme.error)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = {
                fun number(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
                // Empty optional fields mean "not known" (null). A non-empty field that does not parse
                // or is out of range is an error: it never silently drops or rounds the old value.
                val b = number(battery)
                val s = start.trim().toIntOrNull()
                val t = target.trim().toIntOrNull()
                val acText = ac.trim()
                val dcText = dc.trim()
                val voltsText = volts.trim()
                val acValue = if (acText.isEmpty()) null else number(acText)?.takeIf { it in 1.0..43.0 }
                val dcValue = if (dcText.isEmpty()) null else number(dcText)?.takeIf { it in 1.0..500.0 }
                val voltsValue = if (voltsText.isEmpty()) null else voltsText.toIntOrNull()?.takeIf { it in 200..1000 }
                val acOk = acText.isEmpty() || acValue != null
                val dcOk = dcText.isEmpty() || dcValue != null
                val voltsOk = voltsText.isEmpty() || voltsValue != null
                if (b == null || b <= 0.0 || b > 250.0 || s == null || s !in 0..100 || t == null || t !in 1..100 || t <= s || !acOk || !dcOk || !voltsOk) {
                    error = true
                } else {
                    error = false
                    onSave(
                        vehicle.copy(
                            nickname = nickname.trim().ifBlank { null },
                            batteryKwh = b,
                            acKw = acValue,
                            dcKw = dcValue,
                            volts = voltsValue,
                            startPct = s,
                            targetPct = t,
                        )
                    )
                }
            }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.garagem_save)) }
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.garagem_cancel)) }
        }
    }
}

/** One site of the group, as in `brand/group.json`. */
data class GroupSite(
    val id: String,
    val namePt: String,
    val nameEn: String,
    val url: String?,
    val repo: String,
    val descPt: String,
    val descEn: String,
    val private: Boolean,
    val mascot: Mascot?,
)

val GROUP_SITES = listOf(
    GroupSite("carro", "O Carro Elétrico", "O Carro Elétrico", "https://ocarroeletrico.com/", "https://github.com/CarregaErvilhas/OCarroEletrico",
        "A mobilidade elétrica em Portugal explicada a quem conduz: carregar em casa e na rua, condomínio, instalação, apoios e impostos. Cada facto com a lei e a fonte.",
        "Electric mobility in Portugal explained for drivers: charging at home and on the road, condos, installation, grants and tax. Every fact with the law and its source.", false, Mascot.Carro),
    GroupSite("ohmigo", "ohmigo", "ohmigo", "https://ohmigo.ocarroeletrico.com/", "https://github.com/CarregaErvilhas/ohmigo-mcp",
        "Pergunta ao ChatGPT ou ao Claude quanto custa carregar e onde fica mais barato, em todos os postos públicos do país, dentro e fora da rede MOBI.E. Também sabe responder sobre o carro elétrico, painéis solares, baterias, aquecimento e renováveis.",
        "Ask ChatGPT or Claude what a charge costs and where it's cheapest, at every public charger in the country, on the MOBI.E network and off it. It can also answer questions on electric cars, solar panels, batteries, heating and renewables.", false, Mascot.Ohmigo),
    GroupSite("voltaria", "Voltaria", "Voltaria", "https://voltaria.ocarroeletrico.com/", "https://github.com/CarregaErvilhas/voltaria",
        "O conhecimento por trás dos outros: a lei, as normas e as regras da mobilidade elétrica e da energia em Portugal, escritas para assistentes de IA. Cada facto com a sua fonte.",
        "The knowledge behind the others: the law, the standards and the rules of electric mobility and energy in Portugal, written for AI assistants. Every fact with its source.", false, Mascot.Voltaria),
    GroupSite("nap", "Postos PT", "Postos PT", "https://postos.ocarroeletrico.com/", "https://github.com/CarregaErvilhas/nap-dashboard",
        "Todos os postos públicos que o Ponto de Acesso Nacional publica. Procura perto de ti, vê o estado ao vivo, as estatísticas da rede e os erros nos dados.",
        "Every public charger the National Access Point publishes. Search near you, see the live status, the network's statistics and the errors in the data.", false, Mascot.Nap),
    GroupSite("oop", "olh'o'posto", "olh'o'posto", "https://olhaoposto.ocarroeletrico.com/", "https://github.com/CarregaErvilhas/OlhaOPosto",
        "Fotos dos postos e das tomadas, tiradas pela comunidade. Cada posto tem um link que nunca muda, pelo ID oficial, para qualquer app ou mapa mostrar como é o posto antes de lá chegares.",
        "Photos of chargers and their sockets, taken by the community. Every charger has a link that never changes, by its official ID, so any app or map can show what it looks like before you get there.", false, Mascot.Oop),
    GroupSite("renovaveis", "Renováveis", "Renováveis", "https://renovaveis.net/", "https://github.com/CarregaErvilhas/Renovaveis",
        "As energias renováveis em Portugal explicadas a quem as quer usar: painéis, vento, água, geotermia, baterias, aquecimento, tarifas e comunidades de energia. Cada facto com a lei e a fonte.",
        "Renewable energy in Portugal explained for the people who want to use it: solar panels, wind, water, geothermal, batteries, heating, tariffs and energy communities. Every fact with the law and its source.", false, Mascot.Renovaveis),
    GroupSite("cabosolto", "Cabo Solto", "Cabo Solto", "https://cabosolto.ocarroeletrico.com/", "https://github.com/CarregaErvilhas/CaboSolto",
        "O jogo ao ar livre Caça aos Postos: diz de onde sais e quanto tempo tens, e recebe uma volta pelos postos a que falta foto no olh'o'posto ou resposta no mapa.",
        "The Caça aos Postos outdoor game: say where you start and how long you have, and get a loop through EV chargers that still need a photo on olh'o'posto or an answer on the map.", false, Mascot.Cabosolto),
    GroupSite("ceme", "Comparador CEME", "EV Tariff Comparison", "https://ceme.ocarroeletrico.com/", "https://github.com/CarregaErvilhas/CEME",
        "Compara os tarifários de quem te vende a energia na rede MOBI.E. Faz as contas com as tarifas de acesso às redes, o preço do mercado ibérico e os impostos, à hora a que carregas.",
        "Compares the tariffs of the companies that sell energy on the MOBI.E network. It does the maths with the grid access tariffs, the Iberian market price and the taxes, at the hour you charge.", false, Mascot.Ceme),
    GroupSite("pano", "Panoramax", "Panoramax", "https://panoramax.ocarroeletrico.com/", "https://github.com/CarregaErvilhas/OlhaOPosto/tree/main/panoramax",
        "Onde ficam guardadas as fotos do olh'o'posto, com o mapa e o visualizador. É um servidor Panoramax, o software livre de fotos de rua que o OpenStreetMap usa, montado só para postos de carregamento e federado na rede Panoramax.",
        "Where olh'o'posto's photos are stored, with the map and the viewer. It's a Panoramax server, the free street-photo software OpenStreetMap uses, set up for charging stations only and federated with the Panoramax network.", false, null),
    GroupSite("ampere", "AmpereArchive", "AmpereArchive", null, "https://github.com/CarregaErvilhas/AmpereArchive",
        "Guarda a história dos postos. Lê o NAP a cada minuto e arquiva o que mudou, porque o NAP só mostra o presente. É daqui que o ohmigo tira o estado ao vivo e o Postos PT o histórico.",
        "Keeps the chargers' history. It reads the NAP every minute and archives what changed, because the NAP only shows the present. ohmigo gets its live status from here, and Postos PT its history.", true, Mascot.Ampere),
)

/** "Sobre / O grupo": privacy promises, the community licence notice and the group's sites. */
@Composable
fun AboutScreen(lang: String, version: String, onBack: () -> Unit, onOpenUrl: (String) -> Unit) {
    val brand = LocalBrandColors.current
    val pt = lang == "pt"
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onBack) { Text("← " + stringResource(R.string.back)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            MascotImage(Mascot.Carro, MascotSize.Large, decorative = true)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(stringResource(R.string.sobre_title), style = MaterialTheme.typography.headlineSmall, color = brand.ink)
                Text(stringResource(R.string.sobre_version, version), style = MaterialTheme.typography.labelMedium, color = brand.inkMuted)
            }
        }
        Text(stringResource(R.string.sobre_lead), style = MaterialTheme.typography.bodyMedium, color = brand.ink)

        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.sobre_privacy_title), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                for (line in listOf(R.string.sobre_p1, R.string.sobre_p2, R.string.sobre_p3, R.string.sobre_p4, R.string.sobre_p5)) {
                    Row {
                        Text("✓ ", color = brand.ink(BrandPalette.ohmigo), fontWeight = FontWeight.Bold)
                        Text(stringResource(line), style = MaterialTheme.typography.bodySmall, color = brand.ink)
                    }
                }
            }
        }

        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.sobre_licence_title), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                Text(stringResource(R.string.sobre_licence_notice), style = MaterialTheme.typography.bodyMedium, color = brand.ink)
                Button(onClick = { onOpenUrl(if (pt) "https://ocarroeletrico.com/licenciamento/" else "https://ocarroeletrico.com/en/licensing/") }) {
                    Text(stringResource(R.string.sobre_licence_cta))
                }
            }
        }

        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.sobre_group_title), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                Text(stringResource(R.string.sobre_mascot_note), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
            }
        }

        for (site in GROUP_SITES) {
            BrandCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        site.mascot?.let {
                            MascotImage(it, MascotSize.Small, decorative = true)
                            Spacer(Modifier.width(8.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(if (pt) site.namePt else site.nameEn, style = MaterialTheme.typography.titleMedium, color = brand.ink)
                            Text(site.url?.removePrefix("https://")?.trimEnd('/') ?: site.repo.removePrefix("https://"), style = MaterialTheme.typography.labelSmall, color = brand.inkMuted)
                        }
                        if (site.id == "carro") StatusPill(stringResource(R.string.sobre_here), BrandPalette.carro)
                    }
                    Text(if (pt) site.descPt else site.descEn, style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (site.url != null && site.id != "carro") {
                            TextButton(onClick = { onOpenUrl(site.url) }) { Text(stringResource(R.string.sobre_open_site), maxLines = 1) }
                        }
                        TextButton(onClick = { onOpenUrl(site.repo) }) { Text(stringResource(R.string.sobre_repo), maxLines = 1) }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
