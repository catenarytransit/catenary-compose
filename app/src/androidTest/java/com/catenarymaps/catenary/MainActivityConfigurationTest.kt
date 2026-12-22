package com.catenarymaps.catenary

import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityConfigurationTest {
    @Test
    fun rotationAndWindowSizeChangesAreHandledWithoutActivityRecreation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // Inspect the installed, merged manifest rather than just a source XML file.
        @Suppress("DEPRECATION")
        val activity = context.packageManager.getActivityInfo(
            ComponentName(context, MainActivity::class.java), 0
        )
        val expectedChanges = ActivityInfo.CONFIG_ORIENTATION or
            ActivityInfo.CONFIG_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or
            ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE

        assertEquals(expectedChanges, activity.configChanges and expectedChanges)
    }
}
