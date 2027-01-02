package com.ocarroeletrico.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ocarroeletrico.core.oop.OOP_BASE_URL
import com.ocarroeletrico.core.oop.PhotoFile
import com.ocarroeletrico.core.oop.PhotoMeta
import com.ocarroeletrico.core.oop.linksFor
import com.ocarroeletrico.uikit.BrandCard
import com.ocarroeletrico.uikit.BrandPalette
import com.ocarroeletrico.uikit.LocalBrandColors
import com.ocarroeletrico.uikit.Mascot
import com.ocarroeletrico.uikit.MascotBanner
import com.ocarroeletrico.uikit.MascotImage
import com.ocarroeletrico.uikit.MascotSize
import com.ocarroeletrico.uikit.SectionHeading
import com.ocarroeletrico.uikit.StatusPill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Complete mode, tab 4: olh'o'posto community — no background radar; the radar lives in Cabo Solto. */
@Composable
fun ComunidadeScreen(state: CarroState, onOpenPhoto: () -> Unit, onOpenUrl: (String) -> Unit) {
    val lang = state.lang()
    val brand = LocalBrandColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MascotBanner(Mascot.Oop, stringResource(R.string.comunidade_banner_who), stringResource(R.string.comunidade_banner_line))
        SectionHeading(stringResource(R.string.comunidade_title))

        // Missions #CaçaAosPostos: loaded only when this tab is opened.
        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.comunidade_missions), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                Text(stringResource(R.string.comunidade_missions_line), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                val missions = state.missions
                if (missions.isNullOrEmpty()) {
                    if (!state.missionsTried) {
                        Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                    } else {
                        Text(stringResource(R.string.comunidade_missions_empty), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                        OutlinedButton(onClick = { state.retryMissions() }) { Text(stringResource(R.string.retry)) }
                    }
                } else {
                    val visibleMissions = missions.take(8)
                    var selectedMissionId by remember(visibleMissions) {
                        mutableStateOf(visibleMissions.firstOrNull { it.asks.isNotEmpty() }?.id ?: visibleMissions.first().id)
                    }
                    val selectedMission = visibleMissions.firstOrNull { it.id == selectedMissionId } ?: visibleMissions.first()
                    for (place in visibleMissions) {
                        val isSelected = place.id == selectedMission.id
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedMissionId = place.id }
                                .padding(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    place.name.of(lang),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (isSelected) brand.ink(BrandPalette.oop) else brand.ink,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f),
                                )
                                if (isSelected) StatusPill(stringResource(R.string.comunidade_mission_selected), BrandPalette.ohmigo)
                                if (place.photo) StatusPill(stringResource(R.string.comunidade_mission_photo), BrandPalette.oop)
                                if (place.maybe) StatusPill(stringResource(R.string.comunidade_mission_maybe), BrandPalette.carro)
                                if (place.asks.isNotEmpty()) StatusPill(stringResource(R.string.comunidade_mission_ask, place.asks.size), BrandPalette.nap)
                            }
                            Text(place.id, style = MaterialTheme.typography.labelSmall, color = brand.inkMuted)
                        }
                    }
                    val links = linksFor(selectedMission.id, lang == "en")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onOpenPhoto, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.comunidade_photo_btn), maxLines = 1) }
                        OutlinedButton(onClick = { onOpenUrl(links.page) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.comunidade_answer_btn), maxLines = 1) }
                    }
                }
            }
        }

        // The dedicated app: the silent trip radar and Android Auto stay out of this APK.
        BrandCard {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.comunidade_cabosolto_title), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                    Text(stringResource(R.string.comunidade_cabosolto_body), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                }
                Spacer(Modifier.width(8.dp))
                MascotImage(Mascot.Cabosolto, MascotSize.Small, decorative = true)
            }
        }

        // OpenStreetMap account: only for sending photos and comments, encrypted in the Keystore vault.
        BrandCard {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.comunidade_account_title), style = MaterialTheme.typography.titleMedium, color = brand.ink)
                Text(stringResource(R.string.comunidade_account_body), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                Text(stringResource(R.string.comunidade_account_scope), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                Text(stringResource(R.string.comunidade_account_note), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
                OutlinedButton(onClick = { onOpenUrl("$OOP_BASE_URL/conta") }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.comunidade_account_signin))
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * Photo sheet: Android's own picker, then metadata cleaning (EXIF, Ultra HDR, JFIF thumbnail,
 * anything after the end of the image) checked by `PhotoFile.isClean`. The cleaned JPEG is then
 * uploaded on olh'o'posto in the browser: sending needs the person's OpenStreetMap account, and
 * the upload page is where faces and number plates are blurred and reviewed.
 */
@Composable
fun PhotoSheet(state: CarroState, onOpenUrl: (String) -> Unit) {
    val context = LocalContext.current
    val brand = LocalBrandColors.current
    val scope = rememberCoroutineScope()
    var uri by remember { mutableStateOf<Uri?>(null) }
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    var meta by remember { mutableStateOf<PhotoMeta?>(null) }
    var clean by remember { mutableStateOf<Boolean?>(null) }
    var savedName by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var unsupported by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked -> uri = picked }

    LaunchedEffect(uri) {
        val picked = uri ?: return@LaunchedEffect
        // A new selection starts from scratch: the previous photo's bytes and status must not linger.
        bytes = null
        meta = null
        clean = null
        savedName = null
        failed = false
        unsupported = false
        val data = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.openInputStream(picked)?.use { it.readBytes() } }.getOrNull()
        }
        if (data == null) {
            failed = true
            return@LaunchedEffect
        }
        // The cleaner handles JPEG only (the format olh'o'posto accepts for this flow).
        if (data.size < 2 || (data[0].toInt() and 0xff) != 0xff || (data[1].toInt() and 0xff) != 0xd8) {
            unsupported = true
            return@LaunchedEffect
        }
        bytes = data
        meta = PhotoFile.read(data)
        clean = PhotoFile.isClean(data)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MascotImage(Mascot.Oop, MascotSize.Small, decorative = true)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.comunidade_photo_title), style = MaterialTheme.typography.titleLarge, color = brand.ink)
        }
        Text(stringResource(R.string.comunidade_photo_desc), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
        Text(stringResource(R.string.comunidade_photo_privacy), style = MaterialTheme.typography.bodySmall, color = brand.inkMuted)
        Button(
            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.comunidade_photo_choose)) }

        if (failed) Text(stringResource(R.string.comunidade_photo_unreadable), color = brand.ink)
        if (unsupported) Text(stringResource(R.string.comunidade_photo_not_jpeg), color = brand.ink)
        val current = bytes
        if (current != null) {
            BrandCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    meta?.takenAt?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = brand.inkMuted) }
                    when (clean) {
                        true -> StatusPill(stringResource(R.string.comunidade_photo_clean), BrandPalette.ohmigo)
                        false -> StatusPill(stringResource(R.string.comunidade_photo_dirty), BrandPalette.carro)
                        null -> Unit
                    }
                }
            }
            if (clean == false) {
                Button(
                    onClick = {
                        val selectedUri = uri
                        scope.launch {
                            val orientation = meta?.orientation ?: 1
                            val result = withContext(Dispatchers.IO) {
                                val normalized = if (orientation != 1) applyOrientation(current, orientation) else current
                                val stripped = normalized?.let(PhotoFile::strip) ?: return@withContext null
                                val saved = saveCleanJpeg(context, stripped)
                                stripped to saved
                            }
                            if (uri != selectedUri) return@launch
                            if (result != null) {
                                bytes = result.first
                                meta = PhotoFile.read(result.first)
                                clean = PhotoFile.isClean(result.first)
                                savedName = result.second
                            } else {
                                failed = true
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.comunidade_photo_clean_btn)) }
            }
            if (clean == true) {
                val readyText = savedName?.let { stringResource(R.string.comunidade_photo_saved, it) }
                    ?: stringResource(R.string.comunidade_photo_ready)
                Text(readyText, style = MaterialTheme.typography.bodyMedium, color = brand.ink(BrandPalette.ohmigo), fontWeight = FontWeight.Bold)
                Button(
                    onClick = { onOpenUrl("$OOP_BASE_URL/" + if (state.lang() == "en") "en/upload" else "enviar") },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.comunidade_photo_continue)) }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/**
 * Bakes a non-normal EXIF orientation (2..8) into the JPEG pixels before APP1 is stripped.
 * Reads bounds first and downsamples photos above 16 MP so two bitmaps never exhaust app memory.
 */
private fun applyOrientation(jpeg: ByteArray, orientation: Int): ByteArray? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0) {
        null
    } else {
        var sample = 1
        while ((w.toLong() / sample) * (h.toLong() / sample) > 16_000_000L) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val src = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, opts)
        if (src == null) {
            null
        } else {
            val matrix = Matrix().apply {
                when (orientation) {
                    2 -> postScale(-1f, 1f)
                    3 -> postRotate(180f)
                    4 -> postScale(1f, -1f)
                    5 -> { postRotate(90f); postScale(-1f, 1f) }
                    6 -> postRotate(90f)
                    7 -> { postRotate(270f); postScale(-1f, 1f) }
                    8 -> postRotate(270f)
                }
            }
            val rotated = try {
                Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
            } catch (e: Throwable) {
                src.recycle()
                throw e
            }
            if (rotated !== src) src.recycle()
            try {
                ByteArrayOutputStream().apply {
                    rotated.compress(Bitmap.CompressFormat.JPEG, 92, this)
                }.toByteArray()
            } finally {
                rotated.recycle()
            }
        }
    }
} catch (_: OutOfMemoryError) {
    null
}

/** Writes the cleaned EXIF-free JPEG to Pictures/OCarroEletrico via MediaStore (no storage permission on API 29+). */
private fun saveCleanJpeg(context: Context, jpeg: ByteArray): String? = runCatching {
    val fileName = "olhoposto-clean-${System.currentTimeMillis()}.jpg"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/OCarroEletrico")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    try {
        resolver.openOutputStream(uri)?.use { it.write(jpeg) } ?: return null
        val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        resolver.update(uri, done, null, null)
        fileName
    } catch (e: Throwable) {
        resolver.delete(uri, null, null)
        throw e
    }
}.getOrNull()
