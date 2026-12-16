package soc.athara.app.modules.personal.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import soc.athara.app.modules.personal.R
import soc.athara.app.shared.designsystem.theme.NavInactive
import soc.athara.app.shared.designsystem.theme.SoftGray
import soc.athara.app.shared.designsystem.theme.Teal


private val FabSize = 64.dp






private val FabRise = 28.dp





private val EdgeDrop = 12.dp


private val FabGap = 12.dp


private val DipDepth = FabSize - FabRise + FabGap





private val DipHalfWidth = 66.dp

@Composable
internal fun BottomNavBar(
    modifier: Modifier = Modifier,
    onTransportClick: () -> Unit = {},
    onCreateClick: () -> Unit = {},
    onPlacesClick: () -> Unit = {},
    
    showTransport: Boolean = true,
    showPlaces: Boolean = true,
    
    centerIcon: Painter = painterResource(R.drawable.personal_ic_pay),
    centerLabel: String = stringResource(R.string.personal_pay),
    
    createVisibility: () -> Float = { 1f },

) {
    
    
    Box(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = FabRise - EdgeDrop)
                .dippedBarSurface(),
        ) {
            
            Spacer(Modifier.height(1.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .height(64.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HomeTab(selected = true, modifier = Modifier.weight(1f))
                if (showTransport) TransportTab(selected = false, modifier = Modifier.weight(1f), onClick = onTransportClick)
                
                Spacer(Modifier.width(FabSize + 8.dp))
                MessageTab(selected = false, modifier = Modifier.weight(1f))
                if (showPlaces) PlacesTab(selected = false, modifier = Modifier.weight(1f), onClick = onPlacesClick)
            }
        }
        CreateTab(
            onClick = onCreateClick,
            visibility = createVisibility,
            icon = centerIcon,
            contentDescription = centerLabel,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(FabSize),
        )
    }
}








private fun Path.dipLeft(left: Float, cx: Float, halfWidth: Float, depth: Float) {
    val k = 0.55f * halfWidth
    cubicTo(left + k, 0f, cx - k, depth, cx, depth)
}

private fun Path.dipRight(right: Float, cx: Float, halfWidth: Float, depth: Float) {
    val k = 0.55f * halfWidth
    cubicTo(cx + k, depth, right - k, 0f, right, 0f)
}







private val CornerRadius = 24.dp


/** Solid, fully opaque bar fill (#F5F5F5). */
private val BarColor = SoftGray

private fun Density.barFacePath(size: Size): Path {
    val edgeDrop = EdgeDrop.toPx()
    val width = size.width
    val height = size.height - edgeDrop
    val cx = width / 2f
    val halfWidth = DipHalfWidth.toPx()
    val depth = DipDepth.toPx()
    val r = CornerRadius.toPx()
    val left = cx - halfWidth
    val right = cx + halfWidth
    return Path().apply {
        moveTo(0f, r)
        arcTo(Rect(0f, 0f, 2f * r, 2f * r), 180f, 90f, false)
        lineTo(left, 0f)
        dipLeft(left, cx, halfWidth, depth)
        dipRight(right, cx, halfWidth, depth)
        lineTo(width - r, 0f)
        arcTo(Rect(width - 2f * r, 0f, width, 2f * r), 270f, 90f, false)
        lineTo(width, height)
        lineTo(0f, height)
        close()
        translate(Offset(0f, edgeDrop))
    }
}

private fun Density.barCurvePath(size: Size): Path {
    val edgeDrop = EdgeDrop.toPx()
    val cx = size.width / 2f
    val halfWidth = DipHalfWidth.toPx()
    val depth = DipDepth.toPx()
    val left = cx - halfWidth
    val right = cx + halfWidth
    return Path().apply {
        moveTo(left, 0f)
        dipLeft(left, cx, halfWidth, depth)
        dipRight(right, cx, halfWidth, depth)
        translate(Offset(0f, edgeDrop))
    }
}

private val BarShape: Shape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(density.barFacePath(size))
}





private fun Modifier.dippedBarSurface(): Modifier = this
    .drawWithCache {
        val facePath = barFacePath(size).asAndroidPath()
        val curvePath = barCurvePath(size).asAndroidPath()

        val ambient = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(40, 0, 0, 0)
            maskFilter = android.graphics.BlurMaskFilter(10.dp.toPx(), android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        val contact = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 2.dp.toPx()
            strokeCap = android.graphics.Paint.Cap.ROUND
            strokeJoin = android.graphics.Paint.Join.ROUND
            color = android.graphics.Color.argb(26, 0, 0, 0)
            maskFilter = android.graphics.BlurMaskFilter(3.dp.toPx(), android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        val lift = 1.dp.toPx()

        onDrawBehind {
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.save()
                
                native.clipOutPath(facePath)
                native.translate(0f, -lift)
                native.drawPath(facePath, ambient)
                native.drawPath(curvePath, contact)
                native.restore()
            }
        }
    }
    .clip(BarShape)
    .background(BarColor)


@Composable
internal fun BottomNavTab(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
    icon: @Composable (tint: Color) -> Unit,
) {
    val tint = if (selected) Teal else NavInactive
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick),
    ) {
        icon(tint)
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}