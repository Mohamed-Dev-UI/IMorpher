package com.imorpher.vectormorph.core.model.config

import com.imorpher.vectormorph.core.animation.VectorAnimation

/**
 * The one home for the optional timeline. The compiled [VectorAnimation] owns its tracks,
 * stagger delay, stagger rank order, and optional customizer; `MorphConfiguration` no
 * longer carries a competing config-level stagger.
 */
data class AnimationConfig(
    /** The compiled timeline, or null for a plain geometry/paint morph. */
    val timeline: VectorAnimation? = null,
)
