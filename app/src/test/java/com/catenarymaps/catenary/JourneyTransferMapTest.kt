package com.catenarymaps.catenary

import org.junit.Assert.*
import org.junit.Test

class JourneyTransferMapTest {
    private val a = DirectionsPoint("Station", 47.377, 8.54, stopId = "a", platform = "1")
    private val b = a.copy(lat = 47.378, stopId = "b", platform = "2")
    private fun transit(from: DirectionsPoint = a, to: DirectionsPoint = a) =
        DirectionsLeg("RAIL", chateau = "test", from = from, to = to)
    private fun walk(from: DirectionsPoint, to: DirectionsPoint, geometry: DirectionsGeometry? = null) =
        DirectionsLeg("WALK", from = from, to = to, duration = 120.0, legGeometry = geometry)
    private fun itinerary(vararg legs: DirectionsLeg) = DirectionsItinerary("", "", legs = legs.toList())
    @Test fun samePlatformChangeHasNoWalkingDistanceAndCanBeFramed() {
        val groups = itinerary(transit(), walk(a, a), transit()).detailLegGroups()
        val focus = transferFocusAt(groups, 1)!!
        assertTrue(focus.samePlatform)
        assertNull(focus.distanceMeters())
        assertNotNull(focus.bounds())
    }
    @Test fun differentPlatformAtSameCoordinatesStillNeedsTransfer() {
        val other = a.copy(platform = "2")
        val focus = transferFocusAt(itinerary(transit(), walk(a, other), transit(from = other)).detailLegGroups(), 1)!!
        assertFalse(focus.samePlatform)
        assertNull(focus.distanceMeters())
    }
    @Test fun groupedTransferKeepsAllRawIndicesAndDoesNotInventDistance() {
        val middle = a.copy(lat = 47.3775)
        val first = walk(a, middle, DirectionsGeometry(encodeDirectionsPolyline(listOf(47.377 to 8.54, 47.3775 to 8.54))))
        val second = walk(middle, b)
        val groups = itinerary(walk(a, a), transit(), first, second, transit(from = b), walk(b, b)).detailLegGroups()
        val focus = transferFocusAt(groups, 2)!!
        assertEquals(2..3, focus.legIndices)
        assertFalse(focus.samePlatform)
        assertNull(focus.distanceMeters())
        assertNotNull(focus.bounds())
        assertNull(transferFocusAt(groups, 0))
        assertNull(transferFocusAt(groups, 4))
    }
    @Test fun measuredTransferUsesOriginalGeometry() {
        val measured = walk(a, b, DirectionsGeometry(encodeDirectionsPolyline(listOf(47.377 to 8.54, 47.378 to 8.54))))
        val focus = transferFocusAt(itinerary(transit(), measured, transit(from = b)).detailLegGroups(), 1)!!
        assertTrue(focus.distanceMeters()!! > 100.0)
    }
}
