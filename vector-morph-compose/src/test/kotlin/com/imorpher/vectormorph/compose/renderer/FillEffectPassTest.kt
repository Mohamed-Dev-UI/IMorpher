package com.imorpher.vectormorph.compose.renderer

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.LinearEasing
import com.imorpher.vectormorph.compose.BitmapAsserts
import com.imorpher.vectormorph.compose.RenderProbeHarness
import com.imorpher.vectormorph.compose.litPixelsKey
import com.imorpher.vectormorph.core.animation.VectorAnimation as VectorAnimationSpec
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.config.DiagnosticsConfig
import com.imorpher.vectormorph.core.model.config.OrderingConfig
import com.imorpher.vectormorph.core.model.effect.FillAxis
import com.imorpher.vectormorph.core.model.effect.FillReveal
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
 * Renderer fill-pass effect gating: only plan-resolved `APPLIED` fill reveals reach the
 * pass; `PARTIAL` and `UNSUPPORTED` fill effects are dropped and the pass falls back to
 * effect-less `fillProgress` defaults (`OrderingConfig.defaultFill`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class FillEffectPassTest {

    private lateinit var harness: RenderProbeHarness

    @Before
    fun setUp() {
        harness = RenderProbeHarness(Robolectric.buildActivity(ComponentActivity::class.java).setup().get())
    }

    /** An applied fill reveal reaches the pass and sweeps the filled shape. */
    @Test
    fun appliedFillDraws() {
        val from = harness.filled("from", harness.squareAt(3f, 3f, 18f))
        val to = harness.filled("to", harness.squareAt(3f, 3f, 18f))
        val effect = FillReveal.Linear(FillAxis.LEFT_TO_RIGHT)
        val animation = fillAnimation(effect)
        val half = renderWithResolvedEffects(from, to, 0.5f, animation)
        assertTrue(
            "applied fill reveal must resolve clean: ${half.plan.diagnostics}",
            half.plan.resolvedEffects.single().isClean,
        )
        val full = renderWithResolvedEffects(from, to, 1f, animation)
        val key = half.bitmap.litPixelsKey()
        val fullCount = BitmapAsserts.paintedCount(full.bitmap)
        assertTrue("applied fill reveal must paint mid-reveal", key.count > 0)
        assertTrue(
            "applied fill reveal must paint less than the settled fill: ${key.count} vs $fullCount",
            key.count < fullCount * 0.8f,
        )
        assertTrue(
            "LEFT_TO_RIGHT sweep must light the left side: centroidX=${key.centroidX}",
            key.centroidX < 0.5f,
        )
    }

    /** A fill reveal on a pair without fill paint is unsupported and changes nothing. */
    @Test
    fun unsupportedFillSkips() {
        val from = harness.stroked("from", harness.line(), width = 2f)
        val to = harness.stroked("to", harness.line(), width = 2f)
        val effect = FillReveal.Radial
        val configuration = MorphConfiguration.Default.copy(diagnostics = DiagnosticsConfig.Permissive)
        val rendered = renderWithResolvedEffects(
            from, to, 0.5f, fillAnimation(effect), configuration = configuration,
        )
        val resolved = rendered.plan.resolvedEffects.single()
        assertTrue(
            "stroke-only pair must record an UnsupportedEffect diagnostic",
            rendered.plan.diagnostics.any { it is UnsupportedEffect },
        )
        assertTrue(
            "unsupported fill must not appear in applied effects",
            resolved.appliedEffects.none { it is FillReveal },
        )
        assertNull(
            "unsupported fill effect must never reach the fill pass",
            EffectApplier.fill(resolved, effect),
        )
        val plain = renderWithResolvedEffects(from, to, 0.5f, null, configuration = configuration)
        assertTrue(
            "unsupported fill effect must leave the rendered frame untouched",
            BitmapAsserts.meanAbsDifference(rendered.bitmap, plain.bitmap) == 0f,
        )
        assertTrue(
            "stroke must still paint normally",
            BitmapAsserts.paintedCount(rendered.bitmap) > 0,
        )
    }

    /**
     * A one-sided fill on a morph pair resolves `PARTIAL`; the pass drops the typed effect
     * and renders effect-less `fillProgress` with the configured `defaultFill` (proved by a
     * different `defaultFill` producing different pixels).
     */
    @Test
    fun partialFillFallsBackToDefaultFill() {
        val from = harness.filled("from", harness.squareAt(3f, 3f, 10f))
        val to = harness.stroked("to", harness.squareAt(13f, 13f, 8f), pathName = "path-0")
        val effect = FillReveal.Radial
        val permissive = MorphConfiguration.Default.copy(diagnostics = DiagnosticsConfig.Permissive)
        val partial = renderWithResolvedEffects(
            from, to, 0.5f, fillAnimation(effect), configuration = permissive,
        )
        val resolved = partial.plan.resolvedEffects.single()
        assertTrue(
            "one-sided fill on a morph pair must record a PartialEffect diagnostic",
            partial.plan.diagnostics.any { it is PartialEffect },
        )
        assertNull(
            "partial fill effect must never reach the fill pass",
            EffectApplier.fill(resolved, effect),
        )
        val effectLess = renderWithResolvedEffects(
            from, to, 0.5f, fillProgressAnimation(), configuration = permissive,
        )
        assertTrue(
            "partial fill must render like effect-less fillProgress defaults",
            BitmapAsserts.meanAbsDifference(partial.bitmap, effectLess.bitmap) < 0.001f,
        )
        assertTrue(
            "effect-less fillProgress must still paint",
            BitmapAsserts.paintedCount(effectLess.bitmap) > 0,
        )
        val fadedDefault = renderWithResolvedEffects(
            from, to, 0.5f, fillProgressAnimation(),
            configuration = permissive.copy(
                ordering = permissive.ordering.copy(defaultFill = FillReveal.Fade),
            ),
        )
        assertTrue(
            "defaultFill must govern effect-less fillProgress",
            BitmapAsserts.meanAbsDifference(effectLess.bitmap, fadedDefault.bitmap) > 0.001f,
        )
    }

    private fun fillAnimation(effect: FillReveal): VectorAnimationSpec =
        VectorAnimationSpec {
            defaultEasing(LinearEasing)
            allPaths {
                fill(effect, from = 0f, to = 1f, interval = 0f..1f)
            }
        }

    private fun fillProgressAnimation(): VectorAnimationSpec =
        VectorAnimationSpec {
            defaultEasing(LinearEasing)
            allPaths {
                fillProgress(from = 0f, to = 1f, interval = 0f..1f)
            }
        }
}
