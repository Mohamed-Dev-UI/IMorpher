package com.imorpher.vectormorph.core.model

import com.imorpher.vectormorph.core.model.config.AnimationConfig
import com.imorpher.vectormorph.core.model.config.DebugConfig
import com.imorpher.vectormorph.core.model.config.DiagnosticsConfig
import com.imorpher.vectormorph.core.model.config.GeometryConfig
import com.imorpher.vectormorph.core.model.config.OrderingConfig
import com.imorpher.vectormorph.core.model.config.PaintConfig
import com.imorpher.vectormorph.core.model.config.PairingConfig

/**
 * Everything a morph needs to know, beyond the two vectors themselves.
 *
 * Composed sub-configs own one coherent family each, so no flat field can contradict
 * another family:
 * - [pairing] — correspondence: matching, start point, winding, fallback, missing paths,
 *   custom alignments.
 * - [geometry] — segment budget, simplification, viewport normalization.
 * - [paint] — color interpolation space.
 * - [ordering] — paint order, timing default, default fill reveal.
 * - [animation] — the single optional timeline; stagger lives inside it.
 * - [diagnostics] — strict (default) or permissive effect enforcement.
 * - [debug] — optional overlay toggles.
 *
 * A data class so `remember`-style caching can key on it safely: two equal configurations
 * always produce equal plans. Diagnostics callbacks are deliberately kept *out* of this
 * class so they never poison cache keys.
 *
 * Planning/rendering split: [pairing], [geometry], [animation], and [diagnostics] participate
 * in `planningKey()` (`vector-morph-core/.../model/PlanningKey.kt`) because planning resolves
 * timeline effects and enforces the diagnostics policy; render-only fields ([paint],
 * [ordering], [debug]) never invalidate a cached plan.
 */
data class MorphConfiguration(
    val pairing: PairingConfig = PairingConfig(),
    val geometry: GeometryConfig = GeometryConfig(),
    val paint: PaintConfig = PaintConfig(),
    val ordering: OrderingConfig = OrderingConfig(),
    /** Optional timeline; null when a plain geometry/paint morph drives everything. */
    val animation: AnimationConfig? = null,
    /** Strict by default: unsupported effects fail at plan time instead of drawing nothing. */
    val diagnostics: DiagnosticsConfig = DiagnosticsConfig.Default,
    /** Debug overlay options; null disables debug rendering. */
    val debug: DebugConfig? = null,
) {
    companion object {
        /** Plain, well-behaved default: geometry morph with auto strategies. */
        val Default = MorphConfiguration()
    }
}

/** Explicit declaration: "source path named [source] morphs into target path named [target]". */
data class PathMapping(
    val source: String,
    val target: String,
)

/** @deprecated Use [com.imorpher.vectormorph.core.model.config.DebugConfig]. */
@Deprecated(
    "Renamed to DebugConfig inside the composed MorphConfiguration; removal in 0.5",
    ReplaceWith("DebugConfig"),
)
typealias MorphDebugOptions = DebugConfig
