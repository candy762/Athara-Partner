package soc.athara.app.modules.partner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import soc.athara.app.shared.designsystem.BrandImages
import soc.athara.app.shared.designsystem.ImageDecoding
import java.io.File
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt


internal const val LABEL_TEXT_MAX = 30


private const val LABEL_TEXT_COLOR = 0xFF1B8A7E.toInt()
private const val LABEL_TEXT_PX = 72f






internal fun renderLabelBitmap(context: Context, text: String, imageSource: String?): Bitmap? {
    val clean = text.trim().take(LABEL_TEXT_MAX)
    val image = imageSource?.let { source ->
        runCatching {
            val uri = if (source.startsWith("/")) Uri.fromFile(File(source)) else Uri.parse(source)
            ImageDecoding.decode(context.contentResolver, uri, 1024)?.let { BrandImages.trimmed(it) }
        }.getOrNull()
    }
    if (clean.isEmpty() && image == null) return null

    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = LABEL_TEXT_PX
        color = LABEL_TEXT_COLOR
    }
    val metrics = paint.fontMetrics
    val lineH = ceil(metrics.descent - metrics.ascent).toInt()
    val scaled = image?.let {
        val h = lineH
        val w = max(1, (it.width * h.toFloat() / it.height).roundToInt().coerceAtMost(lineH * 4))
        Bitmap.createScaledBitmap(it, w, h, true)
    }
    val gap = if (scaled != null && clean.isNotEmpty()) (lineH * 0.3f).roundToInt() else 0
    val textW = if (clean.isEmpty()) 0 else ceil(paint.measureText(clean)).toInt()
    val width = (scaled?.width ?: 0) + gap + textW

    val out = Bitmap.createBitmap(max(1, width), lineH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    if (scaled == null) {
        
        
        val marker = (LABEL_TEXT_COLOR and 0x00FFFFFF) or (12 shl 24)
        out.setPixel(0, 0, marker)
        out.setPixel(0, lineH - 1, marker)
    } else {
        canvas.drawBitmap(scaled, 0f, 0f, null)
    }
    if (clean.isNotEmpty()) canvas.drawText(clean, (scaled?.width ?: 0) + gap.toFloat(), -metrics.ascent, paint)
    return out
}


internal fun renderLabelFile(context: Context, text: String, imageSource: String?): String? {
    val bitmap = renderLabelBitmap(context, text, imageSource) ?: return null
    
    val dir = File(context.cacheDir, "brand_labels").apply { mkdirs() }
    dir.listFiles()?.forEach { it.delete() }
    val file = File(dir, "label_${System.currentTimeMillis()}.png")
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return Uri.fromFile(file).toString()
}
