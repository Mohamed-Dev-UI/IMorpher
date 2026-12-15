package com.imorpher.vectormorph.compose.renderer

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp
import com.imorpher.vectormorph.compose.BitmapAsserts
import com.imorpher.vectormorph.compose.RenderProbeHarness
import com.imorpher.vectormorph.compose.litPixelsKey
import com.imorpher.vectormorph.core.animation.VectorAnimation as VectorAnimationSpec
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.config.DiagnosticsConfig
import com.imorpher.vectormorph.core.model.effect.ClipAxis
import com.imorpher.vectormorph.core.model.effect.ClipReveal
import com.imorpher.vectormorph.core.validation.UnsupportedEffect
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renderer clip-pass effect gating: only plan-resolved `APPLIED` clip reveals reach the
 * passes; an `UNSUPPORTED` clip effect is dropped and never clips anything.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ClipEffectPassTest {

    private lateinit var harness: RenderProbeHarness

    @Before
    fun setUp() {
        harness = RenderProbeHarness(Robolectric.buildActivity(ComponentActivity::class.java).setup().get())
    }

    /** An applied clip reveal reaches the pass and reveals the clipped group geometry. */
    @Test
    fun appliedClipDraws() {
        val from = clipped("from", 0f, 20f)
        val to = clipped("to", 0f, 20f)
        val effect = ClipReveal(ClipAxis.LEFT_TO_RIGHT)
        val animation = clipAnimation(effect)
        val half = renderWithResolvedEffects(from, to, 0.5f, animation)
        assertTrue(
            "applied clip reveal must resolve clean: ${half.plan.diagnostics}",
            half.plan.resolvedEffects.single().isClean,
        )
        val full = renderWithResolvedEffects(from, to, 1f, animation)
        val key = half.bitmap.litPixelsKey()
        val fullCount = BitmapAsserts.paintedCount(full.bitmap)
        assertTrue("applied clip reveal must paint mid-reveal", key.count > 0)
        assertTrue(
            "applied clip reveal must paint less than the settled clip: ${key.count} vs $fullCount",
            key.count < fullCount * 0.8f,
        )
        assertTrue(
            "LEFT_TO_RIGHT clip reveal must light the left side: centroidX=${key.centroidX}",
            key.centroidX < 0.5f,
        )
    }

    /** A clip reveal on unclipped paths is unsupported and leaves the frame untouched. */
    @Test
    fun unsupportedClipSkips() {
        val from = harness.filled("from", harness.squareAt(3f, 3f))
        val to = harness.filled("to", harness.squareAt(3f, 3f))
        val effect = ClipReveal(ClipAxis.LEFT_TO_RIGHT)
        val configuration = MorphConfiguration.Default.copy(diagnostics = DiagnosticsConfig.Permissive)
        val rendered = renderWithResolvedEffects(
            from, to, 0.5f, clipAnimation(effect), configuration = configuration,
        )
        val resolved = rendered.plan.resolvedEffects.single()
        assertTrue(
            "unclipped pair must record an UnsupportedEffect diagnostic",
            rendered.plan.diagnostics.any { it is UnsupportedEffect },
        )
        assertTrue(
            "unsupported clip must not appear in applied effects",
            resolved.appliedEffects.none { it is ClipReveal },
        )
        assertNull(
            "unsupported clip effect must never reach a paint pass",
            EffectApplier.clip(resolved, effect),
        )
        val plain = renderWithResolvedEffects(from, to, 0.5f, null, configuration = configuration)
        assertTrue(
            "unsupported clip effect must leave the rendered frame untouched",
            BitmapAsserts.meanAbsDifference(rendered.bitmap, plain.bitmap) == 0f,
        )
        assertTrue(
            "fill must still paint unclipped",
            BitmapAsserts.paintedCount(rendered.bitmap) > 0,
        )
    }

    private fun clipped(name: String, x0: Float, x1: Float): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addGroup(clipPathData = band(x0, x1))
            addPath(pathData = band(0f, 24f), fill = SolidColor(Color.Black), name = "body")
            clearGroup()
        }.build()

    private fun band(x0: Float, x1: Float): List<PathNode> = listOf(
        PathNode.MoveTo(x0, 0f),
        PathNode.LineTo(x1, 0f),
        PathNode.LineTo(x1, 24f),
        PathNode.LineTo(x0, 24f),
        PathNode.Close,
    )

    private fun clipAnimation(effect: ClipReveal): VectorAnimationSpec =
        VectorAnimationSpec {
            defaultEasing(LinearEasing)
            allPaths {
                clipReveal(effect, from = 0f, to = 1f, interval = 0f..1f)
            }
        }
}
