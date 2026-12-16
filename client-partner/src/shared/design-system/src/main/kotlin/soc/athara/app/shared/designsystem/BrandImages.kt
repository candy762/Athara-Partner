package soc.athara.app.shared.designsystem

import android.graphics.Bitmap
import android.graphics.Canvas
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
















object BrandImages {
    const val LOGO_PX = 512
    const val LOGO_MAX_CANVAS_WIDTH_PX = 768
    private const val LOGO_MARGIN_PX = 32
    private const val LOGO_REFERENCE_PX = 448
    
    private const val LOGO_REFERENCE_INK_PX = 66_560f
    private const val LOGO_MAX_SIDE_PX = 480
    
    private const val LOGO_MAX_HEIGHT_PX = LOGO_REFERENCE_PX
    private const val LOGO_MAX_WIDTH_PX = LOGO_MAX_CANVAS_WIDTH_PX - 2 * LOGO_MARGIN_PX
    const val LABEL_HEIGHT_PX = 96
    private const val LABEL_MAX_WIDTH_PX = 1280
    private const val ALPHA_VISIBLE = 8
    private const val ALPHA_SOLID = 250
    
    private const val SOLID_MAX_CLEAR_SHARE = 0.03f

    
    
    private const val BG_TOLERANCE = 36f
    private const val BG_SOFT = 36f
    private const val BG_BORDER_SHARE = 0.9f
    private const val BG_MIN_CLEARED = 0.02f
    private const val BG_MAX_CLEARED = 0.98f

    
    fun hasBackground(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val row = IntArray(w)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (p in row) if ((p ushr 24) < ALPHA_SOLID) return false
        }
        return true
    }

    








    fun removeBackground(bitmap: Bitmap): Bitmap? {
        if (!hasBackground(bitmap)) return null
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)

        val border = IntArray(2 * w + 2 * max(0, h - 2))
        var n = 0
        for (x in 0 until w) { border[n++] = x; border[n++] = (h - 1) * w + x }
        for (y in 1 until h - 1) { border[n++] = y * w; border[n++] = y * w + w - 1 }
        fun median(shift: Int): Int {
            val values = IntArray(n) { (px[border[it]] shr shift) and 0xFF }
            values.sort()
            return values[n / 2]
        }
        val bgR = median(16)
        val bgG = median(8)
        val bgB = median(0)
        fun distance(p: Int): Float {
            val dr = ((p shr 16) and 0xFF) - bgR
            val dg = ((p shr 8) and 0xFF) - bgG
            val db = (p and 0xFF) - bgB
            return sqrt((dr * dr + dg * dg + db * db).toFloat())
        }

        var matching = 0
        for (i in 0 until n) if (distance(px[border[i]]) <= BG_TOLERANCE) matching++
        if (matching < n * BG_BORDER_SHARE) return null

        
        val removed = BooleanArray(w * h)
        val stack = IntArray(w * h)
        var sp = 0
        for (i in 0 until n) {
            val p = border[i]
            if (!removed[p] && distance(px[p]) <= BG_TOLERANCE) { removed[p] = true; stack[sp++] = p }
        }
        fun tryPush(p: Int) {
            if (!removed[p] && distance(px[p]) <= BG_TOLERANCE) { removed[p] = true; stack[sp++] = p }
        }
        while (sp > 0) {
            val p = stack[--sp]
            val x = p % w
            val y = p / w
            if (x > 0) tryPush(p - 1)
            if (x < w - 1) tryPush(p + 1)
            if (y > 0) tryPush(p - w)
            if (y < h - 1) tryPush(p + w)
        }

        val out = IntArray(w * h)
        var cleared = 0
        for (p in 0 until w * h) {
            if (removed[p]) { cleared++; continue } 
            val x = p % w
            val y = p / w
            val nextToCleared = (x > 0 && removed[p - 1]) || (x < w - 1 && removed[p + 1]) ||
                (y > 0 && removed[p - w]) || (y < h - 1 && removed[p + w])
            val d = if (nextToCleared) distance(px[p]) else Float.MAX_VALUE
            if (d >= BG_TOLERANCE + BG_SOFT) { out[p] = px[p]; continue }
            
            val a = ((d - BG_TOLERANCE) / BG_SOFT).coerceIn(0f, 1f)
            if (a < 0.02f) { cleared++; continue }
            val r = ((((px[p] shr 16) and 0xFF) - bgR * (1 - a)) / a).roundToInt().coerceIn(0, 255)
            val g = ((((px[p] shr 8) and 0xFF) - bgG * (1 - a)) / a).roundToInt().coerceIn(0, 255)
            val b = (((px[p] and 0xFF) - bgB * (1 - a)) / a).roundToInt().coerceIn(0, 255)
            out[p] = ((a * 255f).roundToInt() shl 24) or (r shl 16) or (g shl 8) or b
        }
        val share = cleared.toFloat() / (w * h)
        if (share < BG_MIN_CLEARED || share > BG_MAX_CLEARED) return null
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    





    fun hasSolidBackground(bitmap: Bitmap): Boolean {
        val t = trimmed(bitmap)
        val w = t.width
        val row = IntArray(w)
        var clear = 0L
        for (y in 0 until t.height) {
            t.getPixels(row, 0, w, 0, y, w, 1)
            for (p in row) if ((p ushr 24) < ALPHA_SOLID) clear++
        }
        return clear.toFloat() / (w.toLong() * t.height) < SOLID_MAX_CLEAR_SHARE
    }

    
    fun trimmed(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val row = IntArray(w)
        var minX = w; var minY = h; var maxX = -1; var maxY = -1
        for (y in 0 until h) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                if ((row[x] ushr 24) > ALPHA_VISIBLE) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) return bitmap
        if (minX == 0 && minY == 0 && maxX == w - 1 && maxY == h - 1) return bitmap
        return Bitmap.createBitmap(bitmap, minX, minY, maxX - minX + 1, maxY - minY + 1)
    }

    
    fun paintedArea(bitmap: Bitmap): Float {
        val w = bitmap.width
        val row = IntArray(w)
        var sum = 0L
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (p in row) sum += p ushr 24
        }
        return sum / 255f
    }

    



    fun normalizeLogo(bitmap: Bitmap): Bitmap {
        val t = trimmed(bitmap)
        
        var scale = LOGO_REFERENCE_PX / sqrt(t.width.toFloat() * t.height)
        val longest = max(t.width, t.height) * scale
        if (longest > LOGO_MAX_SIDE_PX) scale *= LOGO_MAX_SIDE_PX / longest
        
        val weightScale = sqrt(LOGO_REFERENCE_INK_PX / max(1f, paintedArea(t)))
        scale = max(scale, weightScale)
        
        scale = min(scale, min(LOGO_MAX_WIDTH_PX.toFloat() / t.width, LOGO_MAX_HEIGHT_PX.toFloat() / t.height))
        val w = max(1, (t.width * scale).roundToInt())
        val h = max(1, (t.height * scale).roundToInt())
        val scaled = Bitmap.createScaledBitmap(t, w, h, true)
        val canvasW = (w + 2 * LOGO_MARGIN_PX).coerceIn(LOGO_PX, LOGO_MAX_CANVAS_WIDTH_PX)
        val out = Bitmap.createBitmap(canvasW, LOGO_PX, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(scaled, (canvasW - w) / 2f, (LOGO_PX - h) / 2f, null)
        return out
    }

    
    fun normalizeLabel(bitmap: Bitmap): Bitmap {
        val t = trimmed(bitmap)
        var scale = LABEL_HEIGHT_PX.toFloat() / t.height
        if (t.width * scale > LABEL_MAX_WIDTH_PX) scale = LABEL_MAX_WIDTH_PX.toFloat() / t.width
        val w = max(1, (t.width * scale).roundToInt())
        val h = max(1, (t.height * scale).roundToInt())
        return Bitmap.createScaledBitmap(t, w, h, true)
    }
}
