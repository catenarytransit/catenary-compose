package com.catenarymaps.catenary

import androidx.compose.runtime.*
import org.maplibre.compose.source.GeoJsonData
import org.maplibre.compose.source.GeoJsonOptions
import org.maplibre.compose.source.VectorSource
import org.maplibre.compose.source.GeoJsonSource as NativeGeoJsonSource
import org.maplibre.compose.source.rememberVectorTileSource
import java.util.concurrent.atomic.AtomicLong

/** A source definition, not a handle tied to a loaded style generation. */
interface CatenaryVectorSource {
    val nativeSource: VectorSource
}

class GeoJsonSource(private val id: String, data: GeoJsonData, private val options: GeoJsonOptions) :
    CatenaryVectorSource {
    private var currentData by mutableStateOf(data, referentialEqualityPolicy())
    override val nativeSource: VectorSource by derivedStateOf {
        NativeGeoJsonSource(id, currentData, options)
    }

    fun setData(data: GeoJsonData) {
        currentData = data
    }
}

private val sourceIds = AtomicLong()

@Composable
fun rememberGeoJsonSource(data: GeoJsonData, options: GeoJsonOptions = GeoJsonOptions.Standard): GeoJsonSource {
    val id = remember { "catenary-geojson-${sourceIds.incrementAndGet()}" }
    return remember(id, data, options) { GeoJsonSource(id, data, options) }
}

@Composable
fun rememberVectorSource(uri: String): CatenaryVectorSource {
    val source = rememberVectorTileSource(uri)
    return remember(source) { object : CatenaryVectorSource {
        override val nativeSource = source
    } }
}

@Composable
fun rememberVectorSource(tiles: List<String>, minimumZoom: Int, maximumZoom: Int): CatenaryVectorSource {
    val source = rememberVectorTileSource(tiles = tiles) {
        minZoom = minimumZoom
        maxZoom = maximumZoom
    }
    return remember(source) { object : CatenaryVectorSource {
        override val nativeSource = source
    } }
}
