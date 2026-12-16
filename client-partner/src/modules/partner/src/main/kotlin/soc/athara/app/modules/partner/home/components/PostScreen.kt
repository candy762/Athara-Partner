package soc.athara.app.modules.partner.home.components

import androidx.compose.runtime.LaunchedEffect
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import soc.athara.app.modules.partner.R
import soc.athara.app.modules.partner.data.PostPublisher

/** Same background the personal feed uses behind its post cards (light mode). */
private val FeedBackground = Color(0xFFF5F5F5)

/**
 * Post: a list of the partner's posts shown as the personal feed's post card ([PartnerPostCard]). + and Edit open
 * the Add post form ([AddPostScreen]) and Edit post form ([EditPostScreen]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PostScreen(
    ownerKey: String,
    defaultLocation: String,
    partnerName: String,
    logoPath: String?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val posts = remember(ownerKey) { mutableStateListOf<ShowcaseCard>().apply { addAll(ShowcaseCardStore.load(context, ownerKey)) } }
    val persist: () -> Unit = { ShowcaseCardStore.save(context, ownerKey, posts.toList()) }
    LaunchedEffect(ownerKey) { ShowcaseSync.request(context, ownerKey) }
    LaunchedEffect(ownerKey, ShowcaseSync.revision) {
        val fresh = ShowcaseCardStore.load(context, ownerKey)
        posts.clear()
        posts.addAll(fresh)
    }
    // Sends the caption and images to the backend feed. The local save has already happened, so a failure only shows a
    // notice; saving again retries because the post still has no remoteId.
    val publish: (ShowcaseCard) -> Unit = { post ->
        scope.launch {
            val id = PostPublisher.publish(post.tagline, listOfNotNull(post.imagePath) + post.showcasePaths, post.location, post.places)
            if (id != null) {
                val i = posts.indexOfFirst { it.id == post.id }
                if (i >= 0) { posts[i] = posts[i].copy(remoteId = id); persist() }
            } else if (post.tagline.isNotBlank() || post.imagePath != null) {
                Toast.makeText(context, R.string.partner_showcase_card_sync_failed, Toast.LENGTH_LONG).show()
            }
        }
    }
    // The Showcase list screen (opened from the post form) writes the store itself, so reload before saving anything:
    // saving the stale in-memory list would erase the entries made there.
    val reload: () -> Unit = {
        val fresh = ShowcaseCardStore.load(context, ownerKey)
        posts.clear()
        posts.addAll(fresh)
    }
    var query by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ShowcaseCard?>(null) }
    var viewingId by remember { mutableStateOf<Long?>(null) }
    val viewing = posts.firstOrNull { it.id == viewingId }
    // Showcase-list entries share this store but are not posts: their photos show inside each post's Showcase row.
    val visible = posts.filter { it.isPost }.filter {
        query.isBlank() || listOf(it.header, it.tagline).any { f -> f.contains(query.trim(), ignoreCase = true) }
    }

    val dark = PartnerColors.isDark
    val background: Color = if (dark) MaterialTheme.colorScheme.background else FeedBackground
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().background(background)
                .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility),
        ) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                    IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.partner_back), tint = PartnerColors.textPrimary)
                    }
                    Text(
                        stringResource(R.string.partner_showcase_card_title), color = PartnerColors.textPrimary,
                        fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    )
                }

                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PostSearchField(query, { query = it }, Modifier.weight(1f))
                    Box(
                        Modifier.padding(4.dp).size(52.dp)
                            .neumorphicRaised(16.dp, background, dark, blurRadius = 8.dp, shadowOffset = 4.dp)
                            .clip(RoundedCornerShape(16.dp)).background(background)
                            .clickable(role = Role.Button, onClick = { showAdd = true }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Outlined.Add, stringResource(R.string.partner_post_add), tint = PartnerColors.textPrimary, modifier = Modifier.size(26.dp))
                    }
                }

                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp)) {
                    item(key = "heading") {
                        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                pluralStringResource(R.plurals.partner_post_found, visible.size, visible.size),
                                color = PartnerColors.textPrimary, fontSize = 28.sp, lineHeight = 34.sp,
                                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (visible.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                stringResource(if (posts.none { it.isPost }) R.string.partner_post_empty else R.string.partner_post_no_match),
                                color = PartnerColors.textSecondary, fontSize = 15.sp,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                            )
                        }
                    }
                    itemsIndexed(visible, key = { _, p -> p.id }) { index, post ->
                        Column {
                            // Gray gap (full width, same as the home screen's) between consecutive posts only.
                            if (index > 0) HomeSectionGap(bleed = 0.dp)
                            PartnerPostCard(
                                post = post, partnerName = partnerName, logoPath = logoPath, showEdit = true,
                                onEdit = { editing = post }, onOpen = { viewingId = post.id },
                            )
                        }
                    }
                }
            }
        }

        viewing?.let { shown -> PostDetailScreen(shown, onBack = { viewingId = null }) }

        if (showAdd) {
            AddPostScreen(
                ownerKey = ownerKey, defaultLocation = defaultLocation,
                onDismiss = { showAdd = false },
                onSave = { d ->
                    val nextId = maxOf(System.currentTimeMillis(), (posts.maxOfOrNull { it.id } ?: 0L) + 1)
                    val created = ShowcaseCard(
                        nextId, d.header, d.tagline, imagePath = d.imagePath,
                        location = d.location, showcasePaths = d.showcasePaths, categories = d.categories,
                        ctaType = d.ctaType, ctaLabel = d.ctaLabel, ctaValue = d.ctaValue,
                        ctaIcon = d.ctaIcon, ctaStyle = d.ctaStyle, ctaColor = d.ctaColor, ctaExternal = d.ctaExternal,
                        scope = d.scope, createdAt = System.currentTimeMillis() / 1000, places = d.places,
                    )
                    reload()
                    posts.add(0, created)
                    persist()
                    publish(created)
                    showAdd = false
                },
            )
        }

        editing?.let { current ->
            EditPostScreen(
                post = current, ownerKey = ownerKey, defaultLocation = defaultLocation,
                onDismiss = { editing = null },
                onSave = { d ->
                    reload()
                    val i = posts.indexOfFirst { it.id == current.id }
                    var updated: ShowcaseCard? = null
                    val dropped = if (i >= 0) posts[i].showcasePaths.filter { it !in d.showcasePaths } else emptyList()
                    if (i >= 0) {
                        posts[i] = posts[i].copy(
                            header = d.header, tagline = d.tagline, imagePath = d.imagePath,
                            location = d.location, showcasePaths = d.showcasePaths, categories = d.categories,
                            ctaType = d.ctaType, ctaLabel = d.ctaLabel, ctaValue = d.ctaValue,
                            ctaIcon = d.ctaIcon, ctaStyle = d.ctaStyle, ctaColor = d.ctaColor, ctaExternal = d.ctaExternal,
                            scope = d.scope, places = d.places,
                        )
                        updated = posts[i]
                    }
                    persist()
                    // Photos deleted from this post's Showcase list while editing: their files can go now.
                    dropped.forEach { deleteShowcaseCardImage(it) }
                    updated?.let { u ->
                        val remoteId = u.remoteId
                        when {
                            // Never published (an earlier attempt failed): publish it now.
                            remoteId == null -> publish(u)
                            // Already in the feed: only the caption and location can change there (the backend has no media edit yet).
                            u.tagline != current.tagline || u.location != current.location || u.places != current.places -> scope.launch {
                                val placeChange = if (u.location != current.location || u.places != current.places) {
                                    PostPublisher.PlaceChange(u.location, u.places)
                                } else null
                                if (!PostPublisher.updateCaption(remoteId, u.tagline, placeChange)) {
                                    Toast.makeText(context, R.string.partner_showcase_card_sync_failed, Toast.LENGTH_LONG).show()
                                }
                            }
                            else -> Unit
                        }
                    }
                    editing = null
                },
                onDelete = {
                    deleteShowcaseCardImage(current.imagePath)
                    current.showcasePaths.forEach { deleteShowcaseCardImage(it) }
                    reload()
                    // The post's own Showcase list goes with it (entries of other posts are never touched).
                    val key = posts.firstOrNull { it.id == current.id }?.scope?.ifBlank { current.scope } ?: current.scope
                    val own = posts.filter { !it.isPost && key.isNotBlank() && it.scope == key }
                    own.forEach { c ->
                        (listOfNotNull(c.imagePath) + c.showcasePaths).forEach { deleteShowcaseCardImage(it) }
                        ShowcaseSync.markDeleted(context, ownerKey, c.id)
                    }
                    ShowcaseSync.markDeleted(context, ownerKey, current.id)
                    posts.removeAll { it.id == current.id || it in own }
                    persist()
                    editing = null
                },
            )
        }
    }
}

@Composable
private fun PostSearchField(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.height(52.dp).clip(RoundedCornerShape(16.dp)).background(PartnerColors.cardSurface).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, null, tint = PartnerColors.textSecondary, modifier = Modifier.size(24.dp))
        Box(Modifier.padding(start = 12.dp).weight(1f)) {
            if (query.isEmpty()) {
                Text(stringResource(R.string.partner_post_search_hint), color = PartnerColors.textSecondary, fontSize = 16.sp)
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
