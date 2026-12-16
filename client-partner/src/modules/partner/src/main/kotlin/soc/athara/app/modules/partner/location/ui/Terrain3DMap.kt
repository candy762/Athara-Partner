package soc.athara.app.modules.partner.location.ui

import android.annotation.SuppressLint
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.geometry.LatLng

/** Where the map looks, shared by the flat (native) and 3D (web) maps so switching keeps the view. */
internal data class MapCamera(val lat: Double, val lng: Double, val zoom: Double, val bearing: Double = 0.0)

internal val MapCameraSaver = listSaver<MapCamera?, Double>(
    save = { c -> if (c == null) emptyList() else listOf(c.lat, c.lng, c.zoom, c.bearing) },
    restore = { if (it.size == 4) MapCamera(it[0], it[1], it[2], it[3]) else null },
)

/** Lets the screen drive the web map (fly to, locate) without owning the WebView. */
internal class TerrainMapController {
    internal var webView: WebView? = null

    fun flyTo(lat: Double, lng: Double, zoom: Double) = run("window.partner && window.partner.flyTo($lat, $lng, $zoom)")
    fun locate() = run("window.partner && window.partner.locate()")

    internal fun run(js: String) {
        webView?.evaluateJavascript(js, null)
    }
}

/** What the page calls (on a WebView thread); everything is handed to the main thread. */
private class TerrainBridge(
    private val onReady: () -> Unit,
    private val onError: () -> Unit,
    private val onCamera: (MapCamera) -> Unit,
    private val onLog: (String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface fun onReady() { main.post { onReady.invoke() } }
    @JavascriptInterface fun onLog(message: String) { Log.w(TAG, message); main.post { onLog.invoke(message) } }
    @JavascriptInterface fun onError() { main.post { onError.invoke() } }
    @JavascriptInterface fun onCamera(lat: Double, lng: Double, zoom: Double, bearing: Double) {
        main.post { onCamera.invoke(MapCamera(lat, lng, zoom, bearing)) }
    }
}

private const val TAG = "Terrain3D"

/** Shows a log of the 3D page on top of the map. Turn off once the 3D view works. */
private const val SHOW_DEBUG_PANEL = true
private const val LOAD_TIMEOUT_MS = 20_000L
private const val PAGE_ASSET = "partner_terrain_map.html"
private const val PAGE_ORIGIN = "https://partner.athara.app/"

/**
 * The 3D map: MapLibre GL JS in a WebView (the native SDK cannot draw real terrain yet). Terrain, sky, lighting, height-coloured
 * buildings and contour lines live in assets/[PAGE_ASSET]. [onUnavailable] fires when the page or its scripts cannot load
 * (e.g. offline), so the caller can fall back to the flat map.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun Terrain3DMap(
    controller: TerrainMapController,
    startCamera: MapCamera?,
    markers: List<LatLng>,
    accent: Color,
    onCamera: (MapCamera) -> Unit,
    onUnavailable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var ready by remember { mutableStateOf(false) }
    val currentOnCamera by rememberUpdatedState(onCamera)
    val currentOnUnavailable by rememberUpdatedState(onUnavailable)

    // On-screen log for debugging without adb (screenshot it). Set SHOW_DEBUG_PANEL to false to remove.
    val logs = remember { mutableStateListOf<String>() }
    var showPanel by remember { mutableStateOf(SHOW_DEBUG_PANEL) }
    fun addLog(message: String) {
        logs.add(message.take(220))
        while (logs.size > 14) logs.removeAt(0)
    }

    val webView = remember {
        val bridge = TerrainBridge(
            onReady = { ready = true },
            onError = { currentOnUnavailable() },
            onCamera = { currentOnCamera(it) },
            onLog = { addLog(it) },
        )
        val start = startCamera ?: MapCamera(0.0, 0.0, 1.0)
        val init = JSONObject()
            .put("lat", start.lat).put("lng", start.lng).put("zoom", start.zoom).put("bearing", start.bearing)
            .put("accent", String.format(java.util.Locale.ROOT, "#%06X", 0xFFFFFF and accent.toArgb()))
        val html = context.assets.open(PAGE_ASSET).bufferedReader().use { it.readText() }.replace("__INIT__", init.toString())

        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            setBackgroundColor(0xFFDFE6EE.toInt())
            // The page's locate-me uses navigator.geolocation; the app permission is requested by the screen beforehand.
            if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) WebView.setWebContentsDebuggingEnabled(true)
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                    Log.w(TAG, "${m.message()} (${m.sourceId()}:${m.lineNumber()})")
                    addLog("${m.message()} (line ${m.lineNumber()})")
                    return true
                }
                override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                    callback.invoke(origin, true, false)
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) currentOnUnavailable()
                }
            }
            addJavascriptInterface(bridge, "AndroidBridge")
            loadDataWithBaseURL(PAGE_ORIGIN, html, "text/html", "utf-8", null)
        }
    }

    DisposableEffect(webView, lifecycle) {
        controller.webView = webView
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> webView.onResume()
                Lifecycle.Event.ON_PAUSE -> webView.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (controller.webView === webView) controller.webView = null
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.removeJavascriptInterface("AndroidBridge")
            webView.stopLoading()
            webView.destroy()
        }
    }

    // Never leave the person on a blank screen: if the page has not come up, say so and go back to the flat map.
    LaunchedEffect(webView) {
        kotlinx.coroutines.delay(LOAD_TIMEOUT_MS)
        if (!ready) {
            Log.w(TAG, "3D map not ready after ${LOAD_TIMEOUT_MS}ms")
            currentOnUnavailable()
        }
    }

    LaunchedEffect(ready, markers) {
        if (!ready) return@LaunchedEffect
        val arr = JSONArray()
        markers.forEach { arr.put(JSONObject().put("lat", it.latitude).put("lng", it.longitude)) }
        webView.evaluateJavascript("window.partner.setMarkers($arr)", null)
    }
    LaunchedEffect(ready) { if (ready) addLog("[app] page ready") }
    LaunchedEffect(Unit) { addLog("[app] loading page, GL JS 5.6.0 from unpkg") }

    Box(modifier) {
        AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
        if (showPanel) {
            Column(
                Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color(0xCC000000)).clickable { showPanel = false }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text("3D debug (tap to hide)  ready=$ready", color = Color(0xFFFFD54F), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                logs.forEach { Text(it, color = Color.White, fontSize = 9.sp, lineHeight = 11.sp, fontFamily = FontFamily.Monospace) }
            }
        }
    }
}
