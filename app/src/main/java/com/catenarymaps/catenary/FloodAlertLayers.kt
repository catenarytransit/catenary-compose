package com.catenarymaps.catenary

import android.util.Log
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import org.maplibre.compose.expressions.dsl.*
import org.maplibre.compose.expressions.dsl.Feature.get
import org.maplibre.compose.expressions.value.*
import org.maplibre.compose.layers.LineLayer
import org.maplibre.compose.layers.SymbolLayer
import org.maplibre.compose.sources.*
import org.maplibre.spatialk.geojson.Feature
import org.maplibre.spatialk.geojson.FeatureCollection
import org.maplibre.spatialk.geojson.Geometry
import org.maplibre.spatialk.geojson.Point
import org.maplibre.spatialk.geojson.Position
import java.time.Instant

private const val FLOOD_URL = "https://raw.githubusercontent.com/catenarytransit/weather-alerts-mirror/main/alerts-on-screen.geojson"

internal fun isActiveFlood(properties: JsonObject, now: Instant): Boolean {
    if (properties.hazardText("prod_type")?.contains("flood", true) != true) return false
    val onset = alertInstant(properties.hazardText("onset") ?: properties.hazardText("ONSET")) ?: return false
    val ends = alertInstant(properties.hazardText("ends") ?: properties.hazardText("ENDS")) ?: return false
    return !now.isBefore(onset) && now.isBefore(ends)
}

// Choose a coordinate on the actual geometry, not an arbitrary bounding-box center.
private fun markerPosition(geometry: JsonObject): Position? {
    fun firstPosition(element: JsonElement?): Position? {
        val array = element as? JsonArray ?: return null
        val lon = (array.getOrNull(0) as? JsonPrimitive)?.doubleOrNull
        val lat = (array.getOrNull(1) as? JsonPrimitive)?.doubleOrNull
        if (lon != null && lat != null && lon in -180.0..180.0 && lat in -90.0..90.0) {
            return Position(lon, lat)
        }
        return array.firstNotNullOfOrNull { firstPosition(it) }
    }
    return firstPosition(geometry["coordinates"])
}

@Composable
fun FloodAlertLayers(darkMode: Boolean) {
    var feed by remember { mutableStateOf(emptyList<JsonObject>()) }
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            try {
                val root = Json.parseToJsonElement(ktorClient.get(FLOOD_URL).bodyAsText()).jsonObject
                require(root.hazardText("type") == "FeatureCollection")
                feed = root.getValue("features").jsonArray.mapNotNull { it as? JsonObject }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("FloodAlerts", "Unable to refresh weather alerts", e)
            }
            delay(60_000)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            now = Instant.now()
            delay(1_000)
        }
    }
    val active = remember(feed, now) {
        feed.filter { feature ->
            val p = feature["properties"] as? JsonObject
            p != null && feature["geometry"] is JsonObject && isActiveFlood(p, now)
        }
    }
    val outlines = remember(active) {
        active.mapNotNull { raw ->
            runCatching {
                Json.decodeFromJsonElement<Feature<Geometry, JsonObject>>(raw)
            }.getOrNull()
        }
    }
    val markers = remember(active) {
        active.mapNotNull { raw ->
            val p = raw["properties"] as? JsonObject ?: return@mapNotNull null
            val g = raw["geometry"] as? JsonObject ?: return@mapNotNull null
            val position = markerPosition(g) ?: return@mapNotNull null
            Feature(geometry = Point(position), properties = p)
        }
    }
    val outlineSource = rememberGeoJsonSource(
        data = GeoJsonData.Features(FeatureCollection(outlines)),
        options = GeoJsonOptions()
    )
    val markerSource = rememberGeoJsonSource(
        data = GeoJsonData.Features(FeatureCollection(markers)),
        options = GeoJsonOptions()
    )
    LaunchedEffect(outlines) { outlineSource.setData(GeoJsonData.Features(FeatureCollection(outlines))) }
    LaunchedEffect(markers) { markerSource.setData(GeoJsonData.Features(FeatureCollection(markers))) }

    LineLayer(
        id = "flood-alert-outline",
        source = outlineSource,
        minZoom = 10f,
        color = const(Color(0xFFFFC107)),
        width = const(2.dp)
    )
    SymbolLayer(
        id = FLOOD_LABEL,
        source = markerSource,
        minZoom = 10f,
        textField = const("⚠ ") + get("prod_type").cast<StringValue>(),
        textFont = const(listOf("NotoSans-Bold")),
        textSize = const(0.9f).em,
        textColor = const(if (darkMode) Color(0xFFFFD54F) else Color(0xFF856000)),
        textAllowOverlap = const(true)
    )
}
