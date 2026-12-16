package soc.athara.app.modules.partner.home.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import soc.athara.app.shared.designsystem.BrandImages
import soc.athara.app.shared.designsystem.ImageDecoding
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class BrandKind { Logo, Label }


internal class BrandImage(val bitmap: Bitmap, val hasBackground: Boolean)





@Composable
internal fun rememberBrandImage(source: String?, kind: BrandKind): BrandImage? {
    val context = LocalContext.current
    val image = produceState<BrandImage?>(null, source, kind) {
        value = if (source.isNullOrBlank()) null else withContext(Dispatchers.IO) { decodeBrand(context, source, kind) }
    }
    return image.value
}

@Composable
internal fun rememberBrandBitmap(source: String?, kind: BrandKind): Bitmap? = rememberBrandImage(source, kind)?.bitmap

private fun decodeBrand(context: Context, source: String, kind: BrandKind): BrandImage? = runCatching {
    val uri = if (source.startsWith("/")) Uri.fromFile(File(source)) else Uri.parse(source)
    val decoded = ImageDecoding.decode(context.contentResolver, uri, 1024) ?: return@runCatching null
    val background = BrandImages.hasBackground(decoded)
    val fitted = if (kind == BrandKind.Logo) BrandImages.normalizeLogo(decoded) else BrandImages.normalizeLabel(decoded)
    BrandImage(fitted, background)
}.getOrNull()





internal fun defaultProfileBitmap(background: Color, accent: Color, sizePx: Int = 256): Bitmap {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)
    val s = sizePx.toFloat()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = background.toArgb()
    canvas.drawCircle(s / 2, s / 2, s / 2, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = s * 0.055f
    paint.strokeCap = Paint.Cap.ROUND
    paint.strokeJoin = Paint.Join.ROUND
    paint.color = accent.toArgb()
    
    canvas.drawCircle(s / 2, s * 0.36f, s * 0.14f, paint)
    
    val shoulders = Path().apply {
        arcTo(RectF(s * 0.24f, s * 0.56f, s * 0.76f, s * 1.00f), 180f, 180f, true)
        close()
    }
    canvas.drawPath(shoulders, paint)
    return bitmap
}


internal fun circleCropped(source: Bitmap, sizePx: Int = 256): Bitmap {
    val side = min(source.width, source.height)
    val square = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f, paint)
    paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
    canvas.drawBitmap(Bitmap.createScaledBitmap(square, sizePx, sizePx, true), 0f, 0f, paint)
    return bitmap
}


internal fun brandAvatar(logo: Bitmap): Bitmap =
    if (BrandImages.hasSolidBackground(logo)) circleCropped(BrandImages.trimmed(logo)) else logo

private class NeoLayers(
    val logo: Bitmap,
    val dark: Bitmap, val darkX: Int, val darkY: Int,
    val light: Bitmap, val lightX: Int, val lightY: Int,
)

private fun buildLayers(source: Bitmap, w: Int, h: Int, blur: Float, offset: Int): NeoLayers {
    val logo = Bitmap.createScaledBitmap(source, w, h, true)
    val blurPaint = Paint().apply { maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) }
    val darkOffset = IntArray(2)
    val dark = logo.extractAlpha(blurPaint, darkOffset)
    val lightOffset = IntArray(2)
    val light = logo.extractAlpha(blurPaint, lightOffset)
    
    return NeoLayers(
        logo,
        dark, darkOffset[0] + offset, darkOffset[1] + offset,
        light, lightOffset[0] - offset, lightOffset[1] - offset,
    )
}








@Composable
internal fun NeoLogo(source: Bitmap, maxWidth: Dp, maxHeight: Dp, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val dark = PartnerColors.isDark
    val maxW = with(density) { maxWidth.toPx() }
    val maxH = with(density) { maxHeight.toPx() }
    val scale = min(maxW / source.width, maxH / source.height)
    val w = max(1, (source.width * scale).roundToInt())
    val h = max(1, (source.height * scale).roundToInt())
    val blur = with(density) { 6.dp.toPx() }
    val offset = with(density) { 4.dp.roundToPx() }

    val layers by produceState<NeoLayers?>(null, source, w, h, blur, offset) {
        value = withContext(Dispatchers.Default) { buildLayers(source, w, h, blur, offset) }
    }

    val shadowColor = if (dark) Color(0xCC000000) else Color(0xE6869499)
    val highlightColor = if (dark) Color(0x14FFFFFF) else Color.White
    Box(
        modifier
            .size(with(density) { w.toDp() }, with(density) { h.toDp() })
            .drawBehind {
                val l = layers ?: return@drawBehind
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    native.drawBitmap(l.dark, l.darkX.toFloat(), l.darkY.toFloat(), Paint().apply { color = shadowColor.toArgb() })
                    native.drawBitmap(l.light, l.lightX.toFloat(), l.lightY.toFloat(), Paint().apply { color = highlightColor.toArgb() })
                    native.drawBitmap(l.logo, 0f, 0f, null)
                }
            },
    )
}






@Composable
internal fun SoftShadowDisc(source: Bitmap, size: Dp, modifier: Modifier = Modifier) {
    val dark = PartnerColors.isDark
    val bitmap = remember(source) { source.asImageBitmap() }
    Image(
        bitmap = bitmap,
        contentDescription = null,
        modifier = modifier
            .size(size)
            .softFloatingShadow(size / 2, PartnerColors.cardSurface, dark)
            .clip(CircleShape),
    )
}






@Composable
internal fun BrandLogoView(logo: Bitmap?, maxWidth: Dp, maxHeight: Dp, modifier: Modifier = Modifier) {
    val disc = PartnerColors.cardSurface
    val accent = PartnerColors.accent
    val rounded = remember(logo) { logo == null || BrandImages.hasSolidBackground(logo) }
    val avatar = remember(logo, disc, accent) {
        logo?.let { brandAvatar(it) } ?: defaultProfileBitmap(disc, accent)
    }
    if (rounded) SoftShadowDisc(avatar, maxHeight, modifier) else NeoLogo(avatar, maxWidth, maxHeight, modifier)
}
