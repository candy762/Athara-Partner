package soc.athara.app.modules.partner

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import soc.athara.app.core.identityapi.AccountType
import soc.athara.app.core.identityapi.PartnerBrand
import soc.athara.app.shared.authentication.ui.AccountSetupScreen





@Composable
internal fun BusSetupAcc(onContinue: suspend (PartnerBrand) -> Boolean, onSkip: () -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    AccountSetupScreen(accountType = AccountType.PARTNER, onBack = onBack) {
        PartnerBrandFields(
            initial = PartnerBrand(),
            confirmText = stringResource(R.string.partner_brand_continue),
            onConfirm = { brand ->
                scope.launch {
                    busy = true
                    failed = false
                    val ok = onContinue(brand)
                    busy = false
                    failed = !ok
                }
            },
            dismissText = stringResource(R.string.partner_brand_skip),
            onDismiss = onSkip,
            busy = busy,
            failed = failed,
        )
    }
}
