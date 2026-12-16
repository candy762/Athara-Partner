package soc.athara.app.modules.partner.home.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.first
import soc.athara.app.modules.partner.R
import soc.athara.app.modules.partner.data.RatingSummary
import soc.athara.app.modules.partner.data.ReviewEntry
import soc.athara.app.modules.partner.data.ReviewsState
import soc.athara.app.shared.designsystem.stableNavigationBarsPadding
import soc.athara.app.shared.designsystem.stableStatusBarsPadding


private val RatingTrack = Color(0xFFE0E0E0)


private val RatingYellow = Color(0xFFE2A904)


private const val RatingMutedAlpha = 0.55f





@Composable
internal fun RatingsSection(state: ReviewsState, ink: Color, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.partner_showcase_card_ratings_title), color = ink, fontSize = 20.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
            )
            
            IconButton(onClick = onOpen, modifier = Modifier.offset(x = 12.dp)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, stringResource(R.string.partner_showcase_card_ratings_open), tint = ink)
            }
        }
        Spacer(Modifier.height(12.dp))
        RatingSummaryBlock(state.summary, ink)
        if (state.summary.count == 0) {
            Text(
                stringResource(R.string.partner_showcase_card_reviews_empty), color = ink.copy(alpha = RatingMutedAlpha),
                fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}


@Composable
private fun RatingSummaryBlock(summary: RatingSummary, ink: Color) {
    val muted = ink.copy(alpha = RatingMutedAlpha)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(128.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                summary.average?.let { String.format(Locale.US, "%.1f", it) } ?: "–", color = RatingYellow,
                fontSize = 48.sp, lineHeight = 52.sp, fontWeight = FontWeight.Medium,
            )
            RatingStars(summary.average ?: 0.0, size = 20.dp, ink = ink, modifier = Modifier.padding(top = 4.dp))
            Text(
                String.format(Locale.getDefault(), "%,d", summary.count), color = muted, fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (star in 5 downTo 1) {
                val n = summary.distribution.getOrElse(star - 1) { 0 }
                
                val fraction = if (summary.count == 0 || n == 0) 0f else (n.toFloat() / summary.count).coerceAtLeast(0.04f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$star", color = ink, fontSize = 12.sp, modifier = Modifier.width(14.dp))
                    Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(RatingTrack)) {
                        if (fraction > 0f) {
                            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(CircleShape).background(RatingYellow))
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun RatingStars(value: Double, size: Dp, ink: Color, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(5) { i ->
            val fraction = (value - i).coerceIn(0.0, 1.0).toFloat()
            Box(Modifier.size(size)) {
                Icon(Icons.Filled.Star, null, tint = RatingTrack, modifier = Modifier.fillMaxSize())
                if (fraction > 0f) {
                    Icon(
                        Icons.Filled.Star, null, tint = RatingYellow,
                        modifier = Modifier.fillMaxSize().drawWithContent {
                            clipRect(right = this.size.width * fraction) { this@drawWithContent.drawContent() }
                        },
                    )
                }
            }
        }
    }
}





@Composable
internal fun ReviewsListScreen(
    state: ReviewsState,
    ink: Color,
    panelColor: Color,
    onLoadMore: suspend (offset: Int) -> List<ReviewEntry>?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val shown = remember { mutableStateListOf<ReviewEntry>().apply { addAll(state.items) } }
    
    var hasMore by remember { mutableStateOf(!state.isSample && state.items.size < state.summary.count) }
    val listState = rememberLazyListState()
    
    LaunchedEffect(shown.size, hasMore) {
        if (!hasMore) return@LaunchedEffect
        snapshotFlow {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 3
        }.first { it }
        val more = onLoadMore(shown.size)
        val fresh = more.orEmpty().filter { m -> shown.none { it.id == m.id } }
        if (fresh.isEmpty()) {
            hasMore = false
        } else {
            shown.addAll(fresh)
        }
    }
    val muted = ink.copy(alpha = RatingMutedAlpha)

    Box(modifier.fillMaxSize().background(panelColor)) {
        Column(Modifier.fillMaxSize().stableStatusBarsPadding()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.partner_back), tint = ink)
                }
                Text(
                    stringResource(R.string.partner_showcase_card_ratings_title), color = ink, fontSize = 20.sp,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                )
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().stableNavigationBarsPadding(),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
            ) {
                item(key = "summary") {
                    Column(Modifier.padding(bottom = 8.dp)) {
                        RatingSummaryBlock(state.summary, ink)
                        if (state.summary.count == 0) {
                            Text(
                                stringResource(R.string.partner_showcase_card_reviews_empty), color = muted, fontSize = 14.sp,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                    }
                }
                items(shown, key = { it.id }) { review ->
                    val date = remember(review.atSeconds) {
                        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(review.atSeconds * 1000))
                    }
                    val starsDescription = stringResource(R.string.partner_showcase_card_review_stars, review.rating)
                    Column(Modifier.fillMaxWidth()) {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(alpha = 0.08f)))
                        Column(Modifier.padding(vertical = 14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    review.reviewer ?: stringResource(R.string.partner_showcase_card_reviewer_anonymous),
                                    color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                )
                                Text(date, color = muted, fontSize = 13.sp)
                            }
                            RatingStars(
                                review.rating.toDouble(), size = 14.dp, ink = ink,
                                modifier = Modifier.padding(top = 6.dp).semantics(mergeDescendants = true) {
                                    contentDescription = starsDescription
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
