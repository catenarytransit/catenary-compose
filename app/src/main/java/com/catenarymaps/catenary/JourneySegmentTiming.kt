package com.catenarymaps.catenary

import java.time.Duration
import java.time.Instant

private fun validJourneyInstant(vararg candidates: String?): Instant? =
    candidates.firstNotNullOfOrNull { candidate ->
        candidate?.let { runCatching { Instant.parse(it) }.getOrNull() }
    }

private fun DirectionsLeg.progressDeparture(): Instant? =
    validJourneyInstant(departureCurrent, startTime, departureScheduled)

/** The first boarding time, not the start of the access walk or cycle. */
internal fun DirectionsItinerary.firstTransitDeparture(): Instant? =
    legs.firstOrNull { !it.street }?.progressDeparture()

internal fun Instant?.hasDepartedAt(now: Instant): Boolean =
    this != null && isBefore(now)

/** A time-based estimate of a transit leg, using realtime event times when available. */
internal data class JourneySegmentTiming(val departure: Instant, val arrival: Instant) {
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
    val arrival = validJourneyInstant(arrivalCurrent, endTime, arrivalScheduled) ?: return null
    return if (arrival > departure) JourneySegmentTiming(departure, arrival) else null
}
