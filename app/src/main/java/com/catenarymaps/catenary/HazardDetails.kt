package com.catenarymaps.catenary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import java.net.URI
import java.time.Instant
import java.time.OffsetDateTime

internal const val FLOOD_LABEL = "flood-alert-symbol"
internal val hazardLabelLayers = listOf(
    FLOOD_LABEL, "evacuation_ca_fire_txt", "los_angeles_city_fire_evac_txt"
)

internal fun JsonObject.hazardText(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

internal fun alertInstant(value: String?): Instant? {
    if (value.isNullOrBlank()) return null
    return runCatching {
        value.toLongOrNull()?.let { Instant.ofEpochMilli(it) }
            ?: OffsetDateTime.parse(value).toInstant()
    }.getOrNull()
}

internal fun safeHazardUrl(value: String?, nwsOnly: Boolean = false): String? {
    val uri = runCatching { URI(value ?: return null) }.getOrNull() ?: return null
    if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.userInfo != null) return null
    if (nwsOnly && (!uri.host.equals("api.weather.gov", true) ||
                uri.port !in listOf(-1, 443) || !uri.path.startsWith("/alerts/"))) return null
    return uri.toString()
}

internal fun hazardDetails(layer: String, p: JsonObject): CatenaryStackEnum.HazardStack? {
    fun get(vararg keys: String) = keys.firstNotNullOfOrNull(p::hazardText)
    val fields = linkedMapOf<String, String>()
    fun add(label: String, vararg keys: String) { get(*keys)?.let { fields[label] = it } }
    fun time(label: String, vararg keys: String) {
        alertInstant(get(*keys))?.let { fields[label] = it.toString() }
    }
    val title: String
    val source: String
    val url: String?
    when (layer) {
        FLOOD_LABEL -> {
            title = get("prod_type") ?: return null
            if (!title.contains("flood", true)) return null
            source = "National Weather Service"
            add("Area", "areaDesc", "AREA_DESC", "area_desc")
            add("Headline", "headline", "HEADLINE")
            add("Description", "description", "DESCRIPTION")
            add("Instructions", "instruction", "INSTRUCTION")
            time("Starts", "onset", "ONSET")
            time("Ends", "ends", "ENDS")
            url = safeHazardUrl(get("url"), true) ?: safeHazardUrl(get("URL"), true)
        }
        "evacuation_ca_fire_txt" -> {
            title = get("zone_status", "STATUS") ?: "Evacuation status unavailable"
            source = "California statewide evacuation feed"
            add("Zone", "zone_id", "ZONE_ID")
            add("Area", "known_as", "ZONE_NAME")
            add("Community", "community", "CITY")
            add("County", "county_name", "COUNTY")
            add("Reason", "zone_status_reason")
            add("Critical information", "CRITICAL_INFO")
            add("Public information", "PUBLIC_INFO")
            add("Notes", "NOTES")
            add("Location", "location_description")
            add("North of", "north_of")
            add("East of", "east_of")
            add("South of", "south_of")
            add("West of", "west_of")
            add("Provider", "data_source_name")
            time("Last updated", "last_updated", "EDIT_DATE", "STATEWIDE_LAST_UPDATED")
            url = safeHazardUrl(get("original_source_url")) ?: safeHazardUrl(get("url"))
        }
        "los_angeles_city_fire_evac_txt" -> {
            title = when (val label = get("Label")) {
                "Mandatory" -> "Evacuation Order"
                "Warning" -> "Evacuation Warning"
                else -> label ?: "Evacuation status unavailable"
            }
            source = "City of Los Angeles evacuation areas"
            url = null
        }
        else -> return null
    }
    return CatenaryStackEnum.HazardStack(title, source, fields, url)
}

@Composable
internal fun HazardDetailsScreen(
    details: CatenaryStackEnum.HazardStack,
    onBack: () -> Unit,
    onHome: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    val color = when {
        details.title.contains("warning", true) -> Color(0xFFFFC107)
        details.title.equals("Evacuation Order", true) -> Color(0xFFE53935)
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(Modifier.fillMaxWidth().padding(8.dp)) {
        Row {
            TextButton(onClick = onBack) { Text("Back") }
            TextButton(onClick = onHome) { Text("Home") }
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Surface(color = color, contentColor = if (color == Color(0xFFFFC107)) Color.Black
                else if (color == Color(0xFFE53935)) Color.White else MaterialTheme.colorScheme.surface) {
                Text(details.title, Modifier.padding(12.dp), style = MaterialTheme.typography.titleLarge)
            }
            SelectionContainer {
                Column {
                    details.fields.forEach { (label, value) ->
                        Spacer(Modifier.height(12.dp))
                        Text(label, style = MaterialTheme.typography.titleSmall)
                        Text(value)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Source: " + details.source)
                }
            }
            details.url?.let { url ->
                TextButton(onClick = { runCatching { uriHandler.openUri(url) } }) { Text("View official source") }
            }
            Text("Snapshot of selected map feature. Check local emergency authorities for current instructions.",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 12.dp))
        }
    }
}
