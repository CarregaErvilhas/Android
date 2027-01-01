package com.ocarroeletrico.cabosolto

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ocarroeletrico.uikit.AgentIntents
import com.ocarroeletrico.uikit.BrandCard
import com.ocarroeletrico.uikit.BrandPalette
import com.ocarroeletrico.uikit.BrandTheme
import com.ocarroeletrico.uikit.LocalBrandColors
import com.ocarroeletrico.uikit.Mascot
import com.ocarroeletrico.uikit.MascotImage
import com.ocarroeletrico.uikit.MascotSize
import com.ocarroeletrico.uikit.StatusPill

class CabosoltoApp : Application()

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BrandTheme {
                CabosoltoRoot()
            }
        }
    }
}

/**
 * Skeleton of the dedicated #CaçaAosPostos app. The trip service, silent alerts, Android Auto
 * notifications and the photo/answer screens move here from `CaboSolto/android`; see MIGRATION.md.
 * Same application id and signing key as the current app.
 */
@Composable
fun CabosoltoRoot() {
    val context = LocalContext.current
    val brand = LocalBrandColors.current
    var failedUrl by remember { mutableStateOf<String?>(null) }
    // Open a URL; when no browser can take it, copy the address and say so.
    fun open(url: String) {
        if (AgentIntents.openWeb(context, url)) {
            failedUrl = null
        } else {
            AgentIntents.copy(context, url)
            failedUrl = url
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MascotImage(Mascot.Cabosolto, MascotSize.Large, decorative = true)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, color = brand.ink)
                Text(stringResource(R.string.tagline), style = MaterialTheme.typography.titleMedium, color = brand.ink(BrandPalette.cabosolto))
                Text(stringResource(R.string.subtitle), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
            }
        }
        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(stringResource(R.string.migration_title), BrandPalette.cabosolto)
                Text(stringResource(R.string.migration_body), style = MaterialTheme.typography.bodyMedium, color = brand.ink)
            }
        }
        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.migration_radar_title), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                Text(stringResource(R.string.migration_radar_body), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                Text(stringResource(R.string.privacy_line), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
            }
        }
        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.migration_companion_title), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                Text(stringResource(R.string.migration_companion_body), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { open("https://ocarroeletrico.com/") }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.open_ocarroeletrico), maxLines = 2)
                    }
                    OutlinedButton(onClick = { open("https://cabosolto.ocarroeletrico.com/") }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.open_site), maxLines = 2)
                    }
                }
                failedUrl?.let { Text(stringResource(R.string.open_failed, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
