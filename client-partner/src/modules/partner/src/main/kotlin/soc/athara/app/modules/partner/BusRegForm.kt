package soc.athara.app.modules.partner

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import soc.athara.app.core.identityapi.Identity
import soc.athara.app.core.identityapi.AccountType
import soc.athara.app.core.identityapi.AuthenticationContract
import soc.athara.app.shared.designsystem.AppTheme







class BusRegForm : ComponentActivity() {

    
    private val authLauncher = registerForActivityResult(AuthenticationContract()) { signedIn ->
        if (signedIn) {
            setResult(Activity.RESULT_OK)
            finish()
        }
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val user = Identity.repository(this).currentUser.value
        
        val setupPendingAtStart = user != null && Identity.isSetupPending(this)
        setContent {
            var setupPending by rememberSaveable { mutableStateOf(setupPendingAtStart) }
            
            val latestUser by Identity.repository(this@BusRegForm).currentUser.collectAsState()
            AppTheme(AccountType.PARTNER) {
                if (user != null && setupPending) {
                    BusSetupAcc(
                        onContinue = { brand ->
                            val saved = Identity.savePartnerBrand(this@BusRegForm, brand)
                            if (saved) { finishSetup(); setupPending = false }
                            saved
                        },
                        onSkip = { finishSetup(); setupPending = false },
                        onBack = { finishSetup(); setupPending = false },
                    )
                } else {
                    PartnerHomeScreen(
                        user = user?.let { latestUser ?: it },
                        onSaveBrand = { brand -> Identity.savePartnerBrand(this@BusRegForm, brand) },
                        onSignOut = {
                            lifecycleScope.launch {
                                Identity.signOut(this@BusRegForm)
                                setResult(Activity.RESULT_OK)
                                finish()
                            }
                        },
                        onLogin = { authLauncher.launch(AccountType.PARTNER) },
                    )
                }
            }
        }
    }

    private fun finishSetup() = Identity.completeSetup(this)
}