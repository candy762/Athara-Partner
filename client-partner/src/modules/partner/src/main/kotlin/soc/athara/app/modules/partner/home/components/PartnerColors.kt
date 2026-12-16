package soc.athara.app.modules.partner.home.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import soc.athara.app.shared.designsystem.theme.Divider
import soc.athara.app.shared.designsystem.theme.SurfaceMuted
import soc.athara.app.shared.designsystem.theme.Taupe
import soc.athara.app.shared.designsystem.theme.Teal
import soc.athara.app.shared.designsystem.theme.TealLight
import soc.athara.app.shared.designsystem.theme.TealSoft
import soc.athara.app.shared.designsystem.theme.TextPrimary
import soc.athara.app.shared.designsystem.theme.TextSecondary

private val DarkBackground = Color(0xFF0F1415)


internal object PartnerColors {
    val isDark: Boolean @Composable get() = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val base: Color @Composable get() = if (isDark) DarkBackground else Color.White
    val textPrimary: Color @Composable get() = if (isDark) Color(0xFFEAF0F0) else TextPrimary
    val textSecondary: Color @Composable get() = if (isDark) Color(0xFF9FB0B5) else TextSecondary
    val surfaceMuted: Color @Composable get() = if (isDark) Color(0xFF1A2224) else SurfaceMuted
    val divider: Color @Composable get() = if (isDark) Color(0xFF263033) else Divider
    val tealLight: Color @Composable get() = if (isDark) Color(0xFF1F3633) else TealLight
    val tealMid: Color @Composable get() = if (isDark) Color(0xFF2A4A46) else Color(0xFFBFDCD7)
    
    val accent: Color @Composable get() = if (isDark) TealSoft else Teal
    val taupe: Color @Composable get() = if (isDark) Color(0xFFCDB9A6) else Color(0xFF8F7A68)
    
    val performanceSurface: Color @Composable get() = if (isDark) Color(0xFF242120) else Color(0xFFECE7E2)
    
    val textSoft: Color @Composable get() = if (isDark) Color(0xFFC4D0D2) else Color(0xFF4A5D66)
    
    val cardSurface: Color @Composable get() = if (isDark) Color(0xFF1A2224) else Color.White
    
    val actionButton: Color @Composable get() = if (isDark) Color(0xFF2E3A3D) else Color(0xFF1B1B1B)
    
    val paymentIconTeal: Color get() = Color(0xFF0E6E64)
    val paymentIconOrange: Color get() = Color(0xFFC65A11)
    val navGlass: Color @Composable get() = if (isDark) Color(0xFF263033) else Color.White
}
