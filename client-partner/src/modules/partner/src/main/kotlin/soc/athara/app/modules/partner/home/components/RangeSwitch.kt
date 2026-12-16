package soc.athara.app.modules.partner.home.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import soc.athara.app.modules.partner.R
import soc.athara.app.modules.partner.data.DashboardRange





@Composable
internal fun RangeSwitch(
    selected: DashboardRange,
    onSelected: (DashboardRange) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
) {
    val thumb = remember { JellyThumb() }
    val bounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() } 
    val index = DashboardRange.entries.indexOf(selected)
    val target = bounds[index]
    LaunchedEffect(index, target) {
        target?.let { thumb.moveTo(index, it.first, it.first + it.second) }
    }
    Box(
        modifier = modifier
            .neoShadow()
            .frostedGlass(hazeState, CircleShape)
            .padding(3.dp),
    ) {
        Box(Modifier.matchParentSize().drawJellyThumb(thumb))
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            DashboardRange.entries.forEachIndexed { i, option ->
                val isSelected = option == selected
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                LaunchedEffect(pressed) { thumb.setPressed(pressed) }
                val textColor by animateColorAsState(if (isSelected) Color.White else glassContent, label = "rangeText")
                Box(
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(CircleShape)
                        .onGloballyPositioned { bounds[i] = it.positionInParent().x to it.size.width.toFloat() }
                        .selectable(
                            selected = isSelected, interactionSource = interaction, indication = LocalIndication.current,
                            role = Role.Tab, onClick = { onSelected(option) },
                        )
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(
                            when (option) {
                                DashboardRange.Week -> R.string.partner_range_weekly
                                DashboardRange.Month -> R.string.partner_range_monthly
                                DashboardRange.Year -> R.string.partner_range_yearly
                            }
                        ),
                        color = textColor, fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}
