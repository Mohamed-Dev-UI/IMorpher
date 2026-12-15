package com.imorpher.vectormorph.compose

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp
import com.imorpher.vectormorph.core.animation.VectorAnimation as VectorAnimationSpec
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.config.AnimationConfig
import com.imorpher.vectormorph.core.model.config.DiagnosticsConfig
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.validation.UnsupportedEffect
import com.imorpher.vectormorph.core.validation.UnsupportedMorphEffectException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * [MorphPrecompiler] is the documented production preflight for strict effect enforcement:
 * `warm(from, to, configuration)` plans with the configuration's timeline intact, throwing
 * [UnsupportedMorphEffectException] before composition and caching a plan whose
 * `resolvedEffects` drive the renderer.
 */
class MorphPrecompilerTest {

    @Test
    fun warmThrowsStrictFailureBeforeComposition() {
        val fillOnly = filled("fillonly")
        val config = MorphConfiguration.Default.copy(
            animation = AnimationConfig(strokeRevealAnimation()),
            diagnostics = DiagnosticsConfig.Strict,
        )
        try {
            runBlocking { MorphPrecompiler.warm(fillOnly, fillOnly, config) }
            fail("warm must preflight strict effect failures")
        } catch (expected: UnsupportedMorphEffectException) {
            assertTrue(expected.message.orEmpty().contains("Unsupported morph effect"))
        }
        assertFalse(
            "a rejected strict preflight must not populate the plan cache",
            MorphPrecompiler.isPrepared(fillOnly, fillOnly, config),
        )
    }

    @Test
    fun permissiveWarmCachesDiagnosticsInsteadOfThrowing() {
        val fillOnly = filled("fillonly-permissive")
        val config = MorphConfiguration.Default.copy(
            animation = AnimationConfig(strokeRevealAnimation()),
            diagnostics = DiagnosticsConfig.Permissive,
        )
        runBlocking { MorphPrecompiler.warm(fillOnly, fillOnly, config) }
        assertTrue(MorphPrecompiler.isPrepared(fillOnly, fillOnly, config))
        val plan = MorphPrecompiler.planFor(fillOnly, fillOnly, config)
        assertNotNull("permissive preflight must populate the cache", plan)
        assertTrue(
            "cached plan must carry the unsupported diagnostic",
            plan!!.diagnostics.any { it is UnsupportedEffect },
        )
    }

    @Test
    fun strictWarmDoesNotReusePermissivePlanForUnsupportedEffect() {
        val fillOnly = filled("fillonly-strict-after-permissive")
        val permissive = MorphConfiguration.Default.copy(
            animation = AnimationConfig(strokeRevealAnimation()),
            diagnostics = DiagnosticsConfig.Permissive,
        )
        val strict = MorphConfiguration.Default.copy(
            animation = AnimationConfig(strokeRevealAnimation()),
            diagnostics = DiagnosticsConfig.Strict,
        )
        runBlocking { MorphPrecompiler.warm(fillOnly, fillOnly, permissive) }
        assertTrue(MorphPrecompiler.isPrepared(fillOnly, fillOnly, permissive))

        try {
            runBlocking { MorphPrecompiler.warm(fillOnly, fillOnly, strict) }
            fail("strict preflight must not accept a cached permissive plan with unsupported effects")
        } catch (expected: UnsupportedMorphEffectException) {
            // expected
        }
        assertFalse(
            "a rejected strict preflight must not become prepared",
            MorphPrecompiler.isPrepared(fillOnly, fillOnly, strict),
        )
        assertTrue(
            "the permissive entry must remain valid",
            MorphPrecompiler.isPrepared(fillOnly, fillOnly, permissive),
        )
    }

    @Test
    fun warmCachesResolvedEffectsForTheTimeline() {
        val stroked = strokeOnly("strokeonly-models")
        val config = MorphConfiguration.Default.copy(
            animation = AnimationConfig(strokeRevealAnimation()),
        )
        assertFalse(MorphPrecompiler.isPrepared(stroked, stroked, config))
        runBlocking { MorphPrecompiler.warm(stroked, stroked, config) }

        assertTrue(MorphPrecompiler.isPrepared(stroked, stroked, config))
        val plan = MorphPrecompiler.planFor(stroked, stroked, config)
        assertNotNull(plan)
        assertTrue(
            "cached plan must include the timeline's resolved effects",
            plan!!.resolvedEffects.single().appliedEffects.any { it is StrokeReveal },
        )
        assertFalse(
            "a plain configuration must not reuse the animated plan",
            MorphPrecompiler.isPrepared(stroked, stroked),
        )
    }

    private fun strokeRevealAnimation(): VectorAnimationSpec = VectorAnimationSpec {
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

    private fun filled(name: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                pathData = square(),
                fill = SolidColor(Color.Black),
                name = "outline",
            )
        }.build()

    private fun strokeOnly(name: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                pathData = square(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                name = "outline",
            )
        }.build()

    private fun square(): List<PathNode> = listOf(
        PathNode.MoveTo(4f, 4f),
        PathNode.LineTo(20f, 4f),
        PathNode.LineTo(20f, 20f),
        PathNode.LineTo(4f, 20f),
        PathNode.Close,
    )
}
