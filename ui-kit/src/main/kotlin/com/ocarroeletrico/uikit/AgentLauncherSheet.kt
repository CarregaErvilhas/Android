package com.ocarroeletrico.uikit

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ocarroeletrico.core.common.AgentPrompts
import com.ocarroeletrico.core.common.AiApp
import com.ocarroeletrico.core.common.PromptMode

/**
 * The intents behind "Perguntar à IA". Only `Intent.ACTION_SEND` with `text/plain` is used (the
 * manifest's `<queries>` declares nothing else), so no package list is scraped and no app is
 * tracked. If the chosen assistant is not installed or refuses, the system share sheet opens; if
 * even that fails, the prompt is copied to the clipboard.
 */
object AgentIntents {
    fun sendIntent(prompt: String, packageName: String? = null): Intent =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, prompt)
            putExtra(Intent.EXTRA_SUBJECT, "O Carro Elétrico")
            if (packageName != null) setPackage(packageName)
        }

    /**
     * Opens [app] with the prompt. Copies the prompt to the clipboard first so apps that ignore
     * long `EXTRA_TEXT` (and web-only assistants) still let the person paste it in one tap.
     */
    fun launch(context: Context, app: AiApp, prompt: String): Boolean {
        copy(context, prompt)
        if (app.packageName != null) {
            val direct = sendIntent(prompt, app.packageName)
            if (direct.resolveActivity(context.packageManager) != null) {
                try {
                    context.startActivity(direct)
                    return true
                } catch (_: ActivityNotFoundException) {
                    // fall through to the share sheet
                } catch (_: SecurityException) {
                    // fall through to the share sheet
                }
            }
            return shareChooser(context, prompt)
        }
        return openWeb(context, app.url) || shareChooser(context, prompt)
    }

    /** Android's own share sheet: any app, including ones not in the catalogue. */
    fun shareChooser(context: Context, prompt: String): Boolean {
        val chooser = Intent.createChooser(sendIntent(prompt), null)
        return try {
            context.startActivity(chooser)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    fun openWeb(context: Context, url: String): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    fun copy(context: Context, text: String) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("O Carro Elétrico", text))
    }
}

/**
 * "Perguntar à IA": shows the prompt about to be shared (ELI5 or Completo), the 16 assistants in
 * [AgentPrompts.APPS], Android's share sheet and a Copy button. Nothing is sent by the app itself.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentLauncherSheet(
    prompt: String,
    mode: PromptMode,
    onModeChange: (PromptMode) -> Unit,
    onDismiss: () -> Unit,
    onLaunch: (AiApp) -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    apps: List<AiApp> = AgentPrompts.APPS,
) {
    val brand = LocalBrandColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MascotImage(Mascot.Ohmigo, MascotSize.Small, decorative = true)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.uikit_ask_ai_title), style = MaterialTheme.typography.titleLarge, color = brand.ink)
            }
            Text(stringResource(R.string.uikit_ask_ai_desc), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)

            val modes = listOf(PromptMode.Eli5 to R.string.uikit_ask_ai_eli5, PromptMode.Completo to R.string.uikit_ask_ai_complete)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, (value, label) ->
                    SegmentedButton(
                        selected = mode == value,
                        onClick = { onModeChange(value) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                    ) { Text(stringResource(label), maxLines = 1) }
                }
            }

            Text(stringResource(R.string.uikit_ask_ai_prompt_label), style = MaterialTheme.typography.titleSmall, color = brand.ink)
            SelectionContainer {
                Text(
                    prompt,
                    style = MaterialTheme.typography.bodySmall,
                    color = brand.ink,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(brand.subtle)
                        .padding(12.dp),
                )
            }

            Text(stringResource(R.string.uikit_ask_ai_apps), style = MaterialTheme.typography.titleSmall, color = brand.ink)
            for (pair in apps.chunked(2)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    for (app in pair) {
                        OutlinedButton(
                            onClick = { onLaunch(app) },
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                        ) { Text(app.name, maxLines = 1, fontWeight = FontWeight.Bold) }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onShare,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) { Text(stringResource(R.string.uikit_ask_ai_share), maxLines = 1) }
                OutlinedButton(
                    onClick = onCopy,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) { Text(stringResource(R.string.uikit_copy), maxLines = 1) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
