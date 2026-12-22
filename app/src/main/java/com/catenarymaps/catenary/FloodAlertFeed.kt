package com.catenarymaps.catenary

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.encoding.decodeStructure
import kotlinx.serialization.json.*
import org.maplibre.spatialk.geojson.Feature
import org.maplibre.spatialk.geojson.Geometry
import org.maplibre.spatialk.geojson.Point
import org.maplibre.spatialk.geojson.Position
import java.io.InputStream
import java.time.Instant

internal const val FLOOD_MIN_ZOOM = 10f

// Conservative bounding box for the contiguous 48 states (including coastal waters).
// Use the actual visible bounds, not the camera center, and support wrapped maps.
internal fun floodViewportIntersectsConus(
    zoom: Double, west: Double, south: Double, east: Double, north: Double
): Boolean {
    if (zoom < FLOOD_MIN_ZOOM || !zoom.isFinite() ||
        !listOf(west, south, east, north).all { it.isFinite() }) return false
    if (north < 24.0 || south > 50.0 || north < south) return false
    val rawSpan = east - west
    if (rawSpan >= 360.0 || rawSpan <= -360.0) return true
    val span = if (rawSpan < 0.0) rawSpan + 360.0 else rawSpan
    val normalizedWest = ((west + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
    val normalizedEast = normalizedWest + span
    fun overlaps(w: Double, e: Double) = e >= -125.0 && w <= -66.0
    return overlaps(normalizedWest, normalizedEast) ||
        (normalizedEast > 180.0 && overlaps(-180.0, normalizedEast - 360.0))
}

internal data class FloodAlert(
    val onset: Instant,
    val ends: Instant,
    val outline: Feature<Geometry, JsonObject>,
    val marker: Feature<Point, JsonObject>?
) {
    fun isActive(now: Instant) = !now.isBefore(onset) && now.isBefore(ends)
}

private val floodJson = Json { ignoreUnknownKeys = true }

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

private fun decodeFloodFeature(raw: JsonElement, now: Instant): FloodAlert? {
    val feature = raw as? JsonObject ?: return null
    val properties = feature["properties"] as? JsonObject ?: return null
    if (properties.hazardText("prod_type")?.contains("flood", true) != true) return null
    val onset = alertInstant(properties.hazardText("onset") ?: properties.hazardText("ONSET")) ?: return null
    val ends = alertInstant(properties.hazardText("ends") ?: properties.hazardText("ENDS")) ?: return null
    // Retain scheduled alerts so they become visible at onset without a new download.
    if (!now.isBefore(ends) || !onset.isBefore(ends)) return null
    val geometry = feature["geometry"] as? JsonObject ?: return null
    val decoded = try {
        floodJson.decodeFromJsonElement<Feature<Geometry, JsonObject>>(feature)
    } catch (_: IllegalArgumentException) {
        return null
    }
    val outline = Feature<Geometry, JsonObject>(
        geometry = decoded.geometry,
        properties = JsonObject(emptyMap())
    )
    val marker = markerPosition(geometry)?.let { position ->
        Feature(geometry = Point(position), properties = properties)
    }
    return FloodAlert(onset, ends, outline, marker)
}

// The JSON decoder advances the array incrementally. Only the current raw feature
// is materialized, and irrelevant features never enter the retained list.
private class FloodFeaturesSerializer(
    private val now: Instant,
    private val checkCancelled: () -> Unit
) : KSerializer<List<FloodAlert>> {
    override val descriptor = ListSerializer(JsonElement.serializer()).descriptor

    override fun deserialize(decoder: Decoder): List<FloodAlert> =
        decoder.decodeStructure(descriptor) {
            val alerts = mutableListOf<FloodAlert>()
            while (true) {
                checkCancelled()
                val index = decodeElementIndex(descriptor)
                if (index == CompositeDecoder.DECODE_DONE) break
                val raw = decodeSerializableElement(descriptor, index, JsonElement.serializer())
                decodeFloodFeature(raw, now)?.let(alerts::add)
            }
            alerts
        }

    override fun serialize(encoder: Encoder, value: List<FloodAlert>) =
        throw UnsupportedOperationException("Flood feed is read-only")
}

private class FloodFeedSerializer(now: Instant, checkCancelled: () -> Unit) :
    KSerializer<List<FloodAlert>> {
    private val featuresSerializer = FloodFeaturesSerializer(now, checkCancelled)
    override val descriptor = buildClassSerialDescriptor("FloodFeatureCollection") {
        element<String>("type")
        element("features", featuresSerializer.descriptor)
    }

    override fun deserialize(decoder: Decoder): List<FloodAlert> =
        decoder.decodeStructure(descriptor) {
            var type: String? = null
            var features: List<FloodAlert>? = null
            while (true) {
                when (val index = decodeElementIndex(descriptor)) {
                    CompositeDecoder.DECODE_DONE -> break
                    0 -> type = decodeStringElement(descriptor, index)
                    1 -> features = decodeSerializableElement(descriptor, index, featuresSerializer)
                    else -> throw SerializationException("Unexpected FeatureCollection index")
                }
            }
            if (type != "FeatureCollection" || features == null) {
                throw SerializationException("Invalid flood FeatureCollection")
            }
            features
        }

    override fun serialize(encoder: Encoder, value: List<FloodAlert>) =
        throw UnsupportedOperationException("Flood feed is read-only")
}

@OptIn(ExperimentalSerializationApi::class)
internal fun decodeFloodAlerts(
    input: InputStream,
    now: Instant,
    checkCancelled: () -> Unit = {}
): List<FloodAlert> = floodJson.decodeFromStream(FloodFeedSerializer(now, checkCancelled), input)
