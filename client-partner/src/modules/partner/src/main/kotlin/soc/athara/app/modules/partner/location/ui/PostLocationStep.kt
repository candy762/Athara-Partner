package soc.athara.app.modules.partner.location.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.maps.MapLibreMap
import soc.athara.app.modules.partner.R
import soc.athara.app.modules.partner.home.components.PartnerColors
import soc.athara.app.modules.partner.location.PlacePickerState
import soc.athara.app.modules.partner.location.PlaceSelection
import soc.athara.app.modules.partner.location.PickerEvent
import soc.athara.app.modules.partner.location.search.PlaceCategory
import soc.athara.app.modules.partner.location.search.SearchResult

private val FabSize = 48.dp

/**
 * Step 2 of the Add post flow: a full-screen map with the search, the shortlist of chosen places and the Publish button on a
 * panel at the bottom. [onPublish] gets the shortlist (first = main location; empty when none was added, so the caller falls
 * back to the profile location); [onBack] returns to step 1 without losing it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PostLocationStep(
    onBack: () -> Unit,
    onPublish: (List<PlaceSelection>) -> Unit,
    modifier: Modifier = Modifier,
    /** Shown under the shortlist while it is empty, naming the location the post gets instead. Blank hides it. */
    fallbackLocation: String = "",
    /** Places already chosen (Edit post). The map opens on the first one. */
    initialPlaces: List<PlaceSelection> = emptyList(),
    @StringRes publishLabel: Int = R.string.partner_add_post_publish,
    @StringRes stepLabel: Int = R.string.partner_add_post_step2,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val picker = remember { PlacePickerState(scope, initialPlaces) }
    val state by picker.state.collectAsState()
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var panelHeightPx by remember { mutableIntStateOf(0) }
    var is3D by rememberSaveable { mutableStateOf(false) }
    // One camera for both maps, so switching 2D/3D keeps the view. Edit post opens on the post's first place.
    var camera by rememberSaveable(stateSaver = MapCameraSaver) {
        mutableStateOf(initialPlaces.firstOrNull()?.let { MapCamera(it.latitude, it.longitude, 12.0) })
    }
    val terrain = remember { TerrainMapController() }

    fun toggle3D() {
        if (!is3D) {
            // Buildings only appear from about zoom 15: zoom in on the latest place (or where the map is) when further out.
            val c = camera
            val focus = state.places.lastOrNull()
            if (c == null || c.zoom < 14.5) {
                camera = when {
                    focus != null -> MapCamera(focus.latitude, focus.longitude, 15.5, c?.bearing ?: 0.0)
                    c != null -> c.copy(zoom = 15.5)
                    else -> null
                }
            }
            map = null // the native map leaves composition
        }
        is3D = !is3D
    }

    @SuppressLint("MissingPermission")
    fun enableLocation() {
        if (is3D) { terrain.locate(); return }
        val m = map ?: return
        val style = m.style ?: return
        val lc = m.locationComponent
        if (!lc.isLocationComponentActivated) {
            lc.activateLocationComponent(
                LocationComponentActivationOptions.builder(context, style)
                    .locationComponentOptions(LocationComponentOptions.builder(context).pulseEnabled(true).build())
                    .useDefaultLocationEngine(true)
                    .build(),
            )
        }
        lc.isLocationComponentEnabled = true
        lc.cameraMode = CameraMode.TRACKING
        lc.lastKnownLocation?.let {
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.latitude, it.longitude), 15.0), 1200)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) enableLocation() else picker.onLocationPermissionDenied()
    }

    fun onLocateClicked() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            enableLocation()
        } else {
            if (activity?.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) == true) {
                Toast.makeText(context, R.string.partner_loc_permission_rationale, Toast.LENGTH_LONG).show()
            }
            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    // The panel covers the bottom of the screen: keep the camera's center in the part that shows.
    LaunchedEffect(map, panelHeightPx) { map?.setPadding(0, 0, 0, panelHeightPx) }

    // One-shot effects: toasts and camera moves.
    LaunchedEffect(picker, map) {
        picker.events.collect { event ->
            when (event) {
                is PickerEvent.ShowMessage -> Toast.makeText(
                    context, context.getString(event.resId, *event.formatArgs.toTypedArray()),
                    if (event.long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT,
                ).show()
                is PickerEvent.FlyTo ->
                    if (is3D) terrain.flyTo(event.target.latitude, event.target.longitude, maxOf(event.zoom, 12.0))
                    else map?.animateCamera(CameraUpdateFactory.newLatLngZoom(event.target, event.zoom), 1200)
            }
        }
    }

    val panelShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    Box(
        modifier.fillMaxSize().background(PartnerColors.base)
            // Swallows taps so nothing underneath (the step 1 form) reacts.
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = {}),
    ) {
        val markers = state.places.map { LatLng(it.latitude, it.longitude) }
        if (is3D) {
            Terrain3DMap(
                controller = terrain, startCamera = camera, markers = markers,
                accent = PartnerColors.accent,
                onCamera = { camera = it },
                onUnavailable = {
                    Toast.makeText(context, R.string.partner_loc_3d_unavailable, Toast.LENGTH_LONG).show()
                    is3D = false
                },
                // The web map ends where the bottom panel starts, so its center is the visible center (no map-side padding).
                modifier = Modifier.fillMaxSize().padding(bottom = with(androidx.compose.ui.platform.LocalDensity.current) { panelHeightPx.toDp() }),
            )
        } else {
            MapContent(
                droppedMarkers = markers, startCamera = camera, onCameraIdle = { camera = it },
                onMapReady = { map = it }, modifier = Modifier.fillMaxSize(),
            )
        }

        // Top bar: back button and the step label, floating on the map.
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(44.dp).shadow(4.dp, CircleShape).background(PartnerColors.cardSurface, CircleShape)
                    .clip(CircleShape).clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.partner_back),
                    tint = PartnerColors.textPrimary,
                )
            }
            Text(
                stringResource(stepLabel),
                color = PartnerColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.shadow(4.dp, RoundedCornerShape(50)).background(PartnerColors.cardSurface, RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }

        // Locate-me button, riding on top of the panel.
        val panelDp = with(androidx.compose.ui.platform.LocalDensity.current) { panelHeightPx.toDp() }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = panelDp + 16.dp).size(FabSize)
                .shadow(6.dp, CircleShape).background(PartnerColors.cardSurface, CircleShape).clip(CircleShape)
                .clickable(role = Role.Button, onClick = ::onLocateClicked),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.partner_loc_ic_my_location), stringResource(R.string.partner_loc_cd_locate_me),
                tint = PartnerColors.accent,
            )
        }

        // 2D / 3D toggle, above the locate-me button.
        Box(
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = panelDp + 16.dp + FabSize + 12.dp).size(FabSize)
                .shadow(6.dp, CircleShape).background(if (is3D) PartnerColors.accent else PartnerColors.cardSurface, CircleShape).clip(CircleShape)
                .clickable(role = Role.Button, onClick = ::toggle3D),
            contentAlignment = Alignment.Center,
        ) {
            val onAccentIcon = if (PartnerColors.isDark) Color(0xFF0F1415) else Color.White
            Text(
                stringResource(if (is3D) R.string.partner_loc_view_2d else R.string.partner_loc_view_3d),
                color = if (is3D) onAccentIcon else PartnerColors.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { contentDescription = context.getString(if (is3D) R.string.partner_loc_cd_view_2d else R.string.partner_loc_cd_view_3d) },
            )
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding()
                .shadow(12.dp, panelShape).clip(panelShape).background(PartnerColors.cardSurface)
                .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                .onSizeChanged { panelHeightPx = it.height }
                .padding(top = 18.dp, bottom = 16.dp),
        ) {
            Text(
                stringResource(R.string.partner_loc_title), color = PartnerColors.textPrimary,
                fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp),
            )
            Column(
                Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp).padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PanelContent(
                    query = state.query, categories = state.categories, results = state.results, places = state.places,
                    fallbackLocation = fallbackLocation,
                    onQueryChange = picker::onQueryChange, onSearchSubmit = picker::onSearchSubmit,
                    onToggleCategory = picker::onToggleCategory, onResultClick = picker::onResultSelected,
                    onRemovePlace = picker::onRemovePlace,
                )
            }
            val onAccent = if (PartnerColors.isDark) Color(0xFF0F1415) else Color.White
            Box(
                Modifier.padding(horizontal = 20.dp).padding(top = 14.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp)).background(PartnerColors.accent)
                    .clickable(role = Role.Button, onClick = { onPublish(state.places) })
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(publishLabel), color = onAccent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PanelContent(
    query: String,
    categories: Set<PlaceCategory>,
    results: List<SearchResult>,
    places: List<PlaceSelection>,
    fallbackLocation: String,
    onQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onToggleCategory: (PlaceCategory) -> Unit,
    onResultClick: (SearchResult) -> Unit,
    onRemovePlace: (PlaceSelection) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    SearchField(
        value = query, onValueChange = onQueryChange,
        placeholder = stringResource(R.string.partner_loc_search_hint),
        onSearch = { focusManager.clearFocus(); onSearchSubmit() },
    )
    CategoryChips(selected = categories, onToggle = onToggleCategory)

    if (results.isNotEmpty()) {
        Column {
            results.forEach { result -> ResultRow(result) { focusManager.clearFocus(); onResultClick(result) } }
        }
    }

    if (places.isEmpty()) {
        if (results.isEmpty()) {
            Text(stringResource(R.string.partner_loc_pick_hint), color = PartnerColors.textSecondary, fontSize = 13.sp)
            if (fallbackLocation.isNotBlank()) {
                Text(
                    stringResource(R.string.partner_loc_fallback, fallbackLocation),
                    color = PartnerColors.textSecondary, fontSize = 13.sp,
                )
            }
        }
    } else {
        Text(
            pluralShortlist(places.size), color = PartnerColors.textSecondary, fontSize = 12.sp,
        )
        Column {
            places.forEachIndexed { index, place -> ShortlistRow(place, main = index == 0, onRemove = { onRemovePlace(place) }) }
        }
    }
}

@Composable
private fun pluralShortlist(count: Int): String = stringResource(R.string.partner_loc_shortlist_title, count)

@Composable
private fun SearchField(value: String, onValueChange: (String) -> Unit, placeholder: String, onSearch: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(PartnerColors.surfaceMuted).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.partner_loc_ic_search), stringResource(R.string.partner_loc_cd_search),
            tint = PartnerColors.textSecondary, modifier = Modifier.size(22.dp),
        )
        Box(Modifier.weight(1f).padding(start = 10.dp)) {
            if (value.isEmpty()) Text(placeholder, color = PartnerColors.textSecondary, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = value, onValueChange = onValueChange, singleLine = true,
                textStyle = TextStyle(color = PartnerColors.textPrimary, fontSize = 16.sp),
                cursorBrush = SolidColor(PartnerColors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Countries | Cities | Provinces: any mix can be on (all by default); the search returns only those. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryChips(selected: Set<PlaceCategory>, onToggle: (PlaceCategory) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(PlaceCategory.COUNTRY, PlaceCategory.CITY, PlaceCategory.PROVINCE).forEach { category ->
            FilterChip(
                selected = category in selected,
                onClick = { onToggle(category) },
                label = { Text(stringResource(category.chipLabel())) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = PartnerColors.accent.copy(alpha = 0.16f),
                    selectedLabelColor = PartnerColors.accent,
                ),
            )
        }
    }
}

private fun PlaceCategory.chipLabel(): Int = when (this) {
    PlaceCategory.COUNTRY -> R.string.partner_loc_category_countries
    PlaceCategory.CITY -> R.string.partner_loc_category_cities
    PlaceCategory.PROVINCE -> R.string.partner_loc_category_provinces
}

private fun PlaceCategory.tint(): Color = when (this) {
    PlaceCategory.COUNTRY -> Color(0xFFE1483C)
    PlaceCategory.PROVINCE -> Color(0xFF2F6FED)
    PlaceCategory.CITY -> Color(0xFF1B9E5A)
}

@Composable
private fun ShortlistRow(place: PlaceSelection, main: Boolean, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        PinBadge(tint = PartnerColors.accent)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                place.name, color = PartnerColors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (main) Text(stringResource(R.string.partner_loc_main_place), color = PartnerColors.accent, fontSize = 12.sp)
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(40.dp)) {
            Icon(
                painterResource(R.drawable.partner_loc_ic_close), stringResource(R.string.partner_loc_cd_remove_place, place.name),
                tint = PartnerColors.textSecondary, modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun PinBadge(tint: Color) {
    Box(Modifier.size(36.dp).background(PartnerColors.surfaceMuted, CircleShape), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.partner_loc_ic_result_pin), null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun ResultRow(result: SearchResult, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PinBadge(tint = result.category.tint())
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                result.label, color = PartnerColors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (!result.subtitle.isNullOrBlank()) {
                Text(result.subtitle, color = PartnerColors.textSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
