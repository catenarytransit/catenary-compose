package com.catenarymaps.catenary

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Parameters for the server-side shape hit test. Persisted with the selection stack. */
@Serializable
data class RouteClickLookup(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
    val bus: Boolean,
    val localRail: Boolean,
    val intercityRail: Boolean,
    val other: Boolean,
    // Defaulted so a lookup persisted by an older app version still deserializes.
    val coach: Boolean = false,
    val railSegments: List<RailSegmentKey> = emptyList()
) {
    fun needsPointLookup() = bus || coach || localRail || intercityRail || other
}

@Serializable
data class RailSegmentKey(
    val onestop_feed_id: String,
    val chateau: String,
    val group_id: String,
    val segment_id: String
)

private val segmentHash = Regex("[0-9a-fA-F]{64}")

// Only called with features from the intercity line and label layers.
internal fun railSegmentKey(properties: JsonObject?): RailSegmentKey? {
    fun field(key: String) = (properties?.get(key) as? JsonPrimitive)?.contentOrNull
    if (field("geometry_type") != "segment" || field("scope") != "operator_map" ||
        field("route_type")?.toDoubleOrNull() != 2.0) return null
    return RailSegmentKey(
        field("onestop_feed_id")?.takeIf { it.isNotBlank() } ?: return null,
        field("chateau")?.takeIf { it.isNotBlank() } ?: return null,
        field("group_id") ?: return null,
        field("segment_id")?.takeIf { segmentHash.matches(it) } ?: return null
    )
}

internal fun RouteClickLookup.withRailHits(hits: List<RailSegmentKey?>): RouteClickLookup {
    if (!intercityRail || hits.isEmpty()) return this
    // Keep regular rail hit testing when a non-operator shape was also tapped.
    return copy(intercityRail = hits.any { it == null }, railSegments = hits.filterNotNull().distinct())
}

@Serializable
internal data class RailSegmentRoute(
    val chateau: String,
    val route_id: String,
    val name: String,
    val color: String? = null
) {
    fun asRouteHit() = ServerRouteHit(
        chateau, route_id, color?.takeIf { it.isNotBlank() } ?: "515152",
        name.trim().removeSuffix(" · $route_id").trimEnd()
            .takeUnless { it.isBlank() || it == route_id } ?: "Rail",
        2
    )
}

@Serializable
data class ServerRouteHit(
    val chateau: String,
    val route_id: String,
    val colour: String,
    val name: String,
    val route_type: Int
) {
    fun toSelectionOption() = MapSelectionOption(
        MapSelectionSelector.RouteMapSelector(
            chateau_id = chateau,
            route_id = route_id,
            colour = "#" + colour.removePrefix("#"),
            name = name,
            route_type = route_type
        )
    )
}
