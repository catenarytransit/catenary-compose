package com.catenarymaps.catenary

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.maplibre.spatialk.geojson.Feature
import org.maplibre.spatialk.geojson.Point
import org.maplibre.spatialk.geojson.Position

/** The JVM owns transport and map presentation, not the native vehicle or trajectory store. */
internal object NativeRealtime {
    init { System.loadLibrary("catenary_realtime") }
    private external fun nativeCall(op: String, payload: String, now: Long): String
    // Primitive arrays cross JNI once per geometry revision, not per location fix.
    // The Rust index has a separate lifetime and mutex from the realtime store.
    private external fun nativeCreateTripMatcher(shape: DoubleArray, stops: DoubleArray): Long
    private external fun nativeLocateTripUser(
        handle: Long, latitude: Double, longitude: Double, routeType: Int
    ): DoubleArray?
    private external fun nativeReleaseTripMatcher(handle: Long)

    fun openTripMatcher(shape: List<Position>, stops: List<Position?>): TripLocationMatcher? {
        fun pack(points: List<Position?>): DoubleArray = DoubleArray(points.size * 2).also { values ->
            points.forEachIndexed { index, point ->
                values[2 * index] = point?.latitude ?: Double.NaN
                values[2 * index + 1] = point?.longitude ?: Double.NaN
            }
        }
        val handle = nativeCreateTripMatcher(pack(shape), pack(stops))
        return if (handle == 0L) null else TripLocationMatcher(handle)
    }

    class TripLocationMatcher internal constructor(private var handle: Long) : AutoCloseable {
        // Confined to the screen's geometry effect; close in its finally block.
        fun locate(latitude: Double, longitude: Double, routeType: Int): UserTripMarker? {
            if (handle == 0L) return null
            val result = NativeRealtime.nativeLocateTripUser(handle, latitude, longitude, routeType) ?: return null
            return if (result[1] < 0.0) {
                UserTripMarker(atStopIndex = result[0].toInt())
            } else {
                UserTripMarker(segmentIndex = result[0].toInt(), segmentProgress = result[1].toFloat())
            }
        }

        override fun close() {
            val id = handle
            handle = 0
            if (id != 0L) NativeRealtime.nativeReleaseTripMatcher(id)
        }
    }

    private val json = Json { ignoreUnknownKeys = true }
    fun call(op: String, payload: String = "{}"): String =
        nativeCall(op, payload, System.currentTimeMillis())
    fun objectCall(op: String, payload: String = "{}"): JsonObject =
        json.parseToJsonElement(call(op, payload)).jsonObject
    fun frame(op: String, payload: String = "{}"): Map<String, List<Feature<Point, JsonObject>>> =
        json.decodeFromString<Map<String, List<NativePoint>>>(call(op, payload)).mapValues { (_, points) ->
            points.map { point ->
                Feature(id = JsonPrimitive(point.id),
                    geometry = Point(Position(point.coordinates[0], point.coordinates[1])),
                    properties = point.properties)
            }
        }

    // One batched lookup returns only the selected trip's vehicles, never the tile store.
    fun selectedJourneyVehicles(identities: List<RamondaTripIdentity>): List<JourneyVehicleMatch?> =
        json.decodeFromString(call("selected_journey_vehicles", json.encodeToString(identities)))

    @Serializable
    data class JourneyVehicleMatch(val key: String, val vehicle: VehiclePosition)

    @Serializable
    private data class NativePoint(val id: String, val coordinates: List<Double>, val properties: JsonObject)
}

internal data class UserTripMarker(
    val atStopIndex: Int? = null,
    val segmentIndex: Int? = null,
    val segmentProgress: Float? = null
)
