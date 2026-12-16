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
    PARTNER(
        activityClassName = "soc.athara.app.modules.partner.BusRegForm",
        title = R.string.identityapi_account_partner,
        description = R.string.identityapi_account_partner_desc,
        signUpTitle = R.string.identityapi_title_sign_up_partner,
        setupTitle = R.string.identityapi_title_setup_partner,
        nameLabel = R.string.identityapi_label_name_partner,
        icon = R.drawable.identityapi_ic_partner,
        accentColor = R.color.identityapi_accent_partner,
        illustration = R.drawable.identityapi_illus_partner,
        industryLabel = R.string.identityapi_label_industry_partner,
        registrationLabel = R.string.identityapi_label_registration_partner,
    );

    val hasDetails: Boolean get() = industryLabel != null

    fun intent(context: Context): Intent = Intent().setClassName(context, activityClassName)

    companion object {
        
        val current: AccountType = entries.single()

        
        fun isThisApp(name: String?): Boolean = name == current.name

        fun fromName(@Suppress("UNUSED_PARAMETER") name: String?): AccountType = current
    }
}
