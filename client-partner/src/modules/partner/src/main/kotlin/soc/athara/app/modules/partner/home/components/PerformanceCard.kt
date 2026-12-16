package soc.athara.app.modules.partner.home.components

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import soc.athara.app.modules.partner.R
import soc.athara.app.modules.partner.data.Dashboard
import soc.athara.app.modules.partner.data.DashboardRange
import soc.athara.app.modules.partner.home.DefaultCurrency
import soc.athara.app.modules.partner.home.DisplayCurrencies
import soc.athara.app.modules.partner.home.DisplayCurrency
import soc.athara.app.modules.partner.home.formatBalance
import soc.athara.app.modules.partner.home.formatCompact
import soc.athara.app.modules.partner.home.formatMoney
import soc.athara.app.modules.partner.home.formatPercent
import soc.athara.app.modules.partner.home.formatRating
import soc.athara.app.shared.designsystem.theme.Taupe
import soc.athara.app.shared.designsystem.theme.Teal
import soc.athara.app.shared.designsystem.theme.TealSoft
import soc.athara.app.shared.designsystem.theme.TextPrimary
import soc.athara.app.shared.designsystem.theme.TextSecondary
import kotlin.math.max
import kotlin.math.min

private val Positive = Color(0xFF1F9D55)
private val Negative = Color(0xFFD64545)


private const val UseMockTrend = true
private val MockRevenueTrend = listOf(20.0, 26.0, 24.0, 34.0, 31.0, 41.0, 38.0, 52.0, 49.0, 61.0, 57.0, 75.0, 70.0, 94.0)





@Composable
internal fun PerformanceCard(
    
    dashboard: Dashboard?,
    topBleed: Dp,
    modifier: Modifier = Modifier,
) {
    val trend = remember(dashboard?.trendMinor) {
        if (UseMockTrend || dashboard == null) MockRevenueTrend else dashboard.trendMinor.map { it.toDouble() }
    }

    Column(modifier.fillMaxWidth().then(if (dashboard == null) Modifier.shimmer() else Modifier).waveBackdrop(topBleed)) {
        if (dashboard == null) {
            Column(Modifier.padding(top = 8.dp).clearAndSetSemantics {}) {
                SkeletonBar(Modifier.width(110.dp).height(18.dp))
                SkeletonBar(Modifier.padding(top = 10.dp).width(210.dp).height(44.dp), RoundedCornerShape(12.dp))
                Row(Modifier.fillMaxWidth().padding(top = 18.dp)) {
                    repeat(4) {
                        Column(Modifier.weight(1f)) {
                            SkeletonBar(Modifier.width(38.dp).height(17.dp))
                            SkeletonBar(Modifier.padding(top = 6.dp).width(54.dp).height(12.dp))
                        }
                    }
                }
            }
        } else {
            Column(Modifier.padding(top = 8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.partner_performance_title),
                        color = PartnerColors.textSecondary, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
                    )
                }
                val prefs = LocalContext.current.getSharedPreferences("partner_prefs", Context.MODE_PRIVATE)
                var currency by remember {
                    val saved = prefs.getString("display_currency", null)
                    mutableStateOf(if (DisplayCurrencies.any { it.code == saved }) saved!! else DefaultCurrency)
                }
                val shown = DisplayCurrencies.first { it.code == currency }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    CurrencyPicker(
                        selected = shown,
                        onSelected = {
                            currency = it.code
                            prefs.edit().putString("display_currency", it.code).apply()
                        },
                        modifier = Modifier.align(Alignment.Top).padding(top = 3.dp, end = 6.dp),
                    )
                    Text(
                        formatBalance(dashboard.revenueMinor, dashboard.currency, shown),
                        color = PartnerColors.textPrimary, fontSize = 44.sp, fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-1).sp, maxLines = 1, modifier = Modifier.weight(1f, fill = false),
                    )
                    dashboard.changePermille?.let { change ->
                        val text = formatPercent(change)
                        val tint = if (change >= 0) Positive else Negative
                        Row(
                            modifier = Modifier.align(Alignment.Bottom).padding(start = 10.dp, bottom = 10.dp)
                                .semantics { contentDescription = text },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (change >= 0) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward,
                                contentDescription = null, tint = tint, modifier = Modifier.size(16.dp),
                            )
                            Text(text, color = tint, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(start = 2.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 18.dp)) {
                    Stat(formatCompact(dashboard.views), stringResource(R.string.partner_stat_views), Modifier.weight(1f))
                    Stat(formatCompact(dashboard.bookings), stringResource(R.string.partner_stat_bookings), Modifier.weight(1f))
                    Stat(formatCompact(dashboard.orders), stringResource(R.string.partner_stat_orders), Modifier.weight(1f))
                    Stat(formatRating(dashboard.rating), stringResource(R.string.partner_stat_rating), Modifier.weight(1f))
                }
            }
        }
            SplineChart(trend, Modifier.fillMaxWidth().height(120.dp).padding(top = 8.dp))
        Spacer(Modifier.height(WaveHeight))
    }
}


@Composable
private fun CurrencyPicker(selected: DisplayCurrency, onSelected: (DisplayCurrency) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            modifier = Modifier.clickable { open = true }.padding(horizontal = 2.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(selected.code, color = PartnerColors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = PartnerColors.textSecondary, modifier = Modifier.size(14.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DisplayCurrencies.forEach { option ->
                DropdownMenuItem(text = { Text("${option.symbol}  ${option.code}") }, onClick = { open = false; onSelected(option) })
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, color = PartnerColors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        Text(label, color = PartnerColors.textSecondary, fontSize = 12.sp)
    }
}





@Composable
private fun SplineChart(values: List<Double>, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.partner_trend_description)
    val taupe = PartnerColors.taupe
    val progress = remember { Animatable(0f) }
    LaunchedEffect(values) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
    }
    Canvas(modifier.semantics { contentDescription = description }) {
        if (values.size < 2) return@Canvas
        val top = 8.dp.toPx()
        val bottom = 20.dp.toPx()
        val lo = values.min()
        val hi = values.max()
        val span = (hi - lo).takeIf { it > 0.0 }
        val usable = size.height - top - bottom
        val pts = values.mapIndexed { i, v ->
            val x = size.width * i / (values.size - 1)
            val y = if (span == null) size.height - bottom else size.height - bottom - (usable * ((v - lo) / span)).toFloat()
            Offset(x, y)
        }
        
        val line = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 0 until pts.lastIndex) {
                val p0 = pts[max(i - 1, 0)]
                val p1 = pts[i]
                val p2 = pts[i + 1]
                val p3 = pts[min(i + 2, pts.lastIndex)]
                cubicTo(
                    p1.x + (p2.x - p0.x) / 6f, p1.y + (p2.y - p0.y) / 6f,
                    p2.x - (p3.x - p1.x) / 6f, p2.y - (p3.y - p1.y) / 6f,
                    p2.x, p2.y,
                )
            }
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        clipRect(right = size.width * progress.value) {
            drawPath(fill, Brush.verticalGradient(listOf(taupe.copy(alpha = 0.26f), Color.Transparent)))
            drawPath(
                line, taupe.copy(alpha = 0.9f),
                style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}
