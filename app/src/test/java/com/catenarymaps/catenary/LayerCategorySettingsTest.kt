package com.catenarymaps.catenary

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class LayerCategorySettingsTest {
    @Test
    fun groupVisibilityDoesNotDiscardLabelPreferences() {
        val initial = LayerCategorySettings(labelshapes = true, labelstops = false)
        val hidden = initial.copy(shapes = false, stops = false)
        assertFalse(hidden.routeLabelsVisible)
        assertFalse(hidden.stopLabelsVisible)
        assertTrue(hidden.labelshapes)
        assertFalse(hidden.labelstops)

        val shown = hidden.copy(shapes = true, stops = true)
        assertTrue(shown.routeLabelsVisible)
        assertFalse(shown.stopLabelsVisible)
    }

    @Test
    fun labelOptionsCanBeEditedWhileGroupsAreHidden() {
        val hidden = LayerCategorySettings(shapes = false, stops = false)
        val edited = hidden.copy(labelshapes = false, labelstops = true)
        assertFalse(edited.routeLabelsVisible)
        assertFalse(edited.stopLabelsVisible)
        assertFalse(edited.copy(shapes = true).routeLabelsVisible)
        assertTrue(edited.copy(stops = true).stopLabelsVisible)
    }

    @Test
    fun legacyPreferencesKeepLabelChoicesAndUseCategoryDefaults() {
        val legacy = Json.decodeFromString(
            AllLayerSettings.serializer(),
            """{"bus":{"labelshapes":false,"stops":false,"labelstops":true}}"""
        )
        assertFalse(legacy.bus.routeLabelsVisible)
        assertFalse(legacy.bus.stopLabelsVisible)
        assertTrue(legacy.bus.labelstops)
        val expected = mapOf(
            "bus" to 11f, "coach" to 6f, "localrail" to 5f,
            "intercityrail" to 3f, "other" to 3f
        )
        expected.forEach { (category, zoom) ->
            assertEquals(zoom, legacy.category(category)!!.effectiveRoutesMinZoom(category), 0f)
        }
        assertFalse(legacy.coach.shapes)
        assertFalse(legacy.coach.stops)
        assertFalse(legacy.coach.routeLabelsVisible)
        assertTrue(legacy.coach.copy(shapes = true).routeLabelsVisible)
        assertTrue(legacy.coach.copy(stops = true).stopLabelsVisible)
    }

    @Test
    fun customZoomIsPersistedPerCategoryAndResetRestoresDefault() {
        val edited = AllLayerSettings().updateCategory("bus") {
            it.copy(routesMinZoom = 12.5f, labelshapes = false)
        }.updateCategory("localrail") { it.copy(routesMinZoom = 8.5f) }
        val restored = Json.decodeFromString(
            AllLayerSettings.serializer(),
            Json.encodeToString(AllLayerSettings.serializer(), edited)
        )
        assertEquals(edited, restored)
        assertEquals(12.5f, restored.bus.effectiveRoutesMinZoom("bus"), 0f)
        assertEquals(8.5f, restored.localrail.effectiveRoutesMinZoom("localrail"), 0f)
        assertEquals(6f, restored.coach.effectiveRoutesMinZoom("coach"), 0f)
        assertEquals(11f, restored.bus.copy(routesMinZoom = null).effectiveRoutesMinZoom("bus"), 0f)
    }

    @Test
    fun busRouteLabelsAppearAtZoomThirteenOrTheHigherShapeThreshold() {
        assertEquals(13f, LayerCategorySettings().effectiveBusLabelsMinZoom(), 0f)
        assertEquals(13f, LayerCategorySettings(routesMinZoom = 8f).effectiveBusLabelsMinZoom(), 0f)
        assertEquals(13f, LayerCategorySettings(routesMinZoom = 12.5f).effectiveBusLabelsMinZoom(), 0f)
        assertEquals(14.5f, LayerCategorySettings(routesMinZoom = 14.5f).effectiveBusLabelsMinZoom(), 0f)
    }

    @Test
    fun savedZoomIsClampedToSupportedRangeAndHalfSteps() {
        assertEquals(8f, LayerCategorySettings(routesMinZoom = 6f).effectiveRoutesMinZoom("bus"), 0f)
        assertEquals(3f, LayerCategorySettings(routesMinZoom = -1f).effectiveRoutesMinZoom("other"), 0f)
        assertEquals(16f, LayerCategorySettings(routesMinZoom = 20f).effectiveRoutesMinZoom("coach"), 0f)
        assertEquals(10.5f, LayerCategorySettings(routesMinZoom = 10.4f).effectiveRoutesMinZoom("bus"), 0f)
        assertEquals(5f, LayerCategorySettings(routesMinZoom = Float.NaN).effectiveRoutesMinZoom("localrail"), 0f)
    }
}
