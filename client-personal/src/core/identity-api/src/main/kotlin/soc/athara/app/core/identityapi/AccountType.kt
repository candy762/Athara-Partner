package soc.athara.app.core.identityapi

import android.content.Context
import android.content.Intent
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes












enum class AccountType(
    val activityClassName: String,
    @StringRes val title: Int,
    @StringRes val description: Int,
    @StringRes val signUpTitle: Int,
    @StringRes val setupTitle: Int,
    @StringRes val nameLabel: Int,
    @DrawableRes val icon: Int,
    @ColorRes val accentColor: Int,
    @DrawableRes val illustration: Int,
    @StringRes val industryLabel: Int? = null,
    @StringRes val registrationLabel: Int? = null,
    
    val personalProfile: Boolean = false,
) {
    PERSONAL(
        activityClassName = "soc.athara.app.modules.personal.PerRegForm",
        title = R.string.identityapi_account_personal,
        description = R.string.identityapi_account_personal_desc,
        signUpTitle = R.string.identityapi_title_sign_up_personal,
        setupTitle = R.string.identityapi_title_setup_personal,
        nameLabel = R.string.identityapi_label_name_personal,
        icon = R.drawable.identityapi_ic_personal,
        accentColor = R.color.identityapi_accent_personal,
        illustration = R.drawable.identityapi_illus_personal,
        personalProfile = true,
    );

    val hasDetails: Boolean get() = industryLabel != null

    fun intent(context: Context): Intent = Intent().setClassName(context, activityClassName)

    companion object {
        
        val current: AccountType = entries.single()

        
        fun isThisApp(name: String?): Boolean = name == current.name

        fun fromName(@Suppress("UNUSED_PARAMETER") name: String?): AccountType = current
    }
}
