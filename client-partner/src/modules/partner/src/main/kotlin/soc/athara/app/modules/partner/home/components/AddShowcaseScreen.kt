package soc.athara.app.modules.partner.home.components

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import soc.athara.app.modules.partner.R
import soc.athara.app.shared.designsystem.stableNavigationBarsPadding
import soc.athara.app.shared.designsystem.stableStatusBarsPadding

private val PanelColor = Color(0xFFF5F5F5)
private val PanelInk = Color(0xFF1B1B1B)
private val PanelCorner = 28.dp
private val PanelGap = 16.dp
private const val TitleLimit = 80
private const val ShortDescriptionLimit = 280
private const val PriceStepAmount = 1.0

/** Editing one existing showcase card: featured photo + 6 showcase photos, the same limit as the post form. */
private const val MaxCardPhotos = 7

/** Adding: every photo becomes its own showcase card, up to this many on the screen. */
private const val MaxNewPhotos = 50
private val DotSize = 10.dp
private val SideDotSize = 6.dp
private val DotOn = Color.Black
private val DotOff = Color(0xFFC4C7C9)

internal class NewShowcaseCardDraft(
    /** Optional name; blank = none. */
    val header: String,
    val price: Double?,
    val priceLabel: String,
    /** First swipe page: the post's featured photo. */
    val imagePath: String,
    /** Remaining swipe pages, in order. */
    val showcasePaths: List<String>,
)

/** One photo of the Add screen = one showcase card, with its own name / price / label. */
private class DraftPage(val path: String) {
    var header by mutableStateOf("")
    var price by mutableDoubleStateOf(0.0)
    var priceLabel by mutableStateOf("")
    /** Id of the showcase card this photo was saved as; null until it has been saved. */
    var savedId: Long? by mutableStateOf(null)
    /** Saved photos are read-only until Edit is pressed. */
    var locked by mutableStateOf(false)
    private var snapshot: Triple<String, Double, String>? = null

    private fun now() = Triple(header.trim(), price, priceLabel.trim())
    /** New, or changed since it was last saved. */
    val pending: Boolean get() = savedId == null || snapshot != now()

    fun markSaved(id: Long) { savedId = id; snapshot = now(); locked = true }
}

/** First letter upper-cased, as the person types. */
private fun capFirst(text: String): String =
    if (text.isNotEmpty() && text[0].isLowerCase()) text.replaceFirstChar { it.uppercaseChar() } else text

private fun formatPriceText(v: Double) = String.format(java.util.Locale.US, "%.2f", v)

/**
 * Add showcase card (and, with [initial], Edit showcase card): the swipeable showcase photos fill the screen, with Back on the left and
 * + on the right of one top row. + opens the gallery and appends the chosen photos (the gallery never opens by itself). A #F5F5F5 panel floats over the bottom
 * (name, price with -/+, price label) and everything around it fades from solid black at the bottom edge to clear at the
 * panel's top edge; three dots sit above the panel. Back closes straight to the list when nothing is unsaved; otherwise it asks Save & Exit / Discard / Cancel, and Save & Exit and Discard both close the screen.
 */
@Composable
internal fun AddShowcaseScreen(
    initial: ShowcaseCard?,
    onDismiss: () -> Unit,
    /** [id] is null for a brand-new showcase card, otherwise the card to update. Returns the card's id. */
    onSave: (id: Long?, NewShowcaseCardDraft) -> Long,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    // Adding (initial == null): one showcase card per photo. Editing: the one card with all its photos, as before.
    val multi = initial == null
    val maxPhotos = if (multi) MaxNewPhotos else MaxCardPhotos
    // Photos the showcase card already had (editing): never deleted just because the screen is left without saving.
    val originalPhotos = remember { listOfNotNull(initial?.imagePath) + initial?.showcasePaths.orEmpty() }
    val pages = remember { mutableStateListOf<DraftPage>() }
    val photos = remember { mutableStateListOf<String>().apply { addAll(originalPhotos) } }
    val photoCount = if (multi) pages.size else photos.size
    val pagerState = rememberPagerState(pageCount = { maxOf(photoCount, 1) })
    val page = if (multi) pages.getOrNull(pagerState.currentPage) else null
    var header by remember { mutableStateOf(initial?.header ?: "") }
    var price by remember { mutableDoubleStateOf(initial?.price ?: 0.0) }
    var priceLabel by remember { mutableStateOf(initial?.priceLabel ?: "") }
    var importing by remember { mutableIntStateOf(0) }
    var showExit by remember { mutableStateOf(false) }
    var showSaved by remember { mutableStateOf(false) }
    val haze = remember { HazeState() }
    val imageOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

    // Leaving a page closes the keyboard so typing never lands on the wrong showcase card.
    LaunchedEffect(pagerState.currentPage) { focusManager.clearFocus() }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(maxPhotos)) { uris ->
        val room = maxPhotos - photoCount - importing
        val chosen = uris.take(maxOf(room, 0))
        importing += chosen.size
        scope.launch {
            var jumped = false
            chosen.forEach { uri ->
                val path = withContext(Dispatchers.IO) { importShowcaseCardImage(context, uri) }
                importing--
                if (path == null) return@forEach
                if ((if (multi) pages.size else photos.size) >= maxPhotos) { deleteShowcaseCardImage(path); return@forEach }
                if (multi) pages.add(DraftPage(path)) else photos.add(path)
                if (!jumped) {
                    jumped = true
                    // Go straight to the first newly added showcase card (wait until the pager knows about the new page).
                    val target = (if (multi) pages.size else photos.size) - 1
                    scope.launch {
                        snapshotFlow { pagerState.pageCount }.first { it > target }
                        pagerState.animateScrollToPage(target)
                    }
                }
            }
        }
    }
    val addPhotos: () -> Unit = {
        if (maxPhotos - photoCount - importing <= 0) {
            Toast.makeText(context, context.getString(R.string.partner_new_showcase_card_photo_limit, maxPhotos), Toast.LENGTH_SHORT).show()
        } else {
            pick.launch(imageOnly)
        }
    }

    val dirty = if (multi) pages.any { it.pending } else {
        photos.toList() != originalPhotos || header.trim() != (initial?.header ?: "") ||
            price.takeIf { it > 0.0 } != initial?.price || priceLabel.trim() != (initial?.priceLabel ?: "")
    }
    val discard: () -> Unit = {
        // Photos that were never saved are removed; saved ones belong to their showcase cards.
        if (multi) pages.filter { it.savedId == null }.forEach { deleteShowcaseCardImage(it.path) }
        else photos.filter { it !in originalPhotos }.forEach { deleteShowcaseCardImage(it) }
        onDismiss()
    }
    val requestExit: () -> Unit = { if (dirty) showExit = true else onDismiss() }
    // Saves and returns how many showcase cards were written, or -1 when it can't (no photo yet / still importing).
    val save: () -> Int = {
        if (photoCount == 0 || importing > 0) {
            showExit = false
            Toast.makeText(context, R.string.partner_new_showcase_card_incomplete, Toast.LENGTH_LONG).show()
            -1
        } else if (multi) {
            // One showcase card per photo: new photos create a card, edited ones update their own card.
            val pending = pages.filter { it.pending }
            pending.forEach { p ->
                val id = onSave(
                    p.savedId,
                    NewShowcaseCardDraft(
                        header = p.header.trim(), price = p.price.takeIf { it > 0.0 },
                        priceLabel = p.priceLabel.trim(), imagePath = p.path, showcasePaths = emptyList(),
                    ),
                )
                p.markSaved(id)
            }
            pages.forEach { it.locked = true }
            pending.size
        } else {
            // Photos taken out while editing are no longer used by anything.
            originalPhotos.filter { it !in photos }.forEach { deleteShowcaseCardImage(it) }
            onSave(
                initial!!.id,
                NewShowcaseCardDraft(
                    header = header.trim(), price = price.takeIf { it > 0.0 },
                    priceLabel = priceLabel.trim(), imagePath = photos.first(), showcasePaths = photos.drop(1),
                ),
            )
            1
        }
    }
    // The Save button: the screen and its photos stay; a standard "Saved" dialog confirms.
    val saveClicked: () -> Unit = {
        val n = save()
        if (n > 0) { if (multi) showSaved = true }
        else if (n == 0) Toast.makeText(context, R.string.partner_new_showcase_card_nothing_to_save, Toast.LENGTH_SHORT).show()
    }
    // "Save & Exit": save, then always close this screen and return to the showcase list.
    val saveAndExit: () -> Unit = { if (save() >= 0) onDismiss() }
    BackHandler(onBack = requestExit)

    Box(modifier.fillMaxSize().background(Color.Black)) {
        // Full-screen photos, swiped horizontally; they continue behind the panel and blend into the black fade below.
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize().hazeSource(haze)) { page ->
            val path = if (multi) pages.getOrNull(page)?.path else photos.getOrNull(page)
            val bitmap = rememberFileBitmap(path, maxSide = 1600)
            if (bitmap != null) {
                Image(bitmap, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
            } else {
                Box(Modifier.fillMaxSize().background(Color(0xFF3A3F42)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.AddPhotoAlternate, null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(64.dp))
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().stableStatusBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top,
        ) {
            GlassCircleButton(haze, Icons.Outlined.ChevronLeft, stringResource(R.string.partner_back), requestExit)
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassCircleButton(haze, Icons.Outlined.Add, stringResource(R.string.partner_new_showcase_card_add_photo), addPhotos)
                // A saved photo: Edit unlocks its details; Save then updates that same showcase card.
                if (page != null && page.savedId != null && page.locked) {
                    GlassCircleButton(haze, Icons.Outlined.Edit, stringResource(R.string.partner_new_showcase_card_edit)) { page.locked = false }
                }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding()) {
            // Always three dots: black in the middle, light gray on both sides.
            PageDots(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp))
            // The wrapper's top edge is the panel's top edge: black is solid at the bottom of the screen and fades to clear there.
            Box(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    .stableNavigationBarsPadding()
                    .padding(start = PanelGap, end = PanelGap, bottom = PanelGap),
            ) {
                // The panel is as tall as its content.
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(PanelCorner)).background(PanelColor)
                        .padding(horizontal = 24.dp, vertical = 24.dp),
                ) {
                    // Saved photos are read-only until Edit; with no photo yet there is nothing to fill in.
                    val fieldsLocked = if (multi) (page == null || page.locked) else false
                    Box(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            NameField(
                                value = if (multi) page?.header ?: "" else header,
                                onChange = { v -> val t = capFirst(v).take(TitleLimit); if (multi) page?.header = t else header = t },
                                hint = stringResource(R.string.partner_new_showcase_card_header_hint),
                            )
                            Spacer(Modifier.height(20.dp))
                            PriceEditor(
                                price = if (multi) page?.price ?: 0.0 else price,
                                onPrice = { v -> if (multi) page?.price = v else price = v },
                                label = if (multi) page?.priceLabel ?: "" else priceLabel,
                                onLabel = { v -> if (multi) page?.priceLabel = v else priceLabel = v },
                            )
                        }
                        if (fieldsLocked) {
                            Box(
                                Modifier.matchParentSize()
                                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    PartnerActionButton(
                        icon = rememberVectorPainter(Icons.Outlined.Save),
                        label = stringResource(R.string.partner_showcase_save),
                        onClick = saveClicked,
                    )
                }
            }
        }
    }

    if (showExit) ExitDialog(onSave = saveAndExit, onDiscard = discard, onCancel = { showExit = false })
    if (showSaved) {
        AlertDialog(
            onDismissRequest = { showSaved = false },
            title = { Text(stringResource(R.string.partner_new_showcase_card_saved_title)) },
            text = { Text(stringResource(R.string.partner_new_showcase_card_saved_message)) },
            confirmButton = { TextButton(onClick = { showSaved = false }) { Text(stringResource(R.string.partner_new_showcase_card_saved_ok)) } },
        )
    }
}

/** The name: a field only while it is empty or being edited; otherwise plain header text that turns into the field when tapped. */
@Composable
private fun NameField(value: String, onChange: (String) -> Unit, hint: String) {
    val style = detailH1Style(PanelInk)
    var editing by remember { mutableStateOf(false) }
    var wasFocused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    if (value.isNotEmpty() && !editing) {
        Text(
            value, style = style, maxLines = 2,
            modifier = Modifier.fillMaxWidth().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { editing = true },
        )
    } else {
        Box(Modifier.fillMaxWidth()) {
            if (value.isEmpty()) Text(hint, style = style.copy(color = PanelInk.copy(alpha = 0.35f)), maxLines = 1)
            BasicTextField(
                value = value, onValueChange = onChange, textStyle = style, maxLines = 2,
                cursorBrush = SolidColor(PanelInk),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged {
                    if (it.isFocused) { wasFocused = true; editing = true } else if (wasFocused) { wasFocused = false; editing = false }
                },
            )
        }
        LaunchedEffect(editing) { if (editing) focus.requestFocus() }
    }
}

/** Three dots with no frame: a larger black dot in the middle, smaller light-gray dots either side. */
@Composable
private fun PageDots(modifier: Modifier = Modifier) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(SideDotSize).clip(CircleShape).background(DotOff))
        Box(Modifier.size(DotSize).clip(CircleShape).background(DotOn))
        Box(Modifier.size(SideDotSize).clip(CircleShape).background(DotOff))
    }
}

@Composable
private fun GlassCircleButton(haze: HazeState, icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).frostedGlass(haze, CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = glassContent, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun PanelField(
    value: String, onChange: (String) -> Unit, hint: String, style: TextStyle, hintColor: Color, maxLines: Int,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
) {
    Box(modifier.fillMaxWidth()) {
        if (value.isEmpty()) Text(hint, style = style.copy(color = hintColor), maxLines = 1)
        BasicTextField(
            value = value, onValueChange = onChange, textStyle = style, maxLines = maxLines,
            cursorBrush = SolidColor(PanelInk), keyboardOptions = keyboardOptions, modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Price with -/+ steppers, and the price label underneath. */
@Composable
private fun PriceEditor(price: Double, onPrice: (Double) -> Unit, label: String, onLabel: (String) -> Unit) {
    val ink = PanelInk
    var priceText by remember { mutableStateOf(formatPriceText(price)) }
    var priceFocused by remember { mutableStateOf(false) }
    // Keep the field in step with the -/+ buttons.
    LaunchedEffect(price) { if (priceText.toDoubleOrNull() != price) priceText = formatPriceText(price) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.width(IntrinsicSize.Min).widthIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$", style = detailH1Style(ink), maxLines = 1)
                BasicTextField(
                    value = priceText,
                    onValueChange = { raw ->
                        val clean = raw.replace(',', '.').filter { it.isDigit() || it == '.' }
                        val dot = clean.indexOf('.')
                        val oneDot = if (dot < 0) clean else clean.substring(0, dot + 1) + clean.substring(dot + 1).replace(".", "")
                        val capped = if (dot >= 0 && oneDot.length > dot + 3) oneDot.take(dot + 3) else oneDot
                        if (capped.length <= 9) {
                            priceText = capped
                            onPrice(capped.toDoubleOrNull() ?: 0.0)
                        }
                    },
                    singleLine = true, textStyle = detailH1Style(ink), cursorBrush = SolidColor(ink),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.onFocusChanged {
                        if (priceFocused && !it.isFocused) priceText = formatPriceText(price)
                        priceFocused = it.isFocused
                    },
                )
            }
            Row(
                Modifier.padding(start = 12.dp).clip(CircleShape).background(Color(0xFFE6E6E6)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { onPrice((price - PriceStepAmount).coerceAtLeast(0.0)) }, enabled = price > 0.0, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.Remove, null, tint = ink.copy(alpha = if (price > 0.0) 1f else 0.35f), modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = { onPrice(price + PriceStepAmount) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.Add, null, tint = ink, modifier = Modifier.size(20.dp))
                }
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            if (label.isEmpty()) {
                Text(
                    stringResource(R.string.partner_new_showcase_card_price_label_hint),
                    color = ink.copy(alpha = 0.35f), fontStyle = FontStyle.Italic, fontSize = 16.sp, lineHeight = 22.sp, maxLines = 1,
                )
            }
            BasicTextField(
                value = label, onValueChange = onLabel, singleLine = true,
                textStyle = TextStyle(color = ink.copy(alpha = 0.55f), fontSize = 16.sp, lineHeight = 22.sp),
                cursorBrush = SolidColor(ink), modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Save & Exit / Discard / Cancel, stacked vertically. */
@Composable
private fun ExitDialog(onSave: () -> Unit, onDiscard: () -> Unit, onCancel: () -> Unit) {
    Dialog(onDismissRequest = onCancel) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(PanelColor).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.partner_new_showcase_card_exit_title), color = PanelInk, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(
                stringResource(R.string.partner_new_showcase_card_exit_message), color = PanelInk.copy(alpha = 0.55f), fontSize = 15.sp,
                lineHeight = 21.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 6.dp),
            )
            ExitOption(stringResource(R.string.partner_new_showcase_card_save_exit), PanelInk, Color.White, null, onSave)
            ExitOption(stringResource(R.string.partner_new_showcase_card_discard), Color.Transparent, Color(0xFFD32F2F), Color(0xFFD32F2F), onDiscard)
            ExitOption(stringResource(R.string.partner_new_showcase_card_cancel), Color.Transparent, PanelInk, Color(0xFFD3D9DA), onCancel)
        }
    }
}

@Composable
private fun ExitOption(label: String, fill: Color, content: Color, outline: Color?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.fillMaxWidth().height(48.dp).clip(shape).background(fill)
            .then(if (outline != null) Modifier.border(1.dp, outline, shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = content, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
