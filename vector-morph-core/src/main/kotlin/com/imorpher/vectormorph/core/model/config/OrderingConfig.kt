package com.imorpher.vectormorph.core.model.config

import com.imorpher.vectormorph.core.model.DrawOrderStrategy
import com.imorpher.vectormorph.core.model.TimingMode
import com.imorpher.vectormorph.core.model.effect.FillAxis
import com.imorpher.vectormorph.core.model.effect.FillReveal

/**
 * Paint order — the single home for z-order and reveal ordering. The old
 * `drawOrder` + `keepRenderOrder` + `customDrawOrder` split is gone: declaration order
 * replaces the historical "keep render order" default.
 */
sealed interface PaintOrder {
    /** Paint in vector declaration order. */
    data object DeclarationOrder : PaintOrder

    /** Paint alphabetically by path name. */
    data object ByName : PaintOrder

    /** Paint by a corner/edge/angular sweep over path positions. */
    data class Spatial(val axis: SpatialAxis) : PaintOrder

    /** Paint by an explicit path-name list; unknown names are ignored and warned. */
    data class Custom(val names: List<String>) : PaintOrder
}

/** Positional paint/reveal sweep axes. */
enum class SpatialAxis {
    TOP_LEFT_TO_BOTTOM_RIGHT,
    TOP_RIGHT_TO_BOTTOM_LEFT,
    BOTTOM_LEFT_TO_TOP_RIGHT,
    BOTTOM_RIGHT_TO_TOP_LEFT,
    LEFT_TO_RIGHT,
    RIGHT_TO_LEFT,
    TOP_TO_BOTTOM,
    BOTTOM_TO_TOP,
    CLOCKWISE,
    COUNTER_CLOCKWISE,
}

/** Ordering and timing defaults that never change path correspondence. */
data class OrderingConfig(
    /** Paint order for the resolved plan. */
    val paintOrder: PaintOrder = PaintOrder.DeclarationOrder,
    /** How reveal progress maps onto geometry when a timeline does not override it. */
    val timing: TimingMode = TimingMode.BY_PATH_LENGTH,
    /** Fill reveal used when a fill track carries no explicit reveal. */
    val defaultFill: FillReveal = FillReveal.Linear(FillAxis.TOP_RIGHT_TO_BOTTOM_LEFT),
)

/** Legacy adapter for paint-order consumers that still speak [DrawOrderStrategy]. */
fun PaintOrder.toDrawOrderStrategy(): DrawOrderStrategy = when (this) {
    PaintOrder.DeclarationOrder -> DrawOrderStrategy.BY_INDEX
    PaintOrder.ByName -> DrawOrderStrategy.BY_NAME
    is PaintOrder.Custom -> DrawOrderStrategy.CUSTOM
    is PaintOrder.Spatial -> when (axis) {
        SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT -> DrawOrderStrategy.TOP_LEFT_TO_BOTTOM_RIGHT
        SpatialAxis.TOP_RIGHT_TO_BOTTOM_LEFT -> DrawOrderStrategy.TOP_RIGHT_TO_BOTTOM_LEFT
        SpatialAxis.BOTTOM_LEFT_TO_TOP_RIGHT -> DrawOrderStrategy.BOTTOM_LEFT_TO_TOP_RIGHT
        SpatialAxis.BOTTOM_RIGHT_TO_TOP_LEFT -> DrawOrderStrategy.BOTTOM_RIGHT_TO_TOP_LEFT
        SpatialAxis.LEFT_TO_RIGHT -> DrawOrderStrategy.LEFT_TO_RIGHT
        SpatialAxis.RIGHT_TO_LEFT -> DrawOrderStrategy.RIGHT_TO_LEFT
        SpatialAxis.TOP_TO_BOTTOM -> DrawOrderStrategy.TOP_TO_BOTTOM
        SpatialAxis.BOTTOM_TO_TOP -> DrawOrderStrategy.BOTTOM_TO_TOP
        SpatialAxis.CLOCKWISE -> DrawOrderStrategy.CLOCKWISE
        SpatialAxis.COUNTER_CLOCKWISE -> DrawOrderStrategy.COUNTER_CLOCKWISE
    }
}

/** Explicit names carried by [PaintOrder.Custom], empty for every other order. */
fun PaintOrder.customNames(): List<String> = (this as? PaintOrder.Custom)?.names.orEmpty()
