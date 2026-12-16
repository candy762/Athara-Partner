package soc.athara.app.modules.partner.home.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import soc.athara.app.modules.partner.R
import soc.athara.app.shared.designsystem.stableStatusBarsPadding

private val StripThumbSize = 56.dp
private val StripPadding = 8.dp


internal val ShowcaseFrameHeight = StripThumbSize + StripPadding * 2





@Composable
internal fun ShowcaseFrame(paths: List<String>, maxWidth: androidx.compose.ui.unit.Dp, onOpen: (Int) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    val soft = Color.Black.copy(alpha = 0.22f)
    Box(
        modifier.widthIn(max = maxWidth)
            .shadow(12.dp, shape, clip = false, ambientColor = soft, spotColor = soft)
            .clip(shape).background(Color.White),
    ) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(StripPadding),
            horizontalArrangement = Arrangement.spacedBy(StripPadding),
        ) {
            paths.forEachIndexed { i, path -> StripThumb(path, onClick = { onOpen(i) }) }
        }
    }
}

@Composable
private fun StripThumb(path: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val soft = Color.Black.copy(alpha = 0.3f)
    val bitmap = rememberFileBitmap(path, maxSide = 200)
    Box(
        Modifier.size(StripThumbSize)
            .shadow(4.dp, shape, clip = false, ambientColor = soft, spotColor = soft)
            .clip(shape).background(Color(0xFFEDEDED))
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        if (bitmap != null) Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}


@Composable
internal fun ShowcaseViewer(paths: List<String>, startIndex: Int, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    var index by remember { mutableIntStateOf(startIndex.coerceIn(0, paths.lastIndex)) }
    val bitmap = rememberFileBitmap(paths[index], maxSide = 1600)
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
            .pointerInput(paths.size) {
                var drag = 0f
                detectHorizontalDragGestures(
                    onDragStart = { drag = 0f },
                    onDragEnd = {
                        if (drag < -SwipeThreshold && index < paths.lastIndex) index++
                        else if (drag > SwipeThreshold && index > 0) index--
                    },
                    onHorizontalDrag = { _, amount -> drag += amount },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) Image(bitmap, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        IconButton(
            onClick = onClose,
            modifier = Modifier.align(Alignment.TopStart).stableStatusBarsPadding().padding(start = 12.dp, top = 12.dp)
                .clip(CircleShape).background(Color.White.copy(alpha = 0.18f)),
        ) {
            Icon(Icons.Outlined.Close, stringResource(R.string.partner_showcase_card_close), tint = Color.White)
        }
        if (paths.size > 1) {
            Text(
                "${index + 1} / ${paths.size}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.TopCenter).stableStatusBarsPadding().padding(top = 24.dp),
            )
        }
    }
}


private const val SwipeThreshold = 80f
