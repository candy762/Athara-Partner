package soc.athara.app.modules.partner.home.components

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Hotel
import androidx.compose.material.icons.outlined.LocalBar
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import soc.athara.app.modules.partner.R
import soc.athara.app.modules.partner.location.PlaceSelection
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.ColorFilter
import java.io.File
import androidx.compose.ui.res.painterResource


private const val DescriptionLimit = 2000


private const val MaxShowcase = 6

private const val HeaderLimit = 80


private const val LocationLimit = 120

private const val CtaLabelLimit = 30

private val ThumbSize = 96.dp


private enum class ShowcaseCardCategory(val key: String, val label: Int, val icon: ImageVector) {
    Restaurant("restaurant", R.string.partner_showcase_card_cat_restaurant, Icons.Outlined.Restaurant),
    Cafe("cafe", R.string.partner_showcase_card_cat_cafe, Icons.Outlined.LocalCafe),
    Bar("bar", R.string.partner_showcase_card_cat_bar, Icons.Outlined.LocalBar),
    Hotel("hotel", R.string.partner_showcase_card_cat_hotel, Icons.Outlined.Hotel),
}


internal data class ShowcaseCardDraft(
    /** Optional; blank = no header. */
    val header: String,
    val tagline: String,
    
    val imagePath: String,
    val location: String,
    val showcasePaths: List<String>,
    val categories: List<String>,
    /** Blank when the Call-to-Action section is collapsed (no button on the post). */
    val ctaType: String,
    val ctaLabel: String,
    val ctaValue: String,
    val ctaIcon: String,
    val ctaStyle: String,
    val ctaColor: String,
    val ctaExternal: Boolean,
    /** Isolation key shared by the post and the entries on its own Showcase list. */
    val scope: String,
    /** Places picked on the map (first = main, its name is [location]); empty when the location is plain text. */
    val places: List<PlaceSelection> = emptyList(),
)




@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PostForm(
    @StringRes titleRes: Int,
    @StringRes actionRes: Int,
    initial: ShowcaseCard?,
    /** Whose posts "Choose from my posts" lists. */
    ownerKey: String,
    defaultLocation: String,
    onDismiss: () -> Unit,
    onSave: (ShowcaseCardDraft) -> Unit,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /**
     * True (Edit post): the form has its own Location row. False (Add post): the location is chosen on a second step, so the
     * row is left out and the draft comes back with a blank location and no places.
     */
    askLocation: Boolean = true,
    /** Small line under the title, e.g. "Step 1 of 2". */
    stepLabel: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val originalPath = initial?.imagePath
    // Random key tying this post to its own Showcase list. A saved post keeps the key stored for it (read from the store,
    // because the post object handed in can be older than the store after a cancelled edit).
    val storedScope = remember { initial?.let { p -> ShowcaseCardStore.load(context, ownerKey).firstOrNull { it.id == p.id }?.scope }.orEmpty() }
    val postScope = remember { storedScope.ifBlank { UUID.randomUUID().toString() } }

    var header by remember { mutableStateOf(initial?.header ?: "") }
    var description by remember { mutableStateOf(initial?.tagline ?: "") }
    // A collapsed section is "not added": its content is kept while editing but not saved to the post.
    var ctaOpen by remember { mutableStateOf(!initial?.ctaType.isNullOrBlank()) }
    val cta = remember { CtaFormState(initial).also { if (it.label.isBlank()) it.label = context.getString(it.dest.suggestions.first()) } }
    var location by remember { mutableStateOf(initial?.location?.takeIf { it.isNotBlank() } ?: defaultLocation) }
    var imagePath by remember { mutableStateOf(originalPath) }
    val categories = remember { mutableStateListOf<String>().apply { addAll(initial?.categories.orEmpty()) } }
    var importing by remember { mutableIntStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editLocation by remember { mutableStateOf(false) }
    var viewFeatured by remember { mutableStateOf(false) }
    var showShowcasePicker by remember { mutableStateOf(false) }
    // Which showcase card the list opens on (null = just the list). Bumped when the list closes so the row reloads.
    var pickerCardId by remember { mutableStateOf<Long?>(null) }
    var listVersion by remember { mutableIntStateOf(0) }
    // This post's own Showcase list, read fresh every time ShowcaseListScreen has been visited.
    val rowItems = remember(ownerKey, postScope, listVersion, ShowcaseSync.revision) {
        scopedShowcasePhotos(ShowcaseCardStore.load(context, ownerKey), postScope)
    }
    // A post saved before posts had their own list: give it a key right away (so a cancelled edit cannot orphan entries made
    // on its list) and turn the photos it already holds into entries of its own list, so they show on ShowcaseListScreen,
    // where they can be read, edited and deleted.
    LaunchedEffect(Unit) {
        if (initial != null && storedScope.isBlank()) {
            val all = ShowcaseCardStore.load(context, ownerKey)
            var nextId = maxOf(System.currentTimeMillis(), (all.maxOfOrNull { it.id } ?: 0L) + 1)
            val entries = initial.showcasePaths.filter { File(it).isFile }.map { path ->
                ShowcaseCard(
                    nextId++, "", "", imagePath = path, location = initial.location,
                    createdAt = File(path).lastModified().takeIf { it > 0L }?.div(1000) ?: initial.createdAt,
                    scope = postScope,
                )
            }
            val stamped = all.map { if (it.id == initial.id) it.copy(scope = postScope) else it }
            ShowcaseCardStore.save(context, ownerKey, entries + stamped)
            listVersion++
        }
    }

    val pickFeatured = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            importing++
            scope.launch {
                val path = withContext(Dispatchers.IO) { importShowcaseCardImage(context, uri) }
                if (path != null) {
                    if (imagePath != originalPath) deleteShowcaseCardImage(imagePath)
                    imagePath = path
                }
                importing--
            }
        }
    }
    val imageOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

    val valid = description.isNotBlank() && imagePath != null && importing == 0 &&
        (!ctaOpen || cta.isValid)

    
    val cancel: () -> Unit = {
        if (imagePath != originalPath) deleteShowcaseCardImage(imagePath)
        // A post that was never saved leaves no entries behind on its Showcase list.
        if (initial == null) discardShowcaseScope(context, ownerKey, postScope)
        onDismiss()
    }
    val publish: () -> Unit = {
        val featuredPath = imagePath
        if (valid && featuredPath != null) {
            
            if (originalPath != null && originalPath != featuredPath) deleteShowcaseCardImage(originalPath)
            // Isolated: the post keeps exactly the photos on its own Showcase list, read now (newest first).
            val attached = scopedShowcasePhotos(ShowcaseCardStore.load(context, ownerKey), postScope).map { it.first }
            onSave(
                ShowcaseCardDraft(
                    header = header.trim(), tagline = description.trim(), imagePath = featuredPath,
                    location = if (askLocation) location.trim() else "", showcasePaths = attached, categories = categories.toList(),
                    ctaType = if (ctaOpen) cta.dest.key else "", ctaLabel = cta.label.trim(),
                    ctaValue = if (cta.dest.input == CtaInput.None) "" else cta.value.trim(),
                    ctaIcon = cta.icon, ctaStyle = "filled", ctaColor = DefaultCtaColor,
                    ctaExternal = cta.dest == CtaDest.Web && cta.external,
                    scope = postScope,
                    // A hand-typed change to the location of a post with map places drops them: they no longer describe it.
                    places = if (askLocation && initial != null && location.trim() == initial.location.trim()) initial.places else emptyList(),
                ),
            )
        }
    }
    BackHandler(onBack = cancel)

    val base = MaterialTheme.colorScheme.background
    Box(
        modifier.fillMaxSize().background(base)
            
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
            .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility),
    ) {
        Column(Modifier.fillMaxSize().imePadding()) {
            
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                IconButton(onClick = cancel, modifier = Modifier.align(Alignment.CenterStart)) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.partner_showcase_card_close), tint = PartnerColors.textPrimary)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(titleRes),
                        color = PartnerColors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    )
                    if (stepLabel != null) Text(stepLabel, color = PartnerColors.textSecondary, fontSize = 12.sp)
                }
                PublishButton(
                    label = stringResource(actionRes),
                    enabled = valid, onClick = publish, modifier = Modifier.align(Alignment.CenterEnd),
                )
            }

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(8.dp))
                if (askLocation) LocationRow(location, onClick = { editLocation = true })

                FormSection(stringResource(R.string.partner_showcase_card_featured_photo), stringResource(R.string.partner_showcase_card_required)) {
                    val featured = rememberFileBitmap(imagePath, maxSide = 1400)
                    Box(
                        Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(24.dp)).background(PartnerColors.surfaceMuted),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (featured != null) {
                            // Tapping the photo only opens it full-view; changing it is done with the Edit button.
                            Image(
                                featured, null, contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clickable(role = Role.Button) { viewFeatured = true },
                            )
                            EditPhotoPill(
                                onClick = { pickFeatured.launch(imageOnly) },
                                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                            )
                        } else {
                            AddPhotoButton(onClick = { pickFeatured.launch(imageOnly) })
                        }
                    }
                }

                FormSection(stringResource(R.string.partner_showcase_card_showcase), stringResource(R.string.partner_showcase_card_optional)) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Only this post's own Showcase list; tap a photo to open its card, "Add more" opens the whole list.
                        rowItems.forEach { (path, cardId) ->
                            ShowcaseThumb(path, onRemove = null, onClick = { pickerCardId = cardId; showShowcasePicker = true })
                        }
                        AddMoreTile(R.string.partner_showcase_card_add_more, onClick = { pickerCardId = null; showShowcasePicker = true })
                    }
                }

                FormSection(stringResource(R.string.partner_showcase_card_field_name), stringResource(R.string.partner_showcase_card_optional)) {
                    FormTextField(
                        header, { header = it.take(HeaderLimit) }, stringResource(R.string.partner_showcase_card_title_hint),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                        footer = "${header.length} / $HeaderLimit",
                    )
                }


                FormSection(stringResource(R.string.partner_showcase_card_description), stringResource(R.string.partner_showcase_card_required)) {
                    FormTextField(
                        description, { description = it.take(DescriptionLimit) },
                        stringResource(R.string.partner_showcase_card_description_hint),
                        singleLine = false, minHeight = 120.dp, footer = "${description.length} / $DescriptionLimit",
                    )
                }

                FormSection(stringResource(R.string.partner_showcase_card_categories), stringResource(R.string.partner_showcase_card_optional)) {
                    
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ShowcaseCardCategory.entries.forEach { c ->
                            val selected = c.key in categories
                            CategoryChip(
                                label = stringResource(c.label), icon = c.icon, selected = selected,
                                onClick = { if (selected) categories.remove(c.key) else categories.add(c.key) },
                            )
                        }
                    }
                }

                CollapsibleSection(
                    title = stringResource(R.string.partner_showcase_card_cta_title),
                    subtitle = stringResource(R.string.partner_showcase_card_cta_desc),
                    icon = {
                        Image(
                            painterResource(R.drawable.partner_ic_cta_megaphone), null,
                            colorFilter = ColorFilter.tint(PartnerColors.accent), modifier = Modifier.size(28.dp),
                        )
                    },
                    open = ctaOpen, onToggle = { ctaOpen = !ctaOpen },
                ) {
                    CtaEditor(cta)
                }

                if (onDelete != null) {
                    DeleteButton(
                        label = stringResource(if (confirmDelete) R.string.partner_showcase_card_delete_confirm else R.string.partner_showcase_card_delete),
                        onClick = { if (confirmDelete) onDelete() else confirmDelete = true },
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 24.dp),
                    )
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }

    if (showShowcasePicker) {
        ShowcaseListScreen(
            ownerKey = ownerKey, defaultLocation = defaultLocation, openCardId = pickerCardId, postScope = postScope,
            onBack = { showShowcasePicker = false; pickerCardId = null; listVersion++ },
        )
    }

    if (viewFeatured) {
        FeaturedFullView(imagePath, onDismiss = { viewFeatured = false })
    }

    if (editLocation) {
        var draft by remember { mutableStateOf(location) }
        AlertDialog(
            onDismissRequest = { editLocation = false },
            title = { Text(stringResource(R.string.partner_showcase_card_location)) },
            text = {
                OutlinedTextField(
                    draft, { draft = it.take(LocationLimit) }, singleLine = true, shape = RoundedCornerShape(14.dp),
                    placeholder = { Text(stringResource(R.string.partner_showcase_card_location_hint)) },
                )
            },
            confirmButton = {
                TextButton(onClick = { location = draft.trim(); editLocation = false }) {
                    Text(stringResource(R.string.partner_showcase_card_location_done))
                }
            },
            dismissButton = {
                TextButton(onClick = { editLocation = false }) { Text(stringResource(R.string.partner_action_cancel)) }
            },
        )
    }
}


@Composable
private fun CollapsibleSection(
    title: String, subtitle: String, icon: @Composable () -> Unit,
    open: Boolean, onToggle: () -> Unit, content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val rotation by animateFloatAsState(if (open) 180f else 0f, label = "sectionChevron")
    val sectionFill = if (PartnerColors.isDark) Color(0xFF1E1E1E) else Color(0xFFF5F5F5)
    val sectionOutline = if (PartnerColors.isDark) Color(0xFF333333) else Color(0xFFD3D9DA)
    Column(
        Modifier.fillMaxWidth().padding(top = 24.dp).clip(shape).background(sectionFill)
            .border(1.dp, sectionOutline, shape).animateContentSize(),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon()
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, color = PartnerColors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = PartnerColors.textSecondary, fontSize = 14.sp, lineHeight = 19.sp)
            }
            Icon(Icons.Outlined.KeyboardArrowDown, null, tint = PartnerColors.textPrimary, modifier = Modifier.rotate(rotation))
        }
        AnimatedVisibility(open) { Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) { content() } }
    }
}


@Composable
private fun FormSection(title: String?, tag: String?, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
        if (title != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = PartnerColors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (tag != null) Text(tag, color = PartnerColors.textSecondary, fontSize = 14.sp)
            }
            Spacer(Modifier.height(10.dp))
        }
        content()
    }
}

@Composable
private fun DeleteButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, label = "deleteShowcaseCardScale")
    val red = MaterialTheme.colorScheme.error
    val fill = if (PartnerColors.isDark) Color(0xFF3A2224) else Color(0xFFFDECEC)
    Box(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .fillMaxWidth(0.9f)
            .height(32.dp)
            .clip(shape)
            .background(fill)
            .border(1.dp, red, shape)
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = red, fontFamily = DetailH1Font, fontWeight = FontWeight.Black, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun PublishButton(label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val onAccent = if (PartnerColors.isDark) Color(0xFF0F1415) else Color.White
    Box(
        modifier.clip(RoundedCornerShape(16.dp))
            .background(PartnerColors.accent.copy(alpha = if (enabled) 1f else 0.35f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = onAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun LocationRow(location: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(PartnerColors.surfaceMuted)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.LocationOn, null, tint = PartnerColors.textPrimary, modifier = Modifier.size(26.dp))
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Text(stringResource(R.string.partner_showcase_card_location), color = PartnerColors.textSecondary, fontSize = 13.sp)
            Text(
                location.ifBlank { stringResource(R.string.partner_showcase_card_location_hint) },
                color = if (location.isBlank()) PartnerColors.textSecondary else PartnerColors.textPrimary,
                fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = PartnerColors.textPrimary)
    }
}


@Composable
private fun EditPhotoPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.partner_showcase_card_edit), color = Color.White,
        fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp),
    )
}

@Composable
private fun AddPhotoButton(onClick: () -> Unit) {
    val onAccent = if (PartnerColors.isDark) Color(0xFF0F1415) else Color.White
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(PartnerColors.accent)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.AddPhotoAlternate, null, tint = onAccent, modifier = Modifier.size(22.dp))
        Text(
            stringResource(R.string.partner_showcase_card_photo_add), color = onAccent,
            fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp),
        )
    }
}

/** Full-screen, uncropped view of the featured photo. Tap anywhere or press back to close. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeaturedFullView(path: String?, onDismiss: () -> Unit) {
    val bitmap = rememberFileBitmap(path, maxSide = 2400)
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) Image(bitmap, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility).padding(8.dp)) {
                Icon(Icons.Outlined.Close, stringResource(R.string.partner_showcase_card_close), tint = Color.White)
            }
        }
    }
}

@Composable
private fun ShowcaseThumb(path: String, onRemove: (() -> Unit)?, onClick: (() -> Unit)? = null) {
    val bitmap = rememberFileBitmap(path, maxSide = 320)
    Box(
        Modifier.size(ThumbSize).clip(RoundedCornerShape(18.dp)).background(PartnerColors.surfaceMuted)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
    ) {
        if (bitmap != null) Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (onRemove != null) {
            Box(
                Modifier.align(Alignment.TopEnd).size(34.dp)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.partner_showcase_card_remove_photo), onClick = onRemove),
            ) {
                Box(Modifier.align(Alignment.Center).size(20.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, null, tint = Color.White, modifier = Modifier.size(13.dp))
                }
            }
        }
    }
}

@Composable
private fun AddMoreTile(@StringRes label: Int, onClick: () -> Unit) {
    Column(
        Modifier.size(ThumbSize).clip(RoundedCornerShape(18.dp)).background(PartnerColors.surfaceMuted)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.Add, null, tint = PartnerColors.textSecondary, modifier = Modifier.size(26.dp))
        Text(
            stringResource(label), color = PartnerColors.textSecondary,
            fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 1,
        )
    }
}

@Composable
private fun CategoryChip(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val onAccent = if (PartnerColors.isDark) Color(0xFF0F1415) else Color.White
    val content = if (selected) onAccent else PartnerColors.textPrimary
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.clip(shape)
            .background(if (selected) PartnerColors.accent else Color.Transparent)
            .border(1.dp, if (selected) PartnerColors.accent else PartnerColors.divider, shape)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = content, modifier = Modifier.size(20.dp))
        Text(label, color = content, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 8.dp))
    }
}


@Composable
internal fun FormTextField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    singleLine: Boolean = true,
    minHeight: Dp = 0.dp,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    isError: Boolean = false,
    footer: String? = null,
) {
    val shape = RoundedCornerShape(18.dp)
    val border = if (isError) MaterialTheme.colorScheme.error else PartnerColors.divider
    Column(
        Modifier.fillMaxWidth().clip(shape).background(PartnerColors.cardSurface).border(1.dp, border, shape).padding(16.dp),
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = minHeight)) {
            if (value.isEmpty()) Text(placeholder, color = PartnerColors.textSecondary, fontSize = 16.sp)
            BasicTextField(
                value = value, onValueChange = onChange, singleLine = singleLine, keyboardOptions = keyboardOptions,
                textStyle = TextStyle(color = PartnerColors.textPrimary, fontSize = 16.sp, lineHeight = 22.sp),
                cursorBrush = SolidColor(PartnerColors.accent), modifier = Modifier.fillMaxWidth(),
            )
        }
        if (footer != null) {
            Text(footer, color = PartnerColors.textSecondary, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        }
    }
}


@Composable
internal fun rememberFileBitmap(path: String?, maxSide: Int): ImageBitmap? =
    produceState<ImageBitmap?>(null, path) {
        value = if (path == null) null else withContext(Dispatchers.IO) { decodeSampled(path, maxSide) }
    }.value

private fun decodeSampled(path: String, maxSide: Int): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()
