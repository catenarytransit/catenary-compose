package com.catenarymaps.catenary

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Rule
import org.junit.Test

class RetainedJourneyPresentationTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun realtimeRecalculationRetainsPreviousPresentationUntilReady() {
        var input by mutableStateOf(1)
        val calculationStarted = CountDownLatch(1)
        val releaseCalculation = CountDownLatch(1)
        compose.setContent {
            val presented = rememberRetainedBackgroundValue("same-journey", input, "initial") {
                if (it == 2) {
                    calculationStarted.countDown()
                    releaseCalculation.await(10, TimeUnit.SECONDS)
                }
                "leg $it"
            }
            Text(presented)
        }
        fun waitFor(text: String) {
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            }
        }
        try {
            waitFor("leg 1")
            compose.runOnIdle { input = 2 }
            compose.waitUntil(timeoutMillis = 5_000) { calculationStarted.count == 0L }
            compose.onNodeWithText("leg 1").assertIsDisplayed()
        } finally {
            releaseCalculation.countDown()
        }
        waitFor("leg 2")
        compose.onNodeWithText("leg 2").assertIsDisplayed()
    }
}
