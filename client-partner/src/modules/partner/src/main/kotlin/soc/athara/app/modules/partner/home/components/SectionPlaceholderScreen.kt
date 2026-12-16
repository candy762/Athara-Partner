package soc.athara.app.modules.partner.home.components

import soc.athara.app.shared.designsystem.stableNavigationBarsPadding
import soc.athara.app.shared.designsystem.stableStatusBarsPadding
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.painterResource
import androidx.annotation.DrawableRes
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import soc.athara.app.modules.partner.R

internal enum class PartnerSection(@StringRes val title: Int, @StringRes val blurb: Int, @DrawableRes val icon: Int) {
    Post(R.string.partner_showcase_card_title, R.string.partner_section_create_post_blurb, R.drawable.partner_qa_create_post),
    Analytics(R.string.partner_action_analytics, R.string.partner_section_analytics_blurb, R.drawable.partner_qa_analytics),
    PartnerMap(R.string.partner_action_partner_map, R.string.partner_section_partner_map_blurb, R.drawable.partner_qa_partner_map),
    RatingsAndReviews(R.string.partner_action_ratings_reviews, R.string.partner_section_ratings_reviews_blurb, R.drawable.partner_qa_ratings_reviews),
    CustomerSupport(R.string.partner_action_customer_support, R.string.partner_section_customer_support_blurb, R.drawable.partner_qa_customer_support),
}


@Composable
internal fun SectionPlaceholderScreen(section: PartnerSection, onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    Column(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .stableStatusBarsPadding()
            .stableNavigationBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.partner_back), tint = PartnerColors.textPrimary)
            }
            Text(
                stringResource(section.title), color = PartnerColors.textPrimary, fontSize = 20.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        GlassSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(24.dp)) {
                Icon(painterResource(section.icon), contentDescription = null, tint = PartnerColors.textPrimary, modifier = Modifier.size(48.dp))
                Text(
                    stringResource(section.title), color = PartnerColors.textPrimary, fontSize = 28.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 20.dp),
                )
                Text(
                    stringResource(section.blurb), color = PartnerColors.textSecondary,
                    style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    stringResource(R.string.partner_coming_soon), color = PartnerColors.accent, fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 20.dp).clip(CircleShape).background(PartnerColors.tealLight)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
    }
}
