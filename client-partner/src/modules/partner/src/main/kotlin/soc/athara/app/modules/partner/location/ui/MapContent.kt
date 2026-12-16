package soc.athara.app.modules.partner.location.ui

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import soc.athara.app.modules.partner.R

private const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
private const val MARKERS_SOURCE_ID = "dropped-markers-source"
private const val MARKERS_LAYER_ID = "dropped-markers-layer"
private const val PIN_ICON_ID = "pin-icon"

/**
 * Hosts the MapLibre [MapView] inside Compose (MapLibre has no first-party Compose API, so this wraps the View), forwards
 * lifecycle, and mirrors Compose state (pins) onto a GeoJSON source. The map is view-only: places are added by search.
 */
@Composable
internal fun MapContent(
    droppedMarkers: List<LatLng>,
    /** Where to open; the world view when null. */
    startCamera: MapCamera?,
    onCameraIdle: (MapCamera) -> Unit,
    onMapReady: (MapLibreMap) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Must run before the first MapView is created.
    val mapView = remember {
        MapLibre.getInstance(context.applicationContext)
        MapView(context)
    }

    val currentOnCameraIdle by rememberUpdatedState(onCameraIdle)
    var markerSource by remember { mutableStateOf<GeoJsonSource?>(null) }
    val currentOnMapReady by rememberUpdatedState(onMapReady)

    DisposableEffect(mapView, lifecycle) {
        mapView.onCreate(Bundle())
        mapView.getMapAsync { m ->
            m.cameraPosition = startCamera
                ?.let { CameraPosition.Builder().target(LatLng(it.lat, it.lng)).zoom(it.zoom).bearing(it.bearing).build() }
                ?: CameraPosition.Builder().target(LatLng(0.0, 0.0)).zoom(1.0).build()
            m.addOnCameraIdleListener {
                val p = m.cameraPosition
                p.target?.let { t -> currentOnCameraIdle(MapCamera(t.latitude, t.longitude, p.zoom, p.bearing)) }
            }
            m.setStyle(STYLE_URL) { style ->
                markerSource = style.addPinLayer(context, MARKERS_SOURCE_ID, MARKERS_LAYER_ID, PIN_ICON_ID, R.drawable.partner_loc_ic_marker_pin)
            }
            currentOnMapReady(m)
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        // Composition may start after the host is already STARTED/RESUMED.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStart()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()

        val callbacks = object : ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            override fun onLowMemory() = mapView.onLowMemory()
            override fun onTrimMemory(level: Int) = Unit
        }
        context.registerComponentCallbacks(callbacks)

        onDispose {
            lifecycle.removeObserver(observer)
            context.unregisterComponentCallbacks(callbacks)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(markerSource, droppedMarkers) {
        markerSource?.setGeoJson(pointsGeoJson(droppedMarkers))
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private fun Style.addPinLayer(context: Context, sourceId: String, layerId: String, iconId: String, @DrawableRes drawable: Int): GeoJsonSource {
    addImage(iconId, bitmapFromDrawable(context, drawable))
    val source = GeoJsonSource(sourceId, pointsGeoJson(emptyList()))
    addSource(source)
    addLayer(
        SymbolLayer(layerId, sourceId).withProperties(
            PropertyFactory.iconImage(iconId),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
        ),
    )
    return source
}

private fun bitmapFromDrawable(context: Context, @DrawableRes res: Int): Bitmap {
    val drawable = ContextCompat.getDrawable(context, res)!!
    val bitmap = Bitmap.createBitmap(drawable.intrinsicWidth.coerceAtLeast(1), drawable.intrinsicHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bitmap
}

/** Hand-builds a GeoJSON FeatureCollection so no extra GeoJSON dependency is needed. */
private fun pointsGeoJson(points: List<LatLng>): String {
    val features = JSONArray()
    for (p in points) {
        features.put(
            JSONObject().put("type", "Feature")
                .put("geometry", JSONObject().put("type", "Point").put("coordinates", JSONArray().put(p.longitude).put(p.latitude)))
                .put("properties", JSONObject()),
        )
    }
    return JSONObject().put("type", "FeatureCollection").put("features", features).toString()
}
