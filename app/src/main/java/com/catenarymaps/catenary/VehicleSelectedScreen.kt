package com.catenarymaps.catenary

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import org.maplibre.compose.expressions.ast.Expression
import org.maplibre.compose.expressions.value.BooleanValue
import org.maplibre.compose.sources.GeoJsonSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun VehicleSelectedScreen(
    chateauId: String,
    vehicleId: String?,
    gtfsId: String,
    onBack: () -> Unit,
    onHome: () -> Unit,
    vehicleData: VehicleRealtimeData? = null,
    usUnits: Boolean = false,
    majorDotsSource: MutableState<GeoJsonSource>? = null,
    applyFilterToLiveDots: MutableState<Expression<BooleanValue>>? = null
) {
    LaunchedEffect(chateauId, vehicleData, majorDotsSource?.value) {
        val feature = vehicleData?.let { vehicleContextFeatureFromTrackedVehicle(chateauId, it) }
        if (feature != null) {
            setVehicleContextSource(majorDotsSource, listOf(feature))
            vehicleData?.entity_id?.let { applyFilterToLiveDots?.value = hideSelectedVehicleLiveDotFilter(chateauId, it) }
        } else resetVehicleContextSource(majorDotsSource, applyFilterToLiveDots)
    }
    DisposableEffect(majorDotsSource, applyFilterToLiveDots) {
        onDispose { resetVehicleContextSource(majorDotsSource, applyFilterToLiveDots) }
    }
    Column(
        modifier =
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        NavigationControls(onBack = onBack, onHome = onHome)

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Tripless vehicle",
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Chateau",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = chateauId,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = "Vehicle ID",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = vehicleData?.vehicle?.label ?: vehicleData?.vehicle?.id ?: vehicleId ?: gtfsId,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        )

        Spacer(modifier = Modifier.height(12.dp))

        val label = vehicleData?.vehicle?.label ?: vehicleData?.vehicle?.id ?: vehicleId
        if (!label.isNullOrBlank()) {
            VehicleInfo(label = label, chateau = chateauId, routeId = null)
        }
        if (vehicleData != null) VehicleInfoDetails(vehicleData, usUnits)
    }
}
