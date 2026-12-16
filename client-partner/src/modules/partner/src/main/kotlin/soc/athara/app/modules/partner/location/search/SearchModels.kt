package soc.athara.app.modules.partner.location.search

import org.maplibre.android.geometry.LatLng

/** The only kinds of place the search returns. Provinces cover states, regions, prefectures, etc. */
internal enum class PlaceCategory { COUNTRY, CITY, PROVINCE }

internal data class SearchResult(
    /** Main name, e.g. "Cebu City". */
    val label: String,
    /** What the place belongs to, e.g. "Cebu, Philippines"; null for countries. */
    val subtitle: String?,
    val latLng: LatLng,
    val category: PlaceCategory,
) {
    /** Name saved for the place, with its hierarchy: "Cebu City, Cebu, Philippines". */
    val fullName: String get() = if (subtitle.isNullOrBlank()) label else "$label, $subtitle"
}
