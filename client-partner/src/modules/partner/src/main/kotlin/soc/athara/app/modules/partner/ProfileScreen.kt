package soc.athara.app.modules.partner

import soc.athara.app.shared.designsystem.stableNavigationBarsPadding
import soc.athara.app.shared.designsystem.stableStatusBarsPadding
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import soc.athara.app.core.identityapi.AuthUser
import soc.athara.app.core.identityapi.PartnerBrand
import soc.athara.app.modules.partner.home.components.PartnerColors





@Composable
internal fun PartnerProfileScreen(
    user: AuthUser,
    onSaveBrand: suspend (PartnerBrand) -> Boolean,
    onSignOut: () -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    BackHandler(enabled = !saving, onBack = onClose)

    Surface(Modifier.fillMaxSize(), color = PartnerColors.base) {
        Column(Modifier.fillMaxSize().stableStatusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose, enabled = !saving) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.partner_profile_close))
                }
                Text(stringResource(R.string.partner_profile_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Text(user.displayName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = PartnerColors.textPrimary)
                Text(
                    stringResource(R.string.partner_profile_login, user.identifier),
                    color = PartnerColors.textSecondary,
                    modifier = Modifier.padding(top = 4.dp, bottom = 20.dp),
                )
                PartnerBrandFields(
                    initial = PartnerBrand(user.logoPath, user.labelPath, user.location.orEmpty()),
                    confirmText = stringResource(R.string.partner_brand_save),
                    onConfirm = { brand ->
                        scope.launch {
                            saving = true
                            failed = false
                            val ok = onSaveBrand(brand)
                            saving = false
                            if (ok) onClose() else failed = true
                        }
                    },
                    dismissText = stringResource(R.string.partner_action_cancel),
                    onDismiss = onClose,
                    busy = saving,
                    failed = failed,
                )
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = PartnerColors.divider)
                OutlinedButton(
                    onClick = onSignOut,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp).stableNavigationBarsPadding(),
                ) { Text(stringResource(R.string.partner_action_sign_out)) }
            }
        }
    }
}
