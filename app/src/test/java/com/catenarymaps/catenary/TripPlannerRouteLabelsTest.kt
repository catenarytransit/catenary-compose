package com.catenarymaps.catenary

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString

class TripPlannerRouteLabelsTest {
    @Test
    fun nationalRailUsesExistingOperatorExceptions() {
        for (agency in listOf("TW", "ME", "LO", "XR", "HX")) {
            assertTrue(NationalRailUtils.showsRouteName("nationalrailuk", agency))
        }
        assertFalse(NationalRailUtils.showsRouteName("nationalrailuk", "GW"))
        assertFalse(NationalRailUtils.showsRouteName("nationalrailuk", null))
        assertTrue(NationalRailUtils.showsRouteName("schweiz", null))
    }

    @Test
    fun routingAgencyIsDecodedAndOlderSavedLegsRemainReadable() {
        val leg = Json.decodeFromString<DirectionsLeg>("""{"mode":"RAIL","agencyId":"XR"}""")
        assertEquals("XR", leg.agencyId)
        assertNull(Json.decodeFromString<DirectionsLeg>("""{"mode":"RAIL"}""").agencyId)
    }

    @Test
    fun nationalRailUsesOperatorNameFromApiAndFallsBackToKnownAgency() {
        val leg = Json.decodeFromString<DirectionsLeg>(
            """{"mode":"RAIL","chateau":"nationalrailuk","agencyId":"GW","agencyName":"Great Western Railway","routeShortName":"","routeLongName":"London to Bristol","tripShortName":"1A23"}"""
        )
        assertFalse(leg.routingShowsRouteName())
        assertEquals("Great Western Railway", leg.routingOperatorLabel())
        assertEquals("Great Western Railway", leg.copy(agencyName = "").routingOperatorLabel())
        assertEquals("New Operator", leg.copy(agencyId = "ZZ", agencyName = "New Operator").routingOperatorLabel())
        assertNull(leg.copy(agencyId = "ZZ", agencyName = null).routingOperatorLabel())
        assertEquals("1A23", leg.copy(agencyId = "ZZ", agencyName = null).routingDetailTripNumber())
        assertNull(leg.copy(chateau = "schweiz").routingOperatorLabel())
    }

    @Test
    fun londonOvergroundUsesNamedLineDespiteBlankShortName() {
        val leg = Json.decodeFromString<DirectionsLeg>(
            """{"mode":"RAIL","chateau":"nationalrailuk","agencyId":"LO","agencyName":"London Overground","routeId":"LO-WINDRUSH","routeShortName":"","routeLongName":"Windrush Line"}"""
        )
        assertTrue(leg.routingShowsRouteName())
        assertTrue(leg.copy(agencyId = null).routingShowsRouteName())
        assertTrue(leg.copy(agencyId = null, agencyName = null).routingShowsRouteName())
        assertNull(leg.routingOperatorLabel())
        assertEquals(null to "Windrush Line", leg.routingRouteNames(preview = false))
        assertEquals(null to "Windrush", leg.routingRouteNames(preview = true))
        assertEquals(null to "Windrush", leg.copy(routeShortName = " ").routingRouteNames(preview = true))
    }

    @Test
    fun nationalRailHeadcodeAndLogoRemainSeparateFromOperatorLabel() {
        val leg = DirectionsLeg(
            mode = "RAIL", chateau = "nationalrailuk", agencyId = "GW",
            agencyName = "Great Western Railway", tripShortName = " 1A23 "
        )
        assertEquals("1A23", leg.routingNationalRailTrainNumber())
        assertEquals("1A23", leg.routingDetailTripNumber())
        assertEquals("Great Western Railway", leg.routingOperatorLabel())
        assertEquals("GreaterWesternRailway.svg", leg.routingNationalRailLogo()?.icon)
        assertEquals("GreaterWesternRailway.svg", leg.copy(agencyId = null).routingNationalRailLogo()?.icon)
        assertEquals("GreaterWesternRailway.svg", leg.copy(tripShortName = " ").routingNationalRailLogo()?.icon)
        assertNull(leg.copy(chateau = "schweiz").routingNationalRailLogo())
        assertEquals("1A23", leg.copy(chateau = "schweiz").routingDetailTripNumber())
        val thameslink = leg.copy(agencyId = "TL", agencyName = "Thameslink")
        assertEquals("1A23", thameslink.routingNationalRailTrainNumber())
        assertEquals("ThamesLink.svg", thameslink.routingNationalRailLogo()?.icon)
        val noLogo = leg.copy(agencyId = "XC", agencyName = "CrossCountry")
        assertEquals("1A23", noLogo.routingNationalRailTrainNumber())
        assertNull(noLogo.routingNationalRailLogo())
    }

    @Test
    fun greatNorthernLogoResolvesFromAgencyIdAndName() {
        val leg = DirectionsLeg("RAIL", chateau = "nationalrailuk", agencyId = "GN", tripShortName = "1A23")
        assertEquals("GN-logo.svg", leg.routingNationalRailLogo()?.icon)
        assertEquals("GN-logo.svg", leg.copy(agencyId = null, agencyName = "Great Northern").routingNationalRailLogo()?.icon)
        assertEquals("https://maps.catenarymaps.org/agencyicons/GN-logo.svg", NationalRailUtils.getAgencyIconUrl("f-networkrail:gn", null))
        assertEquals("https://maps.catenarymaps.org/agencyicons/GN-logo.svg", NationalRailUtils.getAgencyIconUrl(null, " Great Northern "))
        assertEquals("GN-logo.svg", NationalRailUtils.logoFile("GN-logo.svg", dark = true))
        assertEquals("1A23", leg.routingNationalRailTrainNumber())
    }

    @Test
    fun metroLikeServicesNeverShowOperationalHeadcodes() {
        for (agency in listOf("TW", "ME", "LO", "XR", "EL")) {
            val leg = DirectionsLeg("RAIL", chateau = "nationalrailuk", agencyId = agency, tripShortName = "9A01")
            assertTrue(leg.routingShowsRouteName())
            assertNull(leg.routingNationalRailTrainNumber())
            assertNull(leg.routingDetailTripNumber())
        }
        val byName = DirectionsLeg("RAIL", chateau = "nationalrailuk", agencyName = "Elizabeth Line", tripShortName = "9A01")
        assertNull(byName.routingDetailTripNumber())
        assertEquals("9A01", byName.copy(agencyName = null, agencyId = "HX").routingDetailTripNumber())
        val overground = byName.copy(agencyName = null, routeId = "LO-WINDRUSH")
        assertNull(overground.routingNationalRailTrainNumber())
    }

    @Test
    fun agencyLogosResolveFromNormalizedIdsAliasesAndRoutePrefixes() {
        val leg = DirectionsLeg("RAIL", chateau = "nationalrailuk", agencyId = " f-networkrail:gw ")
        assertEquals("GreaterWesternRailway.svg", leg.routingNationalRailLogo()?.icon)
        assertEquals("GreaterWesternRailway.svg", leg.copy(agencyId = null, agencyName = "First Greater Western Ltd").routingNationalRailLogo()?.icon)
        assertEquals("GreaterWesternRailway.svg", leg.copy(agencyId = null, routeId = "f-networkrail:GW_London").routingNationalRailLogo()?.icon)
        assertEquals("GreaterWesternRailwayBrighter.svg", NationalRailUtils.logoFile("GreaterWesternRailway.svg", dark = true))
        val elizabeth = leg.copy(agencyId = "EL", tripShortName = "9A01")
        assertEquals("Elizabeth_line_roundel.png", elizabeth.routingNationalRailLogo()?.icon)
        assertNull(elizabeth.routingNationalRailTrainNumber())
    }

    @Test
    fun timelineRemovesOnlyTrailingLineAndBranchWords() {
        assertEquals("Elizabeth", timelineRouteName("Elizabeth Line"))
        assertEquals("Red", timelineRouteName(" Red BRANCH "))
        assertEquals("Red", timelineRouteName("Red Line branch"))
        for (name in listOf("Skyline", "Branchville", "Line A", "Branch Road")) {
            assertEquals(name, timelineRouteName(name))
        }
    }
}
