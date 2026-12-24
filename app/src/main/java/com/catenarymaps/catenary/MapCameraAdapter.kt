package com.catenarymaps.catenary

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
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
    val focus: TransformOrigin = TransformOrigin.Center,
) {
    fun native() = NativeCameraPosition(center = target, bearing = bearing, pitch = tilt, zoom = zoom, focus = focus)
}

class CameraState(initial: CameraPosition) {
    internal var state by mutableStateOf<MapState?>(null)
    private var pending by mutableStateOf(initial)
    internal var layoutDirection = LayoutDirection.Ltr
    internal var padding by mutableStateOf(initial.padding)
        private set
    internal var onExternalRetarget: () -> Unit = {}
    private var gpsFocusOwned = false

    /** Insets are independent of camera motion in the FFI engine. */
    fun updatePadding(value: PaddingValues) {
        padding = value
        pending = pending.copy(padding = value)
    }

    private fun externalRetarget() {
        onExternalRetarget()
        gpsFocusOwned = false
    }

    var position: CameraPosition
        get() = state?.cameraPosition?.let {
            CameraPosition(it.bearing, it.center, it.pitch, it.zoom, padding, it.focus)
        } ?: pending
        set(value) {
            externalRetarget()
            pending = value.copy(focus = TransformOrigin.Center)
            padding = value.padding
            state?.moveCamera(pending.native().toCameraUpdate())
        }

    val isCameraMoving get() = state?.cameraMotion?.inProgress == true
    val projection: CameraProjection?
        get() = state?.takeIf { it.viewport?.visibleBounds() != null }?.let(::CameraProjection)

    private suspend fun awaitMap() = snapshotFlow { state }.first { it != null }!!

    suspend fun animateTo(finalPosition: CameraPosition, duration: Duration = 300.milliseconds) {
        externalRetarget()
        val map = awaitMap()
        updatePadding(finalPosition.padding)
        map.animateCamera(finalPosition.copy(focus = TransformOrigin.Center).native().toCameraUpdate(), CameraAnimation.Ease { this.duration = duration })
    }

    suspend fun animateTo(
        boundingBox: BoundingBox,
        bearing: Double = 0.0,
        tilt: Double = 0.0,
        padding: PaddingValues = PaddingValues(0.dp),
        duration: Duration = 300.milliseconds,
    ) {
        externalRetarget()
        val map = awaitMap()
        updatePadding(padding)
        // Insets are applied by the map host on recomposition, before fitting.
        val expectedInsets = padding.toDpPadding(layoutDirection)
        snapshotFlow { map.viewport?.insets }.first { it == expectedInsets }
        map.animateCameraToBounds(
            boundingBox, CameraFit(bearing = bearing, pitch = tilt),
            CameraAnimation.Ease { this.duration = duration },
        )
    }

    /**
     * Position GPS at the desired screen point using native camera focus instead
     * of changing viewport insets and rebasing the camera for every location fix.
     */
    internal suspend fun animateGpsTo(
        request: GpsFollowRequest,
        zoom: Double?,
        isActive: () -> Boolean,
    ): Boolean {
        val map = awaitMap()
        // The map host applies layout padding asynchronously. Wait for the
        // matching viewport before converting the requested position to focus.
        if (!isActive()) return false
        updatePadding(request.frame.padding)
        val expectedInsets = request.frame.padding.toDpPadding(layoutDirection)
        val viewport = snapshotFlow { map.viewport }.first {
            it != null && it.insets == expectedInsets &&
                kotlin.math.abs((it.size.width - request.frame.size.width).value) <= 1f &&
                kotlin.math.abs((it.size.height - request.frame.size.height).value) <= 1f
        } ?: return false
        if (!isActive() || map.cameraMotion.gestureInProgress) return false
        val focus = viewport.focusFor(request.frame.center) ?: return false
        gpsFocusOwned = true
        map.animateCamera(
            CameraUpdate(center = request.target, zoom = zoom, focus = focus),
            CameraAnimation.Ease { duration = 300.milliseconds },
        )
        return true
    }

    /** Reset north without overriding the GPS focus or retargeting the camera. */
    suspend fun animateBearingTo(bearing: Double) {
        val map = awaitMap()
        // A compass reset must not interrupt the initial follow/recenter animation.
        snapshotFlow { map.cameraMotion.inProgress }.first { !it }
        map.animateCamera(
            CameraUpdate(bearing = bearing),
            CameraAnimation.Ease { duration = 300.milliseconds },
        )
    }

    /**
     * Leave the visible map in place when following ends. Do not issue a camera
     * jump while the user's gesture is in progress or after another UI command
     * has taken ownership of the camera.
     */
    internal suspend fun restoreGpsFocus(isInactive: () -> Boolean) {
        if (!gpsFocusOwned) return
        val map = state ?: return
        snapshotFlow { map.cameraMotion.inProgress }.first { !it }
        if (!isInactive() || !gpsFocusOwned || state !== map) return
        if (map.cameraPosition.focus == TransformOrigin.Center) {
            gpsFocusOwned = false
            return
        }
        val viewport = map.viewport ?: return
        val insets = viewport.insets
        val midpoint = DpOffset(
            insets.left + (viewport.size.width - insets.left - insets.right) / 2f,
            insets.top + (viewport.size.height - insets.top - insets.bottom) / 2f,
        )
        val center = viewport.positionFromScreenLocation(midpoint) ?: return
        gpsFocusOwned = false
        map.moveCamera(CameraUpdate(center = center, focus = TransformOrigin.Center))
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
    onMapGesture: () -> Unit,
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
    val gesture by rememberUpdatedState(onMapGesture)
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
    // Unlike comparing geographic targets, native gesture state distinguishes
    // real map interaction from layout, focus and programmatic camera changes.
    LaunchedEffect(map) {
        snapshotFlow { map.cameraMotion.gestureInProgress }.collect { inProgress ->
            if (inProgress) gesture()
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
