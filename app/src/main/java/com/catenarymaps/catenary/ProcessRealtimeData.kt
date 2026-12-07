package com.catenarymaps.catenary

import android.util.Log
import androidx.compose.runtime.MutableState
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.text.DecimalFormatSymbols

@Serializable
data class AgencyFilterRequest(val agency_filter: List<String>?, val chateau: String)

private val nativeJson = Json { ignoreUnknownKeys = true }
private val lastRequest = mutableMapOf<String, Long>()

// Called on the main dispatcher by a single lifecycle-bound effect. Native state
// owns the visibility and missing-route calculation; Kotlin only fetches metadata.
internal suspend fun refreshNativeRouteCache(
    routeCache: MutableState<Map<String, Map<String, RouteCacheEntry>>>,
    client: HttpClient
) {
    try {
        val snapshot = routeCache.value
        val demand = withContext(Dispatchers.Default) {
            NativeRealtime.objectCall("route_demands", nativeJson.encodeToString(snapshot))
        }
        val visible = demand["visible"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet()
        if (routeCache.value.keys.any { it !in visible }) {
            routeCache.value = routeCache.value.filterKeys { it in visible }
        }
        lastRequest.keys.retainAll(visible)
        for ((chateau, agencyIds) in demand["requests"]!!.jsonObject) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (lastRequest[chateau]?.let { now - it < 30_000 } == true) continue
            lastRequest[chateau] = now
            try {
                val agencies = agencyIds.jsonArray.map { it.jsonPrimitive.content }
                val routes: List<RouteCacheEntry> = client.post("https://birch.catenarymaps.org/getroutesofchateauwithagencyv2") {
                    contentType(ContentType.Application.Json)
                    setBody(AgencyFilterRequest(agencies.takeIf { it.isNotEmpty() }, chateau))
                }.body()
                val stillVisible = withContext(Dispatchers.Default) {
                    NativeRealtime.objectCall("route_demands")["visible"]!!.jsonArray.any { it.jsonPrimitive.content == chateau }
                }
                if (!stillVisible) continue
                routeCache.value = routeCache.value + (chateau to (routeCache.value[chateau].orEmpty() + routes.associateBy { it.route_id }))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("NativeRealtime", "Route metadata request failed for $chateau", e)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("NativeRealtime", "Route metadata refresh failed", e)
    }
}

internal fun nativeVehicleFrame(routes: Map<String, Map<String, RouteCacheEntry>>, dark: Boolean, usUnits: Boolean): Map<String, List<org.maplibre.spatialk.geojson.Feature<org.maplibre.spatialk.geojson.Point, JsonObject>>> {
    val symbols = DecimalFormatSymbols.getInstance()
    return NativeRealtime.frame("render_vehicles", buildJsonObject {
        put("routes", nativeJson.encodeToJsonElement(routes))
        put("dark", dark)
        put("usUnits", usUnits)
        put("decimal", symbols.decimalSeparator.toString())
        put("zero", symbols.zeroDigit.toString())
    }.toString())
}
