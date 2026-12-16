package soc.athara.app.modules.partner.home

import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt


internal fun formatMoney(minor: Long, currencyCode: String): String {
    val currency = runCatching { Currency.getInstance(currencyCode) }.getOrNull()
    val digits = (currency?.defaultFractionDigits ?: 2).coerceAtLeast(0)
    val factor = 10.0.pow(digits).toLong().coerceAtLeast(1)
    val format = NumberFormat.getCurrencyInstance(Locale.getDefault())
    if (currency != null) format.currency = currency
    val whole = minor % factor == 0L
    format.minimumFractionDigits = if (whole) 0 else digits
    format.maximumFractionDigits = if (whole) 0 else digits
    return format.format(minor.toDouble() / factor)
}


internal fun formatCompact(value: Long): String {
    fun scaled(n: Double, suffix: String): String {
        val text = if (n >= 100) n.roundToInt().toString() else "%.1f".format(Locale.US, n).removeSuffix(".0")
        return text + suffix
    }
    return when {
        value >= 1_000_000 -> scaled(value / 1_000_000.0, "M")
        value >= 1_000 -> scaled(value / 1_000.0, "K")
        else -> value.toString()
    }
}


internal fun formatPercent(permille: Int): String {
    val percent = (permille / 10.0).roundToInt()
    return if (percent > 0) "+$percent%" else "$percent%"
}

internal fun formatRating(rating: Double?): String = rating?.let { "%.1f".format(Locale.US, it) } ?: "–"

private val zone: ZoneId get() = ZoneId.systemDefault()


internal fun formatDate(epochSeconds: Long): String =
    DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.getDefault()).format(Instant.ofEpochSecond(epochSeconds).atZone(zone))


internal fun formatTime(epochSeconds: Long): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault()).format(Instant.ofEpochSecond(epochSeconds).atZone(zone))

internal fun elapsedSeconds(thenSeconds: Long, nowSeconds: Long = System.currentTimeMillis() / 1000): Long =
    abs((nowSeconds - thenSeconds).coerceAtLeast(0))

@Composable
internal fun quantityString(@PluralsRes id: Int, quantity: Int, vararg args: Any): String =
    LocalContext.current.resources.getQuantityString(id, quantity, *args)
