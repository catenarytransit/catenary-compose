package com.catenarymaps.catenary

import kotlinx.serialization.json.*
import java.text.DecimalFormatSymbols

// Route metadata and theme colours are owned by the native engine.
// Only small presentation preferences cross JNI on each frame.
internal fun nativeVehicleFrame(dark: Boolean, usUnits: Boolean): Map<String, List<org.maplibre.spatialk.geojson.Feature<org.maplibre.spatialk.geojson.Point, JsonObject>>> {
    val symbols = DecimalFormatSymbols.getInstance()
    return NativeRealtime.frame("render_vehicles", buildJsonObject {
        put("dark", dark)
        put("usUnits", usUnits)
        put("decimal", symbols.decimalSeparator.toString())
        put("zero", symbols.zeroDigit.toString())
    }.toString())
}
