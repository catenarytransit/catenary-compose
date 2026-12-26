package com.catenarymaps.catenary

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class JourneySegmentTimingTest {
    private val bus = DirectionsLeg(
        mode = "BUS",
        startTime = "2026-12-26T10:00:00Z",
        endTime = "2026-12-26T10:20:00Z"
    )

    private fun time(value: String) = Instant.parse(value)

    @Test
    fun progressMovesFromStartToEndAndIsClampedOutsideTheLeg() {
        val timing = bus.journeySegmentTiming()!!
        assertEquals(0f, timing.progressAt(time("2026-12-26T09:55:00Z")), 0f)
        assertEquals(0f, timing.progressAt(time("2026-12-26T10:00:00Z")), 0f)
        assertEquals(0.25f, timing.progressAt(time("2026-12-26T10:05:00Z")), 0.0001f)
        assertEquals(0.5f, timing.progressAt(time("2026-12-26T10:10:00Z")), 0.0001f)
        assertEquals(1f, timing.progressAt(time("2026-12-26T10:20:00Z")), 0f)
        assertEquals(1f, timing.progressAt(time("2026-12-26T10:30:00Z")), 0f)
    }

    @Test
    fun realtimeEventsOverrideTheOriginalLegTimes() {
        val delayed = bus.copy(
            serviceDeparture = DirectionsEventTime(
                timetabledTime = bus.startTime,
                estimatedTime = "2026-12-26T10:05:00Z",
                recordedAtTime = "2026-12-26T10:10:00Z"
            ),
            serviceArrival = DirectionsEventTime(
                timetabledTime = bus.endTime,
                estimatedTime = "2026-12-26T10:30:00Z"
            )
        )
        val timing = delayed.journeySegmentTiming()!!
        assertEquals(0f, timing.progressAt(time("2026-12-26T10:08:00Z")), 0f)
        assertEquals(0.5f, timing.progressAt(time("2026-12-26T10:20:00Z")), 0.0001f)
    }

    @Test
    fun progressUsesAbsoluteTimeAcrossMidnightAndTimezones() {
        val timing = bus.copy(
            startTime = "2026-12-26T23:50:00-08:00",
            endTime = "2026-12-27T01:10:00-07:00"
        ).journeySegmentTiming()!!
        assertEquals(0.5f, timing.progressAt(time("2026-12-27T08:00:00Z")), 0.0001f)
    }

    @Test
    fun streetCancelledAndInvalidLegsHaveNoProgressMarker() {
        assertNull(bus.copy(mode = "WALK").journeySegmentTiming())
        assertNull(bus.copy(mode = "BICYCLE").journeySegmentTiming())
        assertNull(bus.copy(cancelled = true).journeySegmentTiming())
        assertNull(bus.copy(startTime = null).journeySegmentTiming())
        assertNull(bus.copy(endTime = "bad").journeySegmentTiming())
        assertNull(bus.copy(endTime = bus.startTime).journeySegmentTiming())
        assertNull(bus.copy(endTime = "2026-12-26T09:59:00Z").journeySegmentTiming())
    }

    @Test
    fun departedStylingUsesFirstTransitNotAccessWalkOrLaterTransfer() {
        val walk = bus.copy(
            mode = "WALK",
            startTime = "2026-12-26T09:50:00Z",
            endTime = bus.startTime
        )
        val train = bus.copy(mode = "RAIL", startTime = "2026-12-26T10:30:00Z")
        val journey = DirectionsItinerary(walk.startTime!!, bus.endTime!!, legs = listOf(walk, bus, train))
        val boarding = journey.firstTransitDeparture()
        assertFalse(boarding.hasDepartedAt(time("2026-12-26T09:55:00Z")))
        assertFalse(boarding.hasDepartedAt(time("2026-12-26T10:00:00Z")))
        assertTrue(boarding.hasDepartedAt(time("2026-12-26T10:00:01Z")))
        assertFalse(journey.copy(legs = listOf(walk)).firstTransitDeparture().hasDepartedAt(
            time("2026-12-26T10:30:00Z")
        ))
        // A missing first boarding time must not fall through to a later transfer.
        assertNull(journey.copy(legs = listOf(walk, bus.copy(startTime = null), train)).firstTransitDeparture())
    }

    @Test
    fun delayedBoardingRemainsUndimmedUntilItsEffectiveDeparture() {
        val delayed = bus.copy(serviceDeparture = DirectionsEventTime(
            timetabledTime = bus.startTime, estimatedTime = "2026-12-26T10:10:00Z"
        ))
        val journey = DirectionsItinerary(bus.startTime!!, bus.endTime!!, legs = listOf(delayed))
        assertFalse(journey.firstTransitDeparture().hasDepartedAt(time("2026-12-26T10:05:00Z")))
        assertTrue(journey.firstTransitDeparture().hasDepartedAt(time("2026-12-26T10:11:00Z")))
    }

    @Test
    fun onlyCurrentTransitSegmentIsSelectedBetweenBoardingAndAlighting() {
        val first = bus.journeySegmentTiming()!!
        val second = bus.copy(
            mode = "RAIL", startTime = "2026-12-26T10:30:00Z", endTime = "2026-12-26T11:00:00Z"
        ).journeySegmentTiming()!!
        val timings = listOf(null, first, null, second, null)
        assertEquals(-1, activeJourneySegmentIndex(timings, time("2026-12-26T09:59:59Z")))
        assertEquals(1, activeJourneySegmentIndex(timings, time("2026-12-26T10:00:00Z")))
        assertEquals(1, activeJourneySegmentIndex(timings, time("2026-12-26T10:19:59Z")))
        assertEquals(-1, activeJourneySegmentIndex(timings, time("2026-12-26T10:20:00Z")))
        assertEquals(-1, activeJourneySegmentIndex(timings, time("2026-12-26T10:29:59Z")))
        assertEquals(3, activeJourneySegmentIndex(timings, time("2026-12-26T10:30:00Z")))
        assertEquals(-1, activeJourneySegmentIndex(timings, time("2026-12-26T11:00:00Z")))
    }

    @Test
    fun overlappingRealtimeLegsKeepTheMarkerOnTheEarlierLegUntilItsArrival() {
        val first = bus.copy(serviceArrival = DirectionsEventTime(
            estimatedTime = "2026-12-26T10:35:00Z"
        )).journeySegmentTiming()
        val second = bus.copy(
            startTime = "2026-12-26T10:30:00Z", endTime = "2026-12-26T11:00:00Z"
        ).journeySegmentTiming()
        val timings = listOf(first, second)
        assertEquals(0, activeJourneySegmentIndex(timings, time("2026-12-26T10:32:00Z")))
        assertEquals(1, activeJourneySegmentIndex(timings, time("2026-12-26T10:35:00Z")))
    }
}
