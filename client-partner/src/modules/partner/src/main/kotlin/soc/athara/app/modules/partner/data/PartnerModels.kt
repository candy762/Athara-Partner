package soc.athara.app.modules.partner.data


internal enum class DashboardRange(val key: String, val days: Int) {
    Week("7d", 7),
    Month("30d", 30),
    Year("365d", 365),
}

internal data class Dashboard(
    val currency: String,
    val revenueMinor: Long,
    
    val changePermille: Int?,
    val trendMinor: List<Long>,
    val views: Long,
    val bookings: Long,
    val orders: Long,
    val rating: Double?,
)


internal data class RecentPost(
    val id: String,
    val caption: String,
    val coverUrl: String?,
    val mediaCount: Int,
    val atSeconds: Long,
)

internal sealed interface ActivityItem {
    val id: String
    val atSeconds: Long

    data class Campaign(override val id: String, override val atSeconds: Long, val name: String, val reach: Long, val engagementPermille: Int) : ActivityItem
    data class Booking(override val id: String, override val atSeconds: Long, val title: String, val guests: Int, val startsAtSeconds: Long?) : ActivityItem
    data class Payment(override val id: String, override val atSeconds: Long, val payer: String?, val amountMinor: Long, val currency: String) : ActivityItem
    data class Review(override val id: String, override val atSeconds: Long, val rating: Int) : ActivityItem
}


internal data class PartnerHome(
    val dashboard: Dashboard,
    
    val recentPost: RecentPost? = null,
    val activity: List<ActivityItem>,
)

internal enum class LoadError { Network, SignIn, NotAllowed, Other }
