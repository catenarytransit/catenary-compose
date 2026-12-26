package com.catenarymaps.catenary

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.spatialk.geojson.Position

@RunWith(AndroidJUnit4::class)
class NativeTripLocationMatcherTest {
    @Test
    fun nativeMatcherReturnsOriginalTimetableIndicesAndReleasesHandle() {
        val a = Position(0.0, 0.0)
        val b = Position(0.01, 0.0)
        val c = Position(0.02, 0.0)
        val shape = listOf(a, b, c)
        val matcher = requireNotNull(NativeRealtime.openTripMatcher(shape, shape))
        try {
            assertEquals(UserTripMarker(atStopIndex = 1), matcher.locate(0.0, 0.01, 3))
            val marker = requireNotNull(matcher.locate(0.0, 0.015, 3))
            assertNull(marker.atStopIndex)
            assertEquals(1, marker.segmentIndex)
            assertEquals(0.5f, requireNotNull(marker.segmentProgress), 0.00001f)
            assertNull(matcher.locate(1.0, 0.015, 3))
            assertNull(matcher.locate(0.0, 0.01, 700))
        } finally {
            matcher.close()
        }
        matcher.close()
        assertNull(matcher.locate(0.0, 0.01, 3))

        val incomplete = requireNotNull(NativeRealtime.openTripMatcher(shape, listOf(a, null, c)))
        try {
            assertNull(incomplete.locate(0.0, 0.01, 3))
            assertEquals(UserTripMarker(atStopIndex = 2), incomplete.locate(0.0, 0.02, 3))
        } finally {
            incomplete.close()
        }
        assertNull(NativeRealtime.openTripMatcher(listOf(a, a), listOf(a)))
    }
}
