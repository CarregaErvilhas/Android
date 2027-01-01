package com.ocarroeletrico.uikit

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ocarroeletrico.core.pricing.Vehicle
import kotlin.math.abs

/** The label of a vehicle in the top bar chip: nickname or catalogue name, and the "% -> %" it uses. */
fun Vehicle.chipLabel(fallback: String = "Carro"): String = "${displayName(fallback)} · ${startPct}→${targetPct}%"

/** The percentage range of a vehicle, never truncated in the chip. */
fun Vehicle.chipRange(): String = "${startPct}→${targetPct}%"

/**
 * The vehicle chip in the top bar.
 *
 * - **Swipe** left/right or up/down over the chip switches to the next/previous saved vehicle, with
 *   haptic feedback and a soft [AnimatedContent] change.
 * - **Tap** opens the full Garage sheet.
 * - TalkBack and switch access get explicit custom actions ("Next vehicle", "Previous vehicle",
 *   "Open garage"), because a swipe is not reachable for everyone.
 *
 * The target is at least 48 dp high and wide; the label never truncates the percentages.
 */
@Composable
fun VehicleChip(
    vehicles: List<Vehicle>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    onOpenGarage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val brand = LocalBrandColors.current
    val selected = vehicles.firstOrNull { it.id == selectedId } ?: vehicles.firstOrNull()
    val currentVehicles by rememberUpdatedState(vehicles)
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOpen by rememberUpdatedState(onOpenGarage)
    val nextLabel = stringResource(R.string.uikit_vehicle_next)
    val previousLabel = stringResource(R.string.uikit_vehicle_previous)
    val garageLabel = stringResource(R.string.uikit_open_garage)
    val defaultVehicleName = stringResource(R.string.uikit_vehicle_default)
    val label = selected?.chipLabel(defaultVehicleName) ?: stringResource(R.string.uikit_open_garage)
    val threshold = 48f

    fun step(delta: Int) {
        val list = currentVehicles
        if (list.size < 2) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            return
        }
        val at = list.indexOfFirst { it.id == currentSelected?.id }.coerceAtLeast(0)
        val target = list[Math.floorMod(at + delta, list.size)]
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        currentOnSelect(target.id)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp, minWidth = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(brand.subtle)
            .clickable(role = Role.Button, onClickLabel = garageLabel) { currentOpen() }
            .pointerInput(Unit) {
                var totalX = 0f
                var totalY = 0f
                detectDragGestures(
                    onDragStart = { totalX = 0f; totalY = 0f },
                    onDragEnd = {
                        val dx = totalX
                        val dy = totalY
                        if (abs(dx) >= abs(dy) && abs(dx) > threshold) step(if (dx < 0) 1 else -1)
                        else if (abs(dy) > threshold) step(if (dy < 0) 1 else -1)
                    },
                ) { change, dragAmount ->
                    change.consume()
                    totalX += dragAmount.x
                    totalY += dragAmount.y
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = label
                customActions = listOf(
                    CustomAccessibilityAction(nextLabel) { step(1); true },
                    CustomAccessibilityAction(previousLabel) { step(-1); true },
                    CustomAccessibilityAction(garageLabel) { currentOpen(); true },
                )
            }
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        AnimatedContent(
            targetState = selected?.id,
            transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
            label = "vehicle-chip",
        ) { id ->
            val vehicle = vehicles.firstOrNull { it.id == id } ?: selected
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (vehicle != null) {
                    // Only the name may be ellipsised; the percentage range always keeps its room.
                    Text(
                        text = vehicle.displayName(defaultVehicleName),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = brand.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        text = " · " + vehicle.chipRange(),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = brand.ink,
                        maxLines = 1,
                        softWrap = false,
                    )
                } else {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = brand.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
