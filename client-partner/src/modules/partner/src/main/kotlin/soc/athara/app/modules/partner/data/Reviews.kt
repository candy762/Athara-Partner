package soc.athara.app.modules.partner.data

import soc.athara.app.core.network.ApiResult
import soc.athara.app.core.network.Core
import soc.athara.app.core.network.apiCall


internal data class RatingSummary(val average: Double?, val count: Int, val distribution: List<Int>) {
    companion object {
        val Empty = RatingSummary(average = null, count = 0, distribution = List(5) { 0 })

        
        fun of(distribution: List<Int>): RatingSummary {
            val total = distribution.sum()
            val average = if (total == 0) null else distribution.mapIndexed { i, n -> (i + 1) * n }.sum().toDouble() / total
            return RatingSummary(average, total, distribution)
        }
    }
}

internal data class ReviewEntry(val id: String, val rating: Int, val atSeconds: Long, val reviewer: String?)


internal data class ReviewsState(val summary: RatingSummary, val items: List<ReviewEntry>, val isSample: Boolean = false) {
    companion object {
        val Empty = ReviewsState(RatingSummary.Empty, emptyList())
    }
}


internal object SampleReviews {
    fun state(nowSeconds: Long = System.currentTimeMillis() / 1000): ReviewsState {
        val day = 86_400L
        val people = listOf(
            "Maria S." to 5, "Daniel K." to 5, "Aisha R." to 4, "Liam O." to 5, "Chen W." to 3,
            "Sofia M." to 5, "Noah B." to 4, "Priya N." to 5, "Lucas F." to 2, "Emma T." to 5,
        )
        val items = people.mapIndexed { i, (name, stars) ->
            ReviewEntry("sample-$i", stars, nowSeconds - (i * 3L + 1) * day, name)
        }
        return ReviewsState(RatingSummary.of(listOf(1, 2, 4, 11, 30)), items, isSample = true)
    }
}


internal object ReviewsRepository {
    private val api: PartnerApi by lazy { Core.create(PartnerApi::class.java) }

    const val PAGE_SIZE = 20

    



    suspend fun loadFirst(preferSample: Boolean): ReviewsState {
        val real = when (val result = apiCall { api.reviews(PAGE_SIZE, 0) }) {
            is ApiResult.Ok -> result.value.toState()
            is ApiResult.Failure -> null
        }
        if (real != null && real.summary.count > 0) return real
        return if (preferSample) SampleReviews.state() else real ?: ReviewsState.Empty
    }

    
    suspend fun loadMore(offset: Int): List<ReviewEntry>? =
        when (val result = apiCall { api.reviews(PAGE_SIZE, offset) }) {
            is ApiResult.Ok -> result.value.items.map { it.toEntry() }
            is ApiResult.Failure -> null
        }

    private fun ReviewsDto.toState() = ReviewsState(
        summary = RatingSummary(average, count, List(5) { distribution.getOrElse(it) { 0 } }),
        items = items.map { it.toEntry() },
    )

    private fun ReviewItemDto.toEntry() = ReviewEntry(id, rating.coerceIn(1, 5), at, reviewer)
}
