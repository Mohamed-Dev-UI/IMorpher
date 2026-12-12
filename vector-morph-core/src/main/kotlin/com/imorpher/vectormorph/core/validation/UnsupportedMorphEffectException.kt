package com.imorpher.vectormorph.core.validation

import com.imorpher.vectormorph.core.model.effect.MorphEffect

/**
 * Thrown by [MorphPlanner] when [DiagnosticsConfig] is [Strict] and a configured effect
 * cannot apply to any path in the resolved icon pair. The message names the effect, the
 * scope, the failing paths, the required capability, and the nearest alternative.
 */
class UnsupportedMorphEffectException(
    val effect: MorphEffect?,
    val scope: String,
    val paths: List<String>,
    val required: String,
    val alternative: String?,
    message: String,
) : IllegalStateException(message)
