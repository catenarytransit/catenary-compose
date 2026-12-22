package com.catenarymaps.catenary

import kotlinx.serialization.SerializationException
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class FloodAlertFeedTest {
    private val now = Instant.parse("2026-12-22T12:00:00Z")

    private fun feature(
        product: String,
        onset: String = "2026-12-22T11:00:00Z",
        ends: String = "2026-12-22T13:00:00Z"
    ): String = """
        {"type":"Feature","geometry":{"type":"Polygon","coordinates":[[[-118,34],[-117,34],[-117,35],[-118,34]]]},
         "properties":{"prod_type":"$product","ONSET":"$onset","ENDS":"$ends","description":"Detail","url":"https://api.weather.gov/alerts/test"}}
    """.trimIndent()

    private fun collection(vararg features: String): String =
        """{"features":[${features.joinToString(",")}],"extra":{"ignored":true},"type":"FeatureCollection"}"""

    private fun parse(text: String) = text.byteInputStream().use { decodeFloodAlerts(it, now) }

    @Test fun filtersDuringStreamingAndRetainsMarkersAndFutureOnsets() {
        val alerts = parse(collection(
            feature("Tornado Warning"),
            feature("Flash Flood Warning"),
            feature("Flood Warning", ends = "2026-12-22T12:00:00Z"),
            feature("Flood Warning", onset = "2026-12-22T12:30:00Z"),
            """{"type":"Feature","geometry":null,"properties":{"prod_type":"Flood Warning"}}"""
        ))
        assertEquals(2, alerts.size)
        assertTrue(alerts[0].isActive(now))
        assertFalse(alerts[1].isActive(now))
        assertTrue(alerts[1].isActive(Instant.parse("2026-12-22T12:30:00Z")))
        assertFalse(alerts[1].isActive(Instant.parse("2026-12-22T13:00:00Z")))
        assertTrue(alerts[0].outline.properties.isEmpty())
        assertEquals("Detail", alerts[0].marker?.properties?.hazardText("description"))
        assertEquals("Flash Flood Warning", alerts[0].marker?.properties?.hazardText("prod_type"))
        assertEquals(-118.0, alerts[0].marker!!.geometry.coordinates.longitude, 0.0)
    }

    @Test fun emptyAndInvalidCollections() {
        assertTrue(parse(collection()).isEmpty())
        for (invalid in listOf(
            """{"type":"NotAFeatureCollection","features":[]}""",
            """{"type":"FeatureCollection"}""",
            collection(feature("Flood Warning")).dropLast(1)
        )) {
            try {
                parse(invalid)
                fail("Accepted invalid collection")
            } catch (_: SerializationException) {
                // A failed refresh must not replace the last good snapshot.
            }
        }
    }

    @Test fun viewportUsesIntersectionAndZoom() {
        assertTrue(floodViewportIntersectsConus(10.0, -119.0, 33.0, -117.0, 35.0))
        assertFalse(floodViewportIntersectsConus(9.9, -119.0, 33.0, -117.0, 35.0))
        assertFalse(floodViewportIntersectsConus(12.0, 2.0, 48.0, 3.0, 49.0))
        assertFalse(floodViewportIntersectsConus(12.0, 139.0, 35.0, 140.0, 36.0))
        assertFalse(floodViewportIntersectsConus(12.0, -150.0, 60.0, -149.0, 61.0))
        assertFalse(floodViewportIntersectsConus(12.0, -158.0, 21.0, -157.0, 22.0))
        assertTrue(floodViewportIntersectsConus(10.0, -126.0, 36.0, -124.0, 37.0))
        assertTrue(floodViewportIntersectsConus(10.0, 241.0, 33.0, 243.0, 35.0))
        assertFalse(floodViewportIntersectsConus(10.0, 179.0, 30.0, -179.0, 31.0))
    }

    @Test fun parserChecksCancellationWhileReadingFeatures() {
        var checked = 0
        try {
            collection(feature("Flood Warning"), feature("Flood Warning"))
                .byteInputStream().use {
                    decodeFloodAlerts(it, now) {
                        if (++checked == 2) throw java.util.concurrent.CancellationException()
                    }
                }
            fail("Expected cancellation")
        } catch (_: java.util.concurrent.CancellationException) {
            assertEquals(2, checked)
        }
    }
}
