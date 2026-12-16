package soc.athara.app.modules.partner.location.search

import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.geometry.LatLng
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Free, key-less place search via OpenStreetMap's Nominatim API. */
internal object NominatimClient {

    /**
     * Places of one [category] matching [query]. Nominatim's `featureType` keeps a request to that
     * kind of place (country, state/province/region, city), so streets and businesses never show up.
     */
    fun search(query: String, category: PlaceCategory, limit: Int = 5): List<SearchResult> {
        val featureType = when (category) {
            PlaceCategory.COUNTRY -> "country"
            PlaceCategory.PROVINCE -> "state"
            PlaceCategory.CITY -> "city"
        }
        val encoded = URLEncoder.encode(query, "UTF-8")
        val urlStr = "https://nominatim.openstreetmap.org/search?format=json&limit=$limit" +
            "&addressdetails=1&featureType=$featureType&q=$encoded"

        val connection = URL(urlStr).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("User-Agent", "AtharaPartner/1.0 (partner app place search)")

            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Nominatim HTTP ${connection.responseCode}")
            }

            val body = connection.inputStream.bufferedReader().use { it.readText() }
            return parseResults(JSONArray(body), category)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseResults(results: JSONArray, category: PlaceCategory): List<SearchResult> {
        val out = mutableListOf<SearchResult>()
        for (i in 0 until results.length()) {
            val obj = results.getJSONObject(i)
            val lat = obj.optString("lat").toDoubleOrNull() ?: continue
            val lon = obj.optString("lon").toDoubleOrNull() ?: continue
            val address = obj.optJSONObject("address")
            val displayName = obj.optString("display_name")

            val country = address?.text("country")
            // The province-level name, whichever key the country uses for it.
            val province = address?.firstText("province", "state", "region", "state_district")
            val name = obj.optString("name").takeIf { it.isNotBlank() }
                ?: displayName.substringBefore(",").trim().takeIf { it.isNotBlank() }
                ?: continue

            // Hierarchy above the place: city -> province, country; province -> country; country -> none.
            val parents = when (category) {
                PlaceCategory.CITY -> listOfNotNull(province, country)
                PlaceCategory.PROVINCE -> listOfNotNull(country)
                PlaceCategory.COUNTRY -> emptyList()
            }.filter { it != name }.distinct()

            out.add(SearchResult(name, parents.joinToString(", ").ifBlank { null }, LatLng(lat, lon), category))
        }
        return out
    }

    private fun JSONObject.text(key: String): String? = optString(key).takeIf { it.isNotBlank() }

    private fun JSONObject.firstText(vararg keys: String): String? = keys.firstNotNullOfOrNull { text(it) }
}
