package soc.athara.app.modules.partner.home.components

import androidx.compose.animation.core.Animatable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch






internal class JellyThumb {
    val left = Animatable(0f)
    val right = Animatable(0f)
    var targetWidth by mutableStateOf(0f)
        private set
    var visible by mutableStateOf(false)
        private set
    
    val press = Animatable(0f)
    private var lastIndex = -1

    suspend fun setPressed(pressed: Boolean) {
        if (pressed) press.animateTo(1f, tween(90)) else press.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 500f))
    }

    
    suspend fun moveTo(index: Int, newLeft: Float, newRight: Float) = coroutineScope {
        targetWidth = newRight - newLeft
        val animate = visible && index != lastIndex
        lastIndex = index
        if (!visible) {
            left.snapTo(newLeft)
            right.snapTo(newRight)
            visible = true
            return@coroutineScope
        }
        val movingRight = newLeft >= left.value
        val lead = spring<Float>(dampingRatio = 0.50f, stiffness = 700f)
        val trail = spring<Float>(dampingRatio = 0.60f, stiffness = 280f)
        if (animate) {
            launch { left.animateTo(newLeft, if (movingRight) trail else lead) }
            launch { right.animateTo(newRight, if (movingRight) lead else trail) }
        } else {
            
            launch { left.animateTo(newLeft, lead) }
            launch { right.animateTo(newRight, lead) }
        }
    }
}


internal fun Modifier.drawJellyThumb(thumb: JellyThumb, solid: Boolean = false, solidColor: Color = Color(0xFF111111)): Modifier = drawBehind {
    if (!thumb.visible) return@drawBehind
    val l = thumb.left.value
    val r = thumb.right.value
    val w = (r - l).coerceAtLeast(1f)
    val ratio = if (thumb.targetWidth > 0f) w / thumb.targetWidth else 1f
    val p = thumb.press.value
    
    val sy = (1f - 0.30f * (ratio - 1f)).coerceIn(0.80f, 1.15f) * (1f - 0.10f * p)
    val kx = 1f - 0.05f * p
    val cx = (l + r) / 2f
    val halfW = w / 2f * kx
    val h = size.height
    val rect = Rect(cx - halfW, (h - h * sy) / 2f, cx + halfW, (h + h * sy) / 2f)
    if (solid) {
        drawRoundRect(solidColor, rect.topLeft, rect.size, CornerRadius(minOf(rect.width, rect.height) / 2f))
    } else {
        drawBlackGlassPill(rect)
    }
}
