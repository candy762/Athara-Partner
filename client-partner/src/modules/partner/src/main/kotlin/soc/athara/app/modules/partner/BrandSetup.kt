package soc.athara.app.modules.partner

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import soc.athara.app.shared.designsystem.BrandImages
import soc.athara.app.shared.designsystem.ImageDecoding
import java.io.File
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import soc.athara.app.core.identityapi.PartnerBrand
import soc.athara.app.modules.partner.home.components.PartnerColors
import soc.athara.app.modules.partner.home.components.BrandLogoView
import soc.athara.app.modules.partner.home.components.BrandKind
import soc.athara.app.modules.partner.home.components.rememberBrandBitmap
import soc.athara.app.modules.partner.home.components.brandAvatar
import soc.athara.app.modules.partner.home.components.rememberBrandImage







@Composable
internal fun PartnerBrandFields(
    initial: PartnerBrand,
    confirmText: String,
    onConfirm: (PartnerBrand) -> Unit,
    dismissText: String,
    onDismiss: (() -> Unit)?,
    busy: Boolean = false,
    failed: Boolean = false,
) {
    var logoUri by rememberSaveable { mutableStateOf(initial.logoUri) }
    var labelUri by rememberSaveable { mutableStateOf(initial.labelUri) }
    var location by rememberSaveable { mutableStateOf(initial.location) }
    var labelText by rememberSaveable { mutableStateOf("") }
    var labelImageUri by rememberSaveable { mutableStateOf<String?>(null) }
    var labelBlocked by remember { mutableStateOf(false) }
    var composing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        ImagePickerCard(
            title = stringResource(R.string.partner_brand_logo_title),
            reminder = stringResource(R.string.partner_brand_logo_reminder),
            uri = logoUri,
            onPicked = { logoUri = it },
            onRemove = { logoUri = null },
            isLogo = true,
            enabled = !busy,
        )
        LabelTextCard(
            text = labelText,
            onTextChange = { labelText = it.take(LABEL_TEXT_MAX) },
            imageUri = labelImageUri,
            currentUri = labelUri,
            onRemoveCurrent = { labelUri = null },
            enabled = !busy,
        )
        ImagePickerCard(
            title = stringResource(R.string.partner_brand_label_image_title),
            reminder = stringResource(R.string.partner_brand_label_image_reminder),
            uri = labelImageUri,
            onPicked = { labelImageUri = it },
            onRemove = { labelImageUri = null },
            isLogo = false,
            enabled = !busy,
            allowKeepBackground = false,
            onBackgroundBlock = { labelBlocked = it },
        )
        OutlinedTextField(
            value = location,
            onValueChange = { location = it.take(120) },
            label = { Text(stringResource(R.string.partner_brand_location)) },
            leadingIcon = { Icon(Icons.Outlined.LocationOn, contentDescription = null) },
            singleLine = true,
            enabled = !busy,
            keyboardOptions = KeyboardOptions.Default,
            modifier = Modifier.fillMaxWidth(),
        )
        if (failed) {
            Text(stringResource(R.string.partner_brand_save_failed), color = MaterialTheme.colorScheme.error)
        }
        if (labelBlocked) {
            Text(stringResource(R.string.partner_brand_label_blocked), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Button(
            onClick = {
                scope.launch {
                    composing = true
                    
                    val label = if (labelText.isBlank() && labelImageUri == null) labelUri
                    else withContext(Dispatchers.IO) { renderLabelFile(context, labelText, labelImageUri) } ?: labelUri
                    composing = false
                    onConfirm(PartnerBrand(logoUri, label, location))
                }
            },
            enabled = !busy && !labelBlocked && !composing,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            if (busy || composing) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else Text(confirmText)
        }
        if (onDismiss != null) {
            TextButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(dismissText) }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ImagePickerCard(
    title: String,
    reminder: String,
    uri: String?,
    onPicked: (String) -> Unit,
    onRemove: () -> Unit,
    isLogo: Boolean,
    enabled: Boolean,
    
    allowKeepBackground: Boolean = true,
    
    onBackgroundBlock: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    
    var pending by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked ->
        if (picked != null) pending = picked.toString()
    }
    pending?.let { raw ->
        val decoded by produceState<Bitmap?>(null, raw) {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching { ImageDecoding.decode(context.contentResolver, Uri.parse(raw), 1024) }.getOrNull()
            }
            if (bitmap == null) pending = null 
            value = bitmap
        }
        decoded?.let { bitmap ->
            BrandCropDialog(
                source = bitmap,
                squareOnly = isLogo,
                onCancel = { pending = null },
                onConfirm = { cropped ->
                    pending = null
                    scope.launch { onPicked(withContext(Dispatchers.IO) { saveCrop(context, cropped) }) }
                },
            )
        }
    }
    val image = rememberBrandImage(uri, if (isLogo) BrandKind.Logo else BrandKind.Label)
    val bitmap = image?.bitmap
    
    var keepBackground by rememberSaveable(uri) { mutableStateOf(false) }
    var removeFailed by rememberSaveable(uri) { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val blocked = !allowKeepBackground && image != null && image.hasBackground
    LaunchedEffect(blocked) { onBackgroundBlock(blocked) }
    DisposableEffect(Unit) { onDispose { onBackgroundBlock(false) } }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(PartnerColors.surfaceMuted)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, color = PartnerColors.textPrimary)
        Text(reminder, style = MaterialTheme.typography.bodyMedium, color = PartnerColors.textSecondary)

        
        Box(Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(12.dp), contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                
                if (isLogo) BrandLogoView(bitmap, maxWidth = 72.dp, maxHeight = 48.dp)
                else Image(
                    bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(24.dp),
                )
            } else {
                Text(stringResource(R.string.partner_brand_none), color = PartnerColors.textSecondary)
            }
        }

        if (image != null && image.hasBackground) {
            if (!keepBackground && uri != null) {
                
                Text(
                    stringResource(R.string.partner_brand_remove_bg_prompt),
                    color = PartnerColors.textPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (removeFailed) {
                    Text(
                        stringResource(R.string.partner_brand_remove_bg_failed),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = {
                            removeFailed = false
                            removing = true
                            scope.launch {
                                val cleared = withContext(Dispatchers.IO) { removeBackgroundFile(context, uri) }
                                removing = false
                                if (cleared != null) onPicked(cleared) else removeFailed = true
                            }
                        },
                        enabled = enabled && !removing,
                    ) {
                        if (removing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Text(stringResource(R.string.partner_brand_remove_bg_yes))
                    }
                    if (allowKeepBackground) {
                        TextButton(onClick = { keepBackground = true }, enabled = enabled && !removing) {
                            Text(stringResource(R.string.partner_brand_remove_bg_no))
                        }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                    Text(
                        stringResource(R.string.partner_brand_has_background),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                enabled = enabled,
            ) { Text(stringResource(if (uri == null) R.string.partner_brand_choose else R.string.partner_brand_replace)) }
            if (uri != null) {
                TextButton(onClick = onRemove, enabled = enabled) { Text(stringResource(R.string.partner_brand_remove)) }
            }
        }
    }
}





private fun removeBackgroundFile(context: Context, source: String): String? = runCatching {
    val sourceUri = if (source.startsWith("/")) Uri.fromFile(File(source)) else Uri.parse(source)
    val decoded = ImageDecoding.decode(context.contentResolver, sourceUri, 1024) ?: return@runCatching null
    val cleared = BrandImages.removeBackground(decoded) ?: return@runCatching null
    saveCrop(context, cleared) 
}.getOrNull()


private fun saveCrop(context: Context, bitmap: Bitmap): String {
    val dir = File(context.cacheDir, "brand_crops").apply { mkdirs() }
    dir.listFiles()?.forEach { it.delete() }
    val file = File(dir, "crop_${System.currentTimeMillis()}.png")
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return Uri.fromFile(file).toString()
}





@Composable
private fun LabelTextCard(
    text: String,
    onTextChange: (String) -> Unit,
    imageUri: String?,
    currentUri: String?,
    onRemoveCurrent: () -> Unit,
    enabled: Boolean,
) {
    val context = LocalContext.current
    val editing = text.isNotBlank() || imageUri != null
    val rendered by produceState<Bitmap?>(null, text, imageUri) {
        value = withContext(Dispatchers.IO) {
            renderLabelBitmap(context, text, imageUri)?.let { BrandImages.normalizeLabel(it) }
        }
    }
    val current = rememberBrandBitmap(currentUri, BrandKind.Label)
    val preview = if (editing) rendered else current

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(PartnerColors.surfaceMuted).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.partner_brand_label_title), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, color = PartnerColors.textPrimary)
        Text(stringResource(R.string.partner_brand_label_reminder), style = MaterialTheme.typography.bodyMedium, color = PartnerColors.textSecondary)
        Box(Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(12.dp), contentAlignment = Alignment.Center) {
            if (preview != null) {
                Image(
                    bitmap = remember(preview) { preview.asImageBitmap() },
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(24.dp),
                )
            } else {
                Text(stringResource(R.string.partner_brand_none), color = PartnerColors.textSecondary)
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            label = { Text(stringResource(R.string.partner_brand_label_text)) },
            supportingText = { Text("${text.length}/$LABEL_TEXT_MAX") },
            singleLine = true,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
        if (!editing && currentUri != null) {
            TextButton(onClick = onRemoveCurrent, enabled = enabled) { Text(stringResource(R.string.partner_brand_label_remove_current)) }
        }
    }
}
