package com.catenarymaps.catenary

import org.maplibre.compose.expression.dsl.Feature.get
import org.maplibre.compose.expression.dsl.any
import org.maplibre.compose.expression.dsl.const
import org.maplibre.compose.expression.dsl.eq
import org.maplibre.compose.expression.value.EquatableValue
import org.maplibre.compose.expression.value.NumberValue

fun rtEq(v: Int) =
    get("route_type").cast<NumberValue<Number>>().eq(const(v))

fun isMetro() =
    any(rtEq(1), rtEq(12))

fun isTram() =
    any(rtEq(0), rtEq(5))

fun isIntercity() =
    rtEq(2)
