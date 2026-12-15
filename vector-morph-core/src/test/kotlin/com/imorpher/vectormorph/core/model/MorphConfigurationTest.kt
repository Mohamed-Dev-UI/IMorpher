package com.imorpher.vectormorph.core.model

import androidx.compose.animation.core.LinearEasing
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
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Composed configuration semantics: defaults, equality, and the planning-key split. */
class MorphConfigurationTest {

    @Test
    fun equalConfigsSharePlanKey() {
        val a = MorphConfiguration.Default
        val b = MorphConfiguration.Default
        assertEquals(a, b)
        assertEquals(a.planningKey(), b.planningKey())
    }

    @Test
    fun defaultConfigIsStrictAndDeclaresEverySubConfig() {
        val config = MorphConfiguration.Default
        assertEquals(DiagnosticsConfig.Strict, config.diagnostics)
        assertEquals(OrderingConfig(), config.ordering)
        assertEquals(PaintOrder.DeclarationOrder, config.ordering.paintOrder)
        assertEquals(PairingConfig(), config.pairing)
        assertEquals(GeometryConfig(), config.geometry)
        assertEquals(PaintConfig(), config.paint)
        assertEquals(null, config.animation)
        assertEquals(null, config.debug)
    }

    @Test
    fun copyKeepsUntouchedSubConfigs() {
        val changed = MorphConfiguration.Default.copy(
            geometry = GeometryConfig(segmentBudget = 16),
        )
        assertEquals(MorphConfiguration.Default.pairing, changed.pairing)
        assertEquals(MorphConfiguration.Default.paint, changed.paint)
        assertEquals(16, changed.geometry.segmentBudget)
        assertNotEquals(MorphConfiguration.Default.planningKey(), changed.planningKey())
    }

    @Test
    fun renderOnlyChangesKeepTheSamePlanKey() {
        val baseline = MorphConfiguration.Default
        val renderOnly = baseline.copy(
            paint = PaintConfig(colorSpace = ColorInterpolationSpace.OKLAB),
            ordering = OrderingConfig(
                paintOrder = PaintOrder.Spatial(SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT),
                timing = TimingMode.BY_COMMAND,
                defaultFill = FillReveal.Linear(FillAxis.LEFT_TO_RIGHT),
            ),
            debug = DebugConfig(showPathPoints = true),
        )

        assertEquals(
            "render/evaluation-only fields must not invalidate a cached plan",
            baseline.planningKey(),
            renderOnly.planningKey(),
        )
        assertNotEquals("the configs themselves differ", baseline, renderOnly)
    }

    @Test
    fun animationAndDiagnosticsAlterThePlanKey() {
        val baseline = MorphConfiguration.Default.planningKey()
        val firstTimeline = MorphConfiguration.Default.copy(
            animation = AnimationConfig(VectorAnimation {
                defaultEasing(LinearEasing)
                draw(StrokeReveal.OutsideIn)
            }),
        )
        val secondTimeline = MorphConfiguration.Default.copy(
            animation = AnimationConfig(VectorAnimation {
                defaultEasing(LinearEasing)
                draw(StrokeReveal.AlongPath(StrokeReveal.StrokeTravel.Forward, StrokeReveal.StrokeAnchor.Start))
            }),
        )
        val permissive = MorphConfiguration.Default.copy(diagnostics = DiagnosticsConfig.Permissive)

        assertNotEquals(
            "planner resolves and stores timeline effects, so the timeline must key the plan",
            baseline,
            firstTimeline.planningKey(),
        )
        assertNotEquals(
            "distinct timelines must key distinct resolved effects",
            firstTimeline.planningKey(),
            secondTimeline.planningKey(),
        )
        assertNotEquals(
            "strict enforcement vs permissive diagnostics must not share a cached plan",
            baseline,
            permissive.planningKey(),
        )
    }

    @Test
    fun pairingAndGeometryChangesAlterThePlanKey() {
        val baseline = MorphConfiguration.Default.planningKey()

        val pairing = MorphConfiguration.Default.copy(
            pairing = PairingConfig(
                pathMatching = PathMatchingStrategy.BY_NAME,
                startPoint = StartPointStrategy.MATCH_SOURCE,
                pathDirection = PathDirectionStrategy.PRESERVE,
                missingPath = MissingPathBehavior.DRAW,
                fallback = FallbackStrategy.BEST_EFFORT,
                customMappings = listOf(PathMapping("a", "b")),
                customStartAlignments = mapOf("a" to 0.25f),
            ),
        )
        assertNotEquals(baseline, pairing.planningKey())

        val geometry = MorphConfiguration.Default.copy(
            geometry = GeometryConfig(
                segmentBudget = 8,
                simplificationTolerance = 0.5f,
                viewportNormalization = ViewportNormalization.FIT,
            ),
        )
        assertNotEquals(baseline, geometry.planningKey())
    }
}
