package com.catenarymaps.catenary

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class RailSegmentLookupTest {
    private val tap = RouteClickLookup(50.0, 4.0, 10.0, false, false, true, false)
    private val key = RailSegmentKey("f-sncb", "sncb", "SNCB", "a".repeat(64))

    @Test fun exactHitReplacesOnlyIntercityAndDeduplicatesLabels() {
        val properties = Json.parseToJsonElement(
            """{"geometry_type":"segment","scope":"operator_map","route_type":2.0,
                "onestop_feed_id":"f-sncb","chateau":"sncb","group_id":"SNCB",
                "segment_id":"${key.segment_id}"}"""
        ).jsonObject
        val hit = railSegmentKey(properties)
        assertEquals(key, hit)
        val exact = tap.withRailHits(listOf(hit, hit))
        assertEquals(listOf(key), exact.railSegments)
        assertFalse(exact.needsPointLookup())
        val mixed = tap.copy(bus = true, other = true, coach = true, localRail = true)
            .withRailHits(listOf(hit))
        assertTrue(mixed.bus && mixed.other && mixed.coach && mixed.localRail)
        assertFalse(mixed.intercityRail)
        assertTrue(mixed.needsPointLookup())
    }

    @Test fun ordinaryShapesAndOldStackEntriesKeepPointLookup() {
        assertEquals(tap, tap.withRailHits(emptyList()))
        assertEquals(tap, tap.withRailHits(listOf(null)))
        assertTrue(tap.withRailHits(listOf(key, null)).intercityRail)
        val hidden = tap.copy(intercityRail = false, other = true)
        assertEquals(hidden, hidden.withRailHits(listOf(key)))
        val old = Json.decodeFromString<RouteClickLookup>(
            """{"latitude":50,"longitude":4,"zoom":10,"bus":false,"localRail":false,
                "intercityRail":true,"other":false}"""
        )
        assertEquals(tap, old)
    }

    @Test fun mapsBirchResponseToRailSelection() {
        val row = Json { ignoreUnknownKeys = true }.decodeFromString<RailSegmentRoute>(
            """{"route_id":"IC","chateau":"sncb","name":"InterCity","color":"005599","text_color":"ffffff"}"""
        )
        assertEquals(ServerRouteHit("sncb", "IC", "005599", "InterCity", 2), row.asRouteHit())
        assertEquals("515152", row.copy(color = null).asRouteHit().colour)
    }
}
