package com.catenarymaps.catenary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.maplibre.spatialk.geojson.BoundingBox

/** Groups match detailLegs(), but retain the original geometry and its provenance. */
internal fun DirectionsItinerary.detailLegGroups(): List<List<DirectionsLeg>> =
    legs.fold(emptyList<List<DirectionsLeg>>()) { groups, leg ->
        val previous = groups.lastOrNull()?.lastOrNull()
        if (previous?.street == true && previous.mode == leg.mode && leg.street)
            groups.dropLast(1) + listOf(groups.last() + leg)
        else groups + listOf(listOf(leg))
    }

internal fun transferFocusAt(groups: List<List<DirectionsLeg>>, index: Int): JourneyTransferFocus? {
    val legs = groups.getOrNull(index) ?: return null
    if (!legs.all { it.walking }) return null
    val arrival = groups.take(index).flatten().lastOrNull { !it.street } ?: return null
    val departure = groups.drop(index + 1).flatten().firstOrNull { !it.street } ?: return null
    val start = groups.take(index).sumOf { it.size }
    return JourneyTransferFocus(legs, start until start + legs.size, arrival, departure)
}

internal data class JourneyTransferFocus(
    val legs: List<DirectionsLeg>,
    val legIndices: IntRange,
    val arrival: DirectionsLeg,
    val departure: DirectionsLeg
) {
    val samePlatform: Boolean
        get() {
            val a = arrival.to ?: return false
            val b = departure.from ?: return false
            val aPlatform = a.estimatedQuay ?: arrival.toPlatform ?: a.plannedQuay ?: a.platform ?: a.platformCode
            val bPlatform = b.estimatedQuay ?: departure.fromPlatform ?: b.plannedQuay ?: b.platform ?: b.platformCode
            val sameStop = !arrival.chateau.isNullOrBlank() && arrival.chateau == departure.chateau &&
                !a.stopId.isNullOrBlank() && a.stopId == b.stopId
            val sameCoordinates = a.coordinates() != null && a.coordinates() == b.coordinates()
            val samePlace = sameStop || sameCoordinates
            // An explicitly different quay always wins over a shared station ID.
            val ap = aPlatform?.trim()?.takeIf { it.isNotEmpty() }
            val bp = bPlatform?.trim()?.takeIf { it.isNotEmpty() }
            return samePlace && ((ap != null && ap == bp) ||
                (sameStop && sameCoordinates && ap == null && bp == null))
        }

    fun distanceMeters(): Double? {
        if (samePlatform) return null
        var total = 0.0
        for (leg in legs) total += directionsDistance(leg) ?: return null
        return total
    }

    fun bounds(): BoundingBox? {
        val points = (legs.flatMap { directionsCoordinates(it) } +
            listOfNotNull(legs.firstOrNull()?.from?.coordinates(), legs.lastOrNull()?.to?.coordinates(),
                arrival.to?.coordinates(), departure.from?.coordinates()))
            .filter { (lat, lon) -> lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0 }
        if (points.isEmpty()) return null
        // A zero-length same-platform transfer still needs a usable close-up.
        val pad = 0.00015
        return BoundingBox(
            (points.minOf { it.second } - pad).coerceAtLeast(-180.0),
            (points.minOf { it.first } - pad).coerceAtLeast(-90.0),
            (points.maxOf { it.second } + pad).coerceAtMost(180.0),
            (points.maxOf { it.first } + pad).coerceAtMost(90.0)
        )
    }
}

private fun DirectionsPoint.coordinates(): Pair<Double, Double>? {
    val latitude = lat ?: return null
    val longitude = lon ?: return null
    return (latitude to longitude).takeIf {
        latitude.isFinite() && longitude.isFinite() && latitude in -90.0..90.0 && longitude in -180.0..180.0
    }
}

@Composable
internal fun JourneyTransferMapHeader(
    focus: JourneyTransferFocus,
    streetUsUnits: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val distance = rememberBackgroundValue(focus, null as Double?) { it.distanceMeters() }
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = TripPlannerColors.background, shadowElevation = 4.dp) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                distance?.let { stringResource(R.string.directions_transfer_walk_distance, plannerDistance(it, streetUsUnits)) }
                    ?: stringResource(R.string.directions_change),
                modifier = Modifier.weight(1f),
                color = TripPlannerColors.content,
                style = MaterialTheme.typography.titleLarge
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, stringResource(R.string.directions_close_transfer_map),
                    tint = TripPlannerColors.content)
            }
        }
    }
}
