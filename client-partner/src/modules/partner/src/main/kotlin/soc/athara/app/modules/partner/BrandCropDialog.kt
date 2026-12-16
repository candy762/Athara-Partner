package soc.athara.app.modules.partner

import soc.athara.app.shared.designsystem.stableNavigationBarsPadding
import soc.athara.app.shared.designsystem.stableStatusBarsPadding
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private enum class DragMode { None, Move, TL, TR, BL, BR, L, R, T, B }

private fun Float.clampTo(lo: Float, hi: Float) = coerceAtMost(hi).coerceAtLeast(lo)





@Composable
internal fun BrandCropDialog(
    source: Bitmap,
    squareOnly: Boolean,
    onCancel: () -> Unit,
    onConfirm: (Bitmap) -> Unit,
    
    aspect: Float? = null,
    title: String? = null,
) {
    val lock: Float? = aspect ?: if (squareOnly) 1f else null
    val image = remember(source) { source.asImageBitmap() }
    val density = LocalDensity.current
    val pad = with(density) { 16.dp.toPx() }
    val minSide = with(density) { 56.dp.toPx() }
    val touch = with(density) { 28.dp.toPx() }
    val handleRadius = with(density) { 8.dp.toPx() }
    val strokeWidth = with(density) { 2.dp.toPx() }
    val tile = with(density) { 16.dp.toPx() }
    var box by remember { mutableStateOf(IntSize.Zero) }

    
    val img: Rect = remember(box, source) {
        if (box.width == 0 || box.height == 0) Rect.Zero else {
            val scale = min((box.width - 2 * pad) / source.width, (box.height - 2 * pad) / source.height)
            val w = source.width * scale
            val h = source.height * scale
            val left = (box.width - w) / 2f
            val top = (box.height - h) / 2f
            Rect(left, top, left + w, top + h)
        }
    }
    var crop by remember(img, lock) {
        mutableStateOf(
            if (lock != null && img != Rect.Zero) {
                val w = min(img.width, img.height * lock)
                val h = w / lock
                Rect(img.center.x - w / 2, img.center.y - h / 2, img.center.x + w / 2, img.center.y + h / 2)
            } else img,
        )
    }
    val minimum = min(minSide, min(img.width, img.height))

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF101415)) {
            Column(Modifier.fillMaxSize().stableStatusBarsPadding().stableNavigationBarsPadding()) {
                Text(
                    title ?: stringResource(if (squareOnly) R.string.partner_crop_title_logo else R.string.partner_crop_title_label),
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(16.dp),
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onSizeChanged { box = it }
                        .pointerInput(img, lock) {
                            var mode = DragMode.None
                            detectDragGestures(
                                onDragStart = { mode = hitTest(crop, it, touch, lock != null) },
                                onDragEnd = { mode = DragMode.None },
                                onDragCancel = { mode = DragMode.None },
                                onDrag = { change, delta ->
                                    change.consume()
                                    crop = dragCrop(crop, img, mode, delta, minimum, lock)
                                },
                            )
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        if (img == Rect.Zero) return@Canvas
                        clipRect(img.left, img.top, img.right, img.bottom) {
                            var y = img.top
                            var row = 0
                            while (y < img.bottom) {
                                var x = img.left
                                var col = row % 2
                                while (x < img.right) {
                                    drawRect(
                                        if (col % 2 == 0) Color(0xFF3A4245) else Color(0xFF2B3234),
                                        Offset(x, y), Size(tile, tile),
                                    )
                                    x += tile
                                    col++
                                }
                                y += tile
                                row++
                            }
                        }
                        drawImage(
                            image,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(source.width, source.height),
                            dstOffset = IntOffset(img.left.roundToInt(), img.top.roundToInt()),
                            dstSize = IntSize(img.width.roundToInt(), img.height.roundToInt()),
                        )
                        val scrim = Color(0x99000000)
                        drawRect(scrim, Offset(img.left, img.top), Size(img.width, crop.top - img.top))
                        drawRect(scrim, Offset(img.left, crop.bottom), Size(img.width, img.bottom - crop.bottom))
                        drawRect(scrim, Offset(img.left, crop.top), Size(crop.left - img.left, crop.height))
                        drawRect(scrim, Offset(crop.right, crop.top), Size(img.right - crop.right, crop.height))
                        drawRect(Color.White, crop.topLeft, crop.size, style = Stroke(strokeWidth))
                        val handles = buildList {
                            add(crop.topLeft); add(crop.topRight); add(crop.bottomLeft); add(crop.bottomRight)
                            if (lock == null) {
                                add(Offset(crop.center.x, crop.top)); add(Offset(crop.center.x, crop.bottom))
                                add(Offset(crop.left, crop.center.y)); add(Offset(crop.right, crop.center.y))
                            }
                        }
                        handles.forEach { drawCircle(Color.White, handleRadius, it) }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.partner_action_cancel), color = Color.White)
                    }
                    Button(
                        onClick = {
                            val w = img.width
                            val h = img.height
                            if (w <= 0f || h <= 0f) return@Button
                            val x = ((crop.left - img.left) / w * source.width).roundToInt().coerceIn(0, source.width - 1)
                            val y = ((crop.top - img.top) / h * source.height).roundToInt().coerceIn(0, source.height - 1)
                            val cw = (crop.width / w * source.width).roundToInt().coerceIn(1, source.width - x)
                            val ch = (crop.height / h * source.height).roundToInt().coerceIn(1, source.height - y)
                            onConfirm(Bitmap.createBitmap(source, x, y, cw, ch))
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.partner_crop_use)) }
                }
            }
        }
    }
}

private fun hitTest(r: Rect, p: Offset, touch: Float, squareOnly: Boolean): DragMode {
    fun near(a: Offset) = (p - a).getDistance() <= touch
    if (near(r.topLeft)) return DragMode.TL
    if (near(r.topRight)) return DragMode.TR
    if (near(r.bottomLeft)) return DragMode.BL
    if (near(r.bottomRight)) return DragMode.BR
    if (!squareOnly) {
        val inX = p.x in r.left..r.right
        val inY = p.y in r.top..r.bottom
        if (inY && abs(p.x - r.left) <= touch) return DragMode.L
        if (inY && abs(p.x - r.right) <= touch) return DragMode.R
        if (inX && abs(p.y - r.top) <= touch) return DragMode.T
        if (inX && abs(p.y - r.bottom) <= touch) return DragMode.B
    }
    return if (r.contains(p)) DragMode.Move else DragMode.None
}

private fun dragCrop(r: Rect, img: Rect, mode: DragMode, d: Offset, minimum: Float, aspect: Float?): Rect {
    if (mode == DragMode.None) return r
    if (mode == DragMode.Move) {
        val dx = d.x.clampTo(img.left - r.left, img.right - r.right)
        val dy = d.y.clampTo(img.top - r.top, img.bottom - r.bottom)
        return r.translate(dx, dy)
    }
    if (aspect != null) {
        
        val a = aspect
        val s = r.width
        val minW = maxOf(minimum, minimum * a)
        return when (mode) {
            DragMode.TL -> {
                val n = (s + (-d.x - d.y * a) / 2).clampTo(minW, min(r.right - img.left, (r.bottom - img.top) * a))
                Rect(r.right - n, r.bottom - n / a, r.right, r.bottom)
            }
            DragMode.TR -> {
                val n = (s + (d.x - d.y * a) / 2).clampTo(minW, min(img.right - r.left, (r.bottom - img.top) * a))
                Rect(r.left, r.bottom - n / a, r.left + n, r.bottom)
            }
            DragMode.BL -> {
                val n = (s + (-d.x + d.y * a) / 2).clampTo(minW, min(r.right - img.left, (img.bottom - r.top) * a))
                Rect(r.right - n, r.top, r.right, r.top + n / a)
            }
            DragMode.BR -> {
                val n = (s + (d.x + d.y * a) / 2).clampTo(minW, min(img.right - r.left, (img.bottom - r.top) * a))
                Rect(r.left, r.top, r.left + n, r.top + n / a)
            }
            else -> r
        }
    }
    var l = r.left
    var t = r.top
    var rt = r.right
    var b = r.bottom
    when (mode) {
        DragMode.TL -> { l += d.x; t += d.y }
        DragMode.TR -> { rt += d.x; t += d.y }
        DragMode.BL -> { l += d.x; b += d.y }
        DragMode.BR -> { rt += d.x; b += d.y }
        DragMode.L -> l += d.x
        DragMode.R -> rt += d.x
        DragMode.T -> t += d.y
        DragMode.B -> b += d.y
        else -> {}
    }
    l = l.clampTo(img.left, rt - minimum)
    t = t.clampTo(img.top, b - minimum)
    rt = rt.clampTo(l + minimum, img.right)
    b = b.clampTo(t + minimum, img.bottom)
    return Rect(l, t, rt, b)
}
