package soc.athara.app.app

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import soc.athara.app.app.onboarding.Onboarding
import soc.athara.app.app.onboarding.OnboardingContract
import soc.athara.app.core.identityapi.AccountType






class MainActivity : ComponentActivity() {

    private val onboardingLauncher = registerForActivityResult(OnboardingContract()) { completed ->
        if (completed) route() else finish()
    }

    private val homeLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        
        if (result.resultCode == Activity.RESULT_OK) route() else finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) route()
    }

    private fun route() {
        if (!Onboarding.isCompleted(this)) {
            onboardingLauncher.launch(Unit)
            return
        }
        homeLauncher.launch(AccountType.PERSONAL.intent(this))
    }
}
