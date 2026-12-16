package com.imorpher.vectormorph.core.plan

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp
import com.imorpher.vectormorph.core.animation.CustomVectorAnimation
import com.imorpher.vectormorph.core.animation.VectorAnimation
import com.imorpher.vectormorph.core.compiler.VectorCompiler
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.config.AnimationConfig
import com.imorpher.vectormorph.core.model.config.DiagnosticsConfig
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.model.effect.StrokeReveal.StrokeAnchor
import com.imorpher.vectormorph.core.model.effect.StrokeReveal.StrokeTravel
import com.imorpher.vectormorph.core.validation.NoTargets
import com.imorpher.vectormorph.core.validation.Outcome
import com.imorpher.vectormorph.core.validation.PartialEffect
import com.imorpher.vectormorph.core.validation.ShadowedEffect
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

    @Test
    fun strictModeThrowsOnNoTargets() {
        val both = VectorCompiler.compile(bothVector("both", "outline" to triangle()))
        val animation = VectorAnimation {
            path("missing") {
                strokeReveal(
                    StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start),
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
            MorphPlanner.plan(both, both, config)
        } catch (e: UnsupportedMorphEffectException) {
            threw = true
        }
        assertTrue("strict mode throws NoTargets when a declared scope matches no pair", threw)
    }

    @Test
    fun permissiveRecordsNoTargetsWhenDeclaredPathMissing() {
        val both = VectorCompiler.compile(bothVector("both", "outline" to triangle()))
        val animation = VectorAnimation {
            path("missing") {
                strokeReveal(
                    StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start),
                    interval = 0f..1f,
                )
            }
        }
        val config = MorphConfiguration.Default.copy(
            diagnostics = DiagnosticsConfig.Permissive,
            animation = AnimationConfig(timeline = animation),
        )
        val plan = MorphPlanner.plan(both, both, config)
        assertTrue(
            "permissive records a NoTargets diagnostic for an unmatched scope",
            plan.diagnostics.any { it is NoTargets },
        )
    }

    @Test
    fun permissiveRecordsShadowedEffectOnOverlappingIntervals() {
        val both = VectorCompiler.compile(bothVector("both", "outline" to triangle()))
        val animation = VectorAnimation {
            path("outline") {
                draw(
                    StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start),
                    interval = 0f..0.6f,
                )
                draw(
                    StrokeReveal.AlongPath(StrokeTravel.Reverse, StrokeAnchor.End),
                    interval = 0.4f..1f,
                )
            }
        }
        val config = MorphConfiguration.Default.copy(
            diagnostics = DiagnosticsConfig.Permissive,
            animation = AnimationConfig(timeline = animation),
        )
        val plan = MorphPlanner.plan(both, both, config)
        assertTrue(
            "records a shadowed-effect diagnostic for overlapping reveal intervals",
            plan.diagnostics.any { it is ShadowedEffect },
        )
    }

    @Test
    fun crossPairPartialUpgradesUnsupportedToPartial() {
        // Pair "a" has stroke on both sides (applies); pair "b" has no stroke (unsupported).
        // The same AllPaths stroke reveal targets both → cross-pair partial.
        val from = ImageVector.Builder("cross", 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                pathData = triangle(),
                fill = SolidColor(Color.Black),
                stroke = SolidColor(Color.Black),
                name = "a",
            )
            addPath(
                pathData = triangle(),
                fill = SolidColor(Color.Black),
                name = "b",
            )
        }.build()
        val target = from
        val preparedFrom = VectorCompiler.compile(from)
        val preparedTo = VectorCompiler.compile(target)
        val animation = VectorAnimation {
            allPaths {
                draw(
                    StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start),
                    interval = 0f..1f,
                )
            }
        }
        val config = MorphConfiguration.Default.copy(
            diagnostics = DiagnosticsConfig.Permissive,
            animation = AnimationConfig(timeline = animation),
        )
        val plan = MorphPlanner.plan(preparedFrom, preparedTo, config)
        val pairB = plan.resolvedEffects.first { it.pairPaths.contains("b") }
        assertTrue("pair b is partial, not unsupported", pairB.applications.all { it.outcome != Outcome.UNSUPPORTED })
        assertTrue("cross-pair partial diagnostic recorded", plan.diagnostics.any { it is PartialEffect })
        assertTrue("no fatal outcome after cross-pair upgrade", plan.resolvedEffects.none { it.hasFatal })
    }

    @Test
    fun customizerDelegatesAllEffects() {
        val both = VectorCompiler.compile(bothVector("both", "outline" to triangle()))
        val animation = VectorAnimation {
            customAnimation(CustomVectorAnimation { null })
            path("outline") {
                strokeReveal(
                    StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start),
                    interval = 0f..1f,
                )
            }
        }
        val config = MorphConfiguration.Default.copy(
            diagnostics = DiagnosticsConfig.Strict,
            animation = AnimationConfig(timeline = animation),
        )
        val plan = MorphPlanner.plan(both, both, config)
        assertTrue(
            "effect delegated to customizer, not rejected as unsupported",
            plan.resolvedEffects.any { it.applications.any { it.outcome == Outcome.DELEGATED } },
        )
        assertTrue("delegated is not fatal under strict", plan.resolvedEffects.all { !it.hasFatal })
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
