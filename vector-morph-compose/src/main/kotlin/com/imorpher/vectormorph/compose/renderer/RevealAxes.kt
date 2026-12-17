package com.imorpher.vectormorph.compose.renderer

import com.imorpher.vectormorph.core.model.effect.ClipAxis
import com.imorpher.vectormorph.core.model.effect.FillAxis

// Shared read-only axis vectors in normalized 0..1 bounds space:
// (startX, startY, endX, endY). Callers must not mutate the returned arrays.

private val AXIS_TL_BR = floatArrayOf(0f, 0f, 1f, 1f)
private val AXIS_TR_BL = floatArrayOf(1f, 0f, 0f, 1f)
private val AXIS_BL_TR = floatArrayOf(0f, 1f, 1f, 0f)
private val AXIS_BR_TL = floatArrayOf(1f, 1f, 0f, 0f)
private val AXIS_L_R = floatArrayOf(0f, 0.5f, 1f, 0.5f)
private val AXIS_R_L = floatArrayOf(1f, 0.5f, 0f, 0.5f)
private val AXIS_T_B = floatArrayOf(0.5f, 0f, 0.5f, 1f)
private val AXIS_B_T = floatArrayOf(0.5f, 1f, 0.5f, 0f)

/**
 * Normalized travel axis of a [FillAxis]. Shared constants: copy before mutating.
 */
internal fun FillAxis.axisVector(): FloatArray = when (this) {
    FillAxis.LEFT_TO_RIGHT -> AXIS_L_R
    FillAxis.RIGHT_TO_LEFT -> AXIS_R_L
    FillAxis.TOP_TO_BOTTOM -> AXIS_T_B
    FillAxis.BOTTOM_TO_TOP -> AXIS_B_T
    FillAxis.TOP_LEFT_TO_BOTTOM_RIGHT -> AXIS_TL_BR
    FillAxis.TOP_RIGHT_TO_BOTTOM_LEFT -> AXIS_TR_BL
    FillAxis.BOTTOM_LEFT_TO_TOP_RIGHT -> AXIS_BL_TR
    FillAxis.BOTTOM_RIGHT_TO_TOP_LEFT -> AXIS_BR_TL
}

/**
 * Normalized travel axis of a [ClipAxis]; a missing clip reveal defaults to
 * top-left → bottom-right, matching the historical clip wedge fallback.
 */
internal fun ClipAxis?.axisVector(): FloatArray = when (this) {
    ClipAxis.LEFT_TO_RIGHT -> AXIS_L_R
    ClipAxis.RIGHT_TO_LEFT -> AXIS_R_L
    ClipAxis.TOP_TO_BOTTOM -> AXIS_T_B
    ClipAxis.BOTTOM_TO_TOP -> AXIS_B_T
    null -> AXIS_TL_BR
}
