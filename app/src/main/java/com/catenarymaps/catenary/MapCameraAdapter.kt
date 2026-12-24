package com.catenarymaps.catenary

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.maplibre.compose.MaplibreComposable
import org.maplibre.compose.camera.*
import org.maplibre.compose.camera.CameraPosition as NativeCameraPosition
import org.maplibre.compose.interaction.ClickResult
import org.maplibre.compose.interaction.MapInteractions
import org.maplibre.compose.map.MapEvent
import org.maplibre.compose.map.MapState
import org.maplibre.compose.map.MaplibreMap as NativeMap
import org.maplibre.compose.map.rememberMapState
import org.maplibre.compose.overlay.BasicExpandingAttributionButton
import org.maplibre.compose.style.BaseStyle
import org.maplibre.spatialk.geojson.BoundingBox
import org.maplibre.spatialk.geojson.Position
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** The app's camera framing includes bottom-sheet padding; the new engine represents it as insets. */
data class CameraPosition(
    val bearing: Double = 0.0,
    val target: Position = Position(0.0, 0.0),
    val tilt: Double = 0.0,
    val zoom: Double = 1.0,
    val padding: PaddingValues = PaddingValues(0.dp),
) {
    fun native() = NativeCameraPosition(center = target, bearing = bearing, pitch = tilt, zoom = zoom)
}

class CameraState(initial: CameraPosition) {
    internal var state by mutableStateOf<MapState?>(null)
    private var pending by mutableStateOf(initial)
    internal var layoutDirection = LayoutDirection.Ltr
    internal var padding by mutableStateOf(initial.padding)
        private set

    var position: CameraPosition
        get() = state?.cameraPosition?.let {
            CameraPosition(it.bearing, it.center, it.pitch, it.zoom, padding)
        } ?: pending
        set(value) {
            pending = value
            padding = value.padding
            state?.moveCamera(value.native().toCameraUpdate())
        }

    val isCameraMoving get() = state?.cameraMotion?.inProgress == true
    val projection: CameraProjection?
        get() = state?.takeIf { it.viewport?.visibleBounds() != null }?.let(::CameraProjection)

    private suspend fun awaitMap() = snapshotFlow { state }.first { it != null }!!

    suspend fun animateTo(finalPosition: CameraPosition, duration: Duration = 300.milliseconds) {
        val map = awaitMap()
        padding = finalPosition.padding
        map.animateCamera(finalPosition.native().toCameraUpdate(), CameraAnimation.Ease { this.duration = duration })
    }

    suspend fun animateTo(
        boundingBox: BoundingBox,
        bearing: Double = 0.0,
        tilt: Double = 0.0,
        padding: PaddingValues = PaddingValues(0.dp),
        duration: Duration = 300.milliseconds,
    ) {
        val map = awaitMap()
        this.padding = padding
        // Insets are applied by the map host on recomposition, before fitting.
        val expectedInsets = padding.toDpPadding(layoutDirection)
        snapshotFlow { map.viewport?.insets }.first { it == expectedInsets }
        map.animateCameraToBounds(
            boundingBox, CameraFit(bearing = bearing, pitch = tilt),
            CameraAnimation.Ease { this.duration = duration },
        )
    }
}

class CameraProjection(private val map: MapState) {
    fun queryVisibleBoundingBox(): BoundingBox = requireNotNull(map.viewport?.visibleBounds()).toBoundingBox()
    fun screenLocationFromPosition(position: Position): DpOffset? =
        map.viewport?.screenLocationFromPosition(position)
    fun positionFromScreenLocation(offset: DpOffset): Position? =
        map.viewport?.positionFromScreenLocation(offset)
    suspend fun queryRenderedFeatures(rect: DpRect, layerIds: Set<String>) =
        map.queryRenderedFeatures(rect, layerIds)
}

@Composable
fun rememberCameraState(firstPosition: CameraPosition): CameraState =
    remember { CameraState(firstPosition) }

@Composable
fun MaplibreMap(
    modifier: Modifier,
    baseStyle: BaseStyle,
    cameraState: CameraState,
    onMapClick: suspend (Position, DpOffset) -> ClickResult,
    zoomRange: ClosedFloatingPointRange<Float>,
    pitchRange: ClosedFloatingPointRange<Float>,
    onMapLoadFinished: () -> Unit,
    onFrame: () -> Unit,
    content: @Composable @MaplibreComposable () -> Unit,
) {
    val map = rememberMapState(
        baseStyle = baseStyle,
        initialCameraPosition = cameraState.position.native(),
        content = content,
    )
    val layoutDirection = LocalLayoutDirection.current
    SideEffect { cameraState.layoutDirection = layoutDirection }
    DisposableEffect(map, cameraState) {
        cameraState.state = map
        onDispose { if (cameraState.state === map) cameraState.state = null }
    }
    val click by rememberUpdatedState(onMapClick)
    val loaded by rememberUpdatedState(onMapLoadFinished)
    val frame by rememberUpdatedState(onFrame)
    val scope = rememberCoroutineScope()
    var clickJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(map) {
        map.events.collect { event ->
            when (event) {
                MapEvent.StyleLoaded -> loaded()
                MapEvent.CameraMoved, is MapEvent.FrameRendered -> frame()
                else -> Unit
            }
        }
    }
    // FFI does not render a frame continuously while idle. Finish the existing debounced
    // realtime fetch and camera persistence after the final movement even without another frame.
    LaunchedEffect(map) {
        snapshotFlow { map.cameraPosition to map.viewport?.size }.collectLatest {
            if (map.viewport != null) {
                frame()
                delay(250)
                frame()
                delay(1500)
                frame()
            }
        }
    }

    NativeMap(
        modifier = modifier,
        state = map,
        viewportInsets = cameraState.padding,
        cameraConstraints = CameraConstraints {
            minZoom = zoomRange.start.toDouble()
            maxZoom = zoomRange.endInclusive.toDouble()
            minPitch = pitchRange.start.toDouble()
            maxPitch = PitchLimit.Fixed(pitchRange.endInclusive.toDouble())
        },
        interactions = MapInteractions {
            onClick { event ->
                val position = event.position ?: return@onClick ClickResult.Pass
                clickJob?.cancel()
                clickJob = scope.launch { click(position, event.screenOffset) }
                // Feature queries are suspend functions in the FFI engine.
                ClickResult.Consume
            }
        },
        overlay = { BasicExpandingAttributionButton(Modifier.align(Alignment.BottomEnd).padding(cameraState.padding)) },
    )
}
