package com.imorpher.vectormorph.core.validation

import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp
import com.imorpher.vectormorph.core.animation.VectorAnimation
import com.imorpher.vectormorph.core.model.DrawDirection
import com.imorpher.vectormorph.core.model.DrawMode
import com.imorpher.vectormorph.core.model.DrawOrderStrategy
import com.imorpher.vectormorph.core.model.FallbackStrategy
import com.imorpher.vectormorph.core.model.FillMode
import com.imorpher.vectormorph.core.model.MissingPathBehavior
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.PathMapping
import com.imorpher.vectormorph.core.model.PathMatchingStrategy
import com.imorpher.vectormorph.core.model.PathStart
import com.imorpher.vectormorph.core.model.StartPointStrategy
import com.imorpher.vectormorph.core.model.config.AnimationConfig
import com.imorpher.vectormorph.core.model.config.GeometryConfig
import com.imorpher.vectormorph.core.model.config.OrderingConfig
import com.imorpher.vectormorph.core.model.config.PaintOrder
import com.imorpher.vectormorph.core.model.config.PairingConfig
import com.imorpher.vectormorph.core.plan.IssueSeverity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Static analysis of morph plans: issue categories and severities. */
class MorphValidatorTest {

    private fun vector(vararg paths: Pair<String, List<PathNode>>, fill: Brush = SolidColor(Color.Black)): ImageVector {
        val builder = ImageVector.Builder("v", 24.dp, 24.dp, 24f, 24f)
        paths.forEach { (name, data) -> builder.addPath(pathData = data, fill = fill, name = name) }
        return builder.build()
    }

    private fun triangle(offset: Float = 0f) = listOf(
        PathNode.MoveTo(3f + offset, 3f), PathNode.LineTo(21f - offset, 3f),
        PathNode.LineTo(12f, 21f - offset), PathNode.Close,
    )

    private fun multiContour() = listOf(
        PathNode.MoveTo(2f, 2f), PathNode.LineTo(10f, 2f), PathNode.LineTo(10f, 10f),
        PathNode.LineTo(2f, 10f), PathNode.Close,
        PathNode.MoveTo(12f, 12f), PathNode.LineTo(20f, 12f), PathNode.LineTo(20f, 20f),
        PathNode.LineTo(12f, 20f), PathNode.Close,
    )

    @Test
    fun contourCountDifferencesProduceAWarning() {
        val issues = MorphValidator.validate(vector("a" to triangle()), vector("b" to multiContour()))
        assertTrue(issues.any { it.category == "contour-count" && it.severity == com.imorpher.vectormorph.core.plan.IssueSeverity.WARNING })
    }

    @Test
    fun gradientKindMismatchProducesAGradientWarning() {
        val gradientVector = vector(
            "a" to triangle(),
            fill = Brush.linearGradient(
                listOf(Color.Red, Color.Blue),
                start = androidx.compose.ui.geometry.Offset(0f, 0f),
                end = androidx.compose.ui.geometry.Offset(24f, 0f),
            ),
        )
        val issues = MorphValidator.validate(gradientVector, vector("b" to triangle()))
        assertTrue(issues.any { it.category == "gradient" && it.message.contains("crossfade") })
    }

    @Test
    fun cleanMorphsProduceNoWarnings() {
        val issues = MorphValidator.validate(vector("a" to triangle()), vector("b" to triangle(1f)))
        assertTrue("only INFO issues allowed: $issues", issues.none { it.severity != com.imorpher.vectormorph.core.plan.IssueSeverity.INFO })
    }

    @Test
    fun viewportDifferencesAreInformational() {
        val toBuilder = ImageVector.Builder("to", 24.dp, 24.dp, 48f, 48f)
        toBuilder.addPath(
            pathData = listOf(
                PathNode.MoveTo(6f, 6f), PathNode.LineTo(42f, 6f), PathNode.LineTo(24f, 42f), PathNode.Close,
            ),
            fill = SolidColor(Color.Black), name = "b",
        )
        val issues = MorphValidator.validate(vector("a" to triangle()), toBuilder.build())
        assertTrue(issues.any { it.category == "viewport" && it.severity == com.imorpher.vectormorph.core.plan.IssueSeverity.INFO })
    }

    @Test
    fun validatePlanFlagsEmptyPairLists() {
        val issues = MorphValidator.validatePlan(
            emptyList(),
            com.imorpher.vectormorph.core.compiler.VectorCompiler.compile(vector()),
            com.imorpher.vectormorph.core.compiler.VectorCompiler.compile(vector()),
        )
        assertEquals(1, issues.size)
        assertEquals("empty", issues.single().category)
        assertEquals(com.imorpher.vectormorph.core.plan.IssueSeverity.WARNING, issues.single().severity)
    }

    @Test
    fun unmatchedPathsAreReportedThroughThePlannerNotTheValidator() {
        // The validator surfaces pair-level issues; unmatched path bookkeeping lives in
        // the plan report (covered by MorphPlannerFallbackTest).
        val issues = MorphValidator.validate(
            vector("only-from" to triangle()),
            vector("only-to" to triangle(1f)),
        )
        assertTrue(issues.none { it.category == "missing" && it.severity == com.imorpher.vectormorph.core.plan.IssueSeverity.ERROR })
    }

    @Test
    fun crossfadePairsAreFlaggedAsFallbacks() {
        // An explicit crossfade fallback renders every pair as a crossfade.
        val issues = MorphValidator.validate(
            vector("a" to triangle()),
            vector("b" to triangle(1f)),
            MorphConfiguration(pairing = PairingConfig(fallback = FallbackStrategy.CROSSFADE)),
        )
        assertTrue(issues.any { it.category == "fallback" })
    }

    // ------------------------------------------------------------------ validateConfiguration

    /** Truthy when [issues] carries ≥1 issue of exactly [severity] and [category]. */
    private fun flagged(
        issues: List<com.imorpher.vectormorph.core.plan.MorphIssue>,
        severity: IssueSeverity,
        category: String,
    ): Boolean = issues.any { it.severity == severity && it.category == category }

    /** One whole-vector stroke reveal anchored at [start]. */
    private fun strokeStart(start: PathStart): VectorAnimation = VectorAnimation {
        defaultEasing(LinearEasing)
        allPaths {
            drawProgress(from = 0f, to = 1f, start = start)
        }
    }

    /** One whole-vector fill reveal with [mode]/[direction]. */
    private fun fillLine(mode: FillMode, direction: DrawDirection? = null): VectorAnimation = VectorAnimation {
        defaultEasing(LinearEasing)
        allPaths {
            fill(mode = mode, direction = direction)
        }
    }

    @Test
    fun coherentDefaultConfigIsSilent() {
        val issues = MorphValidator.validateConfiguration(MorphConfiguration.Default)
        assertTrue("default configuration is expected to audit clean: $issues", issues.isEmpty())
    }

    @Test
    fun customStartAlignmentsAreGeometryOnlyAndWarnWhenIdle() {
        val inactive = MorphValidator.validateConfiguration(
            MorphConfiguration(pairing = PairingConfig(customStartAlignments = mapOf("a" to 0.5f))),
        )
        assertTrue("alignments need StartPointStrategy.CUSTOM: $inactive",
            flagged(inactive, IssueSeverity.WARNING, "custom-start-alignments-unused"))
        assertEquals(1, inactive.count { it.category == "custom-start-alignments-unused" })

        // A pen anchor/start reveal is NOT enough: alignments move geometry only, so the
        // map stays idle unless there is a CUSTOM alignment correspondence.
        val drawOnly = MorphValidator.validateConfiguration(
            MorphConfiguration(
                pairing = PairingConfig(customStartAlignments = mapOf("a" to 0.5f)),
                animation = AnimationConfig(strokeStart(PathStart.CUSTOM)),
            ),
        )
        assertTrue(drawOnly.any { it.category == "custom-start-alignments-unused" })

        val active = MorphValidator.validateConfiguration(
            MorphConfiguration(
                pairing = PairingConfig(
                    startPoint = StartPointStrategy.CUSTOM,
                    customStartAlignments = mapOf("a" to 0.5f),
                ),
            ),
        )
        assertTrue("CUSTOM alignment consumes the map: $active",
            active.none { it.category == "custom-start-alignments-unused" })
    }

    @Test
    fun invalidAlignmentValuesAreReportedOnlyWhenCustomStartIsActive() {
        val values = mapOf(
            "nan" to Float.NaN,
            "below" to -0.1f,
            "above" to 1.1f,
        )
        val active = MorphValidator.validateConfiguration(
            MorphConfiguration(
                pairing = PairingConfig(
                    startPoint = StartPointStrategy.CUSTOM,
                    customStartAlignments = values,
                ),
            ),
        )
        assertEquals(3, active.count { it.category == "custom-start-alignment-invalid" })

        val inactive = MorphValidator.validateConfiguration(
            MorphConfiguration(pairing = PairingConfig(customStartAlignments = values)),
        )
        assertTrue(inactive.none { it.category == "custom-start-alignment-invalid" })
    }

    @Test
    fun invalidStaggerDelaysAreReportedForConfigurationAndAnimation() {
        val badValues = listOf(-0.1f, Float.NaN, Float.POSITIVE_INFINITY)
        for (delay in badValues) {
            val animationIssue = MorphValidator.validateConfiguration(
                MorphConfiguration.Default,
                animation = VectorAnimation {
                    allPaths { alpha(from = 0f, to = 1f) }
                    stagger(delay, DrawOrderStrategy.TOP_LEFT_TO_BOTTOM_RIGHT)
                },
            )
            assertTrue("invalid animation stagger $delay: $animationIssue",
                flagged(animationIssue, IssueSeverity.WARNING, "stagger-delay-invalid"))
        }
    }

    @Test
    fun customRevealAndMissingPathModesRequireAnAnimationCallback() {
        val missingStrokeCallback = MorphValidator.validateConfiguration(
            MorphConfiguration(animation = AnimationConfig(VectorAnimation {
                allPaths { drawProgress(mode = DrawMode.CUSTOM) }
            })),
        )
        assertTrue("CUSTOM stroke reveal needs a callback: $missingStrokeCallback",
            flagged(missingStrokeCallback, IssueSeverity.WARNING, "custom-callback-missing"))

        val missingFillCallback = MorphValidator.validateConfiguration(
            MorphConfiguration(animation = AnimationConfig(fillLine(FillMode.DIRECTIONAL, DrawDirection.CUSTOM))),
        )
        assertTrue("CUSTOM fill direction needs a callback: $missingFillCallback",
            flagged(missingFillCallback, IssueSeverity.WARNING, "custom-callback-missing"))

        val missingPathCallback = MorphValidator.validateConfiguration(
            MorphConfiguration(pairing = PairingConfig(missingPath = MissingPathBehavior.CUSTOM)),
        )
        assertTrue("CUSTOM missing-path behavior needs a callback when an orphan is rendered: $missingPathCallback",
            flagged(missingPathCallback, IssueSeverity.WARNING, "custom-callback-missing"))

        val configuredCallback = MorphValidator.validateConfiguration(
            MorphConfiguration(animation = AnimationConfig(VectorAnimation {
                customAnimation { null }
                allPaths { drawProgress(mode = DrawMode.CUSTOM) }
            })),
        )
        assertTrue("a callback is present, even though its output is runtime-dependent: $configuredCallback",
            configuredCallback.none { it.category == "custom-callback-missing" })
    }

    @Test
    fun geometryBudgetAndToleranceConflictsAreReported() {
        val clampedBudget = MorphValidator.validateConfiguration(
            MorphConfiguration(geometry = GeometryConfig(segmentBudget = 1)),
        )
        assertTrue(
            "budgets below the planner minimum are raised to two: $clampedBudget",
            flagged(clampedBudget, IssueSeverity.INFO, "segment-budget-clamped"),
        )

        val invalidTolerances = listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -0.1f)
        for (tolerance in invalidTolerances) {
            val issues = MorphValidator.validateConfiguration(
                MorphConfiguration(geometry = GeometryConfig(segmentBudget = 8, simplificationTolerance = tolerance)),
            )
            assertTrue(
                "invalid tolerance $tolerance must report the safe planning fallback: $issues",
                flagged(issues, IssueSeverity.WARNING, "simplification-tolerance-invalid"),
            )
        }

        val unusedTolerance = MorphValidator.validateConfiguration(
            MorphConfiguration(geometry = GeometryConfig(simplificationTolerance = 0.5f)),
        )
        assertTrue(
            "a non-default tolerance has no effect without a segment budget: $unusedTolerance",
            flagged(unusedTolerance, IssueSeverity.INFO, "simplification-tolerance-unused"),
        )

        val activeTolerance = MorphValidator.validateConfiguration(
            MorphConfiguration(geometry = GeometryConfig(segmentBudget = 8, simplificationTolerance = 0.5f)),
        )
        assertTrue(
            "a valid tolerance is potentially consumed when a segment budget is configured: $activeTolerance",
            activeTolerance.none {
                it.category == "simplification-tolerance-unused" ||
                    it.category == "simplification-tolerance-invalid"
            },
        )
    }

    @Test
    fun crossfadeFallbackDiscardsMissingPathIsWarned() {
        for (fallback in listOf(FallbackStrategy.CROSSFADE, FallbackStrategy.SCALE_CROSSFADE)) {
            val issues = MorphValidator.validateConfiguration(
                MorphConfiguration(
                    pairing = PairingConfig(missingPath = MissingPathBehavior.DRAW, fallback = fallback),
                ),
            )
            assertTrue(
                "$fallback ignores missingPath!=FADE: $issues",
                flagged(issues, IssueSeverity.WARNING, "missing-path-under-crossfade"),
            )
        }
        val untouched = MorphValidator.validateConfiguration(
            MorphConfiguration(
                pairing = PairingConfig(missingPath = MissingPathBehavior.DRAW, fallback = FallbackStrategy.BEST_EFFORT),
            ),
        )
        assertTrue(
            "fine fallbacks keep missing-path behavior: $untouched",
            untouched.none { it.category == "missing-path-under-crossfade" },
        )
    }

    @Test
    fun throwFallbackScopeIsReminded() {
        val issues = MorphValidator.validateConfiguration(
            MorphConfiguration(pairing = PairingConfig(fallback = FallbackStrategy.THROW)),
        )
        assertTrue(
            "THROW's narrow scope deserves a reminder: $issues",
            flagged(issues, IssueSeverity.INFO, "fallback-throw-scope"),
        )
    }

    @Test
    fun customMappingsUnusedOutsideAutoOrCustomMatching() {
        val mappings = listOf(PathMapping("a", "b"))
        val byName = MorphValidator.validateConfiguration(
            MorphConfiguration(
                pairing = PairingConfig(customMappings = mappings, pathMatching = PathMatchingStrategy.BY_NAME),
            ),
        )
        assertTrue(
            "BY_NAME ignores customMappings: $byName",
            flagged(byName, IssueSeverity.INFO, "custom-mappings-unused"),
        )
        val auto = MorphValidator.validateConfiguration(
            MorphConfiguration(
                pairing = PairingConfig(customMappings = mappings, pathMatching = PathMatchingStrategy.AUTO),
            ),
        )
        assertTrue("AUTO consults the mappings as overrides: $auto", auto.isEmpty())
        val custom = MorphValidator.validateConfiguration(
            MorphConfiguration(
                pairing = PairingConfig(customMappings = mappings, pathMatching = PathMatchingStrategy.CUSTOM),
            ),
        )
        assertTrue("CUSTOM matching is built on the mappings: $custom", custom.isEmpty())
    }

    @Test
    fun activeCustomMappingsReportEmptyAndDuplicateSelectors() {
        for (strategy in listOf(PathMatchingStrategy.AUTO, PathMatchingStrategy.CUSTOM)) {
            val issues = MorphValidator.validateConfiguration(
                MorphConfiguration(
                    pairing = PairingConfig(
                        pathMatching = strategy,
                        customMappings = listOf(
                            PathMapping("", "target"),
                            PathMapping("source", "  "),
                            PathMapping("duplicate-source", "first-target"),
                            PathMapping("duplicate-source", "second-target"),
                            PathMapping("first-source", "duplicate-target"),
                            PathMapping("second-source", "duplicate-target"),
                        ),
                    ),
                ),
            )
            assertEquals(2, issues.count { it.category == "custom-mapping-name-empty" })
            assertEquals(1, issues.count { it.category == "custom-mapping-source-duplicate" })
            assertEquals(1, issues.count { it.category == "custom-mapping-target-duplicate" })
            assertTrue(issues.all { it.severity == IssueSeverity.WARNING })
        }
    }

    @Test
    fun activeCustomOrderReportsEmptyAndDuplicateSelectors() {
        val issues = MorphValidator.validateConfiguration(
            MorphConfiguration(
                ordering = OrderingConfig(
                    paintOrder = PaintOrder.Custom(listOf("", "  ", "repeat", "repeat")),
                ),
            ),
        )

        assertEquals(2, issues.count { it.category == "custom-order-name-empty" })
        assertEquals(1, issues.count { it.category == "custom-order-name-duplicate" })
        assertTrue(issues.all { it.severity == IssueSeverity.WARNING })
    }
}
