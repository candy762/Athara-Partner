package soc.athara.app.modules.partner.home.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import soc.athara.app.shared.designsystem.theme.Taupe
import soc.athara.app.shared.designsystem.theme.TealSoft


@Composable
internal fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = FreeformShape,
    content: @Composable BoxScope.() -> Unit,
) {
    val glass = remember { HazeState() }
    val dark = PartnerColors.isDark
    val base = PartnerColors.base
    Box(modifier.clip(shape)) {
        Box(
            Modifier.matchParentSize().hazeSource(glass).drawBehind {
                drawCircle(
                    TealSoft.copy(alpha = if (dark) 0.30f else 0.55f), radius = size.width * 0.36f,
                    center = Offset(size.width * 0.95f, size.height * 0.05f),
                )
                drawCircle(
                    Taupe.copy(alpha = if (dark) 0.28f else 0.35f), radius = size.width * 0.40f,
                    center = Offset(size.width * 0.02f, size.height * 0.98f),
                )
            },
        )
        Box(
            Modifier.matchParentSize().hazeEffect(glass) {
                backgroundColor = base
                blurRadius = 40.dp
                tints = listOf(HazeTint(base.copy(alpha = if (dark) 0.50f else 0.55f)))
                fallbackTint = HazeTint(base.copy(alpha = 0.85f))
                noiseFactor = 0.03f
            },
        )
        content()
    }
}
