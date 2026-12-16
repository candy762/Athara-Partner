package soc.athara.app.modules.personal.features.socialfeed.data

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query
import soc.athara.app.core.network.ApiResult
import soc.athara.app.core.network.Core
import soc.athara.app.core.network.apiCall
import soc.athara.app.modules.personal.features.socialfeed.model.FeedMedia
import soc.athara.app.modules.personal.features.socialfeed.model.FeedPost
import soc.athara.app.modules.personal.features.travel.model.PlaceSelection

internal interface FeedApi {
    @GET("v1/feed/posts")
    suspend fun feed(@Query("limit") limit: Int, @Query("before") before: String?): Response<ResponseBody>
}

/**
 * Real partner posts from `GET /v1/feed/posts` (newest first, keyset-paginated).
 *
 * The backend feed is global, so the selected place is not used yet. It has no like or save endpoints either; those stay
 * in memory for this session, like [SampleFeedRepository].
 */
internal class RemoteFeedRepository(
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000 },
) : FeedRepository {
    private val api by lazy { Core.create(FeedApi::class.java) }
    private val liked = HashSet<String>()
    private val saved = HashSet<String>()

    override suspend fun page(place: PlaceSelection, cursor: String?): FeedPage =
        when (val result = apiCall { api.feed(PAGE_SIZE, cursor) }) {
            is ApiResult.Ok -> withContext(Dispatchers.IO) {
                try {
                    parse(result.value.string(), nowSeconds())
                } catch (e: JSONException) {
                    throw FeedException("Couldn't read the feed", e)
                }
            }.let { page -> FeedPage(page.posts.map { it.copy(isLiked = it.id in liked, isSaved = it.id in saved) }, page.nextCursor) }
            is ApiResult.Failure -> throw FeedException(
                if (result.network) "No connection. Check your internet and try again." else "Couldn't load the feed",
            )
        }

    override suspend fun setLiked(postId: String, liked: Boolean): Pair<Boolean, Int?> {
        if (liked) this.liked.add(postId) else this.liked.remove(postId)
        return liked to null
    }

    override suspend fun setSaved(postId: String, saved: Boolean): Boolean {
        if (saved) this.saved.add(postId) else this.saved.remove(postId)
        return saved
    }

    internal companion object {
        const val PAGE_SIZE = 20

        private val Palette = listOf(
            Color(0xFF14B8A6), Color(0xFF3B82F6), Color(0xFFF59E0B),
            Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF10B981),
        )

        fun parse(body: String, nowSeconds: Long): FeedPage {
            val root = JSONObject(body)
            val posts = root.getJSONArray("posts").objects().map { post(it, nowSeconds) }
            return FeedPage(posts, root.str("nextCursor"))
        }

        private fun post(json: JSONObject, nowSeconds: Long): FeedPost {
            val author = json.getJSONObject("author")
            val authorId = author.getString("id")
            val name = author.getString("name")
            val tint = Palette[Math.floorMod(authorId.hashCode(), Palette.size)]
            return FeedPost(
                id = json.getString("id"),
                authorName = name,
                authorInitial = name.firstOrNull()?.uppercase().orEmpty(),
                authorLogoUrl = author.str("logoUrl"),
                avatarColor = tint,
                timeAgo = timeAgo(nowSeconds - json.getLong("createdAt")),
                location = author.str("location").orEmpty(),
                caption = json.str("caption").orEmpty(),
                imageColor = tint.copy(alpha = 0.35f),
                likeCount = formatCount(0),
                commentCount = formatCount(0),
                media = json.getJSONArray("media").objects().map { media(it) },
            )
        }

        private fun media(json: JSONObject): FeedMedia {
            val url = json.getString("url")
            return if (json.str("kind") == "VIDEO") FeedMedia.Video(url) else FeedMedia.Image(url)
        }

        /** "now", "12m", "3h", "2d", "3w", matching the sample feed's compact style. */
        fun timeAgo(elapsedSeconds: Long): String {
            val s = elapsedSeconds.coerceAtLeast(0)
            return when {
                s < 60 -> "now"
                s < 3_600 -> "${s / 60}m"
                s < 86_400 -> "${s / 3_600}h"
                s < 604_800 -> "${s / 86_400}d"
                else -> "${s / 604_800}w"
            }
        }

        /** `optString` returns the text "null" for JSON null on Android, so null is checked explicitly. */
        private fun JSONObject.str(name: String): String? = if (isNull(name)) null else getString(name)

        private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
    }
}
