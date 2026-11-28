package com.catenarymaps.catenary

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class StopDepartureRowLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun longRealtimeTripNameSharesTwoLineHeadsign() {
        val headsign = "91 7TH - BELLFLOWER TO ARTESIA BLVD"
        val tripName = "$headsign " + "LONGREALTIMEIDENTIFIER".repeat(10)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(320.dp)) {
                    StopScreenRowV2(
                        event = StopEvent(
                            chateau = "longbeachtransit",
                            route_id = "91",
                            stop_id = "test",
                            headsign = headsign,
                            trip_short_name = tripName,
                            scheduled_departure = 1000L,
                            realtime_departure = 1120L,
                            vehicle_number = "1820",
                            trip_cancelled = false,
                            stop_cancelled = false,
                            trip_deleted = false
                        ),
                        routeInfo = StopRouteInfo(
                            color = "C9A000",
                            text_color = "FFFFFF",
                            short_name = "91",
                            route_type = 3
                        ),
                        currentTime = 400L,
                        zoneId = ZoneId.of("America/Los_Angeles"),
                        locale = Locale.US,
                        showSeconds = false,
                        showLocalTransitCountdowns = false,
                        modifier = Modifier.testTag("departure")
                    )
                }
            }
        }

        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("$headsign $tripName", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                it(layouts)
            }
        assertEquals(2, layouts.single().lineCount)
        compose.onNodeWithTag("departure").assertHeightIsAtMost(160.dp)
    }
}
