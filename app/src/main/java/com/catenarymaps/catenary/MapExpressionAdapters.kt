package com.catenarymaps.catenary

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import org.maplibre.compose.expression.Expression
import org.maplibre.compose.expression.dsl.*
import org.maplibre.compose.expression.value.*

internal fun <T : ExpressionValue?> condition(test: Expression<BooleanValue>, output: Expression<T>) =
    branch(test, output)

internal fun <T : ExpressionValue?> switch(vararg conditions: CaseBranch<T>, fallback: Expression<T>) =
    case(*conditions, fallback = fallback)

internal fun <I : MatchableValue, O : ExpressionValue?> switch(
    input: Expression<I>, vararg cases: MatchBranch<I, O>, fallback: Expression<O>
) = match(input, *cases, fallback = fallback)

internal fun <T : ExpressionValue> coalesce(value: Expression<T?>, fallback: Expression<T>): Expression<T> =
    org.maplibre.compose.expression.dsl.coalesce(value, fallback = fallback)

internal fun mapOffset(x: Dp, y: Dp) = offset(x, y)
internal fun mapOffset(x: TextUnit, y: TextUnit) = textOffset(x, y)
internal fun mapOffset(x: Float, y: Float) = offset(x, y)
