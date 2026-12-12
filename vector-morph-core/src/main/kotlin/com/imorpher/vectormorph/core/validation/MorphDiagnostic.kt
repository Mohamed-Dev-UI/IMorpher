package com.imorpher.vectormorph.core.validation

import com.imorpher.vectormorph.core.model.effect.MorphEffect

/** Severity of a [MorphDiagnostic]. */
enum class DiagnosticSeverity { INFO, WARNING, ERROR }

/** A planning-time finding about one effect's applicability to a pair. */
sealed interface MorphDiagnostic {
    /** Machine-readable grouping. */
    val code: String
    /** The effect this diagnostic concerns. */
    val effect: MorphEffect?
    /** The involved path names (empty for vector-level findings). */
    val paths: List<String>
    /** Human-readable description. */
    val message: String
    /** Severity. */
    val severity: DiagnosticSeverity
}

data class UnsupportedEffect(
    /** Capability the effect requires but the pair lacks. */
    val required: String,
    override val message: String,
    /** Nearest applicable alternative, when one exists. */
    val alternative: String? = null,
    override val code: String = "unsupported-effect",
    override val effect: MorphEffect? = null,
    override val paths: List<String> = emptyList(),
    override val severity: DiagnosticSeverity = DiagnosticSeverity.ERROR,
) : MorphDiagnostic

data class PartialEffect(
    override val message: String,
    /** Paths that cannot honor the effect. */
    val skipped: List<String> = emptyList(),
    override val code: String = "partial-effect",
    override val effect: MorphEffect? = null,
    override val paths: List<String> = emptyList(),
    override val severity: DiagnosticSeverity = DiagnosticSeverity.WARNING,
) : MorphDiagnostic

data class NoTargets(
    override val message: String,
    override val code: String = "no-targets",
    override val effect: MorphEffect? = null,
    override val paths: List<String> = emptyList(),
    override val severity: DiagnosticSeverity = DiagnosticSeverity.ERROR,
) : MorphDiagnostic

data class ShadowedEffect(
    override val message: String,
    override val code: String = "shadowed-effect",
    override val effect: MorphEffect? = null,
    override val paths: List<String> = emptyList(),
    override val severity: DiagnosticSeverity = DiagnosticSeverity.WARNING,
) : MorphDiagnostic

data class CustomDelegated(
    override val message: String,
    override val code: String = "custom-delegated",
    override val effect: MorphEffect? = null,
    override val paths: List<String> = emptyList(),
    override val severity: DiagnosticSeverity = DiagnosticSeverity.INFO,
) : MorphDiagnostic
