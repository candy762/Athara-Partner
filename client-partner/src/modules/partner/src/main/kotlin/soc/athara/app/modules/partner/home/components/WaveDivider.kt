package soc.athara.app.modules.partner.home.components

import android.graphics.BlurMaskFilter
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp


internal val WaveHeight = 72.dp

private val Backdrop = Color(0xFFECE7E2)
private val WaveShadow = Color(0x38584A3E)







internal fun Modifier.waveBackdrop(topBleed: Dp, sideBleed: Dp = 20.dp): Modifier = drawBehind {
    val w = size.width
    val h = size.height
    val left = -sideBleed.toPx()
    val right = w + sideBleed.toPx()
    val top = -topBleed.toPx()
    fun y(fromBottom: Float) = h - fromBottom.dp.toPx()

    val curve = Path().apply {
        moveTo(right, y(12f))
        cubicTo(w * 0.80f, y(10f), w * 0.62f, y(34f), w * 0.45f, y(46f))
        cubicTo(w * 0.28f, y(58f), w * 0.12f, y(66f), left, y(62f))
    }
    val region = Path().apply {
        addPath(curve)
        lineTo(left, top)
        lineTo(right, top)
        close()
    }

    drawPath(region, Backdrop)
    clipPath(region) {
        drawIntoCanvas { canvas ->
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = WaveShadow.toArgb()
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 14.dp.toPx()
                maskFilter = BlurMaskFilter(10.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
            }
            canvas.nativeCanvas.drawPath(curve.asAndroidPath(), paint)
        }
    }
    drawPath(curve, Color.White.copy(alpha = 0.9f), style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))
}
