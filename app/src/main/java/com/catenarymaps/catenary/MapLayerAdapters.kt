package com.catenarymaps.catenary

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import org.maplibre.compose.MaplibreComposable
import org.maplibre.compose.expression.Expression
import org.maplibre.compose.expression.dsl.const
import org.maplibre.compose.expression.value.*

// Preserve the existing transit layer call sites while adapting their properties to the
// FFI-backed, non-composable builder API.

@Composable
@MaplibreComposable
internal fun LineLayer(
    id: String,
    source: CatenaryVectorSource,
    sourceLayer: String = "",
    minZoom: Float = 0.0f,
    filter: Expression<BooleanValue>? = null,
    visible: Boolean = true,
    opacity: Expression<FloatValue> = const(1f),
    color: Expression<ColorValue> = const(Color.Black),
    dasharray: Expression<VectorValue<Number>>? = null,
    pattern: Expression<ImageValue>? = null,
    width: Expression<DpValue> = const(1.dp),
    cap: Expression<LineCap> = const(LineCap.Butt),
) {
    org.maplibre.compose.layer.LineLayer(id, source.nativeSource, sourceLayer) {
        this.minZoom = minZoom
        this.filter = filter
        this.visible = visible
        this.opacity = opacity
        this.color = color
        this.dasharray = dasharray
        this.pattern = pattern
        this.width = width
        this.cap = cap
    }
}

@Composable
@MaplibreComposable
internal fun CircleLayer(
    id: String,
    source: CatenaryVectorSource,
    sourceLayer: String = "",
    minZoom: Float = 0.0f,
    filter: Expression<BooleanValue>? = null,
    visible: Boolean = true,
    opacity: Expression<FloatValue> = const(1f),
    color: Expression<ColorValue> = const(Color.Black),
    radius: Expression<DpValue> = const(5.dp),
    strokeOpacity: Expression<FloatValue> = const(1f),
    strokeColor: Expression<ColorValue> = const(Color.Black),
    strokeWidth: Expression<DpValue> = const(0.dp),
) {
    org.maplibre.compose.layer.CircleLayer(id, source.nativeSource, sourceLayer) {
        this.minZoom = minZoom
        this.filter = filter
        this.visible = visible
        this.opacity = opacity
        this.color = color
        this.radius = radius
        this.strokeOpacity = strokeOpacity
        this.strokeColor = strokeColor
        this.strokeWidth = strokeWidth
    }
}

@Composable
@MaplibreComposable
internal fun SymbolLayer(
    id: String,
    source: CatenaryVectorSource,
    sourceLayer: String = "",
    minZoom: Float = 0.0f,
    filter: Expression<BooleanValue>? = null,
    visible: Boolean = true,
    placement: Expression<SymbolPlacement> = const(SymbolPlacement.Point),
    spacing: Expression<DpValue> = const(250.dp),
    iconImage: Expression<ImageValue?>? = null,
    iconOpacity: Expression<FloatValue> = const(1f),
    iconColor: Expression<ColorValue> = const(Color.Black),
    iconSize: Expression<FloatValue> = const(1f),
    iconRotationAlignment: Expression<IconRotationAlignment> = const(IconRotationAlignment.Auto),
    iconPitchAlignment: Expression<IconPitchAlignment> = const(IconPitchAlignment.Auto),
    iconRotate: Expression<FloatValue> = const(0f),
    iconAnchor: Expression<SymbolAnchor> = const(SymbolAnchor.Center),
    iconOffset: Expression<DpOffsetValue> = const(DpOffset.Zero),
    iconAllowOverlap: Expression<BooleanValue> = const(false),
    iconIgnorePlacement: Expression<BooleanValue> = const(false),
    textField: Expression<FormattedValue?> = const("").cast(),
    textOpacity: Expression<FloatValue> = const(1f),
    textColor: Expression<ColorValue> = const(Color.Black),
    textHaloColor: Expression<ColorValue> = const(Color.Transparent),
    textHaloWidth: Expression<DpValue> = const(0.dp),
    textHaloBlur: Expression<DpValue> = const(0.dp),
    textFont: Expression<ListValue<StringValue>>? = null,
    textSize: Expression<TextUnitValue> = const(1.em),
    textPitchAlignment: Expression<TextPitchAlignment> = const(TextPitchAlignment.Auto),
    textJustify: Expression<TextJustify> = const(TextJustify.Center),
    textAnchor: Expression<SymbolAnchor> = const(SymbolAnchor.Center),
    textOffset: Expression<TextUnitOffsetValue> = mapOffset(0f.em, 0f.em),
    textRadialOffset: Expression<TextUnitValue> = const(0f.em),
    textAllowOverlap: Expression<BooleanValue> = const(false),
    textIgnorePlacement: Expression<BooleanValue> = const(false),
) {
    org.maplibre.compose.layer.SymbolLayer(id, source.nativeSource, sourceLayer) {
        this.minZoom = minZoom
        this.filter = filter
        this.visible = visible
        this.placement = placement
        this.spacing = spacing
        this.iconImage = iconImage
        this.iconOpacity = iconOpacity
        this.iconColor = iconColor
        this.iconSize = iconSize
        this.iconRotationAlignment = iconRotationAlignment
        this.iconPitchAlignment = iconPitchAlignment
        this.iconRotate = iconRotate
        this.iconAnchor = iconAnchor
        this.iconOffset = iconOffset
        this.iconAllowOverlap = iconAllowOverlap
        this.iconIgnorePlacement = iconIgnorePlacement
        this.textField = textField
        this.textOpacity = textOpacity
        this.textColor = textColor
        this.textHaloColor = textHaloColor
        this.textHaloWidth = textHaloWidth
        this.textHaloBlur = textHaloBlur
        if (textFont != null) this.textFont = textFont
        this.textSize = textSize
        this.textPitchAlignment = textPitchAlignment
        this.textJustify = textJustify
        this.textAnchor = textAnchor
        this.textOffset = textOffset
        this.textRadialOffset = textRadialOffset
        this.textAllowOverlap = textAllowOverlap
        this.textIgnorePlacement = textIgnorePlacement
    }
}

@Composable
@MaplibreComposable
internal fun FillLayer(
    id: String,
    source: CatenaryVectorSource,
    sourceLayer: String = "",
    minZoom: Float = 0.0f,
    filter: Expression<BooleanValue>? = null,
    visible: Boolean = true,
    opacity: Expression<FloatValue> = const(1f),
    color: Expression<ColorValue> = const(Color.Black),
    pattern: Expression<ImageValue>? = null,
) {
    org.maplibre.compose.layer.FillLayer(id, source.nativeSource, sourceLayer) {
        this.minZoom = minZoom
        this.filter = filter
        this.visible = visible
        this.opacity = opacity
        this.color = color
        this.pattern = pattern
    }
}
