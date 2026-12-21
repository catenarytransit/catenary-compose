package com.catenarymaps.catenary

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

@Serializable
data class RamondaVehicleIdentity(
    val chateau: String,
    val vehicle_id: String? = null,
    val gtfs_rt_id: String? = null
)

@Serializable
internal data class RamondaVehicleCommand(
    val type: String,
    val chateau: String,
    val vehicle_id: String?,
    val gtfs_rt_id: String?
)

/** Aspen's raw vehicle payload has numeric occupancy/accessibility values, unlike
 * the older Birch DTO's string fields. Normalize only those fields at the boundary. */
@Serializable
data class RamondaTrackedVehicle(val entity_id: String, val position: JsonObject) {
    fun toRealtimeData(json: Json): VehicleRealtimeData {
        fun JsonObject.stringify(key: String): JsonObject {
            val value = this[key] as? JsonPrimitive ?: return this
            return JsonObject(this + (key to JsonPrimitive(value.contentOrNull)))
        }
        val normalized = position.stringify("occupancy_status").toMutableMap()
        (position["vehicle"] as? JsonObject)?.let {
            normalized["vehicle"] = it.stringify("wheelchair_accessible")
        }
        (position["trip"] as? JsonObject)?.let {
            normalized["trip"] = it.stringify("schedule_relationship")
        }
        return json.decodeFromJsonElement(VehicleRealtimeData.serializer(), JsonObject(normalized))
            .copy(entity_id = entity_id)
    }
}

private fun normalizedServiceDate(date: String?) = date?.replace("-", "")

internal fun VehicleRealtimeData.matchesRamondaTrip(identity: RamondaTripIdentity): Boolean {
    val reported = trip ?: return false
    return reported.trip_id == identity.trip_id &&
        (reported.route_id == null || identity.route_id == null || reported.route_id == identity.route_id) &&
        (reported.start_date == null || identity.start_date == null ||
            normalizedServiceDate(reported.start_date) == normalizedServiceDate(identity.start_date)) &&
        (reported.start_time == null || identity.start_time == null || reported.start_time == identity.start_time)
}

internal fun VehicleRealtimeData.assignedTrip(chateau: String): CatenaryStackEnum.SingleTrip? {
    val assigned = trip ?: return null
    val tripId = assigned.trip_id?.takeIf(String::isNotBlank) ?: return null
    return CatenaryStackEnum.SingleTrip(
        chateau, tripId, assigned.route_id, assigned.start_time,
        normalizedServiceDate(assigned.start_date),
        vehicle?.id ?: vehicle?.label, route_type
    )
}
