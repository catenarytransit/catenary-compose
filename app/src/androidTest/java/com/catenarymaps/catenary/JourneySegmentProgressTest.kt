package com.catenarymaps.catenary

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class JourneySegmentProgressTest {
    @get:Rule
    val compose = createComposeRule()

    private val leg = DirectionsLeg(
        mode = "BUS", startTime = "2026-12-26T10:00:00Z", endTime = "2026-12-26T10:20:00Z"
    )

    private fun progress(value: Float) = SemanticsMatcher.expectValue(
        SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(value, 0f..1f)
    )

    @Test
    fun markerTracksClockWithoutChangingLeg() {
        val clock = mutableStateOf(Instant.parse("2026-12-26T09:59:59Z"))
        compose.setContent {
            JourneySegmentProgress(leg, Color.Blue, Color.White, clock, Modifier.size(100.dp, 24.dp))
        }
        compose.onNode(progress(0f)).assertExists()
        compose.runOnIdle { clock.value = Instant.parse("2026-12-26T10:10:00Z") }
        compose.onNode(progress(0.5f)).assertExists()
        compose.runOnIdle { clock.value = Instant.parse("2026-12-26T10:30:00Z") }
        compose.onNode(progress(1f)).assertExists()
    }

    @Test
    fun journeyDetailsExposeTheSameProgress() {
        val clock = mutableStateOf(Instant.parse("2026-12-26T10:05:00Z"))
        compose.setContent {
            MaterialTheme {
                Box(Modifier.size(300.dp, 500.dp)) {
                    JourneyLegDetails(leg, false, null, clock = clock)
                }
            }
        }
        compose.onNode(progress(0.25f), useUnmergedTree = true).assertExists()
    }

    @Test
    fun summaryShowsOnlyTheCurrentLegAndHidesMarkersDuringTransfers() {
        val nextLeg = leg.copy(
            mode = "BUS",
            startTime = "2026-12-26T10:30:00Z",
            endTime = "2026-12-26T10:50:00Z",
            routeId = "next"
        )
        val journey = DirectionsItinerary(leg.startTime!!, nextLeg.endTime!!, legs = listOf(leg, nextLeg))
        val clock = mutableStateOf(Instant.parse("2026-12-26T09:59:59Z"))
        val anyProgress = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
        compose.setContent {
            MaterialTheme {
                JourneyPreviewContent(journey, streetUsUnits = false, clock = clock)
            }
        }
        compose.onAllNodes(anyProgress, useUnmergedTree = true).assertCountEquals(0)
        compose.runOnIdle { clock.value = Instant.parse("2026-12-26T10:10:00Z") }
        compose.onAllNodes(anyProgress, useUnmergedTree = true).assertCountEquals(1)
        compose.onNode(progress(0.5f), useUnmergedTree = true).assertExists()
        compose.runOnIdle { clock.value = Instant.parse("2026-12-26T10:20:00Z") }
        compose.onAllNodes(anyProgress, useUnmergedTree = true).assertCountEquals(0)
        compose.runOnIdle { clock.value = Instant.parse("2026-12-26T10:35:00Z") }
        compose.onAllNodes(anyProgress, useUnmergedTree = true).assertCountEquals(1)
        compose.onNode(progress(0.25f), useUnmergedTree = true).assertExists()
        compose.runOnIdle { clock.value = Instant.parse("2026-12-26T10:50:00Z") }
        compose.onAllNodes(anyProgress, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun savedJourneyShowsLocalizedEndedTextOnlyOnceItReachesTheDestination() {
        val walk = DirectionsLeg(
            mode = "WALK", startTime = leg.endTime, endTime = "2026-12-26T10:25:00Z"
        )
        val journey = DirectionsItinerary(leg.startTime!!, walk.endTime!!, legs = listOf(leg, walk))
        val snapshot = SavedJourney(
            journey, DirectionsLocation("Origin", 34.0, -118.0),
            DirectionsLocation("Destination", 34.1, -118.1)
        )
        val clock = mutableStateOf(Instant.parse("2026-12-26T10:20:00Z"))
        val endedLabel = InstrumentationRegistry.getInstrumentation().targetContext
            .getString(R.string.directions_journey_ended)
        compose.setContent {
            MaterialTheme {
                SavedJourneyCard(snapshot, streetUsUnits = false, clock = clock, onClick = {})
            }
        }
        compose.onNodeWithText("Origin → Destination", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText(endedLabel).assertDoesNotExist()
        compose.runOnIdle { clock.value = Instant.parse("2026-12-26T10:25:00Z") }
        val footer = compose.onNodeWithText(endedLabel, useUnmergedTree = true)
        footer.assertIsDisplayed().assert(hasAnyAncestor(hasClickAction()))
        val title = compose.onNodeWithText("Origin → Destination", useUnmergedTree = true)
        title.assertIsDisplayed()
        assertTrue(footer.fetchSemanticsNode().boundsInRoot.top >= title.fetchSemanticsNode().boundsInRoot.bottom)
    }
}
