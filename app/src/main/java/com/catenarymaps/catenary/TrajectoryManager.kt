package com.catenarymaps.catenary

import android.util.Log
import androidx.compose.runtime.MutableState
import kotlinx.coroutines.*
import org.maplibre.compose.camera.CameraState
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.GeoJsonSource
import org.maplibre.spatialk.geojson.FeatureCollection

object TrajectoryManager {
    private var lastTrajectorySubTime = 0L
    private var lastTrajectorySubParams = ""

    fun fetchTrajectories(
        scope: CoroutineScope,
        zoom: Double,
        settings: AllLayerSettings,
        camera: CameraState
    ) {
        scope.launch {
            val modes = mutableListOf<String>()

            // Don't fetch buses until zoom level >= 9
            if (settings.bus.visiblerealtimedots && zoom >= 9) {
                modes.add("bus")
                modes.add("trolleybus")
            }
            if (settings.intercityrail.visiblerealtimedots && zoom >= 3) {
                modes.add("rail")
            }
            if (settings.localrail.visiblerealtimedots && zoom >= 4) {
                modes.add("tram")
                modes.add("subway")
                modes.add("metro")
                modes.add("funicular")
            }
            if (settings.other.visiblerealtimedots && zoom >= 3) {
                modes.add("ferry")
                modes.add("cable_car")
                modes.add("gondola")
                modes.add("monorail")
            }

            if (modes.isEmpty()) {
                if (lastTrajectorySubParams.isNotEmpty()) {
                    SpruceWebSocket.unsubscribeTrajectories()
                    lastTrajectorySubParams = ""
                }
                return@launch
            }

            val boundaries = getTileBoundaries(camera, 5) // Arbitrary level to get visible bounds
                ?: return@launch
            val visibleBounds = camera.projection?.queryVisibleBoundingBox() ?: return@launch

            val bbox = listOf(
                visibleBounds.southwest.longitude,
                visibleBounds.southwest.latitude,
                visibleBounds.northeast.longitude,
                visibleBounds.northeast.latitude
            )

            val paramsStr =
                bbox.joinToString(",") + "|" + zoom.toInt() + "|" + modes.joinToString(",")
            val now = System.currentTimeMillis()

            if (paramsStr != lastTrajectorySubParams || now - lastTrajectorySubTime > 15000) {
                SpruceWebSocket.subscribeTrajectories(bbox, zoom.toInt(), modes)
                lastTrajectorySubParams = paramsStr
                lastTrajectorySubTime = now
            }
        }
    }

    suspend fun startTrajectoryManager(
        trajBusDotsSrc: MutableState<GeoJsonSource>,
        trajMetroDotsSrc: MutableState<GeoJsonSource>,
        trajRailDotsSrc: MutableState<GeoJsonSource>,
        trajOtherDotsSrc: MutableState<GeoJsonSource>,
        camera: CameraState
    ) {
        var hadFeatures = true
        while (currentCoroutineContext().isActive) {
            val zoom = camera.position.zoom
            delay(when {
                zoom < 7 -> 2000L
                camera.isCameraMoving -> 1000L
                zoom > 12 -> 200L
                else -> 300L
            })
            try {
                val frame = withContext(Dispatchers.Default) {
                    NativeRealtime.frame("render_trajectories")
                }
                val hasFeatures = frame.values.any { it.isNotEmpty() }
                if (!hasFeatures && !hadFeatures) continue
                hadFeatures = hasFeatures
                trajBusDotsSrc.value.setData(GeoJsonData.Features(FeatureCollection(frame["bus"].orEmpty())))
                trajMetroDotsSrc.value.setData(GeoJsonData.Features(FeatureCollection(frame["metro"].orEmpty())))
                trajRailDotsSrc.value.setData(GeoJsonData.Features(FeatureCollection(frame["rail"].orEmpty())))
                trajOtherDotsSrc.value.setData(GeoJsonData.Features(FeatureCollection(frame["other"].orEmpty())))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("TrajectoryManager", "Native trajectory frame failed", e)
            }
        }
    }

    fun resetSubscription() {
        lastTrajectorySubParams = ""
        lastTrajectorySubTime = 0L
    }
}
