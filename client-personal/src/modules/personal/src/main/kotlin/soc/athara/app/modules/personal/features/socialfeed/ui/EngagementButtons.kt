package soc.athara.app.modules.personal.features.socialfeed.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import soc.athara.app.modules.personal.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val TapTarget = 40.dp
private val GlyphSize = 24.dp


@Composable
private fun <T> OnChange(key: T, block: suspend CoroutineScope.(T) -> Unit) {
    var previous by remember { mutableStateOf(key) }
    LaunchedEffect(key) {
        if (key != previous) {
            previous = key
            block(key)
        }
    }
}


@Composable
private fun pressScale(pressed: Boolean, pressedScale: Float = 0.8f): Float {
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium),
        label = "press-scale",
    )
    return scale
}

private fun Modifier.tapTarget(interaction: MutableInteractionSource, onClick: () -> Unit): Modifier =
    size(TapTarget).clickable(
        interactionSource = interaction,
        indication = null, 
        role = Role.Button,
        onClick = onClick,
    )


@Composable
internal fun AnimatedCount(text: String, color: Color, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            val dir = if ((targetState.toIntOrNull() ?: 0) >= (initialState.toIntOrNull() ?: 0)) 1 else -1
            (slideInVertically { it * dir } + fadeIn()) togetherWith
                (slideOutVertically { -it * dir } + fadeOut())
        },
        modifier = modifier,
        label = "count",
    ) { value ->
        if (value.isNotBlank()) Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
    }
}


@Composable
internal fun LikeButton(
    liked: Boolean,
    colors: FeedColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press = pressScale(pressed)
    val pop = remember { Animatable(1f) }
    val burst = remember { Animatable(0f) }

    OnChange(liked) { nowLiked ->
        if (nowLiked) {
            launch {
                burst.snapTo(0f)
                burst.animateTo(1f, tween(450, easing = LinearOutSlowInEasing))
            }
            pop.snapTo(0.5f)
            pop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = Spring.StiffnessMedium))
        } else {
            pop.animateTo(0.8f, tween(90))
            pop.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium))
        }
    }

    val tint by animateColorAsState(
        targetValue = if (liked) colors.heart else colors.textSecondary,
        animationSpec = tween(200),
        label = "like-tint",
    )

    Box(
        modifier = modifier
            .tapTarget(interaction, onClick)
            .drawBehind {
                val p = burst.value
                if (p <= 0f || p >= 1f) return@drawBehind
                val sparks = 7
                val radius = lerp(10.dp.toPx(), 22.dp.toPx(), p)
                for (i in 0 until sparks) {
                    val angle = (2 * PI * i / sparks).toFloat()
                    drawCircle(
                        color = if (i % 2 == 0) colors.heart else colors.heart.copy(alpha = 0.55f),
                        radius = 3.dp.toPx() * (1f - p),
                        center = center + Offset(cos(angle) * radius, sin(angle) * radius),
                        alpha = 1f - p,
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = if (liked) rememberVectorPainter(Icons.Filled.Favorite) else painterResource(R.drawable.socialfeed_ic_heart_thin),
            contentDescription = stringResource(R.string.socialfeed_like),
            tint = tint,
            modifier = Modifier
                .size(GlyphSize)
                .graphicsLayer {
                    val s = press * pop.value
                    scaleX = s
                    scaleY = s
                },
        )
    }
}


@Composable
internal fun SaveButton(
    saved: Boolean,
    colors: FeedColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = TapTarget,
    glyphSize: Dp = GlyphSize,
    /** On a photo: white bookmark with a soft shadow, same color saved or not (only the pop shows the save). */
    onImage: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press = pressScale(pressed)
    val pop = remember { Animatable(1f) }

    OnChange(saved) { nowSaved ->
        if (nowSaved) {
            pop.snapTo(0.5f)
            pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMediumLow))
        } else {
            pop.animateTo(0.8f, tween(90))
            pop.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium))
        }
    }

    val tint by animateColorAsState(
        targetValue = when {
            onImage -> Color.White
            saved -> Color.Black
            else -> colors.textSecondary
        },
        animationSpec = tween(200),
        label = "save-tint",
    )

    Box(
        modifier = modifier.size(size).clickable(
            interactionSource = interaction,
            indication = null,
            role = Role.Button,
            onClick = onClick,
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (onImage) Icon(
            imageVector = Icons.Outlined.Bookmark,
            contentDescription = null,
            tint = Color.Black.copy(alpha = 0.35f),
            modifier = Modifier
                .size(glyphSize)
                .graphicsLayer {
                    val s = press * pop.value
                    scaleX = s
                    scaleY = s
                    translationY = 1.5.dp.toPx() + (1f - pop.value) * -10.dp.toPx()
                },
        )
        Icon(
            imageVector = Icons.Outlined.Bookmark, // always outlined; saved state shows via tint + pop
            contentDescription = stringResource(R.string.socialfeed_save),
            tint = tint,
            modifier = Modifier
                .size(glyphSize)
                .graphicsLayer {
                    val s = press * pop.value
                    scaleX = s
                    scaleY = s
                    
                    translationY = (1f - pop.value) * -10.dp.toPx()
                },
        )
    }
}

private enum class TapEffect { Launch, Wiggle }





@Composable
private fun PressFillIcon(
    outlined: Painter,
    filled: Painter,
    contentDescription: String,
    tint: Color,
    effect: TapEffect,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press = pressScale(pressed)
    var taps by remember { mutableIntStateOf(0) }
    var flash by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }

    LaunchedEffect(taps) {
        if (taps == 0) return@LaunchedEffect
        flash = true
        launch {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(450))
        }
        delay(220)
        flash = false
    }

    Box(
        modifier = modifier.tapTarget(interaction) {
            taps++
            onClick()
        },
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(
            targetState = pressed || flash,
            animationSpec = tween(120),
            label = "fill",
            modifier = Modifier.graphicsLayer {
                scaleX = press
                scaleY = press
                val p = progress.value
                when (effect) {
                    
                    TapEffect.Launch -> {
                        val d = sin(p * PI.toFloat()) * 5.dp.toPx()
                        translationX = d
                        translationY = -d
                    }
                    
                    TapEffect.Wiggle -> rotationZ = sin(p * 2f * PI.toFloat()) * 14f * (1f - p)
                }
            },
        ) { showFilled ->
            Icon(
                painter = if (showFilled) filled else outlined,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(GlyphSize),
            )
        }
    }
}

@Composable
internal fun CommentButton(tint: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    PressFillIcon(
        outlined = painterResource(R.drawable.socialfeed_ic_comment_thin),
        filled = rememberVectorPainter(Icons.Filled.ChatBubble),
        contentDescription = stringResource(R.string.socialfeed_comments),
        tint = tint,
        effect = TapEffect.Wiggle,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
internal fun ShareButton(tint: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    PressFillIcon(
        outlined = painterResource(R.drawable.socialfeed_ic_share),
        filled = painterResource(R.drawable.socialfeed_ic_share_filled),
        contentDescription = stringResource(R.string.socialfeed_share),
        tint = tint,
        effect = TapEffect.Launch,
        onClick = onClick,
        modifier = modifier,
    )
}
