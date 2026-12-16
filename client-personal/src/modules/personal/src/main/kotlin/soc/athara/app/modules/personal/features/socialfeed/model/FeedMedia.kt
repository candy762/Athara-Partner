package soc.athara.app.modules.personal.features.socialfeed.model


internal sealed interface FeedMedia {
    data class Image(val url: String?) : FeedMedia
    data class Video(val url: String, val posterUrl: String? = null) : FeedMedia
}
