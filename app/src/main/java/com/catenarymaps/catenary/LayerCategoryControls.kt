package com.catenarymaps.catenary

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal enum class LayerEditMenu(val titleRes: Int) {
    Routes(R.string.layer_edit_routes),
    Stops(R.string.layer_edit_stops)
}

@Composable
internal fun LayerSettingsTitle(
    editMenu: LayerEditMenu?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        if (editMenu != null) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.layer_editor_back)
                )
            }
        }
        Text(
            text = stringResource(editMenu?.titleRes ?: R.string.layers),
            style = MaterialTheme.typography.headlineSmall
        )
    }
}

private val layerTabs = listOf(
    "intercityrail" to R.string.heading_intercity_rail,
    "localrail" to R.string.heading_local_rail,
    "bus" to R.string.heading_bus,
    "coach" to R.string.heading_coach,
    "other" to R.string.heading_other,
    "more" to R.string.heading_more
)

@Composable
internal fun LayerCategoryTabs(selected: String, onSelect: (String) -> Unit) {
    TabRow(selectedTabIndex = layerTabs.indexOfFirst { it.first == selected }) {
        layerTabs.forEach { (category, titleRes) ->
            Tab(
                selected = category == selected,
                onClick = { onSelect(category) },
                text = {
                    Text(
                        text = stringResource(titleRes),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    }
}

@Composable
internal fun LayerCategoryControls(
    settings: LayerCategorySettings,
    onUpdate: ((LayerCategorySettings) -> LayerCategorySettings) -> Unit,
    onEdit: (LayerEditMenu) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Top
    ) {
        LayerGroupControl(
            name = stringResource(R.string.routes),
            drawable = R.drawable.routesicon,
            active = settings.shapes,
            onToggle = { onUpdate { it.copy(shapes = !it.shapes) } },
            editMenu = LayerEditMenu.Routes,
            onEdit = onEdit
        )
        LayerGroupControl(
            name = stringResource(R.string.stops),
            drawable = R.drawable.stopsicon,
            active = settings.stops,
            onToggle = { onUpdate { it.copy(stops = !it.stops) } },
            editMenu = LayerEditMenu.Stops,
            onEdit = onEdit
        )
        LayerToggleButton(
            name = stringResource(R.string.layer_vehicles),
            icon = { LayerPreview(R.drawable.vehiclesicon) },
            isActive = settings.visiblerealtimedots,
            onToggle = {
                onUpdate { it.copy(visiblerealtimedots = !it.visiblerealtimedots) }
            },
            padding = 0.dp
        )
    }
}

@Composable
private fun LayerGroupControl(
    name: String,
    drawable: Int,
    active: Boolean,
    onToggle: () -> Unit,
    editMenu: LayerEditMenu,
    onEdit: (LayerEditMenu) -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        LayerToggleButton(
            name = name,
            icon = { LayerPreview(drawable) },
            isActive = active,
            onToggle = onToggle,
            padding = 0.dp
        )
        val description = stringResource(editMenu.titleRes)
        OutlinedButton(
            onClick = { onEdit(editMenu) },
            modifier = Modifier
                .defaultMinSize(minHeight = 24.dp)
                .semantics { contentDescription = description },
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
        ) {
            Text(
                text = stringResource(R.string.layer_edit),
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun LayerPreview(drawable: Int) {
    Image(
        painter = painterResource(drawable),
        contentDescription = null,
        modifier = Modifier.height(48.dp),
        contentScale = ContentScale.Fit
    )
}

@Composable
internal fun LayerCategoryEditor(
    menu: LayerEditMenu,
    category: String,
    settings: LayerCategorySettings,
    currentZoom: () -> Double,
    onUpdate: ((LayerCategorySettings) -> LayerCategorySettings) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(top = 8.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (menu) {
            LayerEditMenu.Routes -> {
                LayerPreferenceCheckbox(
                    label = stringResource(R.string.layer_show_route_labels),
                    checked = settings.labelshapes,
                    onCheckedChange = { checked -> onUpdate { it.copy(labelshapes = checked) } }
                )
                val minZoom = minimumRoutesZoom(category)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(
                            R.string.layer_routes_min_zoom,
                            settings.effectiveRoutesMinZoom(category)
                        ),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    TextButton(onClick = { onUpdate { it.copy(routesMinZoom = null) } }) {
                        Text(stringResource(R.string.layer_reset_zoom))
                    }
                }
                val sliderDescription = stringResource(
                    R.string.layer_routes_min_zoom, settings.effectiveRoutesMinZoom(category)
                )
                Slider(
                    modifier = Modifier.semantics { contentDescription = sliderDescription },
                    value = settings.effectiveRoutesMinZoom(category),
                    valueRange = minZoom..MAX_ROUTE_SHAPES_ZOOM,
                    steps = ((MAX_ROUTE_SHAPES_ZOOM - minZoom) * 2).roundToInt() - 1,
                    onValueChange = { zoom ->
                        onUpdate { it.copy(routesMinZoom = (zoom * 2).roundToInt() / 2f) }
                    }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(minZoom.toInt().toString(), style = MaterialTheme.typography.labelSmall)
                    Text(MAX_ROUTE_SHAPES_ZOOM.toInt().toString(), style = MaterialTheme.typography.labelSmall)
                }
            }
            LayerEditMenu.Stops -> LayerPreferenceCheckbox(
                label = stringResource(R.string.layer_show_stop_names),
                checked = settings.labelstops,
                onCheckedChange = { checked -> onUpdate { it.copy(labelstops = checked) } }
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.layer_current_map_zoom, currentZoom()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LayerPreferenceCheckbox(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(
            value = checked,
            role = Role.Checkbox,
            onValueChange = onCheckedChange
        ).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Checkbox(checked = checked, onCheckedChange = null)
    }
}
