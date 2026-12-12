package com.imorpher.vectormorph.core.model.config

import com.imorpher.vectormorph.core.model.ViewportNormalization

/** Geometry preparation knobs: segment budget, simplification, viewport normalization. */
data class GeometryConfig(
    /**
     * Target ceiling for cubic segments per contour pair. Null keeps the natural
     * `max(source, target)` count; values below 2 are raised to the planner minimum of 2.
     */
    val segmentBudget: Int? = null,
    /**
     * Maximum sampled deviation (in viewport units) tolerated while [segmentBudget] reduces a
     * contour. It has no effect when [segmentBudget] is null.
     */
    val simplificationTolerance: Float = 0.25f,
    /** How the target viewport is mapped into the source viewport. */
    val viewportNormalization: ViewportNormalization = ViewportNormalization.STRETCH,
)
