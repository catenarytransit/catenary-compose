package com.catenarymaps.catenary

import kotlinx.serialization.Serializable

// Wrapper matching the TS `StackInterface`
@Serializable
data class StackInterface(val data: CatenaryStackEnum)

// All stack variants the wrapper can hold
@Serializable
sealed interface CatenaryStackEnum {
    @Serializable
    data class HazardStack(
        val title: String,
        val source: String,
        val fields: Map<String, String>,
        val url: String? = null
    ) : CatenaryStackEnum

    @Serializable
    data object DirectionsStack : CatenaryStackEnum

    /** Journey guidance is its own destination, never the planner search results. */
    @Serializable
    data class ActiveJourneyDetailsStack(val journeyIdentity: String) : CatenaryStackEnum

    /** Map of a bookmarked itinerary, independent of active guidance and planner results. */
    @Serializable
    data class SavedJourneyMapStack(val journeyIdentity: String) : CatenaryStackEnum

    @Serializable
    data class SingleTrip(
        val chateau_id: String,
        val trip_id: String?,
        val route_id: String?,
        val start_time: String?,
        val start_date: String?,
        val vehicle_id: String?,
        val route_type: Int?,
        val journeySegment: JourneyTripSegment? = null
    ) : CatenaryStackEnum

    @Serializable
    data class VehicleSelectedStack(
        val chateau_id: String,
        val vehicle_id: String?,
        val gtfs_id: String
    ) : CatenaryStackEnum

    @Serializable
    data class RouteStack(val chateau_id: String, val route_id: String) : CatenaryStackEnum

    @Serializable
    data class StopStack(
        val chateau_id: String,
        val stop_id: String,
        val timeEpochSeconds: Long? = null
    ) : CatenaryStackEnum

    @Serializable
    data class NearbyDeparturesStack(val chateau_id: String, val lat: Double, val lon: Double) :
        CatenaryStackEnum

    @Serializable
    data class MapSelectionScreen(
        val arrayofoptions: List<MapSelectionOption>,
        val routeLookup: RouteClickLookup? = null
    ) : CatenaryStackEnum

    @Serializable
    data class SettingsStack(val hi: Boolean? = true) : CatenaryStackEnum

    @Serializable
    data class BlockStack(val chateau_id: String, val block_id: String, val service_date: String) :
        CatenaryStackEnum

    @Serializable
    data class VehicleHistoryStack(
        val chateau_id: String,
        val vehicle_id: String,
        val route_id: String?
    ) : CatenaryStackEnum

    @Serializable
    data class OsmItemStack(
        val osm_id: String,
        val osm_class: String,
        val osm_type: String?,
        val name: String? = null,
        val address: String? = null,
        val names: Map<String, String> = emptyMap(),
        val lat: Double? = null,
        val lon: Double? = null
    ) : CatenaryStackEnum

    @Serializable
    data class OsmStationStack(
        val osm_station_id: String,
        val station_name: String?,
        val mode_type: String?,
        val lat: Double? = null,
        val lon: Double? = null,
        val timeEpochSeconds: Long? = null
    ) : CatenaryStackEnum
}

// Map selection option + its union of selector types
@Serializable
data class MapSelectionOption(val data: MapSelectionSelector)

@Serializable
sealed interface MapSelectionSelector {
    @Serializable
    data class StopMapSelector(val chateau_id: String, val stop_id: String, val stop_name: String) :
        MapSelectionSelector

    @Serializable
    data class RouteMapSelector(
        val chateau_id: String,
        val route_id: String,
        val colour: String,
        val name: String?,
        val route_type: Int?
    ) : MapSelectionSelector

    @Serializable
    data class VehicleMapSelector(
        val chateau_id: String,
        val vehicle_id: String?,
        val route_id: String?,
        val headsign: String,
        val triplabel: String?,
        val colour: String,
        val route_short_name: String?,
        val route_long_name: String?,
        val route_type: Int,
        val trip_short_name: String?,
        val text_colour: String,
        val gtfs_id: String,
        val trip_id: String?,
        val start_time: String?,
        val start_date: String?
    ) : MapSelectionSelector

    @Serializable
    data class OsmStationMapSelector(
        val osm_id: String,
        val name: String,
        val mode_type: String,
        val lat: Double,
        val lon: Double
    ) : MapSelectionSelector
}

/** Push guidance details above the current screen without changing the planner search history. */
internal fun pushActiveJourneyDetails(
    stack: ArrayDeque<CatenaryStackEnum>, journeyIdentity: String
): ArrayDeque<CatenaryStackEnum> =
    ArrayDeque(stack.filterNot { it is CatenaryStackEnum.ActiveJourneyDetailsStack }).apply {
        addLast(CatenaryStackEnum.ActiveJourneyDetailsStack(journeyIdentity))
    }
