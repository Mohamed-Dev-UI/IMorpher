package com.imorpher.vectormorph.core.plan

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp
import com.imorpher.vectormorph.core.animation.VectorAnimation
import com.imorpher.vectormorph.core.compiler.VectorCompiler
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.config.AnimationConfig
import com.imorpher.vectormorph.core.model.config.DiagnosticsConfig
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.validation.UnsupportedEffect
import com.imorpher.vectormorph.core.validation.UnsupportedMorphEffectException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan-time effect enforcement: [MorphPlanner] resolves every configured effect against the
 * actual icon pair and, in [DiagnosticsConfig.Strict], throws
 * [UnsupportedMorphEffectException] before composition. Permissive mode records diagnostics
 * instead of throwing.
 */
class MorphPlannerEffectTest {

    @Test
    fun strictModeThrowsOnStrokeRevealWithoutStroke() {
        val fillOnly = VectorCompiler.compile(fillOnlyVector("fillonly", "outline" to triangle()))
        val animation = VectorAnimation {
            path("outline") {
                strokeReveal(
                    StrokeReveal.AlongPath(
                        StrokeReveal.StrokeTravel.Forward,
                        StrokeReveal.StrokeAnchor.Start,
                    ),
                    interval = 0f..1f,
                )
            }
        }
        val config = MorphConfiguration.Default.copy(
            diagnostics = DiagnosticsConfig.Strict,
            animation = AnimationConfig(timeline = animation),
        )
        var threw = false
        try {
            MorphPlanner.plan(fillOnly, fillOnly, config)
        } catch (e: UnsupportedMorphEffectException) {
            threw = true
        }
        assertTrue("strict mode must throw UnsupportedMorphEffectException", threw)
    }

    @Test
    fun strictModeThrowsOnFillRevealWithoutFill() {
        val strokeOnly = VectorCompiler.compile(strokeOnlyVector("strokeonly", "outline" to triangle()))
        val animation = VectorAnimation {
            path("outline") {
                fill(FillReveal.Radial, interval = 0f..1f)
            }
        }
        val config = MorphConfiguration.Default.copy(
            diagnostics = DiagnosticsConfig.Strict,
            animation = AnimationConfig(timeline = animation),
        )
        var threw = false
        try {
            MorphPlanner.plan(strokeOnly, strokeOnly, config)
        } catch (e: UnsupportedMorphEffectException) {
            threw = true
        }
        assertTrue("strict mode must throw UnsupportedMorphEffectException", threw)
    }

    @Test
    fun permissiveModeRecordsDiagnosticInsteadOfThrowing() {
        val fillOnly = VectorCompiler.compile(fillOnlyVector("fillonly", "outline" to triangle()))
        val animation = VectorAnimation {
            path("outline") {
                strokeReveal(
                    StrokeReveal.AlongPath(
                        StrokeReveal.StrokeTravel.Forward,
                        StrokeReveal.StrokeAnchor.Start,
                    ),
                    interval = 0f..1f,
                )
            }
        }
        val config = MorphConfiguration.Default.copy(
            diagnostics = DiagnosticsConfig.Permissive,
            animation = AnimationConfig(timeline = animation),
        )
        val plan = MorphPlanner.plan(fillOnly, fillOnly, config)
        assertTrue("permissive must not throw", plan.diagnostics.isNotEmpty())
        assertTrue(
            "must record an unsupported effect diagnostic",
            plan.diagnostics.any { it is UnsupportedEffect },
        )
        assertEquals(1, plan.pairs.size)
        assertFalse("resolved effect is not clean", plan.resolvedEffects.single().isClean)
    }

    @Test
    fun appliedEffectsOnlyContainResolvedEffects() {
        val both = VectorCompiler.compile(bothVector("both", "outline" to triangle()))
        val animation = VectorAnimation {
            path("outline") {
                strokeReveal(
                    StrokeReveal.AlongPath(
                        StrokeReveal.StrokeTravel.Forward,
                        StrokeReveal.StrokeAnchor.Start,
                    ),
                    interval = 0f..1f,
                )
                fill(com.imorpher.vectormorph.core.model.effect.FillReveal.Fade, interval = 0f..1f)
            }
        }
        val config = MorphConfiguration.Default.copy(
            animation = AnimationConfig(timeline = animation),
        )
        val plan = MorphPlanner.plan(both, both, config)
        assertTrue("diagnostics empty when everything applies", plan.diagnostics.isEmpty())
        assertTrue("all effects applied", plan.resolvedEffects.single().isClean)
        assertEquals(
            2,
            plan.resolvedEffects.single().appliedEffects.size,
        )
    }

    // ------------------------------------------------------------------ fixtures

    private fun bothVector(name: String, vararg paths: Pair<String, List<PathNode>>): ImageVector {
        val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        paths.forEach { (pathName, pathData) ->
            builder.addPath(
                pathData = pathData,
                fill = SolidColor(Color.Black),
                stroke = SolidColor(Color.Black),
                name = pathName,
            )
        }
        return builder.build()
    }

    private fun triangle(offset: Float = 0f) = listOf(
        PathNode.MoveTo(3f + offset, 3f),
        PathNode.LineTo(21f - offset, 3f),
        PathNode.LineTo(12f, 21f - offset),
        PathNode.Close,
    )

    private fun fillOnlyVector(name: String, vararg paths: Pair<String, List<PathNode>>): ImageVector {
        val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        paths.forEach { (pathName, pathData) ->
            builder.addPath(pathData = pathData, fill = SolidColor(Color.Black), name = pathName)
        }
        return builder.build()
    }

    private fun strokeOnlyVector(name: String, vararg paths: Pair<String, List<PathNode>>): ImageVector {
        val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        paths.forEach { (pathName, pathData) ->
            builder.addPath(pathData = pathData, stroke = SolidColor(Color.Black), name = pathName)
        }
        return builder.build()
    }

    private fun vector(name: String, vararg paths: Pair<String, List<PathNode>>): ImageVector {
        val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        paths.forEach { (pathName, pathData) ->
            builder.addPath(pathData = pathData, fill = SolidColor(Color.Black), name = pathName)
        }
        return builder.build()
    }
}
