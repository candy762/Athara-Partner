package soc.athara.app.modules.partner.home.components

import androidx.compose.runtime.LaunchedEffect
import soc.athara.app.modules.partner.location.PlaceSelection
import soc.athara.app.modules.partner.location.placesFromJson
import soc.athara.app.modules.partner.location.toJsonArray
import androidx.compose.material3.TextButton
import kotlinx.coroutines.delay
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.Image
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Add
import androidx.compose.ui.draw.alpha
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import soc.athara.app.modules.partner.R
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.widget.Toast
import soc.athara.app.modules.partner.data.PostPublisher
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject


internal data class ShowcaseCard(
    val id: Long,
    /** Optional header; blank = none (older posts saved it as "name"). */
    val header: String,
    val tagline: String,
    /** Optional price set on the Add showcase card screen; null = none. */
    val price: Double? = null,
    
    
    val likes: Int = 0,
    val imagePath: String? = null,
    val priceLabel: String = "",
    
    
    val location: String = "",
    
    val showcasePaths: List<String> = emptyList(),
    
    val categories: List<String> = emptyList(),
    /** CtaDest key; blank = no call-to-action button on the post. */
    val ctaType: String = "",
    val ctaLabel: String = "",
    /** Link, phone number, email or CtaScreen key, depending on the destination. */
    val ctaValue: String = "",
    /** CtaIcons key, or "none". Blank on older posts (falls back to the destination's icon). */
    val ctaIcon: String = "",
    /** filled, outline or soft. */
    val ctaStyle: String = "filled",
    /** #RRGGBB. */
    val ctaColor: String = DefaultCtaColor,
    /** Website buttons only: false = opens inside the Athara app (default), true = opens in the traveler's chosen browser. */
    val ctaExternal: Boolean = false,
    /** Epoch seconds when the post was published; 0 for posts saved before this field existed. */
    val createdAt: Long = 0L,
    /** Id of this post on the backend (what the personal feed shows); null until it has been published. */
    val remoteId: String? = null,
    /**
     * Isolation key. A post and the Showcase entries on its own Showcase list share one random scope, so a post never
     * sees another post's entries. Blank on entries made before posts had their own list.
     */
    val scope: String = "",
    /**
     * Places picked on the map when the post was made (the first is the main one, whose name is [location]). Empty for posts
     * made before the map step and for posts whose location was typed by hand.
     */
    val places: List<PlaceSelection> = emptyList(),
) {
    /** Coordinates of the main place, or null when the post has none. */
    val latitude: Double? get() = places.firstOrNull()?.latitude
    val longitude: Double? get() = places.firstOrNull()?.longitude

    /**
     * True for a post made on the post form, whose description is required. Entries made on the Add showcase screen have
     * no caption, so they are not posts. A post's featured photo is shown only on its post card, never on the showcase list.
     */
    val isPost: Boolean get() = tagline.isNotBlank()
}

private fun JSONArray?.toStrings(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }


/** Newest published post for this owner (new posts are inserted at the head of the list). */
internal fun showcaseRevision(): Int = ShowcaseSync.revision

internal fun requestShowcaseSync(context: Context, ownerKey: String) = ShowcaseSync.request(context, ownerKey)

internal fun loadNewestShowcaseCard(context: Context, ownerKey: String): ShowcaseCard? =
    ShowcaseCardStore.load(context, ownerKey).firstOrNull { it.isPost }

/** Photos on one post's Showcase list ([scope]), newest card first, each with the id of the card it belongs to. */
internal fun scopedShowcasePhotos(cards: List<ShowcaseCard>, scope: String): List<Pair<String, Long>> =
    cards.filter { !it.isPost && it.scope == scope }
        .sortedByDescending { it.createdAt }
        .flatMap { c -> (listOfNotNull(c.imagePath) + c.showcasePaths).map { it to c.id } }
        .distinctBy { it.first }
        .filter { java.io.File(it.first).isFile }

/** Deletes the Showcase entries (and their image files) of a post that was never saved. */
internal fun discardShowcaseScope(context: Context, ownerKey: String, scope: String) {
    val all = ShowcaseCardStore.load(context, ownerKey)
    val gone = all.filter { !it.isPost && it.scope == scope }
    if (gone.isEmpty()) return
    gone.forEach { c ->
        (listOfNotNull(c.imagePath) + c.showcasePaths).forEach { deleteShowcaseCardImage(it) }
        ShowcaseSync.markDeleted(context, ownerKey, c.id)
    }
    ShowcaseCardStore.save(context, ownerKey, all - gone.toSet())
}


internal object ShowcaseCardStore {
    private fun prefs(context: Context) = context.getSharedPreferences("partner_showcase_cards", Context.MODE_PRIVATE)

    fun load(context: Context, owner: String): List<ShowcaseCard> = runCatching {
        val arr = JSONArray(prefs(context).getString("showcase_cards_$owner", "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ShowcaseCard(
                id = o.getLong("id"), header = o.optString("header").ifBlank { o.optString("name") }, tagline = o.optString("tagline"),
                price = if (o.has("price") && !o.isNull("price")) o.getDouble("price") else null,
                priceLabel = o.optString("priceLabel"),
                likes = o.optInt("likes"),
                imagePath = if (o.has("imagePath") && !o.isNull("imagePath")) o.getString("imagePath") else null,
                location = o.optString("location"),
                showcasePaths = o.optJSONArray("showcasePaths").toStrings(),
                categories = o.optJSONArray("categories").toStrings(),
                ctaType = o.optString("ctaType"), ctaLabel = o.optString("ctaLabel"), ctaValue = o.optString("ctaValue"),
                ctaIcon = o.optString("ctaIcon"),
                ctaStyle = o.optString("ctaStyle").ifBlank { "filled" },
                ctaColor = o.optString("ctaColor").ifBlank { DefaultCtaColor },
                ctaExternal = o.optBoolean("ctaExternal", false),
                createdAt = o.optLong("createdAt"),
                remoteId = if (o.has("remoteId") && !o.isNull("remoteId")) o.getString("remoteId") else null,
                scope = o.optString("scope"),
                places = placesFromJson(o.optJSONArray("places")),
            )
        }
    }.getOrDefault(emptyList())

    /** Saves to the on-phone cache and schedules the upload to the backend. */
    fun save(context: Context, owner: String, showcaseCards: List<ShowcaseCard>) {
        write(context, owner, showcaseCards)
        ShowcaseSync.request(context, owner)
    }

    /** Cache only; used by [ShowcaseSync] itself. */
    fun write(context: Context, owner: String, showcaseCards: List<ShowcaseCard>) {
        val arr = JSONArray()
        showcaseCards.forEach {
            arr.put(
                JSONObject().put("id", it.id).put("header", it.header).put("tagline", it.tagline).put("price", it.price ?: JSONObject.NULL).put("priceLabel", it.priceLabel)
                    .put("likes", it.likes).put("imagePath", it.imagePath ?: JSONObject.NULL)
                    .put("location", it.location).put("showcasePaths", JSONArray(it.showcasePaths)).put("categories", JSONArray(it.categories))
                    .put("ctaType", it.ctaType).put("ctaLabel", it.ctaLabel).put("ctaValue", it.ctaValue)
                    .put("ctaIcon", it.ctaIcon).put("ctaStyle", it.ctaStyle).put("ctaColor", it.ctaColor).put("ctaExternal", it.ctaExternal).put("createdAt", it.createdAt)
                    .put("remoteId", it.remoteId ?: JSONObject.NULL).put("scope", it.scope)
                    .put("places", it.places.toJsonArray()),
            )
        }
        prefs(context).edit().putString("showcase_cards_$owner", arr.toString()).apply()
    }
}


private val ImageHeights = listOf(150, 190, 170)






/**
 * The partner's showcase entries as photo cards (2-column grid; posts and their featured photos are not listed), opened from the post form's Showcase "Add more". The + button
 * opens Add showcase card ([AddShowcaseScreen]); each card's Edit button opens it filled in with that showcase card.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShowcaseListScreen(
    ownerKey: String,
    defaultLocation: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Opens straight on this showcase card's detail (e.g. from a photo in the post form's Showcase row). */
    openCardId: Long? = null,
    /** Which post's Showcase list this is: only that post's entries are shown, and new entries belong to it. */
    postScope: String = "",
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val showcaseCards = remember(ownerKey) { mutableStateListOf<ShowcaseCard>().apply { addAll(ShowcaseCardStore.load(context, ownerKey)) } }
    val persist: () -> Unit = { ShowcaseCardStore.save(context, ownerKey, showcaseCards.toList()) }
    LaunchedEffect(ownerKey) { ShowcaseSync.request(context, ownerKey) }
    LaunchedEffect(ownerKey, ShowcaseSync.revision) {
        val fresh = ShowcaseCardStore.load(context, ownerKey)
        showcaseCards.clear()
        showcaseCards.addAll(fresh)
    }
    // Showcase entries are NOT published to the backend feed: their photos show in the Showcase row of every post instead.
    // (They still sync to /v1/partner/showcase through ShowcaseSync.)
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ShowcaseCard?>(null) }
    var query by remember { mutableStateOf("") }
    var viewingId by remember { mutableStateOf<Long?>(openCardId) }
    // Delete with Undo: the card leaves the list at once (cache only, and queued for the backend), but its photos and the
    // backend delete wait for the Undo window to close.
    var undo by remember { mutableStateOf<Pair<ShowcaseCard, Int>?>(null) }
    val finishDelete: (ShowcaseCard) -> Unit = { c ->
        // A photo a saved post still points at stays on disk; the post lets it go when it is saved.
        val inUse = ShowcaseCardStore.load(context, ownerKey).filter { it.isPost }.flatMap { listOfNotNull(it.imagePath) + it.showcasePaths }.toSet()
        (listOfNotNull(c.imagePath) + c.showcasePaths).filter { it !in inUse }.forEach { deleteShowcaseCardImage(it) }
        ShowcaseSync.request(context, ownerKey)
    }
    val deleteCard: (ShowcaseCard) -> Unit = { c ->
        undo?.let { finishDelete(it.first) }
        val at = showcaseCards.indexOfFirst { it.id == c.id }
        if (at >= 0) {
            ShowcaseSync.markDeleted(context, ownerKey, c.id)
            showcaseCards.removeAt(at)
            ShowcaseCardStore.write(context, ownerKey, showcaseCards.toList())
            undo = c to at
        }
    }
    val undoDelete: () -> Unit = {
        undo?.let { (c, at) ->
            ShowcaseSync.unmarkDeleted(context, ownerKey, c.id)
            showcaseCards.add(at.coerceAtMost(showcaseCards.size), c)
            persist()
            undo = null
        }
    }
    LaunchedEffect(undo) {
        if (undo != null) {
            delay(5000)
            undo?.let { finishDelete(it.first) }
            undo = null
        }
    }
    val pendingUndo = rememberUpdatedState(undo)
    DisposableEffect(Unit) { onDispose { pendingUndo.value?.let { finishDelete(it.first) } } }
    val viewing = showcaseCards.firstOrNull { it.id == viewingId }
    // The store holds every post and every post's entries; this screen lists only the entries of ONE post (isolation),
    // newest first. (The full list is still what gets saved, so nothing else is dropped.)
    val showcases = showcaseCards.filter { !it.isPost && it.scope == postScope }.sortedByDescending { it.createdAt }
    val visible = showcases.filter {
        query.isBlank() || listOf(it.header, it.tagline).any { f -> f.contains(query.trim(), ignoreCase = true) }
    }

    val base = MaterialTheme.colorScheme.background
    val dark = PartnerColors.isDark
    Box(modifier.fillMaxSize()) {
    Box(
        Modifier
            .fillMaxSize()
            .background(base)
            .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
            .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility),
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.partner_back), tint = PartnerColors.textPrimary)
                }
                Text(
                    stringResource(R.string.partner_showcase_title), color = PartnerColors.textPrimary,
                    fontSize = 20.sp, fontWeight = FontWeight.Bold,
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SearchField(query, { query = it }, Modifier.weight(1f))
                Box(
                    Modifier.padding(4.dp).size(52.dp)
                        .neumorphicRaised(16.dp, base, dark, blurRadius = 8.dp, shadowOffset = 4.dp)
                        .clip(RoundedCornerShape(16.dp)).background(base)
                        .clickable(role = Role.Button, onClick = { showAdd = true }),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Add, stringResource(R.string.partner_showcase_card_add), tint = PartnerColors.textPrimary, modifier = Modifier.size(26.dp))
                }
            }

            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalItemSpacing = 22.dp,
            ) {
                item(key = "heading") {
                    Text(
                        pluralStringResource(R.plurals.partner_showcase_card_found, visible.size, visible.size),
                        color = PartnerColors.textPrimary, fontSize = 32.sp, lineHeight = 36.sp,
                        fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp),
                    )
                }
                if (visible.isEmpty()) {
                    item(key = "empty", span = StaggeredGridItemSpan.FullLine) {
                        Text(
                            stringResource(if (showcases.isEmpty()) R.string.partner_showcase_card_empty else R.string.partner_showcase_card_no_match),
                            color = PartnerColors.textSecondary, fontSize = 15.sp, modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
                items(visible, key = { it.id }) { showcaseCard ->
                    ShowcaseCardItem(
                        showcaseCard = showcaseCard, base = base, dark = dark, showEdit = true,
                        onEdit = { editing = showcaseCard },
                        onDelete = { deleteCard(showcaseCard) },
                        onOpen = { viewingId = showcaseCard.id },
                    )
                }
            }
        }
    }
    undo?.let {
        Row(
            Modifier.align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .clip(RoundedCornerShape(12.dp)).background(Color(0xFF323232))
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.partner_showcase_card_deleted), color = Color.White, fontSize = 14.sp)
            TextButton(onClick = undoDelete) {
                Text(stringResource(R.string.partner_showcase_card_undo), color = Color(0xFF8AB4F8), fontWeight = FontWeight.Bold)
            }
        }
    }
    viewing?.let { shown ->
        PostDetailScreen(shown, onBack = { viewingId = null })
    }
    // Creates a showcase card when [id] is null, otherwise updates that card; returns its id.
    val saveDraft: (Long?, NewShowcaseCardDraft) -> Long = { id, d ->
        val i = if (id == null) -1 else showcaseCards.indexOfFirst { it.id == id }
        if (i >= 0) {
            showcaseCards[i] = showcaseCards[i].copy(
                header = d.header, price = d.price, priceLabel = d.priceLabel,
                imagePath = d.imagePath, showcasePaths = d.showcasePaths,
            )
            persist()
            showcaseCards[i].id
        } else {
            val nextId = maxOf(System.currentTimeMillis(), (showcaseCards.maxOfOrNull { it.id } ?: 0L) + 1)
            val created = ShowcaseCard(
                nextId, d.header, "", d.price, imagePath = d.imagePath, priceLabel = d.priceLabel,
                showcasePaths = d.showcasePaths, location = defaultLocation, createdAt = System.currentTimeMillis() / 1000,
                scope = postScope,
            )
            showcaseCards.add(0, created)
            persist()
            nextId
        }
    }
    if (showAdd) {
        // Stays open after Save (photos kept); Back closes it.
        AddShowcaseScreen(initial = null, onDismiss = { showAdd = false }, onSave = saveDraft)
    }
    editing?.let { current ->
        AddShowcaseScreen(
            initial = current,
            onDismiss = { editing = null },
            onSave = { id, d -> saveDraft(id, d).also { editing = null } },
        )
    }
    }
}

internal fun importShowcaseCardImage(context: Context, uri: Uri): String? = runCatching {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
    var bitmap = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return@runCatching null
    val degrees = resolver.openInputStream(uri)?.use {
        when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    } ?: 0f
    if (degrees != 0f) {
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)
        bitmap.recycle()
        bitmap = rotated
    }
    val dir = File(context.filesDir, "showcase_card_images").apply { mkdirs() }
    val file = File(dir, "${UUID.randomUUID()}.jpg")
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    bitmap.recycle()
    file.absolutePath
}.getOrNull()


/** Copies a post's photo into its own file, so removing the new post's photo never deletes the original post's. */
internal fun copyShowcaseCardImage(context: Context, path: String): String? = runCatching {
    val dir = File(context.filesDir, "showcase_card_images").apply { mkdirs() }
    val copy = File(dir, "${UUID.randomUUID()}.jpg")
    File(path).copyTo(copy)
    copy.absolutePath
}.getOrNull()


internal fun deleteShowcaseCardImage(path: String?) {
    if (path == null) return
    runCatching {
        val f = File(path)
        if (f.parentFile?.name == "showcase_card_images") f.delete()
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.height(52.dp).clip(RoundedCornerShape(16.dp)).background(PartnerColors.cardSurface).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, null, tint = PartnerColors.textSecondary, modifier = Modifier.size(24.dp))
        Box(Modifier.padding(start = 12.dp).weight(1f)) {
            if (query.isEmpty()) {
                Text(stringResource(R.string.partner_showcase_search_hint), color = PartnerColors.textSecondary, fontSize = 16.sp)
            }
            BasicTextField(
                value = query, onValueChange = onChange, singleLine = true,
                textStyle = TextStyle(color = PartnerColors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                cursorBrush = SolidColor(PartnerColors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}


private val LikeHeartColor = Color.White


private const val CardExtraHeight = 198





@Composable
private fun ShowcaseCardItem(
    showcaseCard: ShowcaseCard, base: Color, dark: Boolean, showEdit: Boolean, onEdit: () -> Unit, onDelete: () -> Unit, onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val h = ImageHeights[Math.floorMod(showcaseCard.id, ImageHeights.size.toLong()).toInt()]
    val bitmap = remember(showcaseCard.imagePath) {
        showcaseCard.imagePath?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
    }
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier.fillMaxWidth().height((h + CardExtraHeight).dp)
            .neumorphicRaised(28.dp, base, dark, blurRadius = 10.dp, shadowOffset = 5.dp)
            .clip(shape).background(base)
            .clickable(role = Role.Button, onClick = onOpen),
    ) {
        if (bitmap != null) {
            
            Image(
                bitmap, contentDescription = showcaseCard.header, contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize(),
            )
        } else {
            
            Box(Modifier.fillMaxSize().background(Color(0xFF3A3F42)))
        }
        
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.6f).background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.5f to Color.Black.copy(alpha = 0.4f),
                    1f to Color.Black.copy(alpha = 0.9f),
                ),
            ),
        )
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 18.dp, end = 14.dp, bottom = 16.dp)) {
            if (showcaseCard.header.isNotBlank()) Text(
                showcaseCard.header, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(showcaseCard.tagline, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                LikeCount(showcaseCard.likes)
            }
        }
        if (showEdit) {
            DeleteButton(onDelete, Modifier.align(Alignment.TopStart).padding(top = 6.dp, start = 8.dp))
            EditButton(onEdit, Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp))
        }
    }
}


@Composable
private fun LikeCount(count: Int) {
    Row(Modifier.padding(start = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            count.toString(), color = Color.White, fontSize = 11.sp,
            fontWeight = FontWeight.Medium, modifier = Modifier.padding(end = 4.dp),
        )
        Icon(
            Icons.Filled.Favorite,
            contentDescription = stringResource(R.string.partner_showcase_card_likes),
            tint = LikeHeartColor,
            modifier = Modifier.size(26.dp),
        )
    }
}


@Composable
private fun EditButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.partner_showcase_card_edit), color = Color.Black,
        fontSize = 12.sp, fontWeight = FontWeight.Bold,
        style = TextStyle(shadow = CardControlShadow),
        modifier = modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/** No frame, no background: a black glyph lifted off the photo by a soft light glow. */
private val CardControlShadow = Shadow(Color.White.copy(alpha = 0.95f), Offset(0f, 0f), 8f)

@Composable
private fun DeleteButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        "\u00D7", color = Color.Black, fontSize = 28.sp, fontWeight = FontWeight.Bold,
        style = TextStyle(shadow = CardControlShadow),
        modifier = modifier.clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.partner_showcase_card_delete), onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 0.dp),
    )
}
