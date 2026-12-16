package soc.athara.app.modules.partner.home.components

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlin.math.hypot
import kotlin.math.min


internal enum class GlassTone {
    
    Milky,

    
    MilkyBlack,
}

private class GlassSpec(
    val base: Color,
    val veil: Color,
    
    val desaturate: Float,
    val blur: Dp,
    
    val noise: Float,
    val topGlow: Float,
    val edgeGlow: Float,
    
    val cool: Color,
    val fallback: Color,
)

private val MilkySpec = GlassSpec(
    base = Color.White, veil = Color.White.copy(alpha = 0.20f), desaturate = 0.30f, blur = 36.dp,
    noise = 0.02f, topGlow = 0.30f, edgeGlow = 0.12f, cool = Color(0xFFBFD3E6).copy(alpha = 0.14f),
    fallback = Color.White.copy(alpha = 0.80f),
)
private val CoolGraySpec = GlassSpec(
    base = Color(0xFF182024), veil = Color(0xFFC9D6E0).copy(alpha = 0.16f), desaturate = 0.35f, blur = 36.dp,
    noise = 0.025f, topGlow = 0.10f, edgeGlow = 0.05f, cool = Color(0xFF8FB0CC).copy(alpha = 0.10f),
    fallback = Color(0xFF2C373E).copy(alpha = 0.88f),
)
private val MilkyBlackSpec = GlassSpec(
    base = Color.Black, veil = Color.Black.copy(alpha = 0.55f), desaturate = 0.30f, blur = 32.dp,
    noise = 0.02f, topGlow = 0.10f, edgeGlow = 0.04f, cool = Color.Transparent,
    fallback = Color.Black.copy(alpha = 0.88f),
)


internal val glassContent: Color
    @Composable get() = if (PartnerColors.isDark) Color(0xFFEEF3F6) else Color(0xFF1F2A2D)







@Composable
internal fun Modifier.frostedGlass(hazeState: HazeState?, shape: Shape, tone: GlassTone = GlassTone.Milky): Modifier {
    val spec = when (tone) {
        GlassTone.Milky -> if (PartnerColors.isDark) CoolGraySpec else MilkySpec
        GlassTone.MilkyBlack -> MilkyBlackSpec
    }
    return this
        .clip(shape)
        .then(
            if (hazeState != null) {
                Modifier.hazeEffect(state = hazeState) {
                    backgroundColor = spec.base
                    blurRadius = spec.blur
                    tints = buildList {
                        
                        add(HazeTint(Color(0xFF8A9298).copy(alpha = spec.desaturate), BlendMode.Saturation))
                        add(HazeTint(spec.veil))
                    }
                    fallbackTint = HazeTint(spec.fallback)
                    noiseFactor = spec.noise
                }
            } else {
                Modifier.background(spec.fallback)
            },
        )
        .drawBehind { drawGlassLight(Rect(0f, 0f, size.width, size.height), spec.topGlow, spec.edgeGlow, spec.cool) }
}





@Composable
internal fun Modifier.neoShadow(cornerRadius: Dp? = null): Modifier {
    val dark = PartnerColors.isDark
    val lit = if (dark) Color(0xFFA9BAC7).copy(alpha = 0.10f) else Color.White.copy(alpha = 0.90f)
    val shade = if (dark) Color.Black.copy(alpha = 0.55f) else Color(0xFF5E7083).copy(alpha = 0.30f)
    return drawBehind {
        val r = cornerRadius?.toPx() ?: (min(size.width, size.height) / 2f)
        val outline = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r))) }
        clipPath(outline, ClipOp.Difference) {
            drawSoftShadow(lit, blur = 14.dp.toPx(), dx = (-5).dp.toPx(), dy = (-5).dp.toPx(), radius = r)
            drawSoftShadow(shade, blur = 18.dp.toPx(), dx = 6.dp.toPx(), dy = 8.dp.toPx(), radius = r)
        }
    }
}

private fun DrawScope.drawSoftShadow(color: Color, blur: Float, dx: Float, dy: Float, radius: Float) {
    drawIntoCanvas { canvas ->
        val paint = Paint()
        paint.asFrameworkPaint().apply {
            this.color = color.copy(alpha = 0f).toArgb()
            setShadowLayer(blur, dx, dy, color.toArgb())
        }
        canvas.drawRoundRect(0f, 0f, size.width, size.height, radius, radius, paint)
    }
}





internal fun DrawScope.drawGlassLight(rect: Rect, topGlow: Float, edgeGlow: Float, cool: Color = Color.Transparent) {
    val corner = CornerRadius(min(rect.width, rect.height) / 2f)
    val clear = Color.White.copy(alpha = 0f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = topGlow), 0.40f to clear, startY = rect.top, endY = rect.bottom,
        ),
        topLeft = rect.topLeft, size = rect.size, cornerRadius = corner,
    )
    drawRoundRect(
        brush = Brush.radialGradient(
            0.60f to clear, 1f to Color.White.copy(alpha = edgeGlow),
            center = rect.center, radius = hypot(rect.width, rect.height) / 2f,
        ),
        topLeft = rect.topLeft, size = rect.size, cornerRadius = corner,
    )
    if (cool.alpha > 0f) {
        drawRoundRect(
            brush = Brush.linearGradient(
                0.35f to cool.copy(alpha = 0f), 1f to cool, start = rect.topLeft, end = rect.bottomRight,
            ),
            topLeft = rect.topLeft, size = rect.size, cornerRadius = corner,
        )
    }
}


internal fun DrawScope.drawBlackGlassPill(rect: Rect) {
    val radius = CornerRadius(min(rect.width, rect.height) / 2f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            listOf(Color(0xFF1C1C1C).copy(alpha = 0.82f), Color.Black.copy(alpha = 0.68f)),
            startY = rect.top, endY = rect.bottom,
        ),
        topLeft = rect.topLeft, size = rect.size, cornerRadius = radius,
    )
    drawGlassLight(rect, topGlow = 0.10f, edgeGlow = 0.04f)
}
