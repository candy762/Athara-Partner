package soc.athara.app.modules.partner.data

import retrofit2.http.Streaming
import retrofit2.http.PUT
import retrofit2.http.DELETE
import okhttp3.ResponseBody
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.Serializable
import okhttp3.MultipartBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query


internal interface PartnerApi {
    @GET("v1/partner/showcase") suspend fun showcaseCards(): Response<ShowcaseListDto>
    @PUT("v1/partner/showcase/{id}") suspend fun putShowcaseCard(@Path("id") id: Long, @Body body: ShowcaseCardRequest): Response<ShowcaseAckDto>
    @DELETE("v1/partner/showcase/{id}") suspend fun deleteShowcaseCard(@Path("id") id: Long): Response<ShowcaseAckDto>
    @Multipart @POST("v1/partner/showcase/images") suspend fun uploadShowcaseImage(@Part file: MultipartBody.Part): Response<ShowcaseImageDto>
    @Streaming @GET("v1/partner/showcase/images/{id}") suspend fun showcaseImage(@Path("id") id: String): Response<ResponseBody>
    @GET("v1/partner/dashboard") suspend fun dashboard(@Query("range") range: String): Response<DashboardDto>
    @GET("v1/partner/activity") suspend fun activity(@Query("limit") limit: Int): Response<ActivityDto>
    @GET("v1/partner/posts/recent") suspend fun recentPosts(@Query("limit") limit: Int): Response<RecentPostsDto>
    /** Multipart: optional `caption` text plus `media` image parts, in order. */
    @Multipart @POST("v1/partner/posts") suspend fun createPost(@Part parts: List<MultipartBody.Part>): Response<PostDto>
    @PATCH("v1/partner/posts/{id}") suspend fun updatePost(@Path("id") id: String, @Body body: PostCaptionRequest): Response<PostDto>
    @GET("v1/partner/reviews") suspend fun reviews(@Query("limit") limit: Int, @Query("offset") offset: Int): Response<ReviewsDto>
}

@Serializable
internal data class DashboardDto(
    val range: String,
    val currency: String,
    val revenueMinor: Long,
    val revenueChangePermille: Int? = null,
    val trendMinor: List<Long> = emptyList(),
    val views: Long = 0,
    val bookings: Long = 0,
    val orders: Long = 0,
    val rating: Double? = null,
    val ratingCount: Int = 0,
)

@Serializable
internal data class ActivityItemDto(
    val id: String,
    val type: String,
    val at: Long,
    val name: String? = null,
    val amountMinor: Long? = null,
    val currency: String? = null,
    val guests: Int? = null,
    val startsAt: Long? = null,
    val reach: Long? = null,
    val engagementPermille: Int? = null,
    val rating: Int? = null,
)

@Serializable
internal data class ActivityDto(val items: List<ActivityItemDto> = emptyList())

@Serializable
internal data class ReviewItemDto(val id: String, val rating: Int, val at: Long, val reviewer: String? = null)


@Serializable
internal data class ReviewsDto(
    val average: Double? = null,
    val count: Int = 0,
    val distribution: List<Int> = emptyList(),
    val items: List<ReviewItemDto> = emptyList(),
)


@Serializable
internal data class PostMediaDto(val id: String, val kind: String, val url: String)

@Serializable
internal data class PostDto(
    val id: String, val caption: String? = null, val createdAt: Long, val media: List<PostMediaDto> = emptyList(),
    val location: String? = null, val latitude: Double? = null, val longitude: Double? = null, val places: List<PlaceDto> = emptyList(),
)

@Serializable
internal data class PlaceDto(val name: String, val latitude: Double, val longitude: Double)

@Serializable
internal data class RecentPostsDto(val posts: List<PostDto> = emptyList())

@Serializable
internal data class PostCaptionRequest(
    val caption: String?,
    /** Place fields are sent only when they changed (null = leave them as they are); an empty [places] clears them. */
    val location: String? = null,
    val places: List<PlaceDto>? = null,
)

@Serializable
internal data class ShowcaseCardDto(val id: Long, val data: JsonObject, val coverImageId: String? = null, val imageIds: List<String> = emptyList())

@Serializable
internal data class ShowcaseListDto(val cards: List<ShowcaseCardDto> = emptyList())

@Serializable
internal data class ShowcaseCardRequest(val data: JsonObject, val coverImageId: String?, val imageIds: List<String>)

@Serializable
internal data class ShowcaseAckDto(val id: Long)

@Serializable
internal data class ShowcaseImageDto(val id: String)
