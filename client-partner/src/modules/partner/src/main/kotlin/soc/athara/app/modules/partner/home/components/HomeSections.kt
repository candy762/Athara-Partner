package soc.athara.app.modules.partner.home.components

import androidx.annotation.DrawableRes
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.foundation.Image
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.unit.offset
import androidx.compose.ui.res.painterResource
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Image
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import soc.athara.app.modules.partner.R
import soc.athara.app.modules.partner.data.ActivityItem
import soc.athara.app.modules.partner.data.RecentPost
import soc.athara.app.modules.partner.home.elapsedSeconds
import soc.athara.app.modules.partner.home.formatCompact
import soc.athara.app.modules.partner.home.formatDate
import soc.athara.app.modules.partner.home.formatMoney
import soc.athara.app.modules.partner.home.formatPercent
import soc.athara.app.modules.partner.home.quantityString
import soc.athara.app.shared.designsystem.BrandImages
import soc.athara.app.shared.designsystem.theme.Divider
import soc.athara.app.shared.designsystem.theme.SurfaceMuted
import soc.athara.app.shared.designsystem.theme.TealLight
import soc.athara.app.shared.designsystem.theme.TextPrimary
import soc.athara.app.shared.designsystem.theme.TextSecondary






@Composable
internal fun ProfileHeader(
    name: String,
    category: String?,
    location: String?,
    logoPath: String?,
    labelPath: String?,
    modifier: Modifier = Modifier,
    liftUp: Dp = 10.dp,
) {
    val logo = rememberBrandBitmap(logoPath, BrandKind.Logo)
    val label = rememberBrandBitmap(labelPath, BrandKind.Label)
    val lift = with(LocalDensity.current) { liftUp.roundToPx() }

    Row(
        modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height - lift) { placeable.place(0, -lift) }
            }
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        
        BrandLogoView(logo, maxWidth = 72.dp, maxHeight = 48.dp)
        Column(Modifier.padding(start = 18.dp).weight(1f)) {
            if (label != null) {
                val bitmap = remember(label) { label.asImageBitmap() }
                Image(
                    bitmap = bitmap,
                    contentDescription = name,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    modifier = Modifier.fillMaxWidth().height(24.dp),
                )
            } else {
                Text(name, color = PartnerColors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!location.isNullOrBlank()) {
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.LocationOn, contentDescription = null, tint = PartnerColors.accent, modifier = Modifier.size(16.dp))
                    Text(
                        location, color = PartnerColors.textSecondary, style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp),
                    )
                }
            } else if (!category.isNullOrBlank()) {
                Text(category, color = PartnerColors.textSecondary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
internal fun SectionHeader(title: String, onSeeAll: (() -> Unit)?, modifier: Modifier = Modifier, leading: ImageVector? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (leading != null) {
            Icon(leading, contentDescription = null, tint = PartnerColors.accent, modifier = Modifier.padding(end = 10.dp).size(24.dp))
        }
        Text(title, color = PartnerColors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (onSeeAll != null) {
            Row(
                modifier = Modifier.heightIn(min = 48.dp).clickable(onClick = onSeeAll),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.partner_see_all), color = PartnerColors.accent, fontWeight = FontWeight.SemiBold)
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = PartnerColors.accent, modifier = Modifier.padding(start = 4.dp).size(18.dp))
            }
        }
    }
}




private val CreatePostContentSize = 18.dp

/**
 * Gray gap between home sections: a [height] band that spans the full screen width by cancelling the list's horizontal
 * content padding ([bleed] per side). #EEEEEE in light mode; the dark divider color in dark mode.
 */
@Composable
internal fun HomeSectionGap(modifier: Modifier = Modifier, height: Dp = 12.dp, bleed: Dp = 20.dp) {
    val color = if (PartnerColors.isDark) PartnerColors.divider else Color(0xFFEEEEEE)
    Box(
        modifier
            .layout { measurable, constraints ->
                val extra = bleed.roundToPx() * 2
                val placeable = measurable.measure(constraints.offset(horizontal = extra))
                layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
            }
            .fillMaxWidth().height(height).background(color),
    )
}



@Composable
internal fun QuickActions(
    onCreatePost: () -> Unit,
    onAnalytics: () -> Unit,
    onPartnerMap: () -> Unit,
    onRatingsAndReviews: () -> Unit,
    onCustomerSupport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        CreatePostButton(onCreatePost, Modifier.padding(top = 6.dp))
        Row(Modifier.fillMaxWidth().padding(top = 22.dp)) {
            QuickAction(R.drawable.partner_qa_analytics, stringResource(R.string.partner_action_analytics), onAnalytics, Modifier.weight(1f))
            QuickAction(R.drawable.partner_qa_partner_map, stringResource(R.string.partner_action_partner_map), onPartnerMap, Modifier.weight(1f))
            QuickAction(R.drawable.partner_qa_ratings_reviews, stringResource(R.string.partner_action_ratings_reviews), onRatingsAndReviews, Modifier.weight(1f))
            QuickAction(R.drawable.partner_qa_customer_support, stringResource(R.string.partner_action_customer_support), onCustomerSupport, Modifier.weight(1f))
        }
    }
}


@OptIn(ExperimentalTextApi::class)
private val CreatePostFont = FontFamily(
    Font(
        R.font.inter_variable, FontWeight.Black,
        variationSettings = FontVariation.Settings(FontWeight.Black, FontStyle.Normal),
    ),
)

@Composable
private fun CreatePostButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    PartnerActionButton(
        icon = painterResource(R.drawable.partner_ic_create_post_edit),
        label = stringResource(R.string.partner_action_create_post),
        onClick = onClick,
        modifier = modifier,
    )
}

/** The Home "Create post" button's look (teal image background, 34dp tall, 12dp corners, white Black-weight label). Shared so other screens can reuse it. */
@Composable
internal fun PartnerActionButton(icon: Painter, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .neoShadow(12.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(R.drawable.partner_create_post_bg), contentDescription = null,
            contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon, contentDescription = null, tint = Color.White,
                modifier = Modifier.padding(end = 8.dp).size(CreatePostContentSize),
            )
            Text(
                label, color = Color.White,
                fontFamily = CreatePostFont, fontWeight = FontWeight.Black,
                fontSize = with(LocalDensity.current) { CreatePostContentSize.toSp() }, maxLines = 1,
            )
        }
    }
}


private val QuickActionDeepTeal = Color(0xFF0E6E64)


@Composable
private fun QuickAction(@DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, label = "quickActionScale")
    Column(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painterResource(icon), contentDescription = null,
            
            tint = Color.Black,
            modifier = Modifier.size(30.dp)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.linearGradient(listOf(QuickActionDeepTeal, Color.Black), start = Offset.Zero, end = Offset(size.width, size.height)),
                        blendMode = BlendMode.SrcIn,
                    )
                },
        )
        Text(
            label, color = PartnerColors.textPrimary, fontSize = 11.sp, lineHeight = 13.sp, textAlign = TextAlign.Center,
            maxLines = 2, modifier = Modifier.padding(top = 6.dp),
        )
    }
}





internal fun Modifier.softFloatingShadow(corner: Dp, base: Color, dark: Boolean): Modifier = drawBehind {
    val radius = corner.toPx()
    val shadow = Color.Black.copy(alpha = if (dark) 0.55f else 0.16f)
    drawIntoCanvas { canvas ->
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = base.toArgb() }
        paint.setShadowLayer(12.dp.toPx(), 0f, 5.dp.toPx(), shadow.toArgb())
        canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, radius, radius, paint)
    }
}


internal fun Modifier.neumorphicRaised(
    corner: Dp, base: Color, dark: Boolean, blurRadius: Dp = 4.dp, shadowOffset: Dp = 2.dp,
): Modifier = drawBehind {
    val highlight = if (dark) Color(0xFF2E3A3D) else Color.White
    val shade = if (dark) Color(0xFF000000) else Color(0xFFC4BAB0)
    val radius = corner.toPx()
    val blur = blurRadius.toPx()
    val offset = shadowOffset.toPx()
    drawIntoCanvas { canvas ->
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = base.toArgb() }
        paint.setShadowLayer(blur, -offset, -offset, highlight.toArgb())
        canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, radius, radius, paint)
        paint.setShadowLayer(blur, offset, offset, shade.toArgb())
        canvas.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, radius, radius, paint)
    }
}


@Composable
internal fun RecentPosts(
    post: ShowcaseCard?, partnerName: String, logoPath: String?, onSeeAll: () -> Unit, onCreatePost: () -> Unit, onOpenPost: () -> Unit, modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        SectionHeader(stringResource(R.string.partner_posts_title), onSeeAll = null)
        if (post == null) {
            Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth(0.85f).aspectRatio(3f / 2f)) {
                    Image(
                        painterResource(R.drawable.partner_posts_empty), contentDescription = null,
                        
                        colorFilter = if (PartnerColors.isDark) ColorFilter.tint(PartnerColors.textPrimary, BlendMode.SrcIn) else null,
                        contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize(),
                    )
                    CreatePostFrameButton(onCreatePost)
                }
            }
            Text(
                stringResource(R.string.partner_posts_empty_title), color = PartnerColors.textPrimary,
                fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Text(
                stringResource(R.string.partner_posts_empty_message), color = PartnerColors.textSecondary.copy(alpha = 0.75f),
                fontSize = 14.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 2.dp),
            )
        } else {
            // Full post card, same as PostScreen's list (minus Edit). The home list pads 20dp on each side, so the
            // card bleeds out to the screen edges like it does there; its own header/caption padding stays 20dp.
            Box(
                Modifier.padding(top = 8.dp).layout { measurable, constraints ->
                    val extra = 20.dp.roundToPx() * 2
                    val placeable = measurable.measure(constraints.offset(horizontal = extra))
                    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
                },
            ) {
                PartnerPostCard(
                    post = post, partnerName = partnerName, logoPath = logoPath,
                    showEdit = false, onEdit = {}, onOpen = onOpenPost,
                )
            }
        }
        SeeAllPostsButton(onSeeAll, Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp))
    }
}





@Composable
private fun BoxScope.CreatePostFrameButton(onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, label = "createPostFrameScale")
    val dim by animateFloatAsState(if (pressed) 0.14f else 0f, label = "createPostFrameDim")
    val createPost = stringResource(R.string.partner_action_create_post)
    BoxWithConstraints(Modifier.matchParentSize()) {
        val shape = RoundedCornerShape(maxWidth * (32f / 768f))
        Box(
            Modifier
                .offset(maxWidth * (270f / 768f), maxHeight * (201f / 512f))
                .size(maxWidth * (332f / 768f), maxHeight * (230f / 512f))
                .clip(shape)
                .clickable(interactionSource = source, indication = null, role = Role.Button, onClickLabel = createPost, onClick = onClick)
                .semantics { contentDescription = createPost },
        ) {
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(shape)
                    .background(PartnerColors.textPrimary.copy(alpha = dim)),
            )
        }
    }
}


@Composable
private fun SeeAllPostsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, label = "seeAllPostsScale")
    val dim by animateFloatAsState(if (pressed) 0.14f else 0f, label = "seeAllPostsDim")
    val outline = if (PartnerColors.isDark) Color(0xFF4A5A5F) else Color(0xFFD0D5D8)
    val fill = if (PartnerColors.isDark) Color(0xFF263033) else Color(0xFFEEF0F1)
    Box(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .fillMaxWidth(0.9f)
            .height(32.dp)
            .clip(shape)
            .background(fill)
            .background(PartnerColors.textPrimary.copy(alpha = dim))
            .border(1.dp, outline, shape)
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.partner_action_see_all_posts), color = PartnerColors.textPrimary,
            fontFamily = CreatePostFont, fontWeight = FontWeight.Black, fontSize = 13.sp, maxLines = 1,
        )
    }
}

@Composable
internal fun RecentActivity(allItems: List<ActivityItem>, onSeeAll: () -> Unit, modifier: Modifier = Modifier) {
    
    val items = allItems.filter { it is ActivityItem.Payment || it is ActivityItem.Booking }
    Column(modifier.fillMaxWidth()) {
        SectionHeader(stringResource(R.string.partner_activity_title), onSeeAll)
        if (items.isEmpty()) {
            Text(
                stringResource(R.string.partner_activity_empty),
                color = PartnerColors.textSecondary, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            items.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(color = PartnerColors.divider, modifier = Modifier.padding(start = 66.dp))
                ActivityRow(item)
            }
        }
    }
}

@Composable
private fun ActivityRow(item: ActivityItem) {
    val (icon, title, detail) = describe(item)
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(50.dp).clip(CircleShape).background(PartnerColors.tealLight), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = PartnerColors.accent, modifier = Modifier.size(26.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, color = PartnerColors.textPrimary, fontWeight = FontWeight.Medium, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, color = PartnerColors.textSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(timeAgo(item.atSeconds), color = PartnerColors.textSecondary, fontSize = 13.sp)
    }
}

private data class Described(val icon: ImageVector, val title: String, val detail: String)

@Composable
private fun describe(item: ActivityItem): Described = when (item) {
    is ActivityItem.Campaign -> Described(
        Icons.Outlined.BarChart,
        stringResource(R.string.partner_activity_campaign, item.name),
        stringResource(R.string.partner_activity_campaign_detail, formatCompact(item.reach), formatPercent(item.engagementPermille)),
    )
    is ActivityItem.Booking -> Described(
        Icons.Outlined.EventAvailable,
        stringResource(R.string.partner_activity_booking),
        stringResource(
            R.string.partner_activity_booking_detail, item.title,
            item.startsAtSeconds?.let { formatDate(it) } ?: quantityString(R.plurals.partner_guests, item.guests, item.guests),
        ),
    )
    is ActivityItem.Payment -> {
        val amount = formatMoney(item.amountMinor, item.currency)
        Described(
            Icons.Outlined.Payments,
            stringResource(R.string.partner_activity_payment),
            item.payer?.let { stringResource(R.string.partner_activity_payment_from, amount, it) } ?: amount,
        )
    }
    is ActivityItem.Review -> Described(
        Icons.Outlined.StarBorder,
        stringResource(R.string.partner_activity_review),
        stringResource(R.string.partner_activity_review_detail, item.rating),
    )
}

@Composable
internal fun timeAgo(atSeconds: Long): String {
    val seconds = elapsedSeconds(atSeconds)
    return when {
        seconds < 60 -> stringResource(R.string.partner_ago_now)
        seconds < 3600 -> stringResource(R.string.partner_ago_minutes, (seconds / 60).toInt())
        seconds < 86_400 -> stringResource(R.string.partner_ago_hours, (seconds / 3600).toInt())
        else -> stringResource(R.string.partner_ago_days, (seconds / 86_400).toInt())
    }
}
