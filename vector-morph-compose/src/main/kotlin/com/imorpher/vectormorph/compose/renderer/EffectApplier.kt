package com.imorpher.vectormorph.compose.renderer

import com.imorpher.vectormorph.core.model.effect.ClipReveal
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.MorphEffect
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.plan.ResolvedEffects

/**
 * The effects a renderer pass may actually run for one pair, after plan-time capability
 * gating. Only [com.imorpher.vectormorph.core.plan.ResolvedEffect.isApplied] effects reach a
 * paint pass; unsupported or partial effects are excluded here so they can never silently
 * draw nothing.
 *
 * When [resolved] is null (the plan was built without a timeline, e.g. a direct
 * [com.imorpher.vectormorph.core.plan.MorphPlanner.plan] call), every field is null and the
 * renderer falls back to its default semantics (Forward/Start pen, [OrderingConfig.defaultFill]).
 */
internal data class AppliedEffects(
    /** The pair's applied stroke reveal, or null. */
    val stroke: StrokeReveal?,
    /** The pair's applied fill reveal, or null. */
    val fill: FillReveal?,
    /** The pair's applied clip reveal, or null. */
    val clip: ClipReveal?,
)

/**
 * Extracts the applied effects for one pair from its [ResolvedEffects].
 *
 * If a pair declares multiple effects of the same kind (e.g. one per path target), the
 * first applied one wins — consistent with the renderer's one-effect-per-pass-per-pair
 * model. Effects targeting different paths within the same pair are not yet split per
 * contour; that refinement is deferred to a later task.
 */
internal object EffectApplier {
    fun appliedEffects(resolved: ResolvedEffects?): AppliedEffects =
        AppliedEffects(
            stroke = resolved?.appliedEffects?.firstOrNull { it is StrokeReveal } as? StrokeReveal,
            fill = resolved?.appliedEffects?.firstOrNull { it is FillReveal } as? FillReveal,
            clip = resolved?.appliedEffects?.firstOrNull { it is ClipReveal } as? ClipReveal,
        )

    /**
     * Picks the stroke effect a pass may run for one pair. [active] is the timeline track's
     * currently evaluated effect (null when the track carries no reveal).
     *
     * - With no plan-time resolution ([resolved] == null), the track value passes through
     *   untouched.
     * - With a resolution, an active effect reaches the pass only when it resolved
     *   [com.imorpher.vectormorph.core.validation.Outcome.APPLIED]; an unsupported or partial
     *   active effect is dropped (returns null) so the pass never executes it.
     * - When no reveal is active this frame but the pair has an applied effect (a later
     *   progress track with no reveal segment), the pair's first applied effect is the
     *   fallback, matching the historical pair-level reveal memo.
     *
     * Returns null when the pass should run with default semantics (no typed effect).
     */
    fun stroke(resolved: ResolvedEffects?, active: StrokeReveal?): StrokeReveal? =
        pick(resolved, active)

    /** Fill counterpart of [stroke]. */
    fun fill(resolved: ResolvedEffects?, active: FillReveal?): FillReveal? =
        pick(resolved, active)

    /** Clip counterpart of [stroke]. */
    fun clip(resolved: ResolvedEffects?, active: ClipReveal?): ClipReveal? =
        pick(resolved, active)

    private inline fun <reified T : MorphEffect> pick(resolved: ResolvedEffects?, active: MorphEffect?): T? {
        if (resolved == null) return active as? T
        if (active != null) {
            val candidate = active as? T ?: return null
            return candidate.takeIf { effect -> resolved.appliedEffects.any { it == effect } }
        }
        return resolved.appliedEffects.firstOrNull { it is T } as? T
    }
}
