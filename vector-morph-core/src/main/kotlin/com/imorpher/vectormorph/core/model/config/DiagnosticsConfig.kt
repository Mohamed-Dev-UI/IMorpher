package com.imorpher.vectormorph.core.model.config

/**
 * Whether plan-time effect failures throw or only report. [Strict] is the default: an
 * effect that cannot apply to the configured icon pair is a programming error, not a
 * silent no-op.
 */
sealed interface DiagnosticsConfig {
    /** Throw [com.imorpher.vectormorph.core.validation.UnsupportedMorphEffectException] at plan time. */
    data object Strict : DiagnosticsConfig

    /** Record typed diagnostics in the plan report and never throw. */
    data object Permissive : DiagnosticsConfig

    companion object {
        /** The default policy: fail fast. */
        val Default: DiagnosticsConfig = Strict
    }
}
