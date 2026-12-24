package com.catenarymaps.catenary

import androidx.compose.runtime.*

/**
 * Controller you can hand to any component so they can:
 *  - activate/deactivate the geo lock,
 *  - end following when a native map gesture or an external camera command occurs.
 */
class GeoLockController internal constructor(
    private val setActive: (Boolean) -> Unit,
    val isActive: () -> Boolean
) {
    fun activate() = setActive(true)
    fun deactivate() = setActive(false)
}

@Composable
fun rememberGeoLockController(): GeoLockController {
    var active by remember { mutableStateOf(false) }
    return remember { GeoLockController(setActive = { active = it }, isActive = { active }) }
}
