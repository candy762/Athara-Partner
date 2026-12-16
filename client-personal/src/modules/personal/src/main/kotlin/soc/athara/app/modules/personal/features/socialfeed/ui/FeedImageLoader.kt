package soc.athara.app.modules.personal.features.socialfeed.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import soc.athara.app.core.network.Core

/**
 * Coil loader that goes through the app's authenticated OkHttp client, so partner logos and post media on the API host
 * get the bearer token. Other hosts (e.g. sample pictures) are unaffected: the interceptor only signs API-host requests.
 */
private object FeedImageLoaders {
    @Volatile private var loader: ImageLoader? = null

    fun get(context: Context): ImageLoader = loader ?: synchronized(this) {
        loader ?: ImageLoader.Builder(context.applicationContext)
            .okHttpClient(Core.http)
            .build()
            .also { loader = it }
    }
}

@Composable
internal fun rememberFeedImageLoader(): ImageLoader {
    val context = LocalContext.current
    return remember(context) { FeedImageLoaders.get(context) }
}
