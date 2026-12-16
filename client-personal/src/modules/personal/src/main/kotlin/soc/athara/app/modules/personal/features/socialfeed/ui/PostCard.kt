package soc.athara.app.modules.personal.features.socialfeed.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import soc.athara.app.modules.personal.R
import soc.athara.app.modules.personal.features.socialfeed.model.FeedPost

/** Width of the card outline. */
private val OutlineWidth = 0.5.dp

/** Light-gray outline framing each post card (a step darker than the feed divider so it reads on the #F5F5F5 background). */
private val CardOutline = Color(0xFFDADFE0)

/** Post Hero Image frame on the card: 4:3 (20dp rounded corners come from FeedImageShape). */
private const val CardImageAspect = 4f / 3f

/**
 * Hardcoded demo content for the business-style card sections. Not yet data-driven:
 * every post shows the same products, offer and review count until the backend supplies them.
 */
private data class DemoProduct(val name: String, val tint: Color)

private val DemoProducts = listOf(
    DemoProduct("Caramel Latte", Color(0xFFD9A066)),
    DemoProduct("Iced Matcha", Color(0xFF8DB887)),
    DemoProduct("Americano", Color(0xFF6B4A3A)),
    DemoProduct("Cappuccino", Color(0xFFB08968)),
)
private const val DemoProductTotal = 8
private const val DemoOfferTitle = "20% OFF selected drinks"

/**
 * Feed post card (business-style layout):
 * header (Save at far right) -> description -> hero image
 * -> featured products -> offer -> CTA -> optional source line
 * -> engagement bar (Like, Comment, Share, left to right).
 */
@Composable
internal fun PostCard(
    post: FeedPost,
    colors: FeedColors,
    onRequireAccount: () -> Boolean,
    modifier: Modifier = Modifier,
    onReadMore: (FeedPost) -> Unit = {},
    onLike: () -> Unit = {},
    onSave: () -> Unit = {},
) {
    val surface = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)

    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .border(width = OutlineWidth, color = CardOutline, shape = shape)
            .clip(shape),
    ) {
        CardHeader(post, colors, onSave)

        Text(
            text = post.caption,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textSecondary,
            modifier = Modifier.padding(horizontal = 20.dp),
        )

        // Posts without an image simply have no hero.
        if (post.heroImageUrl != null) {
            Spacer(Modifier.height(12.dp))
            PostHeroImage(
                post = post,
                modifier = Modifier.padding(horizontal = 20.dp),
                aspectRatio = CardImageAspect,
            )
        }

        Spacer(Modifier.height(20.dp))
        FeaturedProducts(colors)

        Spacer(Modifier.height(16.dp))
        OfferBox(colors, surface)

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { /* placeholder: menu & offers screen not built yet */ },
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.textPrimary,
                contentColor = MaterialTheme.colorScheme.background,
            ),
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .height(44.dp),
        ) {
            Text(
                text = stringResource(R.string.socialfeed_view_menu_offers),
                style = MaterialTheme.typography.titleSmall,
            )
        }

        if (post.sourceLabel != null) SourceLine(post, colors, onReadMore)

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(
            color = colors.divider,
            thickness = 1.dp,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        EngagementBar(post = post, colors = colors, requireAccount = onRequireAccount, onLike = onLike)
        Spacer(Modifier.height(4.dp))
    }
}

/**
 * Header driven by the partner who made the post: their logo (Storefront icon until it loads, or if they have none),
 * business name, and "location · time ago" (or "location · Sponsored" for promoted posts). Save sits at the far right.
 */
@Composable
private fun CardHeader(post: FeedPost, colors: FeedColors, onSave: () -> Unit) {
    val subtitle = listOfNotNull(
        post.location.takeIf { it.isNotBlank() },
        if (post.isPromoted) stringResource(R.string.socialfeed_sponsored) else post.timeAgo.takeIf { it.isNotBlank() },
    ).joinToString("  ·  ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PartnerLogo(logoUrl = post.authorLogoUrl, tint = colors.textPrimary)
        Column(modifier = Modifier.padding(start = 14.dp).weight(1f)) {
            Text(
                text = post.authorName,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // Far right: outlined Save (gray, black once saved)
        SaveButton(saved = post.isSaved, colors = colors, onClick = onSave)
    }
}

/** 52dp logo tile; falls back to the Storefront icon when there is no logo or it fails to load. */
@Composable
private fun PartnerLogo(logoUrl: String?, tint: Color) {
    var failed by remember(logoUrl) { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        if (logoUrl != null && !failed) {
            AsyncImage(
                model = logoUrl,
                imageLoader = rememberFeedImageLoader(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize().padding(6.dp),
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.Storefront,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

@Composable
private fun FeaturedProducts(colors: FeedColors) {
    Row(
        modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.socialfeed_featured_products),
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(R.string.socialfeed_see_all, DemoProductTotal) + " →",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
            modifier = Modifier.clickable { /* placeholder */ },
        )
    }
    Spacer(Modifier.height(12.dp))
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(DemoProducts, key = { it.name }) { product ->
            Column(modifier = Modifier.width(64.dp).clickable { /* placeholder */ }) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(product.tint.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LocalCafe,
                        contentDescription = null,
                        tint = product.tint,
                        modifier = Modifier.size(30.dp),
                    )
                }
                Text(
                    text = product.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textPrimary,
                    maxLines = 2,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun OfferBox(colors: FeedColors, surface: Color) {
    Column(
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = DemoOfferTitle,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.socialfeed_special_offer),
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF1B7F4B),
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0xFF1B7F4B).copy(alpha = 0.15f))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
        Text(
            text = stringResource(R.string.socialfeed_limited_time),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Like, Comment, Share in sequence from left to right; counts sit next to their icons. */
@Composable
private fun EngagementBar(
    post: FeedPost,
    colors: FeedColors,
    requireAccount: () -> Boolean,
    onLike: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LikeButton(liked = post.isLiked, colors = colors, onClick = onLike)
        AnimatedCount(text = post.likeCount, color = colors.textSecondary)

        Spacer(modifier = Modifier.width(8.dp))
        CommentButton(tint = colors.textSecondary, onClick = { requireAccount() })
        AnimatedCount(text = post.commentCount, color = colors.textSecondary)

        Spacer(modifier = Modifier.width(8.dp))
        ShareButton(tint = colors.textSecondary, onClick = { requireAccount() })
    }
}

@Composable
private fun SourceLine(post: FeedPost, colors: FeedColors, onReadMore: (FeedPost) -> Unit, modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    val url = post.sourceUrl
    val action: (() -> Unit)? = when {
        post.articleTitle != null -> ({ onReadMore(post) })
        url != null -> ({ uriHandler.openUri(url) })
        else -> null
    }
    Text(
        text = post.sourceLabel.orEmpty() +
            if (action != null) "  •  " + stringResource(R.string.socialfeed_read_more) else "",
        style = MaterialTheme.typography.bodySmall,
        color = colors.textSecondary,
        modifier = modifier
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .then(if (action != null) Modifier.clickable { action() } else Modifier),
    )
}
