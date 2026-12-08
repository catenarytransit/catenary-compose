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
