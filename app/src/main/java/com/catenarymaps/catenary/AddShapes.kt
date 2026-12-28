package com.catenarymaps.catenary

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import org.maplibre.compose.expression.Expression
import org.maplibre.compose.expression.dsl.Feature.get
import org.maplibre.compose.expression.dsl.all
import org.maplibre.compose.expression.dsl.any
import org.maplibre.compose.expression.dsl.const
import org.maplibre.compose.expression.dsl.convertToBoolean
import org.maplibre.compose.expression.dsl.convertToColor
import org.maplibre.compose.expression.dsl.em
import org.maplibre.compose.expression.dsl.eq
import org.maplibre.compose.expression.dsl.interpolate
import org.maplibre.compose.expression.dsl.linear
import org.maplibre.compose.expression.dsl.not
import org.maplibre.compose.expression.dsl.plus
import org.maplibre.compose.expression.dsl.step
import org.maplibre.compose.expression.dsl.zoom
import org.maplibre.compose.expression.value.BooleanValue
import org.maplibre.compose.expression.value.ColorValue
import org.maplibre.compose.expression.value.EquatableValue
import org.maplibre.compose.expression.value.NumberValue
import org.maplibre.compose.expression.value.StringValue
import org.maplibre.compose.expression.value.SymbolPlacement
import org.maplibre.compose.expression.value.TextPitchAlignment
import org.maplibre.compose.expression.value.TextUnitValue

val SHAPES_SOURCES =
    mapOf(
        "intercityrailshapes" to "https://birch.catenarymaps.org/shapes_intercity_rail_v2",
        "localcityrailshapes" to "https://birch.catenarymaps.org/shapes_local_rail_v2",
        "othershapes" to "https://birch3.catenarymaps.org/shapes_ferry",
        "busshapes" to "https://birch4.catenarymaps.org/shapes_bus",
        "coachshapes" to "https://birch4.catenarymaps.org/shapes_coach"
    )

@Composable
fun AddShapes(layerSettings: AllLayerSettings) {
    val busShapesSource = rememberVectorSource(uri = SHAPES_SOURCES.getValue("busshapes"))
    val coachShapesSource = rememberVectorSource(uri = SHAPES_SOURCES.getValue("coachshapes"))
    val otherShapesSource = rememberVectorSource(uri = SHAPES_SOURCES.getValue("othershapes"))
    val intercityRailSource =
        rememberVectorSource(uri = SHAPES_SOURCES.getValue("intercityrailshapes"))
    val localCityRailSource =
        rememberVectorSource(uri = SHAPES_SOURCES.getValue("localcityrailshapes"))

    val bus = layerSettings.bus as LayerCategorySettings

    // BUS

    // BUS
    var colorBusLine: org.maplibre.compose.expression.Expression<ColorValue> =
        const("#").plus(get("color").cast()).convertToColor()

    var colorBusLineText: org.maplibre.compose.expression.Expression<ColorValue> =
        const("#").plus(get("text_color").cast()).convertToColor()

    // COACH shapes go before bus so they draw underneath it. More prominent than bus when
    // zoomed out; same width and opacity as bus from zoom 14.
    val coach = layerSettings.coach

    LineLayer(
        id = LayersPerCategory.Coach.Shapes,
        source = coachShapesSource,
        sourceLayer = "data",
        color = colorBusLine,
        width =
            interpolate(
                type = linear(),
                input = zoom(),
                5 to const(0.6.dp),
                8 to const(0.9.dp),
                11 to const(1.0.dp),
                14 to const(1.4.dp),
                16 to const(2.0.dp)
            ),
        opacity =
            interpolate(
                type = linear(),
                input = zoom(),
                5 to const(0.3f),
                8 to const(0.5f),
                11 to const(0.5f),
                14 to const(0.30f),
                16 to const(0.30f),
            ),
        minZoom = coach.effectiveRoutesMinZoom("coach"),
        visible = coach.shapes
    )

    LineLayer(
        id = LayersPerCategory.Bus.Shapes,
        source = busShapesSource,
        sourceLayer = "data",
        color = colorBusLine,
        width =
            interpolate(
                type = linear(),
                input = zoom(),
                9 to const(0.4.dp),
                10 to const(0.6.dp),
                12 to const(0.8.dp),
                14 to const(1.4.dp),
                16 to const(2.0.dp)
            ),
        opacity =
            interpolate(
                type = linear(),
                input = zoom(),
                8 to const(0.15f),
                9 to const(0.15f),
                11 to const(0.30f),
                14 to const(0.30f),
                16 to const(0.30f),
            ),
        minZoom = bus.effectiveRoutesMinZoom("bus"),
        visible = bus.shapes
    )

    var busTextSize: Expression<TextUnitValue> =
        interpolate(
            type = linear(),
            input = zoom(),
            10 to const(0.3125f).em,
            11 to const(0.4375f).em,
            13 to const(0.625f).em,
        )

    /*
    spacing = step(
        input = zoom(),
        // base value, then threshold -> value pairs
        const(200.dp),
        12 to const(100.dp),
        13 to const(100.dp),
        15 to const(120.dp),
        20 to const(150.dp),
    );
     */

    SymbolLayer(
        id = LayersPerCategory.Bus.LabelShapes,
        source = busShapesSource,
        sourceLayer = "data",
        placement = const(SymbolPlacement.Line),
        textField = coalesce(get("route_label").cast(), const("")),
        // ListValue<StringValue>
        textFont = const(listOf("Arimo-Regular")),
        textSize = busTextSize,
        textIgnorePlacement = const(false),
        textAllowOverlap = const(false),
        textColor = colorBusLineText,
        textHaloColor = colorBusLine,
        textHaloWidth = const(2.dp),
        textHaloBlur = const(0.dp),
        minZoom = bus.effectiveRoutesMinZoom("bus"),
        visible = bus.routeLabelsVisible
    )

    // COACH (own source and own settings; off by default)
    SymbolLayer(
        id = LayersPerCategory.Coach.LabelShapes,
        source = coachShapesSource,
        sourceLayer = "data",
        placement = const(SymbolPlacement.Line),
        textField = coalesce(get("route_label").cast(), const("")),
        textFont = const(listOf("Arimo-Regular")),
        textSize =
            interpolate(
                type = linear(),
                input = zoom(),
                7 to const(0.375f).em, // 6px
                11 to const(0.5f).em, // 8px
                13 to const(0.625f).em // 10px
            ),
        textIgnorePlacement = const(false),
        textAllowOverlap = const(false),
        textColor = colorBusLineText,
        textHaloColor = colorBusLine,
        textHaloWidth = const(2.dp),
        textHaloBlur = const(0.dp),
        minZoom = coach.effectiveRoutesMinZoom("coach"),
        visible = coach.routeLabelsVisible
    )

    // Pull per-category settings
    val otherSettings = layerSettings.other as LayerCategorySettings
    val intercitySettings = layerSettings.intercityrail as LayerCategorySettings
    val localRailSettings = layerSettings.localrail as LayerCategorySettings

    // Common color expressions (same style as your bus code)
    val colorLine: org.maplibre.compose.expression.Expression<ColorValue> =
        const("#").plus(get("color").cast()).convertToColor()
    val colorText: org.maplibre.compose.expression.Expression<ColorValue> =
        const("#").plus(get("text_color").cast()).convertToColor()

    /* =========================
    OTHER (othershapes)
    ========================= */

    val cast_chateau: Expression<StringValue> = get("chateau").cast()
    val get_stop_to_stop_generated: Expression<BooleanValue> = get("stop_to_stop_generated").cast()

    // shapes (every non-ferry type, excluding schweiz stop_to_stop_generated)
    LineLayer(
        id = LayersPerCategory.Other.Shapes,
        source = otherShapesSource,
        sourceLayer = "data",
        color = colorLine,
        width =
            interpolate(
                type = linear(),
                input = zoom(),
                7 to const(2.dp),
                9 to const(3.dp),
            ),
        opacity =
            switch(
                conditions =
                    arrayOf(
                        condition(
                            get_stop_to_stop_generated.eq(const(true)),
                            const(0.2f)
                        )
                    ),
                fallback = const(1f)
            ),
        minZoom = otherSettings.effectiveRoutesMinZoom("other"),
        visible = otherSettings.shapes,
        // filter: ! (chateau=='schweiz' && stop_to_stop_generated==true)  && (route_type==6 ||
        // route_type!=4)
        filter =
            all(
                all(
                    cast_chateau.eq(const("schweiz")),
                    get_stop_to_stop_generated.eq(const(true))
                )
                    .not(),
                get("route_type")
                    .cast<NumberValue<Number>>()
                    .eq(const(4))
                    .not()
            )
    )

    // labelshapes
    SymbolLayer(
        id = LayersPerCategory.Other.LabelShapes,
        source = otherShapesSource,
        sourceLayer = "data",
        placement = const(SymbolPlacement.Line),
        textField = coalesce(get("route_label").cast(), const("")),
        textFont = const(listOf("Arimo-Regular")),
        textSize =
            interpolate(
                type = linear(),
                input = zoom(),
                3 to const(0.4375f).em, // 7px
                9 to const(0.5625f).em, // 9px
                13 to const(0.6875f).em // 11px
            ),
        textIgnorePlacement = const(false),
        textAllowOverlap = const(false),
        textColor = colorText,
        textHaloColor = colorLine,
        textHaloWidth = const(2.dp),
        textHaloBlur = const(1.dp),
        minZoom = otherSettings.effectiveRoutesMinZoom("other"),
        visible = otherSettings.routeLabelsVisible,
        // filter: !(schweiz && stop_to_stop_generated)
        filter =
            all(
                all(
                    get("chateau").cast<StringValue>().eq(const("schweiz")),
                    (get("stop_to_stop_generated")
                        .cast<BooleanValue>()
                        .convertToBoolean())
                        .eq(const(true))
                )
                    .not()
            )
    )

    // ferry (route_type == 4) with dash

    LineLayer(
        id = LayersPerCategory.Other.FerryShapes,
        source = otherShapesSource,
        sourceLayer = "data",
        color = colorLine,
        width =
            interpolate(
                type = linear(),
                input = zoom(),
                6 to const(0.5.dp),
                7 to const(1.0.dp),
                10 to const(1.dp),
                14 to const(2.0.dp),
            ),
        opacity =
            interpolate(
                type = linear(),
                input = zoom(),
                6 to const(0.6f),
                7 to const(0.7f)
            ),
        minZoom = otherSettings.effectiveRoutesMinZoom("other"),
        visible = otherSettings.shapes,
        filter = all(get("route_type").cast<NumberValue<Number>>().eq(const(4))),
        dasharray = const(listOf(2f, 3f))
    )

    /* =========================
    INTERCITY RAIL (intercityrailshapes)
    ========================= */

    // shapes

    val line_opacity_intercity: Expression<NumberValue<Number>> =
        switch(
            condition(
                get("stop_to_stop_generated").cast<BooleanValue>(),
                output = const(0.2f)
            ),
            fallback = const(0.9f)
        )

    LineLayer(
        id = LayersPerCategory.IntercityRail.Shapes,
        source = intercityRailSource,
        sourceLayer = "data",
        color = colorLine,
        width =
            interpolate(
                type = linear(),
                input = zoom(),
                3 to const(0.1.dp),
                5 to const(0.2.dp),
                7 to const(0.6.dp),
                9 to const(0.7.dp),
                11 to const(2.0.dp),
                12 to const(2.3.dp),
            ),
        opacity = line_opacity_intercity,
        minZoom = intercitySettings.effectiveRoutesMinZoom("intercityrail"),
        visible = intercitySettings.shapes,
        filter =
            all(
                any(get("route_type").cast<NumberValue<Number>>().eq(const(2))),
            )
    )

    // labelshapes
    SymbolLayer(
        id = LayersPerCategory.IntercityRail.LabelShapes,
        source = intercityRailSource,
        sourceLayer = "data",
        placement = const(SymbolPlacement.Line),
        textField =
            get("route_label")
                .cast<StringValue>(), // your JS toggles debug; you can replicate if
        // needed
        textFont =
            step(
                input = zoom(),
                const(listOf("Arimo-SemiBold")),
                8.0 to const(listOf("Arimo-Bold"))
            ),
        textSize =
            interpolate(
                type = linear(),
                input = zoom(),
                3 to const(0.375f).em, // 6px
                6 to const(0.4375f).em, // 7px
                9 to const(0.5625f).em, // 9px
                13 to const(0.6875f).em // 11px
            ),
        textIgnorePlacement = const(false),
        textAllowOverlap = const(false),
        textColor = colorText,
        textHaloColor = colorLine,
        textHaloWidth = const(1.dp),
        textHaloBlur = const(1.dp),
        minZoom = intercitySettings.effectiveRoutesMinZoom("intercityrail"),
        visible = intercitySettings.routeLabelsVisible,
        filter =
            all(
                any(get("route_type").cast<NumberValue<Number>>().eq(const(2))),
            )
    )

    /* =========================
    METRO (localcityrailshapes, route_type 1, 7 or 12)
    ========================= */

    // shapes

    LineLayer(
        id = LayersPerCategory.Metro.Shapes,
        source = localCityRailSource,
        sourceLayer = "data",
        color = colorLine,
        width =
            interpolate(
                type = linear(),
                input = zoom(),
                5 to const(0.2.dp),
                6 to const(0.4.dp),
                7 to const(0.5.dp),
                9 to const(1.0.dp),
                11 to const(1.5.dp),
                12 to const(2.2.dp),
            ),
        opacity = const(1f),
        minZoom = localRailSettings.effectiveRoutesMinZoom("localrail"),
        visible = localRailSettings.shapes,
        filter =
            all(
                any(
                    get("route_type")
                        .cast<NumberValue<Number>>()
                        .eq(const(1)),
                    get("route_type")
                        .cast<NumberValue<Number>>()
                        .eq(const(7)),
                    get("route_type")
                        .cast<NumberValue<Number>>()
                        .eq(const(12))
                ),
                all(
                    const("nyct").eq(get("chateau").cast()),
                    const(true).eq(get("stop_to_stop_generated").cast())
                )
                    .not()
            )
    )

    // labelshapes
    SymbolLayer(
        id = LayersPerCategory.Metro.LabelShapes,
        source = localCityRailSource,
        sourceLayer = "data",
        placement = const(SymbolPlacement.Line),
        textField = coalesce(get("route_label").cast(), const("")),
        textFont = const(listOf("Arimo-Bold")),
        textSize =
            interpolate(
                type = linear(),
                input = zoom(),
                3 to const(0.4375f).em, // 7px
                9 to const(0.5625f).em, // 9px
                13 to const(0.6875f).em // 11px
            ),
        textIgnorePlacement = const(false),
        textAllowOverlap = const(false),
        textPitchAlignment = const(TextPitchAlignment.Viewport),
        // text color: if color == '000000' use white else '#'+text_color
        textColor = colorText,
        textHaloColor = colorLine,
        textHaloWidth = const(1.dp),
        textHaloBlur = const(1.dp),
        minZoom = localRailSettings.effectiveRoutesMinZoom("localrail"),
        visible = localRailSettings.routeLabelsVisible,
        filter =
            all(
                any(
                    get("route_type")
                        .cast<NumberValue<Number>>()
                        .eq(const(1)),
                    get("route_type")
                        .cast<NumberValue<Number>>()
                        .eq(const(7)),
                    get("route_type")
                        .cast<NumberValue<Number>>()
                        .eq(const(12))
                )
            )
    )

    /* =========================
    TRAM (localcityrailshapes, route_type 0 or 5)
    ========================= */

    // shapes

    val tram_filter: Expression<BooleanValue> =
        all(
            any(
                const(0).eq(get("route_type").cast()),
                const(5).eq(get("route_type").cast())
            ),
            all(
                const("nyct").eq(get("chateau").cast()),
                const(true).eq(get("stop_to_stop_generated").cast())
            )
                .not(),
        )

    LineLayer(
        id = LayersPerCategory.Tram.Shapes,
        source = localCityRailSource,
        sourceLayer = "data",
        color = colorLine,
        width =
            interpolate(
                type = linear(),
                input = zoom(),
                6 to const(0.3.dp),
                7 to const(0.4.dp),
                9 to const(0.9.dp),
                12 to const(2.0.dp),
                14 to const(2.5.dp),
            ),
        opacity = const(1f),
        minZoom = localRailSettings.effectiveRoutesMinZoom("localrail"),
        visible = localRailSettings.shapes,
        filter = tram_filter
    )

    // labelshapes
    SymbolLayer(
        id = LayersPerCategory.Tram.LabelShapes,
        source = localCityRailSource,
        sourceLayer = "data",
        placement = const(SymbolPlacement.Line),
        textField = coalesce(get("route_label").cast(), const("")),
        textFont =
            step(
                input = zoom(),
                const(listOf("Arimo-Regular")),
                12.0 to const(listOf("Arimo-Medium"))
            ),
        textSize =
            interpolate(
                type = linear(),
                input = zoom(),
                3 to const(0.4375f).em, // 7px
                9 to const(0.5625f).em, // 9px
                13 to const(0.6875f).em // 11px
            ),
        textIgnorePlacement = const(false),
        textAllowOverlap = const(false),
        textPitchAlignment = const(TextPitchAlignment.Viewport),
        textColor = colorText,
        textHaloColor = colorLine,
        textHaloWidth = const(1.dp),
        textHaloBlur = const(1.dp),
        minZoom = localRailSettings.effectiveRoutesMinZoom("localrail"),
        visible = localRailSettings.routeLabelsVisible,
        filter = tram_filter
    )
}
