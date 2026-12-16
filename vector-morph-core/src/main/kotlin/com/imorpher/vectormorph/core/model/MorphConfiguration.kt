package com.imorpher.vectormorph.core.model

import com.imorpher.vectormorph.core.animation.VectorAnimation
import com.imorpher.vectormorph.core.model.config.AnimationConfig
import com.imorpher.vectormorph.core.model.config.DebugConfig
import com.imorpher.vectormorph.core.model.config.DiagnosticsConfig
import com.imorpher.vectormorph.core.model.config.GeometryConfig
import com.imorpher.vectormorph.core.model.config.OrderingConfig
import com.imorpher.vectormorph.core.model.config.PaintConfig
import com.imorpher.vectormorph.core.model.config.PaintOrder
import com.imorpher.vectormorph.core.model.config.PairingConfig
import com.imorpher.vectormorph.core.model.config.SpatialAxis
import com.imorpher.vectormorph.core.model.effect.FillAxis
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.reveal.DirectionMath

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

        /**
         * Compiles a 0.3-style flat configuration into the composed 0.4 model.
         *
         * This is a migration aid, deprecated in 0.4 and removed in 0.5. Every field keeps
         * its 0.3 name and default, so a call site can replace `MorphConfiguration(...)`
         * with `MorphConfiguration.v03(...)` mechanically. The returned pair is
         * `(configuration, warnings)`:
         *
         * - The configuration is always usable; it compiles into [PairingConfig],
         *   [GeometryConfig], [PaintConfig], [OrderingConfig], [AnimationConfig], and
         *   [DebugConfig].
         * - Warnings explain every lossy, ambiguous, or ignored mapping. Empty when the
         *   old fields all have a faithful 0.4 equivalent.
         *
         * Notable mappings:
         * - `keepRenderOrder = true` (the 0.3 default) keeps declaration paint order and
         *   ignores `drawOrder`; `keepRenderOrder = false` maps `drawOrder` to
         *   [OrderingConfig.paintOrder].
         * - `defaultFillMode`/`defaultFillDirection` become [OrderingConfig.defaultFill].
         * - `customStartOffsets` entries are folded into
         *   [PairingConfig.customStartAlignments] (the modern map wins on conflicts).
         * - Config-level `staggerDelay`/`staggerOrder`, `customDrawAnchors`,
         *   `directionTraversal`, and an explicit `strokeFill` have no 0.4 equivalent:
         *   they warn and are ignored. Stagger now lives on the timeline, pen anchors on
         *   [com.imorpher.vectormorph.core.model.effect.StrokeReveal.AlongPath], and
         *   stroke↔fill choreography on composed [StrokeReveal] + [FillReveal] effects.
         */
        @Deprecated(
            "0.3 flat configuration; use the composed MorphConfiguration fields. Removal in 0.5",
            level = DeprecationLevel.WARNING,
        )
        @Suppress("DEPRECATION")
        fun v03(
            pathMatching: PathMatchingStrategy = PathMatchingStrategy.AUTO,
            startPoint: StartPointStrategy = StartPointStrategy.AUTO,
            pathDirection: PathDirectionStrategy = PathDirectionStrategy.AUTO,
            drawOrder: DrawOrderStrategy = DrawOrderStrategy.BY_INDEX,
            customDrawOrder: List<String> = emptyList(),
            missingPath: MissingPathBehavior = MissingPathBehavior.FADE,
            fallback: FallbackStrategy = FallbackStrategy.AUTO,
            timing: TimingMode = TimingMode.BY_PATH_LENGTH,
            colorSpace: ColorInterpolationSpace = ColorInterpolationSpace.SRGB,
            strokeFill: StrokeFillStrategy = StrokeFillStrategy.AUTO,
            animation: VectorAnimation? = null,
            staggerDelay: Float = 0f,
            staggerOrder: DrawOrderStrategy = DrawOrderStrategy.TOP_LEFT_TO_BOTTOM_RIGHT,
            customMappings: List<PathMapping> = emptyList(),
            customStartOffsets: Map<String, Float> = emptyMap(),
            customDrawAnchors: Map<String, Float> = emptyMap(),
            defaultFillMode: FillMode = FillMode.DIRECTIONAL,
            defaultFillDirection: DrawDirection = DrawDirection.TOP_RIGHT_TO_BOTTOM_LEFT,
            debug: DebugConfig? = null,
            keepRenderOrder: Boolean = true,
            directionTraversal: DirectionTraversal = DirectionTraversal.HONOR_DIRECTION,
            segmentBudget: Int? = null,
            simplificationTolerance: Float = 0.25f,
            viewportNormalization: ViewportNormalization = ViewportNormalization.STRETCH,
            customStartAlignments: Map<String, Float> = emptyMap(),
        ): Pair<MorphConfiguration, List<String>> {
            val warnings = ArrayList<String>()

            val paintOrder = when {
                keepRenderOrder -> {
                    if (drawOrder != DrawOrderStrategy.BY_INDEX) {
                        warnings +=
                            "drawOrder=$drawOrder is ignored because keepRenderOrder=true; " +
                                "paint order is declaration order. Set OrderingConfig.paintOrder " +
                                "explicitly to reorder paint."
                    }
                    if (customDrawOrder.isNotEmpty()) {
                        warnings +=
                            "customDrawOrder is ignored because keepRenderOrder=true; " +
                                "stagger ranks now live on the timeline."
                    }
                    PaintOrder.DeclarationOrder
                }
                drawOrder == DrawOrderStrategy.CUSTOM -> {
                    if (customDrawOrder.isEmpty()) {
                        warnings +=
                            "drawOrder=CUSTOM has an empty customDrawOrder; falling back to " +
                                "declaration order."
                        PaintOrder.DeclarationOrder
                    } else {
                        PaintOrder.Custom(customDrawOrder)
                    }
                }
                else -> {
                    if (customDrawOrder.isNotEmpty()) {
                        warnings +=
                            "customDrawOrder only applies to drawOrder=CUSTOM; it is ignored " +
                                "for drawOrder=$drawOrder."
                    }
                    paintOrderOf(drawOrder, warnings)
                }
            }

            if (staggerDelay > 0f) {
                warnings +=
                    "config-level staggerDelay=$staggerDelay is removed; declare stagger " +
                        "on the VectorAnimation timeline instead."
            }
            if (staggerOrder != DrawOrderStrategy.TOP_LEFT_TO_BOTTOM_RIGHT) {
                warnings +=
                    "config-level staggerOrder=$staggerOrder is removed; declare stagger " +
                        "ranks on the VectorAnimation timeline instead."
            }
            if (customDrawAnchors.isNotEmpty()) {
                warnings +=
                    "customDrawAnchors is ignored; pen anchors now live on " +
                        "StrokeReveal.AlongPath(anchor = StrokeAnchor.Custom(fraction))."
            }
            if (directionTraversal != DirectionTraversal.HONOR_DIRECTION) {
                warnings +=
                    "directionTraversal=$directionTraversal is removed; StrokeTravel and " +
                        "StrokeAnchor now own reveal travel."
            }
            if (strokeFill != StrokeFillStrategy.AUTO) {
                warnings +=
                    "strokeFill=$strokeFill is ignored; compose StrokeReveal and FillReveal " +
                        "effects on one scope to choreograph stroke→fill."
            }

            val alignments = LinkedHashMap<String, Float>()
            if (customStartOffsets.isNotEmpty()) {
                warnings +=
                    "customStartOffsets is deprecated; its entries were folded into " +
                        "PairingConfig.customStartAlignments."
                alignments.putAll(customStartOffsets)
            }
            for ((name, fraction) in customStartAlignments) {
                val legacy = alignments[name]
                if (legacy != null && legacy != fraction) {
                    warnings +=
                        "customStartOffsets entry for '$name' was ignored; " +
                            "customStartAlignments supplies $fraction."
                }
                alignments[name] = fraction
            }

            val defaultFill = when (defaultFillMode) {
                FillMode.FADE -> FillReveal.Fade
                FillMode.RADIAL -> FillReveal.Radial
                FillMode.LINEAR, FillMode.DIRECTIONAL ->
                    FillReveal.Linear(axis = fillAxisOf(defaultFillDirection, warnings))
                FillMode.SWEEP -> FillReveal.Sweep(
                    startAngle = DirectionMath.sweepStartAngle(defaultFillDirection),
                    clockwise = defaultFillDirection != DrawDirection.COUNTER_CLOCKWISE,
                )
                FillMode.PATH_TRAVERSAL -> FillReveal.PathTraversal
            }

            val config = MorphConfiguration(
                pairing = PairingConfig(
                    pathMatching = pathMatching,
                    startPoint = startPoint,
                    pathDirection = pathDirection,
                    missingPath = missingPath,
                    fallback = fallback,
                    customMappings = customMappings,
                    customStartAlignments = alignments,
                ),
                geometry = GeometryConfig(
                    segmentBudget = segmentBudget,
                    simplificationTolerance = simplificationTolerance,
                    viewportNormalization = viewportNormalization,
                ),
                paint = PaintConfig(colorSpace = colorSpace),
                ordering = OrderingConfig(
                    paintOrder = paintOrder,
                    timing = timing,
                    defaultFill = defaultFill,
                ),
                animation = animation?.let { AnimationConfig(timeline = it) },
                debug = debug,
            )
            return config to warnings
        }

        @Suppress("DEPRECATION")
        private fun paintOrderOf(
            drawOrder: DrawOrderStrategy,
            warnings: MutableList<String>,
        ): PaintOrder = when (drawOrder) {
            DrawOrderStrategy.BY_INDEX -> PaintOrder.DeclarationOrder
            DrawOrderStrategy.BY_NAME -> PaintOrder.ByName
            DrawOrderStrategy.BY_POSITION -> {
                warnings +=
                    "drawOrder=BY_POSITION is deprecated; using the canonical " +
                        "TOP_LEFT_TO_BOTTOM_RIGHT spatial order."
                PaintOrder.Spatial(SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT)
            }
            DrawOrderStrategy.TOP_LEFT_TO_BOTTOM_RIGHT ->
                PaintOrder.Spatial(SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT)
            DrawOrderStrategy.TOP_RIGHT_TO_BOTTOM_LEFT ->
                PaintOrder.Spatial(SpatialAxis.TOP_RIGHT_TO_BOTTOM_LEFT)
            DrawOrderStrategy.BOTTOM_LEFT_TO_TOP_RIGHT ->
                PaintOrder.Spatial(SpatialAxis.BOTTOM_LEFT_TO_TOP_RIGHT)
            DrawOrderStrategy.BOTTOM_RIGHT_TO_TOP_LEFT ->
                PaintOrder.Spatial(SpatialAxis.BOTTOM_RIGHT_TO_TOP_LEFT)
            DrawOrderStrategy.LEFT_TO_RIGHT -> PaintOrder.Spatial(SpatialAxis.LEFT_TO_RIGHT)
            DrawOrderStrategy.RIGHT_TO_LEFT -> PaintOrder.Spatial(SpatialAxis.RIGHT_TO_LEFT)
            DrawOrderStrategy.TOP_TO_BOTTOM -> PaintOrder.Spatial(SpatialAxis.TOP_TO_BOTTOM)
            DrawOrderStrategy.BOTTOM_TO_TOP -> PaintOrder.Spatial(SpatialAxis.BOTTOM_TO_TOP)
            DrawOrderStrategy.CLOCKWISE -> PaintOrder.Spatial(SpatialAxis.CLOCKWISE)
            DrawOrderStrategy.COUNTER_CLOCKWISE ->
                PaintOrder.Spatial(SpatialAxis.COUNTER_CLOCKWISE)
            DrawOrderStrategy.AUTO -> {
                warnings +=
                    "drawOrder=AUTO only ordered stagger ranks; using the historical " +
                        "top-left-to-bottom-right paint order. Declare stagger on the timeline."
                PaintOrder.Spatial(SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT)
            }
            // CUSTOM is handled by the caller; an empty list falls back to declaration order.
            DrawOrderStrategy.CUSTOM -> PaintOrder.DeclarationOrder
        }

        private fun fillAxisOf(
            direction: DrawDirection,
            warnings: MutableList<String>,
        ): FillAxis = when (direction) {
            DrawDirection.TOP_LEFT_TO_BOTTOM_RIGHT -> FillAxis.TOP_LEFT_TO_BOTTOM_RIGHT
            DrawDirection.TOP_RIGHT_TO_BOTTOM_LEFT -> FillAxis.TOP_RIGHT_TO_BOTTOM_LEFT
            DrawDirection.BOTTOM_LEFT_TO_TOP_RIGHT -> FillAxis.BOTTOM_LEFT_TO_TOP_RIGHT
            DrawDirection.BOTTOM_RIGHT_TO_TOP_LEFT -> FillAxis.BOTTOM_RIGHT_TO_TOP_LEFT
            DrawDirection.LEFT_TO_RIGHT -> FillAxis.LEFT_TO_RIGHT
            DrawDirection.RIGHT_TO_LEFT -> FillAxis.RIGHT_TO_LEFT
            DrawDirection.TOP_TO_BOTTOM -> FillAxis.TOP_TO_BOTTOM
            DrawDirection.BOTTOM_TO_TOP -> FillAxis.BOTTOM_TO_TOP
            else -> {
                warnings +=
                    "defaultFillDirection=$direction has no FillAxis equivalent; using " +
                        "TOP_LEFT_TO_BOTTOM_RIGHT (the 0.3 axis fallback)."
                FillAxis.TOP_LEFT_TO_BOTTOM_RIGHT
            }
        }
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
