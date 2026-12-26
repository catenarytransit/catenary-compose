package com.catenarymaps.catenary

import java.time.Duration
import java.time.Instant

private fun validJourneyInstant(vararg candidates: String?): Instant? =
    candidates.firstNotNullOfOrNull { candidate ->
        candidate?.let { runCatching { Instant.parse(it) }.getOrNull() }
    }

private fun DirectionsLeg.progressDeparture(): Instant? =
    validJourneyInstant(departureCurrent, startTime, departureScheduled)

private fun DirectionsLeg.progressArrival(): Instant? =
    validJourneyInstant(arrivalCurrent, endTime, arrivalScheduled)

/**
 * The journey is over only after its destination and every known leg event are in the past.
 * Live transit arrivals can overrun the original itinerary end, particularly with an egress walk.
 */
internal fun DirectionsItinerary.estimatedJourneyEnd(): Instant? {
    val itineraryEnd = validJourneyInstant(endTime) ?: return null
    val lastEvent = legs.asSequence()
        .flatMap { sequenceOf(it.progressDeparture(), it.progressArrival()) }
        .filterNotNull()
        .maxOrNull()
    var end = maxOf(itineraryEnd, lastEvent ?: itineraryEnd)

    val lastTransit = legs.indexOfLast { !it.street }
    if (lastTransit >= 0 && lastTransit < legs.lastIndex) {
        val alighting = legs[lastTransit].progressArrival()
        val egressStart = legs[lastTransit + 1].progressDeparture()
        if (alighting != null && egressStart != null && alighting > egressStart) {
            // Realtime updates can move alighting later without retiming the saved egress legs.
            val egressEnd = legs.last().progressArrival() ?: itineraryEnd
            val egressDuration = Duration.between(egressStart, egressEnd)
            if (!egressDuration.isNegative) {
                val delayedEnd = runCatching { alighting.plus(egressDuration) }.getOrNull()
                if (delayedEnd != null) end = maxOf(end, delayedEnd)
            }
        }
    }
    return end
}

/** The first boarding time, not the start of the access walk or cycle. */
internal fun DirectionsItinerary.firstTransitDeparture(): Instant? =
    legs.firstOrNull { !it.street }?.progressDeparture()

internal fun Instant?.hasDepartedAt(now: Instant): Boolean =
    this != null && isBefore(now)

/** A time-based estimate of a transit leg, using realtime event times when available. */
internal data class JourneySegmentTiming(val departure: Instant, val arrival: Instant) {
    /** Boarding is inclusive; at alighting the marker leaves this segment. */
    fun isActiveAt(now: Instant): Boolean = now >= departure && now < arrival

    fun progressAt(now: Instant): Float {
        if (now <= departure) return 0f
        if (now >= arrival) return 1f
        fun Duration.fractionalSeconds() = seconds + nano / 1_000_000_000.0
        return (Duration.between(departure, now).fractionalSeconds() /
            Duration.between(departure, arrival).fractionalSeconds()).toFloat().coerceIn(0f, 1f)
    }
}

internal fun DirectionsLeg.journeySegmentTiming(): JourneySegmentTiming? {
    if (street || cancelled) return null
    val departure = progressDeparture() ?: return null
    val arrival = progressArrival() ?: return null
    return if (arrival > departure) JourneySegmentTiming(departure, arrival) else null
}

/** Journey order breaks ties when realtime predictions make consecutive legs overlap. */
internal fun activeJourneySegmentIndex(
    timings: List<JourneySegmentTiming?>,
    now: Instant
): Int = timings.indexOfFirst { it?.isActiveAt(now) == true }
