package soc.athara.app.modules.partner.location

import org.json.JSONArray
import org.json.JSONObject

/** A place picked on the map. [name] carries its hierarchy, e.g. "Cebu City, Cebu, Philippines". */
internal data class PlaceSelection(val name: String, val latitude: Double, val longitude: Double)

internal fun List<PlaceSelection>.toJsonArray(): JSONArray = JSONArray().also { arr ->
    forEach { arr.put(JSONObject().put("name", it.name).put("latitude", it.latitude).put("longitude", it.longitude)) }
}

internal fun List<PlaceSelection>.toJsonString(): String = toJsonArray().toString()

/** Reads what [toJsonArray] wrote; entries that are not complete places are skipped. Null or bad input gives an empty list. */
internal fun placesFromJson(array: JSONArray?): List<PlaceSelection> {
    if (array == null) return emptyList()
    return (0 until array.length()).mapNotNull { i ->
        val o = array.optJSONObject(i) ?: return@mapNotNull null
        val name = o.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        if (!o.has("latitude") || !o.has("longitude")) return@mapNotNull null
        PlaceSelection(name, o.getDouble("latitude"), o.getDouble("longitude"))
    }
}

internal fun placesFromJson(json: String?): List<PlaceSelection> =
    runCatching { placesFromJson(JSONArray(json.orEmpty())) }.getOrDefault(emptyList())
