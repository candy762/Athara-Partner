package soc.athara.app.modules.partner.home.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import soc.athara.app.modules.partner.R

// The card below follows client-personal's feed PostCard (socialfeed/ui/PostCard.kt): header -> caption -> 4:3 hero image
// -> (products row) -> (offer box) -> CTA pill -> divider -> engagement bar. The personal card shows hard-coded demo
// products and an offer; here those slots show the post's own showcase photos and call-to-action instead.

/** Hero image frame: full width, 4:3 plus [HeroExtraHeight]. */
private const val CardImageAspect = 4f / 3f

/** Extra height added to the 4:3 hero image. */
private val HeroExtraHeight = 8.dp

@Composable
internal fun PartnerPostCard(
    post: ShowcaseCard,
    partnerName: String,
    logoPath: String?,
    showEdit: Boolean,
    onEdit: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val textPrimary = PartnerColors.textPrimary
    val textSecondary = PartnerColors.textSecondary
    val surface = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    val hero = rememberFileBitmap(post.imagePath, maxSide = 1200)
    val showcase = remember(post.showcasePaths) { post.showcasePaths }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onOpen),
    ) {
        CardHeader(post, partnerName, logoPath, showEdit, onEdit, surface, textPrimary, textSecondary)

        if (post.tagline.isNotBlank()) {
            Text(
                text = post.tagline,
                style = MaterialTheme.typography.bodyLarge,
                color = textSecondary,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }

        if (post.imagePath != null) {
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.fillMaxWidth()
                    .layout { measurable, constraints ->
                        val w = constraints.maxWidth
                        val h = (w / CardImageAspect).roundToInt() + HeroExtraHeight.roundToPx()
                        val placeable = measurable.measure(Constraints.fixed(w, h))
                        layout(w, h) { placeable.place(0, 0) }
                    }
                    .background(surface),
                contentAlignment = Alignment.Center,
            ) {
                if (hero != null) {
                    Image(hero, post.header, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Outlined.Image, null, tint = textSecondary, modifier = Modifier.size(36.dp))
                }
            }
        }

        if (showcase.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            ShowcaseRow(showcase, textPrimary)
        }

        if (post.ctaType.isNotBlank()) {
            Spacer(Modifier.height(16.dp))
            val dest = CtaDest.from(post.ctaType)
            Button(
                onClick = onOpen,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = textPrimary, contentColor = MaterialTheme.colorScheme.background),
                modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(44.dp),
            ) {
                Text(
                    text = post.ctaLabel.ifBlank { stringResource(dest.suggestions.first()) },
                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = PartnerColors.divider, thickness = 1.dp, modifier = Modifier.padding(horizontal = 20.dp))
        EngagementBar(post.likes, textSecondary)
        Spacer(Modifier.height(4.dp))
    }
}

/** Partner logo tile, name, and "location · time ago". The personal card's Save sits at the far right; here it is Edit. */
@Composable
private fun CardHeader(
    post: ShowcaseCard, partnerName: String, logoPath: String?, showEdit: Boolean, onEdit: () -> Unit,
    surface: Color, textPrimary: Color, textSecondary: Color,
) {
    val logo = rememberBrandBitmap(logoPath, BrandKind.Logo)
    val subtitle = listOfNotNull(
        post.location.takeIf { it.isNotBlank() },
        if (post.createdAt > 0) timeAgo(post.createdAt) else null,
    ).joinToString("  ·  ")
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(surface), contentAlignment = Alignment.Center) {
            if (logo != null) {
                val image = remember(logo) { logo.asImageBitmap() }
                Image(image, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(6.dp))
            } else {
                Icon(Icons.Outlined.Storefront, null, tint = textPrimary, modifier = Modifier.size(26.dp))
            }
        }
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Text(
                partnerName.ifBlank { post.header }, style = MaterialTheme.typography.titleMedium, color = textPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (showEdit) {
            Text(
                stringResource(R.string.partner_post_edit), style = MaterialTheme.typography.labelLarge, color = textSecondary,
                modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onEdit).padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

/** Replaces the personal card's "Featured products" row with the post's own showcase photos (64dp tiles). */
@Composable
private fun ShowcaseRow(paths: List<String>, textPrimary: Color) {
    Text(
        text = stringResource(R.string.partner_showcase_card_showcase),
        style = MaterialTheme.typography.titleLarge, color = textPrimary,
        modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth(),
    )
    Spacer(Modifier.height(12.dp))
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(paths, key = { it }) { path ->
            val bitmap = rememberFileBitmap(path, maxSide = 320)
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center,
            ) {
                if (bitmap != null) Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

/** Like, Comment, Share left to right with counts beside the icons (same glyphs as the personal feed). */
@Composable
private fun EngagementBar(likes: Int, tint: Color) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        EngagementIcon(R.drawable.partner_ic_post_heart_thin, R.string.partner_post_like, tint)
        Text(likes.toString(), style = MaterialTheme.typography.bodyMedium, color = tint)
        Spacer(Modifier.width(8.dp))
        EngagementIcon(R.drawable.partner_ic_post_comment_thin, R.string.partner_post_comments, tint)
        Text("0", style = MaterialTheme.typography.bodyMedium, color = tint)
        Spacer(Modifier.width(8.dp))
        EngagementIcon(R.drawable.partner_ic_post_share, R.string.partner_post_share, tint)
    }
}

@Composable
private fun EngagementIcon(icon: Int, description: Int, tint: Color) {
    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), stringResource(description), tint = tint, modifier = Modifier.size(24.dp))
    }
}
