package soc.athara.app.modules.partner.location

import androidx.annotation.StringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.geometry.LatLng
import soc.athara.app.modules.partner.R
import soc.athara.app.modules.partner.location.search.PlaceCategory
import soc.athara.app.modules.partner.location.search.SearchPipeline
import soc.athara.app.modules.partner.location.search.SearchResult
import kotlin.coroutines.cancellation.CancellationException

internal data class PickerUiState(
    val query: String = "",
    /** Chips switched on; the search only returns these kinds of place. All on by default. */
    val categories: Set<PlaceCategory> = PlaceCategory.entries.toSet(),
    val results: List<SearchResult> = emptyList(),
    /** The shortlist, in the order added; the first is the main location. Each has a pin on the map. */
    val places: List<PlaceSelection> = emptyList(),
)

/** One-shot effects the UI must perform exactly once. */
internal sealed interface PickerEvent {
    data class ShowMessage(@StringRes val resId: Int, val formatArgs: List<Any> = emptyList(), val long: Boolean = false) : PickerEvent
    data class FlyTo(val target: LatLng, val zoom: Double) : PickerEvent
}

/**
 * State and search for the map step. A plain holder (not a ViewModel) so every opening of the step starts fresh; [scope] is the
 * composition's scope, so a search in flight is cancelled when the step closes.
 */
internal class PlacePickerState(private val scope: CoroutineScope, initial: List<PlaceSelection> = emptyList()) {

    private val _state = MutableStateFlow(PickerUiState(places = initial))
    val state: StateFlow<PickerUiState> = _state.asStateFlow()

    private val _events = Channel<PickerEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var searchJob: Job? = null

    /** Live, as-you-type search, debounced so keystrokes don't each hit the network. */
    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query) }
        scheduleSearch(debounceMs = SEARCH_DEBOUNCE_MS)
    }

    /** Explicit submit (IME action): no debounce. */
    fun onSearchSubmit() = scheduleSearch(debounceMs = 0)

    /** Switches a chip on or off. At least one stays on, so the search always has something to look for. */
    fun onToggleCategory(category: PlaceCategory) {
        val current = _state.value.categories
        val next = if (category in current) current - category else current + category
        if (next.isEmpty()) return
        _state.update { it.copy(categories = next) }
        scheduleSearch(debounceMs = 0)
    }

    /** A tapped search result joins the shortlist (once) and the map flies to it. */
    fun onResultSelected(result: SearchResult) {
        searchJob?.cancel()
        val place = PlaceSelection(result.fullName, result.latLng.latitude, result.latLng.longitude)
        _state.update { it.copy(query = "", results = emptyList(), places = it.places.addedOnce(place)) }
        _events.trySend(PickerEvent.FlyTo(result.latLng, zoomFor(result.category)))
    }

    /** The x on a shortlist row: the place and its pin go away. */
    fun onRemovePlace(place: PlaceSelection) {
        _state.update { it.copy(places = it.places - place) }
    }

    fun onLocationPermissionDenied() {
        _events.trySend(PickerEvent.ShowMessage(R.string.partner_loc_permission_denied, long = true))
    }

    private fun scheduleSearch(debounceMs: Long) {
        searchJob?.cancel()
        val query = _state.value.query.trim()
        val categories = _state.value.categories

        if (query.isEmpty()) {
            _state.update { it.copy(results = emptyList()) }
            return
        }

        searchJob = scope.launch {
            if (debounceMs > 0) delay(debounceMs)
            try {
                val results = withContext(Dispatchers.IO) { SearchPipeline.search(query, categories) }
                _state.update { it.copy(results = results) }
                if (results.isEmpty()) _events.trySend(PickerEvent.ShowMessage(R.string.partner_loc_no_results, listOf(query)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.trySend(PickerEvent.ShowMessage(R.string.partner_loc_search_error, long = true))
            }
        }
    }

    private fun zoomFor(category: PlaceCategory): Double = when (category) {
        PlaceCategory.COUNTRY -> 4.0
        PlaceCategory.PROVINCE -> 7.0
        PlaceCategory.CITY -> 11.0
    }

    private companion object {
        // Nominatim asks for at most one request per second, and a search can make up to three.
        const val SEARCH_DEBOUNCE_MS = 600L
    }
}

/** Roughly the same spot: within about 10 m, so tapping a result twice does not shortlist it twice. */
private fun PlaceSelection.isSameSpot(other: PlaceSelection): Boolean =
    kotlin.math.abs(latitude - other.latitude) < 0.0001 && kotlin.math.abs(longitude - other.longitude) < 0.0001

private fun List<PlaceSelection>.addedOnce(place: PlaceSelection): List<PlaceSelection> =
    if (any { it.isSameSpot(place) }) this else this + place
