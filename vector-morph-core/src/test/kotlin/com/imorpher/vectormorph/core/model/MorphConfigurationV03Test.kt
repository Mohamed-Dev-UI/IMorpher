package com.imorpher.vectormorph.core.model

import com.imorpher.vectormorph.core.animation.VectorAnimation
import com.imorpher.vectormorph.core.model.config.AnimationConfig
import com.imorpher.vectormorph.core.model.config.GeometryConfig
import com.imorpher.vectormorph.core.model.config.OrderingConfig
import com.imorpher.vectormorph.core.model.config.PaintConfig
import com.imorpher.vectormorph.core.model.config.PaintOrder
import com.imorpher.vectormorph.core.model.config.PairingConfig
import com.imorpher.vectormorph.core.model.config.SpatialAxis
import com.imorpher.vectormorph.core.model.effect.FillAxis
import com.imorpher.vectormorph.core.model.effect.FillReveal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 0.3 compatibility builder must compile every old flat field into the composed
 * 0.4 model and explain every lossy mapping instead of silently dropping it.
 */
@Suppress("DEPRECATION")
class MorphConfigurationV03Test {

    @Test
    fun defaultsCompileToTheZeroFourDefault() {
        val (config, warnings) = MorphConfiguration.v03()
        assertEquals(MorphConfiguration.Default, config)
        assertTrue("default 0.3 fields are all faithfully representable", warnings.isEmpty())
    }

    @Test
    fun structuralFieldsMapDirectly() {
        val mapping = PathMapping("source", "target")
        val timeline = VectorAnimation { }
        val (config, warnings) = MorphConfiguration.v03(
            pathMatching = PathMatchingStrategy.BY_NAME,
            startPoint = StartPointStrategy.MATCH_TARGET,
            pathDirection = PathDirectionStrategy.CLOCKWISE,
            missingPath = MissingPathBehavior.SCALE,
            fallback = FallbackStrategy.BEST_EFFORT,
            timing = TimingMode.BY_COMMAND,
            colorSpace = ColorInterpolationSpace.OKLAB,
            customMappings = listOf(mapping),
            segmentBudget = 48,
            simplificationTolerance = 0.5f,
            viewportNormalization = ViewportNormalization.FIT,
            animation = timeline,
        )
        assertEquals(
            PairingConfig(
                pathMatching = PathMatchingStrategy.BY_NAME,
                startPoint = StartPointStrategy.MATCH_TARGET,
                pathDirection = PathDirectionStrategy.CLOCKWISE,
                missingPath = MissingPathBehavior.SCALE,
                fallback = FallbackStrategy.BEST_EFFORT,
                customMappings = listOf(mapping),
            ),
            config.pairing,
        )
        assertEquals(
            GeometryConfig(
                segmentBudget = 48,
                simplificationTolerance = 0.5f,
                viewportNormalization = ViewportNormalization.FIT,
            ),
            config.geometry,
        )
        assertEquals(PaintConfig(colorSpace = ColorInterpolationSpace.OKLAB), config.paint)
        assertEquals(TimingMode.BY_COMMAND, config.ordering.timing)
        assertEquals(AnimationConfig(timeline = timeline), config.animation)
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun keepRenderOrderKeepsDeclarationOrderAndWarnsAboutIgnoredDrawOrder() {
        val (config, warnings) = MorphConfiguration.v03(
            drawOrder = DrawOrderStrategy.BY_NAME,
            customDrawOrder = listOf("a", "b"),
            keepRenderOrder = true,
        )
        assertEquals(PaintOrder.DeclarationOrder, config.ordering.paintOrder)
        assertTrue(
            "drawOrder must be reported as ignored",
            warnings.any { "drawOrder=BY_NAME is ignored" in it },
        )
        assertTrue(
            "customDrawOrder must be reported as ignored",
            warnings.any { "customDrawOrder is ignored" in it },
        )
    }

    @Test
    fun keepRenderOrderFalseMapsDrawOrderToPaintOrder() {
        val (config, warnings) = MorphConfiguration.v03(
            drawOrder = DrawOrderStrategy.TOP_RIGHT_TO_BOTTOM_LEFT,
            keepRenderOrder = false,
        )
        assertEquals(
            PaintOrder.Spatial(SpatialAxis.TOP_RIGHT_TO_BOTTOM_LEFT),
            config.ordering.paintOrder,
        )
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun customDrawOrderMapsToCustomPaintOrder() {
        val (config, warnings) = MorphConfiguration.v03(
            drawOrder = DrawOrderStrategy.CUSTOM,
            customDrawOrder = listOf("b", "a"),
            keepRenderOrder = false,
        )
        assertEquals(PaintOrder.Custom(listOf("b", "a")), config.ordering.paintOrder)
        assertTrue(warnings.isEmpty())
    }

    @Test
    fun emptyCustomOrderFallsBackToDeclarationOrderWithWarning() {
        val (config, warnings) = MorphConfiguration.v03(
            drawOrder = DrawOrderStrategy.CUSTOM,
            keepRenderOrder = false,
        )
        assertEquals(PaintOrder.DeclarationOrder, config.ordering.paintOrder)
        assertTrue(warnings.any { "empty customDrawOrder" in it })
    }

    @Test
    fun staggerFieldsWarnAndAreIgnored() {
        val (config, warnings) = MorphConfiguration.v03(
            staggerDelay = 0.1f,
            staggerOrder = DrawOrderStrategy.CUSTOM,
        )
        assertEquals(MorphConfiguration.Default.ordering, config.ordering)
        assertTrue(warnings.any { "staggerDelay=0.1" in it })
        assertTrue(warnings.any { "staggerOrder=CUSTOM" in it })
    }

    @Test
    fun everyFillModeMapsToATypedFillReveal() {
        val (fade, _) = MorphConfiguration.v03(defaultFillMode = FillMode.FADE)
        assertEquals(FillReveal.Fade, fade.ordering.defaultFill)

        val (radial, _) = MorphConfiguration.v03(defaultFillMode = FillMode.RADIAL)
        assertEquals(FillReveal.Radial, radial.ordering.defaultFill)

        val (linear, linearWarnings) = MorphConfiguration.v03(
            defaultFillMode = FillMode.LINEAR,
            defaultFillDirection = DrawDirection.LEFT_TO_RIGHT,
        )
        assertEquals(FillReveal.Linear(FillAxis.LEFT_TO_RIGHT), linear.ordering.defaultFill)
        assertTrue(linearWarnings.isEmpty())

        val (directional, directionalWarnings) = MorphConfiguration.v03(
            defaultFillMode = FillMode.DIRECTIONAL,
            defaultFillDirection = DrawDirection.BOTTOM_LEFT_TO_TOP_RIGHT,
        )
        assertEquals(
            FillReveal.Linear(FillAxis.BOTTOM_LEFT_TO_TOP_RIGHT),
            directional.ordering.defaultFill,
        )
        assertTrue(directionalWarnings.isEmpty())

        val (sweep, sweepWarnings) = MorphConfiguration.v03(
            defaultFillMode = FillMode.SWEEP,
            defaultFillDirection = DrawDirection.COUNTER_CLOCKWISE,
        )
        assertEquals(FillReveal.Sweep(startAngle = -90f, clockwise = false), sweep.ordering.defaultFill)
        assertTrue(sweepWarnings.isEmpty())

        val (traversal, _) = MorphConfiguration.v03(defaultFillMode = FillMode.PATH_TRAVERSAL)
        assertEquals(FillReveal.PathTraversal, traversal.ordering.defaultFill)
    }

    @Test
    fun nonAxisFillDirectionFallsBackWithWarning() {
        val (config, warnings) = MorphConfiguration.v03(
            defaultFillMode = FillMode.LINEAR,
            defaultFillDirection = DrawDirection.CENTER_OUT,
        )
        assertEquals(
            FillReveal.Linear(FillAxis.TOP_LEFT_TO_BOTTOM_RIGHT),
            config.ordering.defaultFill,
        )
        assertTrue(warnings.any { "no FillAxis equivalent" in it })
    }

    @Test
    fun legacyStartOffsetsFoldIntoAlignments() {
        val (config, warnings) = MorphConfiguration.v03(
            customStartOffsets = mapOf("a" to 0.25f, "b" to 0.5f),
            customStartAlignments = mapOf("b" to 0.75f, "c" to 1f),
        )
        assertEquals(
            mapOf("a" to 0.25f, "b" to 0.75f, "c" to 1f),
            config.pairing.customStartAlignments,
        )
        assertTrue(warnings.any { "customStartOffsets is deprecated" in it })
        assertTrue(warnings.any { "customStartOffsets entry for 'b' was ignored" in it })
    }

    @Test
    fun ignoredLegacyKnobsWarn() {
        val (config, warnings) = MorphConfiguration.v03(
            strokeFill = StrokeFillStrategy.DRAW,
            customDrawAnchors = mapOf("a" to 0.5f),
            directionTraversal = DirectionTraversal.LEGACY,
        )
        assertEquals(MorphConfiguration.Default, config.copy(debug = null))
        assertTrue(warnings.any { "strokeFill=DRAW is ignored" in it })
        assertTrue(warnings.any { "customDrawAnchors is ignored" in it })
        assertTrue(warnings.any { "directionTraversal=LEGACY is removed" in it })
    }
}
