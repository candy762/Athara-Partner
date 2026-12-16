package soc.athara.app.shared.designsystem.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val AtharaColorScheme = lightColorScheme(
    primary = Teal,
    onPrimary = Background,
    primaryContainer = TealLight,
    onPrimaryContainer = TealDark,
    secondary = TextSecondary,
    onSecondary = Background,
    background = SoftGray,
    onBackground = TextPrimary,
    surface = SoftGray,
    surfaceContainerLow = SoftGray,
    surfaceContainerHigh = SoftGray,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceMuted,
    onSurfaceVariant = TextSecondary,
    outline = Divider,
    error = Badge,
)





@Composable
fun AtharaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AtharaColorScheme, typography = AtharaTypography, content = content)
}
