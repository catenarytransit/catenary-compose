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
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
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
}
