package com.zeetech.petrolmap.fuelpricesuk.data.network

import com.zeetech.petrolmap.fuelpricesuk.data.model.FuelType
import com.zeetech.petrolmap.fuelpricesuk.data.model.SortMode
import com.zeetech.petrolmap.fuelpricesuk.data.model.Station
import com.zeetech.petrolmap.fuelpricesuk.data.model.StationAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class LiveForecourtDetails(
    val slug: String,
    val prices: Map<String, Double>,
    val fuelUpdatedDates: Map<String, String>,
    val latestUpdated: String
)

sealed class StationsResult {
    data class Success(
        val stations: List<Station>,
        val isCached: Boolean,
        val isUk: Boolean,
        val attribution: String,
        val fetchedAt: String,
        val minPrice: Double?,
        val maxPrice: Double?,
        val avgPrice: Double?
    ) : StationsResult()

    data class Error(val message: String, val isNetworkError: Boolean) : StationsResult()
}

object PetrolMapApiClient {
    // High-Efficiency Edge Proxy Gateway (Cloudflare Workers)
    private const val WORKER_URL = "https://petrol-hunt-api-production.petrol-hunt.workers.dev"

    val sharedHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    // Solution 3: In-Memory Client Union Caching
    // Guarantees monotonic station inclusion across radius expansion:
    // stations(2) ⊆ stations(5) ⊆ stations(10) ⊆ stations(15) ⊆ stations(20) ⊆ stations(25)
    private val cacheMutex = Mutex()
    private val sessionStationsCache = mutableMapOf<FuelType, MutableMap<String, Station>>()
    private var cachedAnchorLat: Double? = null
    private var cachedAnchorLng: Double? = null

    suspend fun getNearbyStations(
        latitude: Double,
        longitude: Double,
        fuel: FuelType,
        radiusMiles: Int,
        sort: SortMode,
        forceRefresh: Boolean = false
    ): StationsResult = withContext(Dispatchers.IO) {

        // Check UK coordinates: latitude 49.5 to 61.5, longitude -9.5 to 2.5
        val inUk = latitude in 49.5..61.5 && longitude in -9.5..2.5
        if (!inUk) {
            cacheMutex.withLock {
                sessionStationsCache.clear()
                cachedAnchorLat = null
                cachedAnchorLng = null
            }
            return@withContext StationsResult.Success(
                stations = emptyList(),
                isCached = false,
                isUk = false,
                attribution = "Prices sourced via Fuel Finder & CMA Open Data Scheme",
                fetchedAt = "",
                minPrice = null,
                maxPrice = null,
                avgPrice = null
            )
        }

        // Reset session cache if user moved beyond 25 miles from anchor
        cacheMutex.withLock {
            val anchorLat = cachedAnchorLat
            val anchorLng = cachedAnchorLng
            val distanceToAnchor = if (anchorLat != null && anchorLng != null) {
                haversine(anchorLat, anchorLng, latitude, longitude)
            } else {
                Double.MAX_VALUE
            }
            if (distanceToAnchor > 25.0) {
                sessionStationsCache.clear()
                cachedAnchorLat = latitude
                cachedAnchorLng = longitude
            }
        }

        val refreshParam = if (forceRefresh) "&refresh=true" else ""
        val cacheBuster = if (forceRefresh) "&_t=${System.currentTimeMillis()}" else ""
        val workerUrl = "$WORKER_URL/v1/stations?lat=$latitude&lng=$longitude&fuel=${fuel.code}&radius=$radiusMiles&sort=${sort.code}$refreshParam$cacheBuster"

        val request = Request.Builder()
            .url(workerUrl)
            .header("User-Agent", "PetrolMapUK/${com.zeetech.petrolmap.fuelpricesuk.BuildConfig.VERSION_NAME} (Android Mobile App; en-GB)")
            .header("Accept", "application/json")
            .build()

        try {
            sharedHttpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string()
                val isEdgeCached = response.header("X-Edge-Cache") == "HIT"

                if (!response.isSuccessful || responseBody == null) {
                    return@withContext StationsResult.Error(
                        message = "Service temporarily unavailable (HTTP ${response.code}). Please try again.",
                        isNetworkError = false
                    )
                }

                val json = JSONObject(responseBody)
                if (!json.optBoolean("success", false)) {
                    val serverMsg = json.optString("error", "").ifBlank { "Unable to load fuel prices." }
                    return@withContext StationsResult.Error(
                        message = serverMsg,
                        isNetworkError = false
                    )
                }

                val isUkResp = json.optBoolean("isUk", true)
                if (!isUkResp) {
                    return@withContext StationsResult.Success(
                        stations = emptyList(),
                        isCached = isEdgeCached,
                        isUk = false,
                        attribution = json.optString("attribution", "Prices sourced via Fuel Finder & CMA Open Data Scheme"),
                        fetchedAt = json.optString("fetchedAt", ""),
                        minPrice = null,
                        maxPrice = null,
                        avgPrice = null
                    )
                }

                val incomingStations = parseStationsArray(json.optJSONArray("stations"), fuel)

                // Synchronized union merge + radius filter
                val candidateStations = cacheMutex.withLock {
                    val fuelCache = sessionStationsCache.getOrPut(fuel) { mutableMapOf() }
                    if (forceRefresh) {
                        fuelCache.clear()
                        cachedAnchorLat = latitude
                        cachedAnchorLng = longitude
                    }

                    for (st in incomingStations) {
                        val key = if (st.slug.isNotBlank()) st.slug else "${st.latitude}_${st.longitude}"
                        val existing = fuelCache[key]
                        if (existing == null) {
                            fuelCache[key] = st
                        } else {
                            val mergedPrices = existing.prices.toMutableMap().apply { putAll(st.prices) }
                            val mergedDates = existing.fuelUpdatedDates.toMutableMap().apply { putAll(st.fuelUpdatedDates) }
                            fuelCache[key] = st.copy(
                                prices = mergedPrices,
                                fuelUpdatedDates = mergedDates
                            )
                        }
                    }

                    fuelCache.values.mapNotNull { st ->
                        val dist = haversine(latitude, longitude, st.latitude, st.longitude)
                        if (dist <= radiusMiles + 0.05) {
                            st.copy(distanceMiles = Math.round(dist * 10.0) / 10.0)
                        } else {
                            null
                        }
                    }
                }

                // Deterministic sorting matching requested SortMode
                val sortedStations = when (sort) {
                    SortMode.CHEAPEST -> candidateStations.sortedWith(
                        compareBy<Station> { it.price }.thenBy { it.distanceMiles }
                    )
                    SortMode.NEAREST -> candidateStations.sortedWith(
                        compareBy<Station> { it.distanceMiles }.thenBy { it.price }
                    )
                    SortMode.LATEST -> candidateStations.sortedWith(
                        compareByDescending<Station> { st ->
                            parseTimestampToEpoch(st.fuelUpdatedDates[fuel.code] ?: st.updatedAt)
                        }.thenBy { it.price }
                    )
                }

                val validPrices = sortedStations.map { it.price }.filter { it > 0.0 }
                val minPrice = validPrices.minOrNull()
                val maxPrice = validPrices.maxOrNull()
                val avgPrice = if (validPrices.isNotEmpty()) {
                    Math.round((validPrices.sum() / validPrices.size) * 10.0) / 10.0
                } else null

                return@withContext StationsResult.Success(
                    stations = sortedStations,
                    isCached = isEdgeCached,
                    isUk = true,
                    attribution = json.optString("attribution", "Prices sourced via Fuel Finder & CMA Open Data Scheme"),
                    fetchedAt = json.optString("fetchedAt", ""),
                    minPrice = minPrice,
                    maxPrice = maxPrice,
                    avgPrice = avgPrice
                )
            }
        } catch (_: IOException) {
            // If network request failed but we have stations in session cache for this radius, serve them
            val candidateStations = cacheMutex.withLock {
                sessionStationsCache[fuel]?.values?.mapNotNull { st ->
                    val dist = haversine(latitude, longitude, st.latitude, st.longitude)
                    if (dist <= radiusMiles + 0.05) {
                        st.copy(distanceMiles = Math.round(dist * 10.0) / 10.0)
                    } else {
                        null
                    }
                } ?: emptyList()
            }
            if (candidateStations.isNotEmpty()) {
                val sortedStations = when (sort) {
                    SortMode.CHEAPEST -> candidateStations.sortedWith(
                        compareBy<Station> { it.price }.thenBy { it.distanceMiles }
                    )
                    SortMode.NEAREST -> candidateStations.sortedWith(
                        compareBy<Station> { it.distanceMiles }.thenBy { it.price }
                    )
                    SortMode.LATEST -> candidateStations.sortedWith(
                        compareByDescending<Station> { st ->
                            parseTimestampToEpoch(st.fuelUpdatedDates[fuel.code] ?: st.updatedAt)
                        }.thenBy { it.price }
                    )
                }
                val validPrices = sortedStations.map { it.price }.filter { it > 0.0 }
                return@withContext StationsResult.Success(
                    stations = sortedStations,
                    isCached = true,
                    isUk = true,
                    attribution = "Prices sourced via Fuel Finder & CMA Open Data Scheme",
                    fetchedAt = "",
                    minPrice = validPrices.minOrNull(),
                    maxPrice = validPrices.maxOrNull(),
                    avgPrice = if (validPrices.isNotEmpty()) Math.round((validPrices.sum() / validPrices.size) * 10.0) / 10.0 else null
                )
            }
            return@withContext StationsResult.Error(
                message = "Couldn't update fuel prices. Check your connection.",
                isNetworkError = true
            )
        } catch (_: JSONException) {
            return@withContext StationsResult.Error(
                message = "Received invalid response from server.",
                isNetworkError = false
            )
        } catch (_: Exception) {
            return@withContext StationsResult.Error(
                message = "Couldn't update fuel prices. Please try again.",
                isNetworkError = false
            )
        }
    }

    suspend fun fetchStationLiveDetails(slug: String): LiveForecourtDetails? = withContext(Dispatchers.IO) {
        if (slug.isBlank()) return@withContext null

        try {
            val encodedSlug = URLEncoder.encode(slug, "UTF-8")
            val workerUrl = "$WORKER_URL/v1/station?slug=$encodedSlug"
            val req = Request.Builder()
                .url(workerUrl)
                .header("User-Agent", "PetrolMapUK/${com.zeetech.petrolmap.fuelpricesuk.BuildConfig.VERSION_NAME} (Android Mobile App; en-GB)")
                .header("Accept", "application/json")
                .build()
            sharedHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string()
                if (resp.isSuccessful && body != null) {
                    val json = JSONObject(body)
                    if (json.optBoolean("success", false)) {
                        val pricesMap = mutableMapOf<String, Double>()
                        val pricesObj = json.optJSONObject("prices")
                        if (pricesObj != null) {
                            val pKeys = pricesObj.keys()
                            while (pKeys.hasNext()) {
                                val pk = pKeys.next()
                                val pv = pricesObj.optDouble(pk)
                                if (!pv.isNaN() && pv > 0) pricesMap[pk] = pv
                            }
                        }

                        val datesMap = mutableMapOf<String, String>()
                        val datesObj = json.optJSONObject("updatedDates")
                        if (datesObj != null) {
                            val dKeys = datesObj.keys()
                            while (dKeys.hasNext()) {
                                val dk = dKeys.next()
                                val dv = datesObj.optString(dk)
                                if (dv.isNotBlank()) datesMap[dk] = dv
                            }
                        }

                        return@withContext LiveForecourtDetails(
                            slug = slug,
                            prices = pricesMap,
                            fuelUpdatedDates = datesMap,
                            latestUpdated = json.optString("latestUpdated", "")
                        )
                    }
                }
            }
        } catch (_: Exception) {
            // Error handling
        }

        null
    }

    private fun parseStationsArray(stationsArray: org.json.JSONArray?, selectedFuel: FuelType): List<Station> {
        val stations = mutableListOf<Station>()
        if (stationsArray == null) return stations

        for (i in 0 until stationsArray.length()) {
            val item = stationsArray.optJSONObject(i) ?: continue
            val lat = item.optDouble("latitude", Double.NaN)
            val lng = item.optDouble("longitude", Double.NaN)
            val price = item.optDouble("price", 0.0)
            if (lat.isNaN() || lng.isNaN() || price <= 0.0) continue

            val addrObj = item.optJSONObject("address")
            val addr = StationAddress(
                line1 = addrObj?.optString("line1") ?: "",
                postcode = addrObj?.optString("postcode") ?: "",
                town = addrObj?.optString("town") ?: "UK"
            )

            val pricesMap = mutableMapOf<String, Double>()
            val pricesObj = item.optJSONObject("prices")
            if (pricesObj != null) {
                val keys = pricesObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = pricesObj.optDouble(k)
                    if (!v.isNaN() && v > 0) {
                        pricesMap[k] = v
                    }
                }
            }
            if (!pricesMap.containsKey(selectedFuel.code)) {
                if (price > 0.0) pricesMap[selectedFuel.code] = price
            }

            val updatedDatesMap = mutableMapOf<String, String>()
            val datesObj = item.optJSONObject("fuelUpdatedDates")
            if (datesObj != null) {
                val dKeys = datesObj.keys()
                while (dKeys.hasNext()) {
                    val dk = dKeys.next()
                    val dv = datesObj.optString(dk)
                    if (dv.isNotBlank()) updatedDatesMap[dk] = dv
                }
            }

            val slug = item.optString("slug", "")

            stations.add(
                Station(
                    id = item.optString("id", i.toString()),
                    name = item.optString("name", "Petrol Station"),
                    brand = item.optString("brand", "Independent"),
                    latitude = lat,
                    longitude = lng,
                    address = addr,
                    price = price,
                    fuel = item.optString("fuel", selectedFuel.code),
                    distanceMiles = item.optDouble("distanceMiles", 0.0),
                    updatedAt = item.optString("updatedAt", ""),
                    source = item.optString("source", "fuel_finder"),
                    diffFromAvg = item.optDouble("diffFromAvg", 0.0),
                    prices = pricesMap,
                    fuelUpdatedDates = updatedDatesMap,
                    slug = slug
                )
            )
        }
        return stations
    }

    private fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val R = 3958.8 // miles
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return R * c
    }

    fun parseTimestampToEpoch(dateStr: String?): Long {
        if (dateStr.isNullOrBlank()) return 0L
        try {
            val cleaned = dateStr.replace("Last updated by Fuel Finder", "")
                .replace("Last updated by Retailer", "")
                .replace("Last updated by CMA", "")
                .replace("Last updated", "")
                .trim()

            if (cleaned.contains("T")) {
                val isoRegex = Regex("""^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.(\d+))?(Z|[+-]\d{2}:?\d{2})?$""")
                val isoMatch = isoRegex.matchEntire(cleaned)
                if (isoMatch != null) {
                    val year = isoMatch.groupValues[1].toInt()
                    val month = isoMatch.groupValues[2].toInt() - 1
                    val day = isoMatch.groupValues[3].toInt()
                    val hour = isoMatch.groupValues[4].toInt()
                    val min = isoMatch.groupValues[5].toInt()
                    val sec = isoMatch.groupValues[6].toInt()
                    val fracStr = isoMatch.groupValues[7]
                    val millis = if (fracStr.isNotEmpty()) {
                        fracStr.take(3).padEnd(3, '0').toInt()
                    } else 0
                    val tzStr = isoMatch.groupValues[8]
                    val offsetMillis = if (tzStr.isEmpty() || tzStr == "Z") {
                        0L
                    } else {
                        val sign = if (tzStr[0] == '-') -1 else 1
                        val digits = tzStr.substring(1).replace(":", "")
                        val tzHours = digits.substring(0, 2).toInt()
                        val tzMins = digits.substring(2, 4).toInt()
                        sign * ((tzHours * 60L + tzMins) * 60_000L)
                    }
                    val calendar = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
                    calendar.set(year, month, day, hour, min, sec)
                    calendar.set(java.util.Calendar.MILLISECOND, millis)
                    return calendar.timeInMillis - offsetMillis
                }
            }

            val regex = Regex("(\\d{1,2})/(\\d{1,2})/(\\d{2,4})(?:\\s+(\\d{1,2}):(\\d{2})(?::(\\d{2}))?)?")
            val match = regex.find(cleaned)
            if (match != null) {
                val (d, m, y) = match.destructured
                val day = d.toInt()
                val month = m.toInt() - 1
                val year = if (y.length == 2) 2000 + y.toInt() else y.toInt()
                val hour = match.groupValues.getOrNull(4)?.takeIf { it.isNotBlank() }?.toIntOrNull() ?: 0
                val min = match.groupValues.getOrNull(5)?.takeIf { it.isNotBlank() }?.toIntOrNull() ?: 0
                val sec = match.groupValues.getOrNull(6)?.takeIf { it.isNotBlank() }?.toIntOrNull() ?: 0

                val calendar = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
                calendar.set(year, month, day, hour, min, sec)
                calendar.set(java.util.Calendar.MILLISECOND, 0)
                return calendar.timeInMillis
            }
        } catch (_: Exception) {}
        return 0L
    }
}
