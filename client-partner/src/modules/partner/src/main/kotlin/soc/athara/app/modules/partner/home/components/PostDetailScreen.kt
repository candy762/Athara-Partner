package soc.athara.app.modules.partner.home.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import soc.athara.app.shared.designsystem.stableNavigationBarsPadding
import soc.athara.app.shared.designsystem.stableStatusBarsPadding
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import soc.athara.app.modules.partner.R
import soc.athara.app.modules.partner.data.ReviewsRepository
import soc.athara.app.modules.partner.data.ReviewsState
import android.content.pm.ApplicationInfo
import android.graphics.BitmapFactory
import java.io.File

private val PanelOverlap = 32.dp


private val DetailCorner = 28.dp


private val DetailH1 = 30.sp





private const val DetailH1Embolden = 0f


@OptIn(ExperimentalTextApi::class)
internal val DetailH1Font = FontFamily(
    Font(
        R.font.inter_variable, FontWeight.Black,
        variationSettings = FontVariation.Settings(FontWeight.Black, FontStyle.Normal),
    ),
)


internal fun detailH1Style(ink: Color) = TextStyle(
    color = ink, fontSize = DetailH1, lineHeight = 36.sp, fontFamily = DetailH1Font, fontWeight = FontWeight.Black,
    shadow = if (DetailH1Embolden > 0f) Shadow(ink, Offset(DetailH1Embolden, 0f), blurRadius = 0f) else null,
)


private const val DetailMutedAlpha = 0.55f


private const val DetailHintAlpha = 0.35f


private const val TopStripAlpha = 0.9f


private const val CoverPhotoFraction = 0.4f










@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PostDetailScreen(showcaseCard: ShowcaseCard, onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    val bitmap = remember(showcaseCard.imagePath) {
        showcaseCard.imagePath?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
    }
    val panelColor = Color(0xFFF7F7F7)
    val ink = Color(0xFF1B1B1B)
    val corner = RoundedCornerShape(topStart = DetailCorner, topEnd = DetailCorner)
    val shadowColor = Color.Black.copy(alpha = 0.35f)
    
    val glowColor = Color.White.copy(alpha = 0.5f)
    val coverHeight = (LocalConfiguration.current.screenHeightDp * CoverPhotoFraction).dp
    
    val stripAlpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) { stripAlpha.animateTo(TopStripAlpha, tween(durationMillis = 350)) }
    
    val context = LocalContext.current
    var reviews by remember { mutableStateOf(ReviewsState.Empty) }
    var showReviews by remember { mutableStateOf(false) }
    
    val showcase = remember(showcaseCard.showcasePaths) { showcaseCard.showcasePaths.filter { File(it).exists() } }
    val frameHalf = if (showcase.isEmpty()) 0.dp else ShowcaseFrameHeight / 2
    var viewerIndex by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        reviews = ReviewsRepository.loadFirst(preferSample = debuggable)
    }
    Box(modifier.fillMaxSize().background(panelColor)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth()) {
                
                Box(
                    Modifier.fillMaxWidth()
                        .background(Color.Black.copy(alpha = stripAlpha.value))
                        .stableStatusBarsPadding().height(12.dp + DetailCorner),
                )
                Column(Modifier.fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth().stableStatusBarsPadding().height(12.dp))
                    
                    Box(
                        Modifier.fillMaxWidth().height(coverHeight)
                            .shadow(10.dp, corner, clip = false, ambientColor = glowColor, spotColor = glowColor)
                            .clip(corner),
                    ) {
                        if (bitmap != null) {
                            
                            
                            Image(
                                bitmap, contentDescription = showcaseCard.header, contentScale = ContentScale.Crop,
                                alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Box(Modifier.fillMaxSize().background(Color(0xFF3A3F42)))
                        }
                    }
                }
            }
            
            Box(
                Modifier
                    .fillMaxWidth()
                    
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        val overlap = (PanelOverlap + frameHalf).roundToPx()
                        layout(placeable.width, placeable.height - overlap) { placeable.place(0, -overlap) }
                    },
            ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = frameHalf)
                    .shadow(16.dp, corner, clip = false, ambientColor = shadowColor, spotColor = shadowColor)
                    .clip(corner)
                    .background(panelColor)
                    .stableNavigationBarsPadding()
                    .padding(
                        start = 24.dp, end = 24.dp,
                        
                        top = if (showcase.isEmpty()) 24.dp else frameHalf + 16.dp,
                        bottom = 24.dp + PanelOverlap,
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                
                Row(verticalAlignment = Alignment.Top) {
                    if (showcaseCard.header.isNotBlank()) {
                        Text(
                            showcaseCard.header, style = detailH1Style(ink),
                            modifier = Modifier.weight(1f).padding(end = 12.dp),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.Favorite, stringResource(R.string.partner_showcase_card_likes), tint = ink, modifier = Modifier.size(28.dp))
                        Text(
                            pluralStringResource(R.plurals.partner_showcase_card_likes_count, showcaseCard.likes, showcaseCard.likes),
                            color = ink, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        )
                    }
                }
                ExpandableDescription(
                    text = showcaseCard.tagline.ifBlank { stringResource(R.string.partner_showcase_card_no_description) },
                    color = ink.copy(alpha = DetailMutedAlpha),
                )
                // Read-only preview: the CTA is edited in the Create/Edit post form.
                if (showcaseCard.ctaType.isNotBlank()) {
                    val dest = CtaDest.from(showcaseCard.ctaType)
                    CtaButton(
                        label = showcaseCard.ctaLabel.ifBlank { stringResource(dest.suggestions.first()) },
                        iconKey = showcaseCard.ctaIcon.ifBlank { dest.defaultIcon },
                        modifier = Modifier.padding(top = 8.dp),
                        onClick = { openCta(context, showcaseCard.ctaType, showcaseCard.ctaValue, showcaseCard.location, showcaseCard.ctaExternal) },
                    )
                }
                
                RatingsSection(reviews, ink, onOpen = { showReviews = true }, modifier = Modifier.padding(top = 24.dp))
            }
            if (showcase.isNotEmpty()) {
                
                val maxFrameWidth = (LocalConfiguration.current.screenWidthDp - 2 * (DetailCorner.value + 12f)).dp
                ShowcaseFrame(showcase, maxFrameWidth, onOpen = { viewerIndex = it }, modifier = Modifier.align(Alignment.TopCenter))
            }
            }
        }
        
        IconButton(
            onClick = onBack,
            modifier = Modifier.stableStatusBarsPadding().padding(start = 12.dp, top = 18.dp)
                .clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)),
        ) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.partner_back), tint = Color.White)
        }
        viewerIndex?.let { ShowcaseViewer(showcase, it, onClose = { viewerIndex = null }) }
        if (showReviews) {
            ReviewsListScreen(
                state = reviews, ink = ink, panelColor = panelColor,
                onLoadMore = { offset -> ReviewsRepository.loadMore(offset) },
                onBack = { showReviews = false },
            )
        }
    }
}


@Composable
private fun ExpandableDescription(text: String, color: Color, maxLines: Int = 3) {
    var expanded by remember(text) { mutableStateOf(false) }
    
    var cut by remember(text) { mutableStateOf<String?>(null) }
    val style = TextStyle(color = color, fontSize = 16.sp, lineHeight = 22.sp)
    if (expanded || cut == null) {
        Text(
            text, style = style, maxLines = if (expanded) Int.MAX_VALUE else maxLines,
            onTextLayout = { r ->
                if (!expanded && r.hasVisualOverflow) {
                    val end = r.getLineEnd(maxLines - 1, visibleEnd = true)
                    cut = text.substring(0, (end - 12).coerceAtLeast(0)).trimEnd()
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        Text(
            buildAnnotatedString {
                append(cut)
                append("...")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("see more") }
            },
            style = style, maxLines = maxLines,
            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = true },
        )
    }
}

