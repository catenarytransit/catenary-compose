package com.catenarymaps.catenary

import kotlin.math.roundToInt

internal const val MAX_ROUTE_SHAPES_ZOOM = 16f

// Keep the bus minimum in sync with the backend's bus tile availability.
internal fun minimumRoutesZoom(category: String): Float = if (category == "bus") 8f else 3f

internal fun defaultRoutesZoom(category: String): Float = when (category) {
    "bus" -> 11f
    "coach" -> 6f
    "localrail" -> 5f
    else -> 3f
}

/** Normalize persisted values and keep the same half-zoom increments as the web slider. */
internal fun LayerCategorySettings.effectiveRoutesMinZoom(category: String): Float {
    val zoom = routesMinZoom?.takeIf { it.isFinite() } ?: defaultRoutesZoom(category)
    return (zoom.coerceIn(minimumRoutesZoom(category), MAX_ROUTE_SHAPES_ZOOM) * 2)
        .roundToInt() / 2f
}

/** Bus labels must not clutter the map or appear before their route shapes. */
internal fun LayerCategorySettings.effectiveBusLabelsMinZoom(): Float =
    maxOf(13f, effectiveRoutesMinZoom("bus"))
