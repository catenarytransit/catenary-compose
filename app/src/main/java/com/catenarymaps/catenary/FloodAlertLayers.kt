package com.catenarymaps.catenary

import android.util.Log
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import org.maplibre.compose.camera.CameraState
import org.maplibre.compose.expressions.dsl.*
import org.maplibre.compose.expressions.dsl.Feature.get
import org.maplibre.compose.expressions.value.*
import org.maplibre.compose.layers.LineLayer
import org.maplibre.compose.layers.SymbolLayer
import org.maplibre.compose.sources.*
import org.maplibre.spatialk.geojson.FeatureCollection
import java.time.Instant

private const val FLOOD_URL = "https://raw.githubusercontent.com/catenarytransit/weather-alerts-mirror/main/alerts-flood.geojson"
private const val LEGACY_URL = "https://raw.githubusercontent.com/catenarytransit/weather-alerts-mirror/main/alerts-on-screen.geojson"

internal fun shouldLoadFloodAlerts(camera: CameraState): Boolean {
    val zoom = camera.position.zoom
    if (zoom < FLOOD_MIN_ZOOM) return false
    val bounds = try {
        camera.projection?.queryVisibleBoundingBox()
    } catch (_: Exception) {
        null
    } ?: return false
    return floodViewportIntersectsConus(
        zoom, bounds.southwest.longitude, bounds.southwest.latitude,
        bounds.northeast.longitude, bounds.northeast.latitude
    )
}

private data class FloodSnapshot(val alerts: List<FloodAlert>, val etag: String?)

private suspend fun decodeFloodResponse(response: HttpResponse): List<FloodAlert> {
    check(response.status.value in 200..299) { "Flood HTTP status: ${response.status}" }
    val channel = response.bodyAsChannel()
    val context = currentCoroutineContext()
    return runInterruptible(Dispatchers.IO) {
        channel.toInputStream().use { input ->
            decodeFloodAlerts(input, Instant.now()) { context.ensureActive() }
        }
    }
}

private suspend fun fetchFloodAlerts(etag: String?): FloodSnapshot? {
    var needsLegacy = false
    val snapshot = ktorClient.prepareGet(FLOOD_URL) {
        etag?.let { header(HttpHeaders.IfNoneMatch, it) }
    }.execute { response ->
        when (response.status) {
            HttpStatusCode.NotModified -> null
            // During rollout, stream the old feed until the new mirror file exists.
            HttpStatusCode.NotFound -> {
                needsLegacy = true
                null
            }
            else -> FloodSnapshot(decodeFloodResponse(response), response.headers[HttpHeaders.ETag])
        }
    }
    if (!needsLegacy) return snapshot
    return ktorClient.prepareGet(LEGACY_URL).execute { response ->
        // Never reuse an ETag from the legacy URL for the flood-only URL.
        FloodSnapshot(decodeFloodResponse(response), null)
    }
}

// This composable only enters the map while its viewport intersects CONUS at
// the layer's visible zoom. Leaving that area cancels the refresh and releases state.
@Composable
fun FloodAlertLayers(darkMode: Boolean) {
    var feed by remember { mutableStateOf(emptyList<FloodAlert>(), referentialEqualityPolicy()) }
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        var etag: String? = null
        while (true) {
            try {
                fetchFloodAlerts(etag)?.let {
                    feed = it.alerts
                    etag = it.etag
                }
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
            // Release expired geometry even when the server returns 304.
            if (feed.any { !now.isBefore(it.ends) }) {
                feed = feed.filter { now.isBefore(it.ends) }
            }
            delay(1_000)
        }
    }
    val active by remember {
        derivedStateOf(structuralEqualityPolicy()) { feed.filter { it.isActive(now) } }
    }
    val outlines = remember(active) { active.map { it.outline } }
    val markers = remember(active) { active.mapNotNull { it.marker } }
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
        minZoom = FLOOD_MIN_ZOOM,
        color = const(Color(0xFFFFC107)),
        width = const(2.dp)
    )
    SymbolLayer(
        id = FLOOD_LABEL,
        source = markerSource,
        minZoom = FLOOD_MIN_ZOOM,
        textField = const("⚠ ") + get("prod_type").cast<StringValue>(),
        textFont = const(listOf("NotoSans-Bold")),
        textSize = const(0.9f).em,
        textColor = const(if (darkMode) Color(0xFFFFD54F) else Color(0xFF856000)),
        textAllowOverlap = const(true)
    )
}
