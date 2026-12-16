package soc.athara.app.modules.partner.home.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import soc.athara.app.modules.partner.R





@Composable
internal fun PartnerSidebar(onItemClick: () -> Unit) {
    ModalDrawerSheet(drawerContainerColor = PartnerColors.base) {
        Box(
            Modifier
                .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.partner_logo_athara),
                contentDescription = stringResource(R.string.partner_sidebar_logo),
                contentScale = ContentScale.Fit,
                modifier = Modifier.height(44.dp),
            )
        }
        HorizontalDivider(color = PartnerColors.divider, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        SidebarItem(Icons.Outlined.Settings, R.string.partner_sidebar_settings, onItemClick)
        SidebarItem(Icons.AutoMirrored.Outlined.HelpOutline, R.string.partner_sidebar_help, onItemClick)
        SidebarItem(Icons.Outlined.Info, R.string.partner_sidebar_about, onItemClick)
    }
}

@Composable
private fun SidebarItem(icon: androidx.compose.ui.graphics.vector.ImageVector, labelRes: Int, onClick: () -> Unit) {
    NavigationDrawerItem(
        label = { Text(stringResource(labelRes), color = PartnerColors.textPrimary) },
        icon = { Icon(icon, contentDescription = null, tint = PartnerColors.accent) },
        selected = false,
        onClick = onClick,
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
}
