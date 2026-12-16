package com.imorpher.vectormorph.core.validation

import com.imorpher.vectormorph.core.model.effect.ClipReveal
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.MorphEffect
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.model.effect.VectorEffect
import com.imorpher.vectormorph.core.validation.CustomDelegated
import com.imorpher.vectormorph.core.validation.MorphDiagnostic
import com.imorpher.vectormorph.core.validation.PartialEffect
import com.imorpher.vectormorph.core.validation.UnsupportedEffect

/**
 * Structural facts about one resolved icon pair, used by [CapabilityResolver] to decide
 * whether an effect can apply. Computed at plan time from the prepared vectors — never
 * guessed at render time.
 */
enum class ChannelCapability {
    /** Paint present on both sides of the pair. */
    Both,
    /** Paint present on the source side only. */
    FromOnly,
    /** Paint present on the target side only. */
    ToOnly,
    /** No paint on either side. */
    None,
    /** A custom callback owns the paint. */
    Custom,
}

/** How the pair's geometry moves. */
enum class TraversalCapability {
    /** Geometry morph — strokes and fills move with the geometry. */
    Morph,
    /** Alpha fade — no geometry travel. */
    Fade,
    /** Crossfade — neither side owns geometry travel. */
    Crossfade,
    /** No traversal at all. */
    None,
}

/** Inherited group-clip geometry availability. */
enum class ClipCapability {
    /** No clip geometry on either side. */
    None,
    /** Aligned clip contours on both sides. */
    Aligned,
    /** Clip geometry that switches between endpoints at the midpoint. */
    EndpointSwitch,
    /** A custom callback owns the clip geometry. */
    Custom,
}

/** Open/closed contour counts for one side of the pair. */
data class ContourCapability(val open: Int, val closed: Int)

/** Capabilities of one source↔target path pair. */
data class PairCapability(
    /** Paths in scope for this pair. */
    val paths: List<String>,
    /** Stroke paint availability across the pair. */
    val stroke: ChannelCapability,
    /** Fill paint availability across the pair. */
    val fill: ChannelCapability,
    /** How the pair's geometry moves. */
    val traversal: TraversalCapability,
    /** Inherited group-clip geometry availability. */
    val clip: ClipCapability,
    /** Open/closed contour counts. */
    val contours: ContourCapability,
    /** Whether a [com.imorpher.vectormorph.core.animation.CustomVectorAnimation] owns this pair. */
    val custom: Boolean = false,
)

/** Resolution of one effect against one pair capability. */
sealed interface Resolution {
    val outcome: Outcome
    val diagnostic: MorphDiagnostic?
    val paths: List<String>
}

enum class Outcome { APPLIED, PARTIAL, UNSUPPORTED, NO_TARGETS, DELEGATED }

data class ResolutionResult(
    override val outcome: Outcome,
    override val diagnostic: MorphDiagnostic?,
    override val paths: List<String>,
) : Resolution

/**
 * Resolves [MorphEffect]s against pair capabilities. Pure and icon-structure aware: it
 * never touches rendering, so it can be unit tested without Compose.
 *
 * Resolution rules:
 * - StrokeReveal requires a stroke channel and a non-crossfade traversal.
 * - FillReveal requires a fill channel.
 * - ClipReveal requires inherited group clip geometry.
 * - VectorEffect always applies.
 * - Paint present on only one side of a morph pair is [Outcome.PARTIAL]; paint absent on
 *   both sides is [Outcome.UNSUPPORTED]. On a fade pair the painted side is the only side
 *   that renders, so a one-sided channel is [Outcome.APPLIED].
 */
object CapabilityResolver {

    /**
     * Resolves [effect] against [capability]. Returns the outcome plus a diagnostic when
     * the effect cannot fully apply.
     */
    fun resolve(effect: MorphEffect, capability: PairCapability): ResolutionResult {
        val paths = capability.paths
        // A custom callback owns this pair's geometry/paint: every configured effect is
        // delegated to it rather than resolved against structural capabilities.
        if (capability.custom) {
            return ResolutionResult(
                Outcome.DELEGATED,
                CustomDelegated(
                    message = "custom animation owns this pair; effect delegated to the customizer",
                    effect = effect,
                    paths = paths,
                ),
                paths,
            )
        }
        return when (effect) {
            is StrokeReveal -> resolveStrokeReveal(effect, capability, paths)
            is FillReveal -> resolveFillReveal(effect, capability, paths)
            is ClipReveal -> resolveClipReveal(effect, capability, paths)
            is VectorEffect -> ResolutionResult(Outcome.APPLIED, null, paths)
        }
    }

    private fun resolveStrokeReveal(
        effect: StrokeReveal,
        capability: PairCapability,
        paths: List<String>,
    ): ResolutionResult {
        // A crossfaded or unmoving pair cannot receive a stroke reveal.
        if (capability.traversal == TraversalCapability.Crossfade ||
            capability.traversal == TraversalCapability.None
        ) {
            return ResolutionResult(
                Outcome.UNSUPPORTED,
                UnsupportedEffect(
                    required = "stroke channel + traversal (morph or fade)",
                    alternative = "use FillReveal or a content crossfade instead",
                    message = "stroke reveal cannot apply: pair traverses by ${capability.traversal}, not geometry",
                    effect = effect,
                    paths = paths,
                ),
                paths,
            )
        }
        // No stroke paint on either side: nothing to draw.
        if (capability.stroke == ChannelCapability.None) {
            return ResolutionResult(
                Outcome.UNSUPPORTED,
                UnsupportedEffect(
                    required = "stroke channel",
                    alternative = "add stroke paint or use FillReveal",
                    message = "stroke reveal cannot apply: the pair has no stroke paint",
                    effect = effect,
                    paths = paths,
                ),
                paths,
            )
        }
        // Paint on only one side of a morph pair leaves the other leg unrevealed: partial.
        // On a fade pair the painted side is the only side that renders, so the reveal is
        // the whole story and applies.
        if (isOneSided(capability.stroke)) {
            if (capability.traversal == TraversalCapability.Fade) {
                return ResolutionResult(Outcome.APPLIED, null, paths)
            }
            return ResolutionResult(
                Outcome.PARTIAL,
                PartialEffect(
                    message = "stroke reveal applies to one side of the pair only",
                    effect = effect,
                    paths = paths,
                ),
                paths,
            )
        }
        return ResolutionResult(Outcome.APPLIED, null, paths)
    }

    private fun resolveFillReveal(
        effect: FillReveal,
        capability: PairCapability,
        paths: List<String>,
    ): ResolutionResult {
        if (capability.fill == ChannelCapability.None) {
            return ResolutionResult(
                Outcome.UNSUPPORTED,
                UnsupportedEffect(
                    required = "fill channel",
                    alternative = "add fill paint or use a StrokeReveal",
                    message = "fill reveal cannot apply: the pair has no fill paint",
                    effect = effect,
                    paths = paths,
                ),
                paths,
            )
        }
        if (isOneSided(capability.fill)) {
            if (capability.traversal == TraversalCapability.Fade) {
                return ResolutionResult(Outcome.APPLIED, null, paths)
            }
            return ResolutionResult(
                Outcome.PARTIAL,
                PartialEffect(
                    message = "fill reveal applies to one side of the pair only",
                    effect = effect,
                    paths = paths,
                ),
                paths,
            )
        }
        return ResolutionResult(Outcome.APPLIED, null, paths)
    }

    private fun resolveClipReveal(
        effect: ClipReveal,
        capability: PairCapability,
        paths: List<String>,
    ): ResolutionResult {
        if (capability.clip == ClipCapability.Custom) {
            return ResolutionResult(
                Outcome.DELEGATED,
                CustomDelegated(
                    message = "clip geometry is owned by a custom animation; clip reveal delegated to the customizer",
                    effect = effect,
                    paths = paths,
                ),
                paths,
            )
        }
        if (capability.clip == ClipCapability.None) {
            return ResolutionResult(
                Outcome.UNSUPPORTED,
                UnsupportedEffect(
                    required = "group clip geometry",
                    alternative =
                        "wrap the paths in a group with clip paths, or use a fill/clip reveal instead",
                    message = "clip reveal cannot apply: the pair has no inherited clip geometry",
                    effect = effect,
                    paths = paths,
                ),
                paths,
            )
        }
        return ResolutionResult(Outcome.APPLIED, null, paths)
    }

    private fun isOneSided(channel: ChannelCapability): Boolean =
        channel == ChannelCapability.FromOnly || channel == ChannelCapability.ToOnly
}
