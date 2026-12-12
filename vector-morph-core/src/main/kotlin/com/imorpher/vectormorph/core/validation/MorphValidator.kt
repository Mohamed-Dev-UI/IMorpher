package com.imorpher.vectormorph.core.validation

import com.imorpher.vectormorph.core.animation.DrawConfig
import com.imorpher.vectormorph.core.animation.FillRevealConfig
import com.imorpher.vectormorph.core.animation.PropKey
import com.imorpher.vectormorph.core.animation.VectorAnimation
import com.imorpher.vectormorph.core.model.DrawDirection
import com.imorpher.vectormorph.core.model.DrawMode
import com.imorpher.vectormorph.core.model.FallbackStrategy
import com.imorpher.vectormorph.core.model.MissingPathBehavior
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.PathMatchingStrategy
import com.imorpher.vectormorph.core.model.PathStart
import com.imorpher.vectormorph.core.model.PreparedVector
import com.imorpher.vectormorph.core.model.StartPointStrategy
import com.imorpher.vectormorph.core.model.config.PaintOrder
import com.imorpher.vectormorph.core.model.config.customNames
import com.imorpher.vectormorph.core.plan.IssueSeverity
import com.imorpher.vectormorph.core.plan.MorphIssue
import com.imorpher.vectormorph.core.plan.MorphPlan
import com.imorpher.vectormorph.core.plan.PairKind
import com.imorpher.vectormorph.core.plan.PathPairPlan

/**
 * Static analysis of a morph *before* it runs: identifies incompatible paths, unmatched
 * paths, winding problems, start-point drift, unsupported features, gradient/transform
 * mismatches, and likely visual artifacts. Exposed through [validate] for IDE/tooling use
 * and through [MorphPlan.report] at runtime.
 */
object MorphValidator {

    /** Validates a raw pair of ImageVectors (compiles them first). */
    fun validate(
        from: androidx.compose.ui.graphics.vector.ImageVector,
        to: androidx.compose.ui.graphics.vector.ImageVector,
        config: MorphConfiguration = MorphConfiguration.Default,
    ): List<MorphIssue> {
        val compiledFrom = com.imorpher.vectormorph.core.compiler.VectorCompiler.compile(from)
        val compiledTo = com.imorpher.vectormorph.core.compiler.VectorCompiler.compile(to)
        val plan = com.imorpher.vectormorph.core.plan.MorphPlanner.plan(compiledFrom, compiledTo, config)
        return plan.report.issues
    }

    /**
     * Static audit of configuration/timeline parameter conflicts: knobs that render
     * correctly but silently do nothing (dead wires), contradict each other, or carry
     * narrow semantics easy to miss. Pure — no vectors are compiled, nothing throws — so
     * callers may run it on any derived configuration at any time. The audit complements
     * [validatePlan] (geometry diagnosis): plan-level findings still consult the shape
     * data, these consult the knobs alone.
     *
     * [animation] defaults to the embedded timeline so a single call audits map-level
     * conflicts AND any embedded reveal payload; pass `null` explicitly to audit only the
     * config maps.
     *
     * WARNING categories: `custom-start-alignments-unused`, `custom-start-alignment-invalid`,
     * `stagger-delay-invalid`, `custom-callback-missing`, `missing-path-under-crossfade`,
     * `custom-order-name-empty`, `custom-order-name-duplicate`,
     * `simplification-tolerance-invalid`, `custom-mapping-name-empty`,
     * `custom-mapping-source-duplicate`, `custom-mapping-target-duplicate`. INFO categories:
     * `fallback-throw-scope`, `custom-mappings-unused`, `segment-budget-clamped`,
     * `simplification-tolerance-unused`.
     */
    fun validateConfiguration(
        config: MorphConfiguration,
        animation: VectorAnimation? = config.animation?.timeline,
    ): List<MorphIssue> {
        val issues = ArrayList<MorphIssue>()
        val pairing = config.pairing
        val geometry = config.geometry
        val ordering = config.ordering

        // (prop, reveal) pairs the evaluator will consume — payload shapes only, no vectors.
        val reveals = animation?.tracks?.flatMap { track -> track.segments.map { track.prop to it.reveal } }.orEmpty()

        // Morph alignment data has exactly one consumer: StartPointStrategy.CUSTOM.
        if (pairing.customStartAlignments.isNotEmpty() && pairing.startPoint != StartPointStrategy.CUSTOM) {
            issues.add(
                MorphIssue(
                    IssueSeverity.WARNING, "custom-start-alignments-unused", emptyList(),
                    "pairing.customStartAlignments has no active consumer: it only moves geometry under StartPointStrategy.CUSTOM",
                ),
            )
        }
        if (pairing.startPoint == StartPointStrategy.CUSTOM) {
            pairing.customStartAlignments.forEach { (name, value) ->
                if (!value.isFinite() || value !in 0f..1f) {
                    issues.add(
                        MorphIssue(
                            IssueSeverity.WARNING, "custom-start-alignment-invalid", listOf(name),
                            "pairing.customStartAlignments['$name'] must be finite and in 0..1; finite out-of-range values are clamped, but NaN is not a valid offset",
                        ),
                    )
                }
            }
        }

        val invalidAnimationStagger = animation?.staggerDelay?.let { !it.isFinite() || it < 0f } == true
        if (invalidAnimationStagger) {
            issues.add(
                MorphIssue(
                    IssueSeverity.WARNING, "stagger-delay-invalid", emptyList(),
                    "VectorAnimation.staggerDelay=${animation?.staggerDelay} must be finite and non-negative; invalid values can disable or corrupt the stagger schedule",
                ),
            )
        }

        val needsCustomStrokeGeometry = reveals.any { (prop, reveal) ->
            prop === PropKey.DRAW_PROGRESS && reveal is DrawConfig &&
                (reveal.mode == DrawMode.CUSTOM || reveal.direction == DrawDirection.CUSTOM)
        }
        val needsCustomFillGeometry = reveals.any { (prop, reveal) ->
            prop === PropKey.FILL_PROGRESS && reveal is FillRevealConfig &&
                reveal.fillDirection == DrawDirection.CUSTOM
        }
        val needsCustomMissingPath = pairing.missingPath == MissingPathBehavior.CUSTOM &&
            pairing.fallback != FallbackStrategy.CROSSFADE &&
            pairing.fallback != FallbackStrategy.SCALE_CROSSFADE
        if (animation?.customizer == null &&
            (needsCustomStrokeGeometry || needsCustomFillGeometry || needsCustomMissingPath)
        ) {
            val requirements = buildList {
                if (needsCustomStrokeGeometry) add("custom stroke reveal geometry")
                if (needsCustomFillGeometry) add("custom fill reveal geometry")
                if (needsCustomMissingPath) add("custom missing-path geometry when an orphan path is rendered")
            }
            issues.add(
                MorphIssue(
                    IssueSeverity.WARNING, "custom-callback-missing", emptyList(),
                    "${requirements.joinToString(" and ")} requires a CustomVectorAnimation callback",
                ),
            )
        }

        if (pairing.missingPath != MissingPathBehavior.FADE &&
            (pairing.fallback == FallbackStrategy.CROSSFADE || pairing.fallback == FallbackStrategy.SCALE_CROSSFADE)
        ) {
            issues.add(
                MorphIssue(
                    IssueSeverity.WARNING, "missing-path-under-crossfade", emptyList(),
                    "FallbackStrategy ${pairing.fallback} crossfades every pair; " +
                        "pairing.missingPath ${pairing.missingPath} is ignored",
                ),
            )
        }

        if (pairing.fallback == FallbackStrategy.THROW) {
            issues.add(
                MorphIssue(
                    IssueSeverity.INFO, "fallback-throw-scope", emptyList(),
                    "FallbackStrategy.THROW throws only when one side has no paths at all; every other " +
                        "artifact degrades silently — check the plan report",
                ),
            )
        }

        val customOrderNames = ordering.paintOrder.customNames()
        if (customOrderNames.isNotEmpty()) {
            customOrderNames.forEachIndexed { index, name ->
                if (name.isBlank()) {
                    issues.add(
                        MorphIssue(
                            IssueSeverity.WARNING, "custom-order-name-empty", emptyList(),
                            "PaintOrder.Custom.names[$index] is blank and cannot identify a path",
                        ),
                    )
                }
            }
            customOrderNames.asSequence().filter { it.isNotBlank() }
                .groupingBy { it }.eachCount().filterValues { it > 1 }.keys.forEach { name ->
                    issues.add(
                        MorphIssue(
                            IssueSeverity.WARNING, "custom-order-name-duplicate", listOf(name),
                            "PaintOrder.Custom repeats '$name'; the rank map uses its last occurrence",
                        ),
                    )
                }
        }

        val customMappingsAreConsumed = pairing.pathMatching == PathMatchingStrategy.AUTO ||
            pairing.pathMatching == PathMatchingStrategy.CUSTOM
        if (pairing.customMappings.isNotEmpty() && !customMappingsAreConsumed) {
            issues.add(
                MorphIssue(
                    IssueSeverity.INFO, "custom-mappings-unused", emptyList(),
                    "pairing.customMappings are ignored: pathMatching is ${pairing.pathMatching}; only AUTO " +
                        "(as overrides) and CUSTOM consult them",
                ),
            )
        }
        if (customMappingsAreConsumed) {
            pairing.customMappings.forEachIndexed { index, mapping ->
                if (mapping.source.isBlank() || mapping.target.isBlank()) {
                    val emptySides = buildList {
                        if (mapping.source.isBlank()) add("source")
                        if (mapping.target.isBlank()) add("target")
                    }.joinToString(" and ")
                    issues.add(
                        MorphIssue(
                            IssueSeverity.WARNING, "custom-mapping-name-empty",
                            listOf(mapping.source, mapping.target).filter { it.isNotBlank() },
                            "pairing.customMappings[$index] has a blank $emptySides name; this mapping cannot resolve reliably",
                        ),
                    )
                }
            }
            pairing.customMappings.asSequence().map { it.source }.filter { it.isNotBlank() }
                .groupingBy { it }.eachCount().filterValues { it > 1 }.keys.forEach { source ->
                    issues.add(
                        MorphIssue(
                            IssueSeverity.WARNING, "custom-mapping-source-duplicate", listOf(source),
                            "pairing.customMappings repeats source '$source'; the first mapping for this source wins and later entries are shadowed",
                        ),
                    )
                }
            pairing.customMappings.asSequence().map { it.target }.filter { it.isNotBlank() }
                .groupingBy { it }.eachCount().filterValues { it > 1 }.keys.forEach { target ->
                    issues.add(
                        MorphIssue(
                            IssueSeverity.WARNING, "custom-mapping-target-duplicate", listOf(target),
                            "multiple pairing.customMappings claim target '$target'; the first source to claim it wins and later sources remain unmatched",
                        ),
                    )
                }
        }

        if (geometry.segmentBudget != null && geometry.segmentBudget < 2) {
            issues.add(
                MorphIssue(
                    IssueSeverity.INFO, "segment-budget-clamped", emptyList(),
                    "geometry.segmentBudget ${geometry.segmentBudget} is below the planner minimum of 2 and is raised to 2",
                ),
            )
        }

        if (!geometry.simplificationTolerance.isFinite() || geometry.simplificationTolerance < 0f) {
            issues.add(
                MorphIssue(
                    IssueSeverity.WARNING, "simplification-tolerance-invalid", emptyList(),
                    "geometry.simplificationTolerance must be finite and non-negative; planning treats invalid values as 0",
                ),
            )
        } else if (geometry.segmentBudget == null &&
            geometry.simplificationTolerance != com.imorpher.vectormorph.core.model.config.GeometryConfig().simplificationTolerance
        ) {
            issues.add(
                MorphIssue(
                    IssueSeverity.INFO, "simplification-tolerance-unused", emptyList(),
                    "geometry.simplificationTolerance has no effect without geometry.segmentBudget",
                ),
            )
        }

        return issues
    }

    /**
     * Reports active custom selectors that do not resolve against the supplied vectors or
     * resolved pair representatives. This is additive diagnostics only; it never changes pairs.
     */
    internal fun validateSelectorReferences(
        config: MorphConfiguration,
        from: PreparedVector,
        to: PreparedVector,
        pairs: List<PathPairPlan>,
        animation: VectorAnimation? = config.animation?.timeline,
    ): List<MorphIssue> {
        val issues = ArrayList<MorphIssue>()
        val pairing = config.pairing
        if (pairing.pathMatching == PathMatchingStrategy.AUTO ||
            pairing.pathMatching == PathMatchingStrategy.CUSTOM
        ) {
            val fromNames = from.paths.mapTo(HashSet()) { it.name }
            val toNames = to.paths.mapTo(HashSet()) { it.name }
            pairing.customMappings.asSequence()
                .map { it.source }
                .filter { it.isNotBlank() && it !in fromNames }
                .distinct()
                .forEach { name ->
                    issues.add(
                        MorphIssue(
                            IssueSeverity.WARNING, "custom-mapping-source-not-found", listOf(name),
                            "pairing.customMappings references missing source path '$name'; existing matching/fallback behavior is retained",
                        ),
                    )
                }
            pairing.customMappings.asSequence()
                .map { it.target }
                .filter { it.isNotBlank() && it !in toNames }
                .distinct()
                .forEach { name ->
                    issues.add(
                        MorphIssue(
                            IssueSeverity.WARNING, "custom-mapping-target-not-found", listOf(name),
                            "pairing.customMappings references missing target path '$name'; existing matching/fallback behavior is retained",
                        ),
                    )
                }
        }

        val order = config.ordering.paintOrder
        if (order is PaintOrder.Custom && order.names.isNotEmpty()) {
            val representedNames = pairs.mapNotNull { (it.toPath ?: it.fromPath)?.name }.toHashSet()
            order.names.asSequence()
                .filter { it.isNotBlank() && it !in representedNames }
                .distinct()
                .forEach { name ->
                    issues.add(
                        MorphIssue(
                            IssueSeverity.WARNING, "custom-order-name-not-found", listOf(name),
                            "PaintOrder.Custom references '$name', which is not a resolved pair representative; the name is ignored by custom ordering",
                        ),
                    )
                }
        }
        return issues
    }

    /**
     * Validates an already-planned pair set (used by
     * [com.imorpher.vectormorph.core.plan.MorphPlanner] to fill
     * [com.imorpher.vectormorph.core.plan.MorphReport.issues]). Emits per-pair findings —
     * contour-count mismatches, winding/start-point notes, gradient and clip mismatches,
     * quality warnings — plus vector-level viewport notes. Never throws.
     */
    internal fun validatePlan(
        pairs: List<PathPairPlan>,
        from: PreparedVector,
        to: PreparedVector,
    ): List<MorphIssue> {
        val issues = ArrayList<MorphIssue>()

        if (pairs.isEmpty()) {
            issues.add(MorphIssue(IssueSeverity.WARNING, "empty", emptyList(), "no path pairs produced"))
            return issues
        }

        for (pair in pairs) {
            val names = listOfNotNull(pair.fromPath?.name, pair.toPath?.name)
            val label = names.joinToString("→")

            when (pair.kind) {
                PairKind.MORPH -> {
                    val f = pair.fromPath!!
                    val t = pair.toPath!!

                    if (f.contours.size != t.contours.size) {
                        issues.add(
                            MorphIssue(
                                IssueSeverity.WARNING, "contour-count", names,
                                "$label: contour count ${f.contours.size} → ${t.contours.size}; extra contours fade",
                            )
                        )
                    }

                    for (cp in pair.contourPairs) {
                        if (cp.normalizedDirection) {
                            issues.add(
                                MorphIssue(
                                    IssueSeverity.INFO, "winding", names,
                                    "$label: target winding reversed to match source (auto-normalized)",
                                )
                            )
                        }
                        if (cp.startAlignmentOffset > 0.01f) {
                            issues.add(
                                MorphIssue(
                                    IssueSeverity.INFO, "start-point", names,
                                    "$label: start point rotated by ${(cp.startAlignmentOffset * 100).toInt()}% to prevent rotational drift",
                                )
                            )
                        }
                    }

                    val fillMismatch = brushMismatch(f.fill, t.fill)
                    if (fillMismatch != null) {
                        issues.add(
                            MorphIssue(
                                IssueSeverity.WARNING, "gradient", names,
                                "$label: $fillMismatch — will crossfade",
                            )
                        )
                    }
                    val strokeMismatch = brushMismatch(f.stroke, t.stroke)
                    if (strokeMismatch != null) {
                        issues.add(
                            MorphIssue(
                                IssueSeverity.WARNING, "gradient", names,
                                "$label: stroke $strokeMismatch — will crossfade",
                            )
                        )
                    }

                    if (f.strokeWidth != t.strokeWidth && (f.stroke != null || t.stroke != null)) {
                        issues.add(
                            MorphIssue(
                                IssueSeverity.INFO, "stroke-width", names,
                                "$label: stroke width ${f.strokeWidth} → ${t.strokeWidth} (interpolated)",
                            )
                        )
                    }

                    if (f.clipContours.isNotEmpty() || t.clipContours.isNotEmpty()) {
                        val bothClip = f.clipContours.isNotEmpty() && t.clipContours.isNotEmpty()
                        if (!bothClip) {
                            issues.add(
                                MorphIssue(
                                    IssueSeverity.WARNING, "clip", names,
                                    "$label: clip path exists on only one side; clip fades with its side",
                                )
                            )
                        }
                    }

                    if (pair.score < 0.45f) {
                        issues.add(
                            MorphIssue(
                                IssueSeverity.WARNING, "quality", names,
                                "$label: low geometric compatibility (${(pair.score * 100).toInt()}%); " +
                                    "morph may look elastic — consider custom mapping or crossfade",
                            )
                        )
                    }
                }
                PairKind.CROSSFADE -> issues.add(
                    MorphIssue(
                        IssueSeverity.WARNING, "fallback", names,
                        "$label: pair renders as crossfade (incompatible styles)",
                    )
                )
                PairKind.FADE_IN -> issues.add(
                    MorphIssue(
                        if (pair.warnings.isEmpty()) IssueSeverity.INFO else IssueSeverity.WARNING,
                        "missing", names,
                        "target path '${pair.toPath?.name}' has no source counterpart (${pair.warnings.firstOrNull() ?: "fade/draw in"})",
                    )
                )
                PairKind.FADE_OUT -> issues.add(
                    MorphIssue(
                        if (pair.warnings.isEmpty()) IssueSeverity.INFO else IssueSeverity.WARNING,
                        "missing", names,
                        pair.warnings.firstOrNull() ?: "source path '${pair.fromPath?.name}' has no target counterpart",
                    )
                )
            }
        }

        // vector level
        if (from.viewportWidth != to.viewportWidth || from.viewportHeight != to.viewportHeight) {
            issues.add(
                MorphIssue(
                    IssueSeverity.INFO, "viewport",
                    emptyList(),
                    "viewports differ (${from.viewportWidth}x${from.viewportHeight} → " +
                        "${to.viewportWidth}x${to.viewportHeight}); morphing in normalized viewport space",
                )
            )
        }

        return issues
    }

    /** Describes an un-interpolable fill pair, or null when the paints can interpolate. */
    private fun brushMismatch(
        a: com.imorpher.vectormorph.core.gradients.BrushSpec?,
        b: com.imorpher.vectormorph.core.gradients.BrushSpec?,
    ): String? {
        if (a == null && b == null) return null
        if (a == null || b == null) return null // fill↔stroke transitions handled by strategy
        if (a.isUnknown || b.isUnknown) return "unsupported brush kind"
        val kindA = brushKind(a)
        val kindB = brushKind(b)
        if (kindA != kindB) return "$kindA → $kindB gradient kinds differ"
        return null
    }

    /** Short kind label ("solid", "linear", "radial", "sweep", "unknown") for messages. */
    private fun brushKind(spec: com.imorpher.vectormorph.core.gradients.BrushSpec): String = when (spec) {
        is com.imorpher.vectormorph.core.gradients.BrushSpec.Solid -> "solid"
        is com.imorpher.vectormorph.core.gradients.BrushSpec.Linear -> "linear"
        is com.imorpher.vectormorph.core.gradients.BrushSpec.Radial -> "radial"
        is com.imorpher.vectormorph.core.gradients.BrushSpec.Sweep -> "sweep"
        is com.imorpher.vectormorph.core.gradients.BrushSpec.Unknown -> "unknown"
    }
}
