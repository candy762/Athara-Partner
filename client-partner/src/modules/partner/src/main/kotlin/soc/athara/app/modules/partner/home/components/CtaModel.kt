package soc.athara.app.modules.partner.home.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Patterns
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BeachAccess
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.DirectionsBoat
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Hotel
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LocalBar
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.LocalTaxi
import androidx.compose.material.icons.outlined.Loyalty
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Museum
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Pool
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import soc.athara.app.modules.partner.R

/** What the traveler must be given to make the button work. */
internal enum class CtaInput { Url, Phone, Email, None, Screen }

/** Where the button takes the traveler. Keys are what gets stored in [ShowcaseCard.ctaType]. */
internal enum class CtaDest(
    val key: String,
    @StringRes val label: Int,
    val icon: ImageVector,
    val input: CtaInput,
    val defaultIcon: String,
    @StringRes val outcome: Int,
    val suggestions: List<Int>,
) {
    Web(
        "web", R.string.partner_cta_dest_web, Icons.Outlined.Language, CtaInput.Url, "language", R.string.partner_cta_out_web,
        listOf(
            R.string.partner_cta_s_learn, R.string.partner_cta_s_visit, R.string.partner_cta_s_book, R.string.partner_cta_s_shop,
            R.string.partner_cta_s_tickets, R.string.partner_cta_s_order_online, R.string.partner_cta_s_offer,
        ),
    ),
    Call(
        "call", R.string.partner_cta_dest_call, Icons.Outlined.Phone, CtaInput.Phone, "phone", R.string.partner_cta_out_call,
        listOf(R.string.partner_cta_s_call, R.string.partner_cta_s_reserve, R.string.partner_cta_s_quote),
    ),
    WhatsApp(
        "wa", R.string.partner_cta_dest_wa, Icons.Outlined.Chat, CtaInput.Phone, "chat", R.string.partner_cta_out_wa,
        listOf(R.string.partner_cta_s_message, R.string.partner_cta_s_wa_chat, R.string.partner_cta_s_availability),
    ),
    Email(
        "mail", R.string.partner_cta_dest_mail, Icons.Outlined.Email, CtaInput.Email, "email", R.string.partner_cta_out_mail,
        listOf(R.string.partner_cta_s_contact, R.string.partner_cta_s_quote, R.string.partner_cta_s_enquiry),
    ),
    Directions(
        "map", R.string.partner_cta_dest_map, Icons.Outlined.Place, CtaInput.None, "place", R.string.partner_cta_out_map,
        listOf(R.string.partner_cta_s_directions, R.string.partner_cta_s_visit_us, R.string.partner_cta_s_find_us),
    ),
    InApp(
        "app", R.string.partner_cta_dest_app, Icons.Outlined.PhoneAndroid, CtaInput.Screen, "event", R.string.partner_cta_out_app,
        listOf(R.string.partner_cta_s_book, R.string.partner_cta_s_menu, R.string.partner_cta_s_rooms, R.string.partner_cta_s_itinerary),
    );

    companion object {
        /** Posts saved with the first CTA design used book/call/learn/order: call stays a call, the rest were links. */
        fun from(key: String): CtaDest = when (key) {
            "book", "learn", "order" -> Web
            else -> entries.firstOrNull { it.key == key } ?: Web
        }
    }
}

/** Screens a "Page in app" button can open. Stored in [ShowcaseCard.ctaValue]. */
internal enum class CtaScreen(val key: String, @StringRes val label: Int, val icon: ImageVector) {
    Profile("profile", R.string.partner_cta_screen_profile, Icons.Outlined.Storefront),
    Details("details", R.string.partner_cta_screen_details, Icons.Outlined.Info),
    Reviews("reviews", R.string.partner_cta_screen_reviews, Icons.Outlined.Star);

    companion object {
        fun from(key: String): CtaScreen = entries.firstOrNull { it.key == key } ?: Profile
    }
}

private val CtaIconMap: Map<String, ImageVector> = linkedMapOf(
    "event" to Icons.Outlined.EventAvailable, "phone" to Icons.Outlined.Phone, "chat" to Icons.Outlined.Chat,
    "email" to Icons.Outlined.Email, "place" to Icons.Outlined.Place, "bag" to Icons.Outlined.ShoppingBag,
    "ticket" to Icons.Outlined.ConfirmationNumber, "offer" to Icons.Outlined.LocalOffer, "info" to Icons.Outlined.Info,
    "language" to Icons.Outlined.Language, "hotel" to Icons.Outlined.Hotel, "restaurant" to Icons.Outlined.Restaurant,
    "directions" to Icons.Outlined.Directions, "car" to Icons.Outlined.DirectionsCar,
    "star" to Icons.Outlined.Star, "favorite" to Icons.Outlined.Favorite, "flight" to Icons.Outlined.Flight,
    "beach" to Icons.Outlined.BeachAccess, "spa" to Icons.Outlined.Spa, "cafe" to Icons.Outlined.LocalCafe,
    "bar" to Icons.Outlined.LocalBar, "museum" to Icons.Outlined.Museum, "pool" to Icons.Outlined.Pool,
    "gift" to Icons.Outlined.CardGiftcard, "share" to Icons.Outlined.Share, "explore" to Icons.Outlined.Explore,
    "map" to Icons.Outlined.Map, "boat" to Icons.Outlined.DirectionsBoat, "bus" to Icons.Outlined.DirectionsBus,
    "train" to Icons.Outlined.Train, "taxi" to Icons.Outlined.LocalTaxi, "wifi" to Icons.Outlined.Wifi,
    "schedule" to Icons.Outlined.Schedule, "payments" to Icons.Outlined.Payments, "card" to Icons.Outlined.CreditCard,
    "menu" to Icons.Outlined.MenuBook, "store" to Icons.Outlined.Storefront, "loyalty" to Icons.Outlined.Loyalty,
    "thumb" to Icons.Outlined.ThumbUp, "celebration" to Icons.Outlined.Celebration,
)

internal const val CtaNoIcon = "none"

/** Shown directly in the picker; the "+" tile opens [CtaMoreIcons]. */
internal val CtaPrimaryIcons = listOf(
    "event", "phone", "chat", "email", "place", "bag", "ticket", "offer", "info", "language", "hotel", "restaurant", "directions", "car",
)
internal val CtaMoreIcons: List<String> = CtaIconMap.keys.filter { it !in CtaPrimaryIcons }

internal fun ctaIcon(key: String): ImageVector? = CtaIconMap[key]

/** The CTA button is always a filled blue pill (Material blue 600); partners no longer pick a style or color. */
internal const val DefaultCtaColor = "#1E88E5"
internal val CtaBlue = Color(0xFF1E88E5)

/** Error message for the destination's input, or null when it is fine (or none is needed). */
@StringRes
internal fun ctaInputError(dest: CtaDest, value: String): Int? {
    val v = value.trim()
    return when (dest.input) {
        CtaInput.Url -> if (Patterns.WEB_URL.matcher(v).matches()) null else R.string.partner_cta_err_url
        CtaInput.Phone -> if (v.count { it.isDigit() } >= 7 && v.all { it.isDigit() || it in "+ ()-" }) null else R.string.partner_cta_err_phone
        CtaInput.Email -> if (Patterns.EMAIL_ADDRESS.matcher(v).matches()) null else R.string.partner_cta_err_email
        CtaInput.None, CtaInput.Screen -> null
    }
}

/** Opens the destination on the device. "Page in app" belongs to the traveler app, so it only explains itself here. */
internal fun openCta(context: Context, destKey: String, value: String, location: String, external: Boolean = false) {
    val dest = CtaDest.from(destKey)
    val v = value.trim()
    val intent = when (dest) {
        CtaDest.Web -> {
            // Off (default): the link opens inside the Athara app, which the traveler app handles.
            if (!external) { Toast.makeText(context, R.string.partner_cta_out_app, Toast.LENGTH_SHORT).show(); return }
            val link = Intent(Intent.ACTION_VIEW, Uri.parse(if (v.startsWith("http://", true) || v.startsWith("https://", true)) v else "https://$v"))
            // On: let the traveler pick which browser to use.
            Intent.createChooser(link, null)
        }
        CtaDest.Call -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + v.filter { it.isDigit() || it == '+' }))
        CtaDest.WhatsApp -> Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + v.filter { it.isDigit() }))
        CtaDest.Email -> Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$v"))
        CtaDest.Directions -> {
            if (location.isBlank()) { Toast.makeText(context, R.string.partner_cta_no_location, Toast.LENGTH_SHORT).show(); return }
            Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(location)))
        }
        CtaDest.InApp -> { Toast.makeText(context, R.string.partner_cta_out_app, Toast.LENGTH_SHORT).show(); return }
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

/** The traveler-facing button: a blue filled pill. Used by the form preview and the post preview so both always match. */
@Composable
internal fun CtaButton(
    label: String, iconKey: String,
    modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(26.dp)
    val icon = ctaIcon(iconKey)
    Row(
        modifier.fillMaxWidth().height(52.dp).clip(shape).background(CtaBlue)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.padding(end = 8.dp).size(20.dp))
        Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
