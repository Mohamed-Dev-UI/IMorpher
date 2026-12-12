package com.imorpher.vectormorph.core.model

/** The subset of [MorphConfiguration] that influences planning. */
data class PlanningKey(
    val pathMatching: PathMatchingStrategy,
    val startPoint: StartPointStrategy,
    val pathDirection: PathDirectionStrategy,
    val customMappings: List<PathMapping>,
    val missingPath: MissingPathBehavior,
    val fallback: FallbackStrategy,
    val segmentBudget: Int?,
    val simplificationTolerance: Float,
    val viewportNormalization: ViewportNormalization,
    val customStartAlignments: Map<String, Float>,
)

/**
 * Extracts this configuration's [PlanningKey]: render- and evaluation-only fields (paint
 * order, timing, color space, default fill, timeline, diagnostics, debug) never change a
 * plan, so configs equal on this key share one cached plan.
 */
fun MorphConfiguration.planningKey(): PlanningKey = PlanningKey(
    pathMatching = pairing.pathMatching,
    startPoint = pairing.startPoint,
    pathDirection = pairing.pathDirection,
    customMappings = pairing.customMappings,
    missingPath = pairing.missingPath,
    fallback = pairing.fallback,
    segmentBudget = geometry.segmentBudget,
    simplificationTolerance = geometry.simplificationTolerance,
    viewportNormalization = geometry.viewportNormalization,
    customStartAlignments = pairing.customStartAlignments,
)
