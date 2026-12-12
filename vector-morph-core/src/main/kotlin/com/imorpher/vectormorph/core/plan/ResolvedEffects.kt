package com.imorpher.vectormorph.core.plan

import com.imorpher.vectormorph.core.model.effect.MorphEffect
import com.imorpher.vectormorph.core.validation.CapabilityResolver
import com.imorpher.vectormorph.core.validation.MorphDiagnostic
import com.imorpher.vectormorph.core.validation.NoTargets
import com.imorpher.vectormorph.core.validation.Outcome
import com.imorpher.vectormorph.core.validation.PairCapability
import com.imorpher.vectormorph.core.validation.UnsupportedEffect
import com.imorpher.vectormorph.core.validation.UnsupportedMorphEffectException

/**
 * One configured effect resolved against one pair's capabilities.
 *
 * @param effect The configured effect.
 * @param outcome What planning decided for this pair.
 * @param diagnostic Why the effect could not fully apply, or null when [outcome] is
 *   [Outcome.APPLIED].
 */
data class ResolvedEffect(
    val effect: MorphEffect,
    val outcome: Outcome,
    val diagnostic: MorphDiagnostic?,
) {
    /** Whether the renderer may run this effect for the pair. */
    val isApplied: Boolean get() = outcome == Outcome.APPLIED
}

/**
 * Every effect resolved against one pair scope. The renderer consumes [applications]
 * directly: only [ResolvedEffect.isApplied] effects reach a paint pass, so an unsupported
 * or partial effect can never silently draw nothing while pretending to run.
 *
 * Strict mode uses [strictFailure] to turn the first fatal resolution into an
 * [UnsupportedMorphEffectException] before composition.
 */
data class ResolvedEffects(
    /** Index into [MorphPlan.pairs]. */
    val pairIndex: Int,
    /** Path names this pair renders (source and/or target). */
    val pairPaths: List<String>,
    /** Resolutions in declaration order. */
    val applications: List<ResolvedEffect>,
) {
    /** Every diagnostic produced for this pair, in declaration order. */
    val diagnostics: List<MorphDiagnostic> get() = applications.mapNotNull { it.diagnostic }

    /** Effects the renderer should draw; unsupported/partial/customized effects are excluded. */
    val appliedEffects: List<MorphEffect> get() = applications.filter { it.isApplied }.map { it.effect }

    /** Whether any application is unsupported or has no target — strict mode must throw. */
    val hasFatal: Boolean
        get() = applications.any { it.outcome == Outcome.UNSUPPORTED || it.outcome == Outcome.NO_TARGETS }

    /** Whether this pair needs no corrective action. */
    val isClean: Boolean get() = applications.isEmpty() || applications.all { it.outcome == Outcome.APPLIED }

    /**
     * Builds the strict-mode failure for this pair's first fatal resolution, or null when
     * nothing fatal happened. [scope] is the user-facing target description (for example
     * `"path 'outline'"`).
     */
    fun strictFailure(scope: String): UnsupportedMorphEffectException? {
        val fatal = applications.firstOrNull {
            it.outcome == Outcome.UNSUPPORTED || it.outcome == Outcome.NO_TARGETS
        } ?: return null
        val diagnostic = fatal.diagnostic
        val required = when (diagnostic) {
            is UnsupportedEffect -> diagnostic.required
            is NoTargets -> "a target that matches at least one path pair"
            else -> "an applicable effect"
        }
        val alternative = (diagnostic as? UnsupportedEffect)?.alternative
        val reason = diagnostic?.message ?: "the effect cannot apply"
        val pathSummary = (diagnostic?.paths ?: pairPaths).takeIf { it.isNotEmpty() }?.joinToString()
        val message = buildString {
            append("Unsupported morph effect ").append(fatal.effect)
            append(" on scope ").append(scope)
            if (pathSummary != null) append(" (paths: ").append(pathSummary).append(')')
            append(": ").append(reason)
            append(". Requires: ").append(required).append('.')
            if (alternative != null) append(" Alternative: ").append(alternative).append('.')
        }
        return UnsupportedMorphEffectException(
            effect = fatal.effect,
            scope = scope,
            paths = diagnostic?.paths ?: pairPaths,
            required = required,
            alternative = alternative,
            message = message,
        )
    }

    companion object {
        /** Resolves [effects] against [capability]; [pairIndex]/[pairPaths] identify the scope. */
        fun resolve(
            pairIndex: Int,
            capability: PairCapability,
            effects: List<MorphEffect>,
        ): ResolvedEffects = ResolvedEffects(
            pairIndex = pairIndex,
            pairPaths = capability.paths,
            applications = effects.map { effect ->
                val result = CapabilityResolver.resolve(effect, capability)
                ResolvedEffect(effect, result.outcome, result.diagnostic)
            },
        )
    }
}
