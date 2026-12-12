package com.imorpher.vectormorph.core.model.config

import com.imorpher.vectormorph.core.model.ColorInterpolationSpace

/**
 * Paint interpolation knobs. Stroke↔fill choreography is not configured here: it is
 * expressed by composing [com.imorpher.vectormorph.core.model.effect.StrokeReveal] and
 * [com.imorpher.vectormorph.core.model.effect.FillReveal] effects on one scope.
 */
data class PaintConfig(
    /** Color interpolation space for color and gradient animation. */
    val colorSpace: ColorInterpolationSpace = ColorInterpolationSpace.SRGB,
)
