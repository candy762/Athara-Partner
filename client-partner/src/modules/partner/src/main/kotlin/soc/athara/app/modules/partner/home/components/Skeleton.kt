package soc.athara.app.modules.partner.home.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import soc.athara.app.modules.partner.R
import soc.athara.app.modules.partner.data.LoadError







@Composable
internal fun Modifier.shimmer(): Modifier {
    val dark = PartnerColors.isDark
    val progress = rememberInfiniteTransition(label = "shimmer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerProgress",
    )
    val highlight = Color.White.copy(alpha = if (dark) 0.10f else 0.60f)
    return drawWithContent {
        drawContent()
        val band = size.width * 0.5f
        val x = -band + (size.width + band) * progress.value
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(Color.Transparent, highlight, Color.Transparent),
                start = Offset(x, 0f),
                end = Offset(x + band, size.height * 0.25f),
            ),
        )
    }
}

@Composable
private fun boneColor(): Color = PartnerColors.taupe.copy(alpha = if (PartnerColors.isDark) 0.22f else 0.20f)


@Composable
internal fun SkeletonBar(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    Box(modifier.clip(shape).background(boneColor()))
}

@Composable
internal fun SkeletonProfileHeader(modifier: Modifier = Modifier) {
    
    Row(
        modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val lift = 10.dp.roundToPx()
                layout(placeable.width, placeable.height - lift) { placeable.place(0, -lift) }
            }
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .shimmer()
            .clearAndSetSemantics {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkeletonBar(Modifier.size(48.dp), RoundedCornerShape(12.dp))
        Column(Modifier.padding(start = 20.dp)) {
            SkeletonBar(Modifier.width(150.dp).height(24.dp))
            SkeletonBar(Modifier.padding(top = 4.dp).width(100.dp).height(16.dp))
        }
    }
}

@Composable
internal fun SkeletonQuickActions(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().shimmer().clearAndSetSemantics {}) {
        Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(18.dp)).background(PartnerColors.performanceSurface))
        Row(Modifier.fillMaxWidth().padding(top = 16.dp)) {
            repeat(4) {
                Column(Modifier.weight(1f).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    SkeletonBar(Modifier.size(30.dp), CircleShape)
                    SkeletonBar(Modifier.padding(top = 8.dp).width(44.dp).height(10.dp))
                }
            }
        }
    }
}

@Composable
internal fun SkeletonRecentPosts(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().shimmer().clearAndSetSemantics {}) {
        SkeletonBar(Modifier.padding(vertical = 14.dp).width(130.dp).height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SkeletonBar(Modifier.size(40.dp), CircleShape)
            Column(Modifier.padding(start = 12.dp)) {
                SkeletonBar(Modifier.width(120.dp).height(16.dp))
                SkeletonBar(Modifier.padding(top = 6.dp).width(60.dp).height(13.dp))
            }
        }
        SkeletonBar(Modifier.padding(top = 12.dp).fillMaxWidth(0.8f).height(14.dp))
        SkeletonBar(Modifier.padding(top = 10.dp).fillMaxWidth().aspectRatio(16f / 10f), RoundedCornerShape(16.dp))
    }
}

@Composable
internal fun SkeletonRecentActivity(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().shimmer().clearAndSetSemantics {}) {
        SkeletonBar(Modifier.padding(vertical = 14.dp).width(140.dp).height(20.dp))
        repeat(3) {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
                SkeletonBar(Modifier.size(50.dp), CircleShape)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    SkeletonBar(Modifier.fillMaxWidth(0.6f).height(16.dp))
                    SkeletonBar(Modifier.padding(top = 8.dp).fillMaxWidth(0.85f).height(14.dp))
                }
                SkeletonBar(Modifier.width(32.dp).height(13.dp))
            }
        }
    }
}


@Composable
internal fun LoadNotice(error: LoadError, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val message = stringResource(
        when (error) {
            LoadError.Network -> R.string.partner_notice_network
            LoadError.SignIn -> R.string.partner_notice_signin
            LoadError.NotAllowed -> R.string.partner_notice_not_allowed
            LoadError.Other -> R.string.partner_notice_other
        }
    )
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(PartnerColors.surfaceMuted).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (error == LoadError.Network) {
            Icon(Icons.Outlined.WifiOff, contentDescription = null, tint = PartnerColors.textSecondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            message, color = PartnerColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 10.dp),
        )
        if (error != LoadError.NotAllowed) {
            TextButton(onClick = onRetry) {
                Text(stringResource(R.string.partner_retry), color = PartnerColors.accent, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
