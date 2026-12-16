package soc.athara.app.modules.personal.features.socialfeed.ui

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import soc.athara.app.modules.personal.features.socialfeed.model.FeedMedia
import soc.athara.app.modules.personal.features.socialfeed.model.FeedPost

private const val TAG = "FeedImage"

internal const val FeedImageAspect = 4f / 5f

/** Fully rounded square corners for the hero image (and its placeholders). */
internal val FeedImageShape = RoundedCornerShape(20.dp)

/**
 * The post's single cover image: its first media item (a video contributes its poster). Null when there is nothing to
 * show, in which case the card leaves the hero out entirely.
 */
internal val FeedPost.heroImageUrl: String?
    get() = when (val first = media.firstOrNull()) {
        is FeedMedia.Image -> first.url
        is FeedMedia.Video -> first.posterUrl
        null -> null
    }?.takeIf { it.isNotBlank() }

/**
 * Post Hero Image: one cover image in a rounded frame, with an image-icon placeholder until it loads (or if it fails).
 * Matches the partner app's Post Hero Image, which also shows the cover only. Draws nothing when [heroImageUrl] is null.
 */
@Composable
internal fun PostHeroImage(
    post: FeedPost,
    modifier: Modifier = Modifier,
    aspectRatio: Float = FeedImageAspect,
) {
    val url = post.heroImageUrl ?: return
    val isVideo = post.media.firstOrNull() is FeedMedia.Video
    val context = LocalContext.current
    val request = remember(url) { ImageRequest.Builder(context).data(url).crossfade(300).build() }
    var state by remember(url) { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .clip(FeedImageShape)
            .background(post.imageColor),
        contentAlignment = Alignment.Center,
    ) {
        if (state !is AsyncImagePainter.State.Success) {
            Icon(
                imageVector = Icons.Outlined.Image,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.size(40.dp),
            )
        }
        AsyncImage(
            model = request,
            imageLoader = rememberFeedImageLoader(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onState = { new ->
                state = new
                if (new is AsyncImagePainter.State.Error) Log.w(TAG, "Failed to load $url", new.result.throwable)
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (isVideo && state is AsyncImagePainter.State.Success) PlayBadge()
    }
}

@Composable
private fun PlayBadge() {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(34.dp),
        )
    }
}
