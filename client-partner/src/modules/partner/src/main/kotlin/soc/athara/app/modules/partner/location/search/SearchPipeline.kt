package soc.athara.app.modules.partner.location.search

/**
 * Place search limited to countries, cities and provinces. Blocking: call from Dispatchers.IO.
 *
 * Runs one Nominatim request per requested category (Nominatim can restrict a request to a single
 * feature type), so only the categories switched on in the chips cost a request. Results come
 * back ordered countries, provinces, cities, without repeats.
 */
internal object SearchPipeline {

    fun search(rawQuery: String, categories: Set<PlaceCategory>): List<SearchResult> {
        val query = rawQuery.trim()
        if (query.isEmpty() || categories.isEmpty()) return emptyList()

        val results = mutableListOf<SearchResult>()
        for (category in listOf(PlaceCategory.COUNTRY, PlaceCategory.PROVINCE, PlaceCategory.CITY)) {
            if (category in categories) results += NominatimClient.search(query, category)
        }
        return results.distinctBy { it.fullName to it.category }
    }
}
