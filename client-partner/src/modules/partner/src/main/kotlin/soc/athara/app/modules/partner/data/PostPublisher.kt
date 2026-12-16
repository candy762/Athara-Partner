package soc.athara.app.modules.partner.data

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import soc.athara.app.core.network.ApiResult
import soc.athara.app.core.network.Core
import soc.athara.app.core.network.apiCall
import soc.athara.app.modules.partner.location.PlaceSelection
import soc.athara.app.modules.partner.location.toJsonString

/**
 * Sends a partner's post to the backend so it appears in the personal app's feed. The post's caption is the showcase card's
 * tagline; its images are the cover followed by the showcase pictures. Both calls return normally on failure (null /
 * false) so a post that could not be sent still stays saved on the phone.
 */
internal object PostPublisher {
    private val api: PartnerApi by lazy { Core.create(PartnerApi::class.java) }

    /** The backend accepts at most 30 media files per post. */
    private const val MAX_MEDIA = 30

    /** Creates the post and returns its backend id, or null when there was nothing to send or the request failed. */
    suspend fun publish(
        caption: String, imagePaths: List<String>,
        /** Main location text; sent on its own only when [places] is empty. */
        location: String = "",
        /** Places picked on the map, first = main (the backend takes the main location and coordinates from it). */
        places: List<PlaceSelection> = emptyList(),
    ): String? = withContext(Dispatchers.IO) {
        val parts = buildList {
            if (caption.isNotBlank()) add(MultipartBody.Part.createFormData("caption", caption))
            if (places.isNotEmpty()) add(MultipartBody.Part.createFormData("places", places.toJsonString()))
            else if (location.isNotBlank()) add(MultipartBody.Part.createFormData("location", location))
            imagePaths.map(::File).filter { it.isFile }.take(MAX_MEDIA).forEach {
                add(MultipartBody.Part.createFormData("media", it.name, it.asRequestBody("image/jpeg".toMediaType())))
            }
        }
        if (parts.isEmpty()) return@withContext null
        (apiCall { api.createPost(parts) } as? ApiResult.Ok)?.value?.id
    }

    /**
     * Replaces the caption of an already published post, and its location when [placeChange] is given (null leaves the
     * location as it is). True when the backend accepted it.
     */
    suspend fun updateCaption(remoteId: String, caption: String, placeChange: PlaceChange? = null): Boolean =
        apiCall {
            api.updatePost(
                remoteId,
                PostCaptionRequest(
                    caption.ifBlank { null },
                    location = placeChange?.location?.ifBlank { null },
                    places = placeChange?.let { c -> c.places.map { PlaceDto(it.name, it.latitude, it.longitude) } },
                ),
            )
        } is ApiResult.Ok

    /** A changed location for [updateCaption]: [places] wins; with none, [location] is plain text (blank clears it). */
    class PlaceChange(val location: String, val places: List<PlaceSelection>)
}
