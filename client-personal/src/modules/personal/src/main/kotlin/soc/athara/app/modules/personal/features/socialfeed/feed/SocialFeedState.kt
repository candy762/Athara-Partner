package soc.athara.app.modules.personal.features.socialfeed.feed

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import soc.athara.app.modules.personal.features.socialfeed.data.FeedException
import soc.athara.app.modules.personal.features.socialfeed.data.FeedRepository
import soc.athara.app.modules.personal.features.socialfeed.data.RemoteFeedRepository
import soc.athara.app.modules.personal.features.socialfeed.data.formatCount
import soc.athara.app.modules.personal.features.socialfeed.model.FeedPost
import soc.athara.app.modules.personal.features.travel.model.PlaceSelection


@Stable
internal class SocialFeedState internal constructor(
    private val repository: FeedRepository,
    private val scope: CoroutineScope,
) {
    var posts by mutableStateOf<List<FeedPost>>(emptyList())
        private set

    var notice by mutableStateOf<String?>(null)
        private set

    var isLoadingMore by mutableStateOf(false)
        private set

    private var nextCursor: String? = null
    private var area: PlaceSelection? = null

    
    suspend fun load(places: List<PlaceSelection>, force: Boolean) {
        val place = places.firstOrNull()
        if (place == null) {
            posts = emptyList(); nextCursor = null; area = null; notice = null
            return
        }
        if (!force && place == area && posts.isNotEmpty()) return
        try {
            val page = repository.page(place)
            posts = page.posts
            nextCursor = page.nextCursor
            area = place
            notice = null
        } catch (e: FeedException) {
            
            notice = e.message
        }
    }

    suspend fun loadMore() {
        val cursor = nextCursor ?: return
        val place = area ?: return
        if (isLoadingMore) return
        isLoadingMore = true
        try {
            val page = repository.page(place, cursor)
            val seen = posts.mapTo(HashSet()) { it.id }
            posts = posts + page.posts.filter { it.id !in seen }
            nextCursor = page.nextCursor
        } catch (e: FeedException) {
            notice = e.message
        } finally {
            isLoadingMore = false
        }
    }

    
    fun toggleLike(post: FeedPost, requireAccount: () -> Boolean) {
        if (!requireAccount()) return
        val want = !post.isLiked
        update(post.id) { it.copy(isLiked = want, likeCount = formatCount(countOf(it) + if (want) 1 else -1)) }
        scope.launch {
            try {
                val (active, likes) = repository.setLiked(post.id, want)
                update(post.id) { it.copy(isLiked = active, likeCount = likes?.let(::formatCount) ?: it.likeCount) }
            } catch (e: FeedException) {
                update(post.id) { it.copy(isLiked = post.isLiked, likeCount = post.likeCount) }
                notice = e.message
            }
        }
    }

    fun toggleSave(post: FeedPost, requireAccount: () -> Boolean) {
        if (!requireAccount()) return
        val want = !post.isSaved
        update(post.id) { it.copy(isSaved = want) }
        scope.launch {
            try {
                val active = repository.setSaved(post.id, want)
                update(post.id) { it.copy(isSaved = active) }
            } catch (e: FeedException) {
                update(post.id) { it.copy(isSaved = post.isSaved) }
                notice = e.message
            }
        }
    }

    private fun countOf(p: FeedPost) = p.likeCount.toIntOrNull() ?: 0

    private fun update(id: String, change: (FeedPost) -> FeedPost) {
        posts = posts.map { if (it.id == id) change(it) else it }
    }
}

@Composable
internal fun rememberSocialFeedState(repository: FeedRepository = remember { RemoteFeedRepository() }): SocialFeedState {
    val scope = rememberCoroutineScope()
    return remember(repository) { SocialFeedState(repository, scope) }
}
