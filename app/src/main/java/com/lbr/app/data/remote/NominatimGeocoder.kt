package com.lbr.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

data class GeocodeResult(
    val displayName: String,
    val shortName: String,
    val lat: Double,
    val lng: Double
)

/**
 * Keyless place search via OpenStreetMap Nominatim with proper User-Agent header.
 */
@Singleton
class NominatimGeocoder @Inject constructor(
    private val client: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun search(query: String, limit: Int = 6): Result<List<GeocodeResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = query.trim()
            if (trimmed.length < 2) return@runCatching emptyList()
            val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
            val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=$limit&addressdetails=1&q=$encoded"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "LBR-Android/1.0.0 (location-reminder-app)")
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Geocoding HTTP ${resp.code}")
                val raw = resp.body?.string().orEmpty()
                val arr = json.parseToJsonElement(raw).jsonArray
                arr.mapNotNull { el ->
                    val obj = el.jsonObject
                    val lat = obj["lat"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                    val lon = obj["lon"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                    val display = obj["display_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val shortName = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: display.substringBefore(",").trim().ifBlank { trimmed }
                    GeocodeResult(displayName = display, shortName = shortName, lat = lat, lng = lon)
                }
            }
        }
    }
}
