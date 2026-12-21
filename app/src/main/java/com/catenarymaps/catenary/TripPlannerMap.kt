package com.catenarymaps.catenary

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.dsl.nil
import org.maplibre.compose.layers.CircleLayer
import org.maplibre.compose.layers.LineLayer
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.GeoJsonSource
import org.maplibre.compose.sources.rememberGeoJsonSource
import org.maplibre.spatialk.geojson.Feature
import org.maplibre.spatialk.geojson.FeatureCollection
import org.maplibre.spatialk.geojson.LineString
import org.maplibre.spatialk.geojson.MultiPoint
import org.maplibre.spatialk.geojson.Point
import org.maplibre.spatialk.geojson.Position

/**
 * A temporary rendering configuration, not a user preference. Keep the user's
 * stop/station visibility while hiding all background transit route geometry,
 * labels, vehicles and trajectory playback in journey details map mode.
 */
internal fun AllLayerSettings.forJourneyDetailsMap(): AllLayerSettings {
    fun LayerCategorySettings.stopsOnly() = copy(
        shapes = false, labelshapes = false,
        visiblerealtimedots = false, labeltrajectories = false
    )
    return copy(
        bus = bus.stopsOnly(),
        coach = coach.stopsOnly(),
        localrail = localrail.stopsOnly(),
        intercityrail = intercityrail.stopsOnly(),
        other = other.stopsOnly()
    )
}

/** All planner-owned layers and subscriptions disappear when map details exits. */
@Composable
fun TripPlannerMap(
    planner: TripPlannerViewModel,
    contextSource: MutableState<GeoJsonSource>,
    mapRevision: Long
) {
    // Details should never show the other journey alternatives.
    planner.selectedJourney?.let { journey ->
        key(journey.identity()) {
            JourneyMapLines(journey, planner.transferFocus)
            JourneyMapVehicles(journey, contextSource, mapRevision)
        }
    }

    val transit = if (planner.showTransfers) {
        planner.selectedJourney?.legs?.filter { !it.street }.orEmpty()
    } else emptyList()
    val transfers = transit.zipWithNext().flatMap { (a, b) -> listOfNotNull(a.to, b.from) }
        .mapNotNull { point ->
            val lat = point.lat
            val lon = point.lon
            if (lat != null && lon != null && lat.isFinite() && lon.isFinite() &&
                lat in -90.0..90.0 && lon in -180.0..180.0
            ) Position(lon, lat) else null
        }.distinct()
    val source = rememberGeoJsonSource(GeoJsonData.Features(MultiPoint(transfers)))
    CircleLayer(
        id = "directions-transfer-points", source = source, radius = const(5.dp),
        color = const(Color.Gray), strokeColor = const(Color.White), strokeWidth = const(2.dp)
    )
}

@Composable
private fun JourneyMapLines(journey: DirectionsItinerary, focus: JourneyTransferFocus?) {
    journey.legs.forEachIndexed { index, leg ->
        val points = rememberBackgroundValue(leg, emptyList<Position>()) {
            directionsCoordinates(it).map { (lat, lon) -> Position(lon, lat) }
        }
        if (points.size >= 2) {
            val source = rememberGeoJsonSource(GeoJsonData.Features(LineString(points)))
            val color = if (leg.street) TripPlannerColors.streetLine
            else parseColor(leg.routeColor, Color(0xFF2563EB))
            LineLayer(
                id = "directions-selected-$index", source = source, color = const(color),
                width = const(if (focus != null && index in focus.legIndices) 7.dp else 5.dp),
                opacity = const(1f),
                dasharray = if (leg.walking) const(listOf(2f, 2f)) else nil()
            )
        }
    }
}

/** A single Ramonda connection supplies stop times and selected vehicle positions. */
@Composable
private fun JourneyMapVehicles(
    journey: DirectionsItinerary,
    contextSource: MutableState<GeoJsonSource>,
    mapRevision: Long
) {
    val tripIdentities = journey.ramondaTrips()
    DisposableEffect(tripIdentities) {
        tripIdentities.forEach { RamondaWebSocket.subscribeTrackedTrip(it) }
        onDispose { tripIdentities.forEach(RamondaWebSocket::unsubscribeTrackedTrip) }
    }
    val snapshots by RamondaWebSocket.tripSnapshots.collectAsState()
    val tracked by RamondaWebSocket.tripVehicles.collectAsState()
    val features = tripIdentities.mapNotNull { identity ->
        val trip = snapshots[identity]?.initial
        if (trip?.is_cancelled == true || trip?.deleted == true) return@mapNotNull null
        val vehicle = tracked[identity] ?: return@mapNotNull null
        if (trip != null) vehicleContextFeatureFromSingleTrip(identity.chateau, trip, vehicle)
        else vehicleContextFeatureFromTrackedVehicle(identity.chateau, vehicle)
    }

    // Preserve the existing exact native-map fallback only until Ramonda has
    // answered for a trip. An explicit empty vehicle frame must clear its dot.
    var fallbackFeatures by remember { mutableStateOf(emptyMap<RamondaTripIdentity, Feature<Point, JsonObject>>()) }
    val unanswered = tripIdentities - tracked.keys
    LaunchedEffect(journey, mapRevision, snapshots, unanswered) {
        val requests = journey.legs.filterNot { it.street || it.cancelled }.mapNotNull { leg ->
            val identity = leg.ramondaIdentity()?.takeIf { it in unanswered } ?: return@mapNotNull null
            val trip = snapshots[identity]?.initial
            if (trip?.is_cancelled == true || trip?.deleted == true) return@mapNotNull null
            Triple(leg, identity, trip)
        }
        fallbackFeatures = if (requests.isEmpty()) emptyMap() else
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                try {
                    val matches = NativeRealtime.selectedJourneyVehicles(requests.map { it.second })
                    requests.zip(matches).mapNotNull { (request, match) ->
                        val (leg, identity, trip) = request
                        match ?: return@mapNotNull null
                        vehicleContextFeatureFromRouteVehicle(
                            identity.chateau, leg.routeId ?: match.vehicle.trip?.route_id.orEmpty(),
                            trip?.color ?: leg.routeColor, trip?.text_color ?: leg.routeTextColor,
                            trip?.route_short_name ?: leg.routeShortName,
                            trip?.route_long_name ?: leg.routeLongName, match.key, match.vehicle
                        )?.let { identity to it }
                    }.toMap()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("TripPlannerMap", "Native journey vehicle lookup failed", e)
                    emptyMap()
                }
            }
    }
    LaunchedEffect(features, fallbackFeatures, unanswered, contextSource.value) {
        setVehicleContextSource(contextSource, features + fallbackFeatures.filterKeys { it in unanswered }.values)
    }
    DisposableEffect(contextSource.value) {
        onDispose { setVehicleContextSource(contextSource, emptyList()) }
    }
}
