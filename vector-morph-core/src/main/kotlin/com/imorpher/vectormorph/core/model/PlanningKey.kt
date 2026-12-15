package com.imorpher.vectormorph.core.model

import com.imorpher.vectormorph.core.animation.stableKey
import com.imorpher.vectormorph.core.model.config.DiagnosticsConfig

/**
 * The subset of [MorphConfiguration] that influences planning.
 *
 * [animationKey] folds the optional timeline because planning resolves and stores each
 * timeline effect's capability outcome and diagnostics. [diagnostics] distinguishes strict
 * enforcement (which throws before a plan is cached) from permissive reporting; the two
 * policies must never share a cached plan.
 */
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
    val animationKey: Int?,
    val diagnostics: DiagnosticsConfig,
)

/**
 * Extracts this configuration's [PlanningKey]. Paint order, timing, color space, default fill,
 * and debug overlays never change a plan, so configs equal on this key share one cached plan.
 * The timeline and diagnostics policy are included because the plan embeds resolved effects
 * and plan-time strict enforcement depends on the policy.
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
    animationKey = animation?.timeline?.stableKey(),
    diagnostics = diagnostics,
)
