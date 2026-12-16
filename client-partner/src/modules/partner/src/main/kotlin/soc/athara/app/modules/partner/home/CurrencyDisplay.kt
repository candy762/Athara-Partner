package soc.athara.app.modules.partner.home

import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToLong

internal data class DisplayCurrency(val code: String, val symbol: String, val perPhp: Double)

internal const val DefaultCurrency = "PHP"


internal val DisplayCurrencies = listOf(
    DisplayCurrency("PHP", "\u20B1", 1.0),
    DisplayCurrency("USD", "$", 0.0172),
    DisplayCurrency("EUR", "\u20AC", 0.0158),
    DisplayCurrency("GBP", "\u00A3", 0.0136),
    DisplayCurrency("JPY", "\u00A5", 2.63),
)

private fun fractionDigits(code: String): Int =
    (runCatching { Currency.getInstance(code).defaultFractionDigits }.getOrNull() ?: 2).coerceAtLeast(0)





internal fun formatBalance(minor: Long, baseCode: String, target: DisplayCurrency): String {
    val base = DisplayCurrencies.firstOrNull { it.code == baseCode }
    val major = minor / 10.0.pow(fractionDigits(baseCode))
    val (code, symbol, value) = if (base == null) {
        Triple(baseCode, runCatching { Currency.getInstance(baseCode).getSymbol(Locale.getDefault()) }.getOrDefault(baseCode), major)
    } else {
        Triple(target.code, target.symbol, major * target.perPhp / base.perPhp)
    }
    val digits = fractionDigits(code)
    val factor = 10.0.pow(digits)
    val rounded = (value * factor).roundToLong() / factor
    val whole = rounded % 1.0 == 0.0
    val format = NumberFormat.getNumberInstance(Locale.getDefault()).apply {
        minimumFractionDigits = if (whole) 0 else digits
        maximumFractionDigits = if (whole) 0 else digits
    }
    return symbol + format.format(rounded)
}
