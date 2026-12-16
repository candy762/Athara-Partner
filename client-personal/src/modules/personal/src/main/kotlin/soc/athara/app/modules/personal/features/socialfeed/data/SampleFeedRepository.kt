package soc.athara.app.modules.personal.features.socialfeed.data

import androidx.compose.ui.graphics.Color
import soc.athara.app.modules.personal.features.socialfeed.model.FeedMedia
import soc.athara.app.modules.personal.features.socialfeed.model.FeedPost
import soc.athara.app.modules.personal.features.travel.model.PlaceCategory
import soc.athara.app.modules.personal.features.travel.model.PlaceSelection
import kotlinx.coroutines.delay


internal class SampleFeedRepository : FeedRepository {
    private val liked = HashSet<String>()
    private val saved = HashSet<String>()

    override suspend fun page(place: PlaceSelection, cursor: String?): FeedPage {
        delay(400) 
        val posts = SAMPLE.map { it.copy(isLiked = it.id in liked, isSaved = it.id in saved) }
        return FeedPage(posts, nextCursor = null)
    }

    override suspend fun setLiked(postId: String, liked: Boolean): Pair<Boolean, Int?> {
        if (liked) this.liked.add(postId) else this.liked.remove(postId)
        return liked to null
    }

    override suspend fun setSaved(postId: String, saved: Boolean): Boolean {
        if (saved) this.saved.add(postId) else this.saved.remove(postId)
        return saved
    }

    private companion object {
        val Teal = Color(0xFF14B8A6)
        val Blue = Color(0xFF3B82F6)
        val Amber = Color(0xFFF59E0B)
        val Violet = Color(0xFF8B5CF6)
        val Pink = Color(0xFFEC4899)
        val Green = Color(0xFF10B981)

        fun post(
            id: String, author: String, avatar: Color, time: String, location: String,
            caption: String, likes: Int, comments: Int, category: PlaceCategory,
            promoted: Boolean = false, rating: Float = 0f,
            media: List<FeedMedia> = listOf(FeedMedia.Image("https://picsum.photos/seed/$id/900/1400")),
        ) = FeedPost(
            id = id,
            authorName = author,
            authorInitial = author.first().uppercase(),
            avatarColor = avatar,
            timeAgo = time,
            location = location,
            caption = caption,
            imageColor = avatar.copy(alpha = 0.35f),
            likeCount = formatCount(likes),
            commentCount = formatCount(comments),
            isPromoted = promoted,
            category = category,
            rating = rating,
            media = media,
        )

        val SAMPLE = listOf(
            post("s1", "Maria Santos", Teal, "12m", "Alubihod Beach", "Sunrise here is unreal. Low tide, almost nobody around.", 48, 6, PlaceCategory.NATURE, rating = 4.8f),
            post("s2", "Jon Reyes", Blue, "1h", "Trappist Monastery", "Quiet grounds, great for a slow afternoon. Try the dried mangoes.", 31, 3, PlaceCategory.ATTRACTIONS, rating = 4.5f, media = listOf(FeedMedia.Image("https://picsum.photos/seed/s2/900/1400"), FeedMedia.Video("https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4", "https://picsum.photos/seed/s2v/900/1400"))),
            post("s3", "Ana Cruz", Amber, "3h", "Valencia", "Fresh grilled seafood by the pier, cheaper than I expected.", 72, 14, PlaceCategory.FOOD_DRINKS, rating = 4.7f),
            post("s4", "Leo Ramos", Violet, "5h", "Taklong Island", "Snorkelling the marine reserve. Visibility was perfect.", 95, 21, PlaceCategory.ACTIVITIES, rating = 4.3f),
            post("s5", "Isha Lim", Pink, "1d", "Buenavista", "Found a tiny cove behind the old lighthouse path. Worth the walk.", 60, 8, PlaceCategory.HIDDEN_GEMS, rating = 4.9f),
            post("s6", "Seaside Cottages", Green, "1d", "Sibunag", "Beachfront rooms from a weekday rate. Book early for the long weekend.", 12, 1, PlaceCategory.ACCOMMODATIONS, promoted = true, rating = 4.6f),
            post("s7", "Paolo Diaz", Blue, "2d", "Jordan", "Watched the weavers at work. Stayed an hour longer than planned.", 27, 4, PlaceCategory.LOCAL_CULTURE, rating = 4.8f),
            post("s8", "Guimaras Events", Teal, "3d", "Jordan Wharf", "Mango festival lineup is out. Street parade starts at 9 AM.", 54, 9, PlaceCategory.EVENTS, rating = 4.5f),
        )
    }
}
