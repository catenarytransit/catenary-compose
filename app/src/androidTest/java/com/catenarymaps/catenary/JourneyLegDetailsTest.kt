package com.catenarymaps.catenary

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

class JourneyLegDetailsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun headcodeRemainsVisibleWithLongOperatorNameAndLogo() {
        showLeg(
            DirectionsLeg(
                mode = "RAIL", routeType = 2, chateau = "nationalrailuk",
                agencyId = "GW", agencyName = "Great Western Railway",
                tripShortName = "1A23"
            )
        )
        compose.onNodeWithText("1A23").assertIsDisplayed()
        compose.onNodeWithText("Great Western Railway").assertIsDisplayed()
    }

    @Test
    fun headcodeRemainsVisibleWhenOperatorHasNoLogo() {
        showLeg(
            DirectionsLeg(
                mode = "RAIL", routeType = 2, chateau = "nationalrailuk",
                agencyId = "GR", agencyName = "London North Eastern Railway",
                tripShortName = "1E03"
            )
        )
        compose.onNodeWithText("1E03").assertIsDisplayed()
        compose.onNodeWithText("London North Eastern Railway").assertIsDisplayed()
    }

    @Test
    fun elizabethLineStillSuppressesTheHeadcode() {
        showLeg(
            DirectionsLeg(
                mode = "RAIL", routeType = 2, chateau = "nationalrailuk",
                agencyId = "XR", agencyName = "Elizabeth Line",
                routeId = "XR", routeShortName = "Elizabeth Line",
                tripShortName = "9A01"
            )
        )
        compose.onNodeWithText("9A01").assertDoesNotExist()
    }

    private fun showLeg(leg: DirectionsLeg) {
        compose.setContent {
            MaterialTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale = 1.3f)
                ) {
                    Box(Modifier.width(280.dp)) {
                        JourneyLegDetails(
                            leg = leg,
                            streetUsUnits = false,
                            onTripInfo = null
                        )
                    }
                }
            }
        }
    }
}
