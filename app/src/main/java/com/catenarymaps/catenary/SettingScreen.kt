package com.catenarymaps.catenary

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(
    gaConsent: Boolean,
    onGaConsentChanged: (Boolean) -> Unit,
    showSeconds: Boolean,
    onShowSecondsChange: (Boolean) -> Unit,
    usUnits: Boolean,
    streetUsUnits: Boolean,
    onStreetUsUnitsChange: (Boolean) -> Unit,
    onUsUnitsChange: (Boolean) -> Unit,
    showCountdownsUnder1h: Boolean,
    onShowCountdownsUnder1hChange: (Boolean) -> Unit,
    showLocalTransitCountdowns: Boolean,
    onShowLocalTransitCountdownsChange: (Boolean) -> Unit,
    showDistanceToNearbyStops: Boolean,
    onShowDistanceToNearbyStopsChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onHome: () -> Unit
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp)
                .windowInsetsPadding(
                    WindowInsets(
                        bottom =
                            WindowInsets.safeDrawing.getBottom(
                                density = LocalDensity.current
                            )
                    )
                )
                .padding(horizontal = 16.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(id = R.string.settings),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(bottom = 16.dp)
            )
            NavigationControls(onBack = onBack, onHome = onHome)
        }

        // --- Preferences Section ---
        Text(
            text = stringResource(id = R.string.settings_preferences),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(16.dp))

        // Show Seconds
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { onShowSecondsChange(!showSeconds) }
                    .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(id = R.string.settings_show_seconds),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = stringResource(id = R.string.settings_show_seconds_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = showSeconds, onCheckedChange = onShowSecondsChange)
        }

        // Show Train Countdowns under <1 h
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { onShowCountdownsUnder1hChange(!showCountdownsUnder1h) }
                    .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(id = R.string.settings_show_countdowns_under_1h),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = stringResource(id = R.string.settings_show_countdowns_under_1h_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = showCountdownsUnder1h, onCheckedChange = onShowCountdownsUnder1hChange)
        }

        // Show countdown for local transit
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { onShowLocalTransitCountdownsChange(!showLocalTransitCountdowns) }
                    .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(id = R.string.settings_show_local_transit_countdowns),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = stringResource(id = R.string.settings_show_local_transit_countdowns_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = showLocalTransitCountdowns,
                onCheckedChange = onShowLocalTransitCountdownsChange
            )
        }

        // Show distance to nearby stops on the trip screen
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        onShowDistanceToNearbyStopsChange(!showDistanceToNearbyStops)
                    }
                    .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(id = R.string.settings_show_trip_stop_distances),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = stringResource(id = R.string.settings_show_trip_stop_distances_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = showDistanceToNearbyStops,
                onCheckedChange = onShowDistanceToNearbyStopsChange
            )
        }

        // Units (miles/ft vs metric)
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable { onUsUnitsChange(!usUnits) }
                    .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(id = R.string.settings_imperial_transport),
                    style = MaterialTheme.typography.bodyLarge
                )
            }
            Switch(checked = usUnits, onCheckedChange = onUsUnitsChange)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onStreetUsUnitsChange(!streetUsUnits) }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.settings_imperial_street),
                style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f)
            )
            Switch(checked = streetUsUnits, onCheckedChange = onStreetUsUnitsChange)
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

        // Datadog analytics section removed
        HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

        // --- Google Analytics Section ---
        Text(
            text = stringResource(id = R.string.settings_google_analytics_title),
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            text = stringResource(id = R.string.settings_google_analytics_description),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 4.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (gaConsent) {
            Button(onClick = { onGaConsentChanged(false) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(id = R.string.settings_disable_google_analytics))
            }
        } else {
            OutlinedButton(
                onClick = { onGaConsentChanged(true) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(id = R.string.settings_enable_google_analytics)) }
        }

        if (BuildConfig.DEBUG) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

            // --- Test Crash Button ---
            Button(
                onClick = {
                    throw RuntimeException("Test Crash") // Force a crash
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(text = stringResource(id = R.string.settings_test_crash)) }
        }
    }
}
