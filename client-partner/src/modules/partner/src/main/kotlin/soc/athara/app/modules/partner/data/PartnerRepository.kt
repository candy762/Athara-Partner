package soc.athara.app.modules.partner.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import soc.athara.app.core.network.ApiResult
import soc.athara.app.core.network.Core
import soc.athara.app.core.network.apiCall

internal sealed interface LoadResult {
    data class Ok(val home: PartnerHome) : LoadResult
    data class Failed(val error: LoadError) : LoadResult
}


internal object PartnerRepository {
    private val api: PartnerApi by lazy { Core.create(PartnerApi::class.java) }

    private const val ACTIVITY_LIMIT = 6
    private const val POSTS_LIMIT = 1

    suspend fun load(range: DashboardRange): LoadResult = coroutineScope {
        val dashboard = async { apiCall { api.dashboard(range.key) } }
        val activity = async { apiCall { api.activity(ACTIVITY_LIMIT) } }
        val posts = async { apiCall { api.recentPosts(POSTS_LIMIT) } }

        val d = dashboard.await()
        val a = activity.await()
        val p = posts.await()

        
        val failure = listOf(d, a).filterIsInstance<ApiResult.Failure>().firstOrNull()
        if (failure != null) return@coroutineScope LoadResult.Failed(failure.toLoadError())

        val dto = (d as ApiResult.Ok).value
        LoadResult.Ok(
            PartnerHome(
                dashboard = dto.toModel(),
                
                recentPost = (p as? ApiResult.Ok)?.value?.posts?.firstOrNull()?.toModel(),
                activity = (a as ApiResult.Ok).value.items.mapNotNull { it.toModel() },
            )
        )
    }

    private fun ApiResult.Failure.toLoadError(): LoadError = when {
        network -> LoadError.Network
        httpCode == 401 -> LoadError.SignIn
        httpCode == 403 -> LoadError.NotAllowed
        else -> LoadError.Other
    }

    private fun PostDto.toModel() = RecentPost(
        id = id,
        caption = caption.orEmpty(),
        coverUrl = media.firstOrNull()?.takeIf { it.kind == "IMAGE" }?.url,
        mediaCount = media.size,
        atSeconds = createdAt,
    )

    private fun DashboardDto.toModel() = Dashboard(
        currency = currency,
        revenueMinor = revenueMinor,
        changePermille = revenueChangePermille,
        trendMinor = trendMinor,
        views = views,
        bookings = bookings,
        orders = orders,
        rating = rating,
    )

    
    private fun ActivityItemDto.toModel(): ActivityItem? = when (type) {
        "CAMPAIGN" -> ActivityItem.Campaign(id, at, name.orEmpty(), reach ?: 0, engagementPermille ?: 0)
        "BOOKING" -> ActivityItem.Booking(id, at, name.orEmpty(), guests ?: 0, startsAt)
        "PAYMENT" -> ActivityItem.Payment(id, at, name, amountMinor ?: 0, currency.orEmpty())
        "REVIEW" -> ActivityItem.Review(id, at, rating ?: 0)
        else -> null
    }
}
