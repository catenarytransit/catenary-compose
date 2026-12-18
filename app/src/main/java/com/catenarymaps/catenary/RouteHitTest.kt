package com.catenarymaps.catenary

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Only slim rail tiles need a deferred membership lookup. */
@Serializable
data class RouteClickLookup(val railSegments: List<RailSegmentKey> = emptyList())

@Serializable
data class RailSegmentKey(
    val onestop_feed_id: String,
    val chateau: String,
    val group_id: String,
    val segment_id: String
)

private val segmentHash = Regex("[0-9a-fA-F]{64}")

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

// Raw PostGIS tiles use text[] literals. Rail tiles use JSON arrays.
internal fun tileRouteIds(properties: JsonObject): List<String> {
    val explicit = (properties["route_id"] as? JsonPrimitive)?.contentOrNull
    if (!explicit.isNullOrBlank()) return listOf(explicit)
    val routes = properties["routes"]
    fun ids(array: JsonArray) = array.mapNotNull {
        (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
    }
    if (routes is JsonArray) return ids(routes)
    val raw = (routes as? JsonPrimitive)?.contentOrNull ?: return emptyList()
    if (raw.startsWith("[")) {
        val array = runCatching { Json.parseToJsonElement(raw) }.getOrNull() as? JsonArray
        return array?.let { ids(it) }.orEmpty()
    }
    if (!raw.startsWith("{") || !raw.endsWith("}")) return emptyList()
    val result = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var escaped = false
    var wasQuoted = false
    fun finish() {
        val id = field.toString()
        if (id.isNotBlank() && (wasQuoted || id != "NULL")) result.add(id)
        field.clear()
        wasQuoted = false
    }
    for (i in 1 until raw.lastIndex) {
        val c = raw[i]
        when {
            escaped -> { field.append(c); escaped = false }
            c == '\\' -> escaped = true
            c == '"' -> { quoted = !quoted; wasQuoted = true }
            c == ',' && !quoted -> finish()
            else -> field.append(c)
        }
    }
    if (quoted || escaped) return emptyList()
    finish()
    return result
}

internal data class RenderedRoutes(
    val hits: List<ServerRouteHit>,
    val lookup: RouteClickLookup?
)

internal fun renderedRoutes(features: List<JsonObject?>): RenderedRoutes {
    val hits = linkedMapOf<Pair<String, String>, ServerRouteHit>()
    val pending = linkedSetOf<RailSegmentKey>()
    for (properties in features) {
        if (properties == null) continue
        fun field(key: String) = (properties[key] as? JsonPrimitive)?.contentOrNull
        val chateau = field("chateau")?.takeIf(String::isNotBlank) ?: continue
        val type = field("route_type")?.toDoubleOrNull()?.toInt() ?: continue
        val ids = tileRouteIds(properties)
        if (ids.isEmpty()) {
            railSegmentKey(properties)?.let { pending.add(it) }
            continue
        }
        val label = field("route_label")?.takeIf(String::isNotBlank)
        val color = field("color")?.takeIf(String::isNotBlank) ?: "515152"
        for (id in ids) {
            hits.getOrPut(chateau to id) {
                if (field("geometry_type") == "segment" && type == 2) {
                    RailSegmentRoute(chateau, id, label.orEmpty(), color).asRouteHit()
                } else {
                    ServerRouteHit(chateau, id, color, label ?: id, type)
                }
            }
        }
    }
    return RenderedRoutes(
        hits.values.toList(),
        if (pending.isEmpty()) null else RouteClickLookup(pending.toList())
    )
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
