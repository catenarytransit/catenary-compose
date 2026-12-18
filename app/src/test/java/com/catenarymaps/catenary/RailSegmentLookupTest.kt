package com.catenarymaps.catenary

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class RailSegmentLookupTest {
    private val key = RailSegmentKey("f-sncb", "sncb", "SNCB", "a".repeat(64))

    @Test fun exactHitReplacesOnlyIntercityAndDeduplicatesLabels() {
        val properties = Json.parseToJsonElement(
            """{"geometry_type":"segment","scope":"operator_map","route_type":2.0,
                "onestop_feed_id":"f-sncb","chateau":"sncb","group_id":"SNCB",
                "segment_id":"${key.segment_id}"}"""
        ).jsonObject
        val bus = Json.parseToJsonElement(
            """{"chateau":"a","routes":"{B1,B2}","route_type":3,"color":"aa5511"}"""
        ).jsonObject
        val result = renderedRoutes(listOf(properties, bus, properties, bus))
        assertEquals(listOf(key), result.lookup?.railSegments)
        assertEquals(listOf("B1", "B2"), result.hits.map { it.route_id })
        assertEquals("#aa5511", (result.hits.first().toSelectionOption().data as MapSelectionSelector.RouteMapSelector).colour)
    }

    @Test fun inlineRailAndFerryStayLocal() {
        val rail = Json.parseToJsonElement(
            """{"geometry_type":"segment","scope":"operator_map","route_type":2,
                "onestop_feed_id":"f-sncb","chateau":"sncb","group_id":"SNCB",
                "segment_id":"${key.segment_id}","routes":"[\"IC\"]","route_label":"InterCity"}"""
        ).jsonObject
        val ferry = Json.parseToJsonElement(
            """{"chateau":"other","routes":"{\"a,b\",NULL,IC}","route_type":4}"""
        ).jsonObject
        val result = renderedRoutes(listOf(rail, ferry, null))
        assertNull(result.lookup)
        assertEquals(listOf("IC", "a,b", "IC"), result.hits.map { it.route_id })
        assertEquals("InterCity", result.hits.first().name)
        assertEquals(4, result.hits.last().route_type)
    }

    @Test fun namedLinesUseExplicitIdAndEmptyTapsStayEmpty() {
        val line = Json.parseToJsonElement(
            """{"chateau":"a","route_type":1,"route_id":"M","routes":["M","other"]}"""
        ).jsonObject
        assertEquals("M", renderedRoutes(listOf(line)).hits.single().route_id)
        assertEquals(RenderedRoutes(emptyList(), null), renderedRoutes(emptyList()))
    }

    @Test fun mapsBirchResponseToRailSelection() {
        val row = Json { ignoreUnknownKeys = true }.decodeFromString<RailSegmentRoute>(
            """{"route_id":"IC","chateau":"sncb","name":"InterCity","color":"005599","text_color":"ffffff"}"""
        )
        assertEquals(ServerRouteHit("sncb", "IC", "005599", "InterCity", 2), row.asRouteHit())
        assertEquals("515152", row.copy(color = null).asRouteHit().colour)
    }

    @Test fun corridorNamesKeepIdsOnlyForNavigation() {
        val id = "FR:Line::85c9b33c-99d6-4eb1-9be9-9ace0179c60d:"
        val row = RailSegmentRoute("fr", id, "P33 · $id")
        assertEquals("P33", row.asRouteHit().name)
        assertEquals(id, row.asRouteHit().route_id)
        assertEquals("Rail", row.copy(name = id).asRouteHit().name)
        assertEquals("Rail", row.copy(name = " ").asRouteHit().name)
        assertEquals("P33 · Express", row.copy(name = "P33 · Express").asRouteHit().name)
    }
}
