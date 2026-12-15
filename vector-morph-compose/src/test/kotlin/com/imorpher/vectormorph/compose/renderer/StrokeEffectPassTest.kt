package com.imorpher.vectormorph.compose.renderer

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.vector.PathNode
import com.imorpher.vectormorph.compose.BitmapAsserts
import com.imorpher.vectormorph.compose.RenderProbeHarness
import com.imorpher.vectormorph.compose.litPixelsKey
import com.imorpher.vectormorph.core.animation.VectorAnimation as VectorAnimationSpec
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.config.DiagnosticsConfig
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.validation.PartialEffect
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
 * Renderer stroke-pass effect gating: only plan-resolved `APPLIED` stroke reveals reach the
 * pass; `PARTIAL` and `UNSUPPORTED` stroke effects are dropped and the pass falls back to
 * default pen semantics.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class StrokeEffectPassTest {

    private lateinit var harness: RenderProbeHarness

    @Before
    fun setUp() {
        harness = RenderProbeHarness(Robolectric.buildActivity(ComponentActivity::class.java).setup().get())
    }

    /** An applied stroke reveal reaches the pass and draws a partial arc mid-timeline. */
    @Test
    fun appliedStrokeDraws() {
        val from = harness.stroked("from", harness.line(), width = 2f)
        val to = harness.stroked("to", harness.line(), width = 2f)
        val effect = StrokeReveal.AlongPath(
            StrokeReveal.StrokeTravel.Forward,
            StrokeReveal.StrokeAnchor.Start,
        )
        val animation = drawAnimation(effect)
        val half = renderWithResolvedEffects(from, to, 0.5f, animation)
        assertTrue(
            "applied stroke reveal must resolve clean: ${half.plan.diagnostics}",
            half.plan.resolvedEffects.single().isClean,
        )
        val full = renderWithResolvedEffects(from, to, 1f, animation)
        val key = half.bitmap.litPixelsKey()
        val fullCount = BitmapAsserts.paintedCount(full.bitmap)
        assertTrue("applied stroke reveal must paint mid-reveal", key.count > 0)
        assertTrue(
            "applied stroke reveal must paint less than the settled stroke: ${key.count} vs $fullCount",
            key.count < fullCount * 0.8f,
        )
    }

    /** A stroke reveal on a pair without stroke paint is unsupported and never runs the pass. */
    @Test
    fun unsupportedStrokeSkips() {
        val from = harness.filled("from", harness.squareAt(3f, 3f))
        val to = harness.filled("to", harness.squareAt(3f, 3f))
        val effect = StrokeReveal.AlongPath(
            StrokeReveal.StrokeTravel.Forward,
            StrokeReveal.StrokeAnchor.Start,
        )
        val rendered = renderWithResolvedEffects(
            from, to, 0.5f, drawAnimation(effect),
            configuration = MorphConfiguration.Default.copy(diagnostics = DiagnosticsConfig.Permissive),
        )
        val resolved = rendered.plan.resolvedEffects.single()
        assertTrue(
            "fill-only pair must record an UnsupportedEffect diagnostic",
            rendered.plan.diagnostics.any { it is UnsupportedEffect },
        )
        assertTrue(
            "unsupported stroke must not appear in applied effects",
            resolved.appliedEffects.none { it is StrokeReveal },
        )
        assertNull(
            "unsupported stroke effect must never reach the stroke pass",
            EffectApplier.stroke(resolved, effect),
        )
        assertTrue(
            "fill must still paint through default semantics",
            BitmapAsserts.paintedCount(rendered.bitmap) > 0,
        )
    }

    /**
     * A one-sided stroke on a morph pair resolves `PARTIAL`; the pass must drop the effect's
     * explicit bottom-right anchor and run the default top-left pen instead.
     */
    @Test
    fun partialStrokeDoesNotSteerPass() {
        val geometry = listOf(
            PathNode.MoveTo(21f, 21f),
            PathNode.LineTo(16f, 10f),
            PathNode.LineTo(3f, 3f),
            PathNode.LineTo(10f, 12f),
        )
        val from = harness.stroked("from", geometry, width = 2f)
        // Open polyline fill has no area: only the from-side stroke paints pixels, while the
        // target side having no stroke makes the stroke channel one-sided.
        val to = harness.filled("to", geometry, pathNames = listOf("stroke"))
        val effect = StrokeReveal.AlongPath(
            StrokeReveal.StrokeTravel.Forward,
            StrokeReveal.StrokeAnchor.Corner(StrokeReveal.Corner.BOTTOM_RIGHT),
        )
        val rendered = renderWithResolvedEffects(
            from, to, 0.25f, drawAnimation(effect),
            configuration = MorphConfiguration.Default.copy(diagnostics = DiagnosticsConfig.Permissive),
        )
        val resolved = rendered.plan.resolvedEffects.single()
        assertTrue(
            "one-sided stroke on a morph pair must record a PartialEffect diagnostic",
            rendered.plan.diagnostics.any { it is PartialEffect },
        )
        assertNull(
            "partial stroke effect must never reach the stroke pass",
            EffectApplier.stroke(resolved, effect),
        )
        val key = rendered.bitmap.litPixelsKey()
        assertTrue("default pen must still draw the one-sided stroke", key.count > 0)
        assertTrue(
            "partial bottom-right anchor must not apply; default top-left pen expected: " +
                "centroid (${key.centroidX}, ${key.centroidY})",
            key.centroidX < 0.5f && key.centroidY < 0.5f,
        )
    }

    private fun drawAnimation(effect: StrokeReveal): VectorAnimationSpec =
        VectorAnimationSpec {
            defaultEasing(LinearEasing)
            allPaths {
                draw(effect, from = 0f, to = 1f, interval = 0f..1f)
            }
        }
}
