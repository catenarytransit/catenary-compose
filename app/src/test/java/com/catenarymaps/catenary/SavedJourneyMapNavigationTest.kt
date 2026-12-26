package com.catenarymaps.catenary

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SavedJourneyMapNavigationTest {
    private fun savedJourney(mode: String) = SavedJourney(
        DirectionsItinerary(
            "2026-12-26T17:00:00Z", "2026-12-26T17:30:00Z",
            legs = listOf(DirectionsLeg(
                mode, legGeometry = DirectionsGeometry("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5)
            ))
        ),
        DirectionsLocation("Home", 38.5, -120.2),
        DirectionsLocation("Destination", 43.252, -126.453)
    )

    @Test
    fun savedMapUsesTheStoredItineraryAndReturnsToTheSameDetails() {
        val snapshot = savedJourney("BUS")
        val planner = TripPlannerViewModel()
        planner.openSavedJourney(snapshot)
        assertFalse(planner.usingMap)
        planner.mapMode = true
        assertTrue(planner.usingMap)
        assertEquals(snapshot.journey, planner.selectedJourney)
        assertEquals(snapshot.origin, planner.origin)
        assertEquals(snapshot.destination, planner.destination)
        assertFalse(planner.loading)
        assertFalse(planner.searched)

        planner.mapMode = false
        assertFalse(planner.usingMap)
        assertTrue(planner.details)
        assertEquals(snapshot.journey, planner.selectedJourney)
    }

    @Test
    fun openingAnotherSavedJourneyDoesNotReuseThePreviousMapMode() {
        val planner = TripPlannerViewModel()
        planner.openSavedJourney(savedJourney("WALK"))
        assertTrue(planner.streetOnly)
        assertTrue(planner.usingMap)
        planner.mapMode = true

        val bus = savedJourney("BUS")
        planner.openSavedJourney(bus)
        assertFalse(planner.usingMap)
        assertEquals(bus.journey, planner.selectedJourney)
    }

    @Test
    fun savedMapDestinationSurvivesStackSerializationAndTripInfoBack() {
        val destination = CatenaryStackEnum.SavedJourneyMapStack(savedJourney("BUS").journey.identity())
        val stack = listOf<CatenaryStackEnum>(
            destination,
            CatenaryStackEnum.SingleTrip("feed", "trip", null, null, null, null, 3)
        )
        val restored = ArrayDeque(Json.decodeFromString<List<CatenaryStackEnum>>(Json.encodeToString(stack)))
        assertEquals(stack, restored.toList())
        restored.removeLast()
        assertEquals(destination, restored.last())
        restored.removeLast()
        assertTrue(restored.isEmpty())
    }
}
