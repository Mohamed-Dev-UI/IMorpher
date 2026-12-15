package com.imorpher.vectormorph.compose

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.imorpher.vectormorph.core.animation.VectorAnimation as VectorAnimationSpec
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.config.AnimationConfig
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.validation.UnsupportedMorphEffectException
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Compose entry points take a single [MorphConfiguration]; `configuration.animation` is the
 * single timeline home and reaches planning intact, so plan-time strict enforcement runs from
 * composition and resolved effects gate the renderer.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class MorphEntryPointTest {

    private lateinit var harness: RenderProbeHarness

    @Before
    fun setUp() {
        harness = RenderProbeHarness(Robolectric.buildActivity(ComponentActivity::class.java).setup().get())
    }

    @Test
    fun morphVectorPlansConfigurationAnimationAndResolvesEffects() {
        MorphCaches.clear()
        val from = stroked("entry-from")
        val to = stroked("entry-to")
        val configuration = MorphConfiguration.Default.copy(
            animation = AnimationConfig(strokeRevealAnimation()),
        )

        val frame = harness.renderMorph(from, to, 0.5f, configuration = configuration)
        assertTrue("animated morph must paint mid-reveal", BitmapAsserts.paintedCount(frame) > 0)

        val plan = MorphPrecompiler.planFor(from, to, configuration)
        assertNotNull("composition must plan under the configuration's key", plan)
        assertTrue(
            "configuration.animation must reach planning so effects resolve",
            plan!!.resolvedEffects.single().appliedEffects.any { it is StrokeReveal },
        )
    }

    @Test
    fun morphVectorStrictFailureSurfacesFromComposition() {
        val fillOnly = filled("entry-fill-only")
        val configuration = MorphConfiguration.Default.copy(
            animation = AnimationConfig(strokeRevealAnimation()),
        )
        try {
            harness.renderMorph(fillOnly, fillOnly, 0.5f, configuration = configuration)
            fail("strict mode must throw UnsupportedMorphEffectException from composition")
        } catch (expected: UnsupportedMorphEffectException) {
            // expected
        }
    }

    @Test
    fun morphIconConsumesConfigurationAnimation() {
        val from = stroked("icon-from")
        val to = stroked("icon-to")
        val configuration = MorphConfiguration.Default.copy(
            animation = AnimationConfig(strokeRevealAnimation()),
        )
        val bitmap = harness.renderContent {
            MorphIcon(
                from = from,
                to = to,
                selected = true,
                configuration = configuration,
                contentDescription = null,
                width = harness.framePx.dp,
                height = harness.framePx.dp,
            )
        }
        assertTrue("MorphIcon must render configuration.animation", BitmapAsserts.paintedCount(bitmap) > 0)
        assertTrue(
            "MorphIcon must plan the configuration timeline",
            MorphPrecompiler.planFor(from, to, configuration)
                ?.resolvedEffects?.isNotEmpty() == true,
        )
    }

    private fun strokeRevealAnimation(): VectorAnimationSpec = VectorAnimationSpec {
        defaultEasing(LinearEasing)
        allPaths {
            strokeReveal(
                StrokeReveal.AlongPath(
                    StrokeReveal.StrokeTravel.Forward,
                    StrokeReveal.StrokeAnchor.Start,
                ),
                interval = 0f..1f,
            )
        }
    }

    private fun stroked(name: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                pathData = line(),
                stroke = SolidColor(Color(0xFF12A4D9)),
                strokeLineWidth = 2f,
                name = "outline",
            )
        }.build()

    private fun filled(name: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                pathData = line(),
                fill = SolidColor(Color(0xFF12A4D9)),
                name = "outline",
            )
        }.build()

    private fun line(): List<PathNode> = listOf(
        PathNode.MoveTo(3f, 12f),
        PathNode.LineTo(21f, 12f),
    )
}
