package com.imorpher.vectormorph.compose

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.imorpher.vectormorph.core.animation.EvaluatedFrame
import com.imorpher.vectormorph.core.animation.TimelineEvaluator
import com.imorpher.vectormorph.core.animation.VectorAnimation as VectorAnimationSpec
import com.imorpher.vectormorph.core.compiler.VectorCompiler
import com.imorpher.vectormorph.core.model.DrawDirection
import com.imorpher.vectormorph.core.model.FillMode
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.config.customNames
import com.imorpher.vectormorph.core.plan.MorphPlan
import com.imorpher.vectormorph.core.plan.MorphPlanner
import com.imorpher.vectormorph.compose.renderer.MorphRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Regression tests for the per-(plan, animation) reveal-config memo.
 *
 * [MorphRenderer] resolves `strokeRevealFor`/`fillRevealFor` once per plan+animation instead of
 * per pair per frame. The risk this pins down is staleness: swapping the animation instance on
 * the same plan, switching plans while keeping the animation, or targeting different pairs must
 * all re-resolve — a leaked memo would silently paint the previous reveal (wrong mode,
 * direction, or target) while every other frame still looks plausible.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class RevealConfigMemoTest {

    private class Scene(val plan: MorphPlan, val frame: EvaluatedFrame)

    // ------------------------------------------------------------------ fixtures

    private fun square(name: String, x0: Float, x1: Float): List<PathNode> = listOf(
        PathNode.MoveTo(x0, 4f),
        PathNode.LineTo(x1, 4f),
        PathNode.LineTo(x1, 20f),
        PathNode.LineTo(x0, 20f),
        PathNode.Close,
    )

    /** One filled square path named [pathName], spanning [x0]..[x1]. */
    private fun icon(name: String, pathName: String, x0: Float, x1: Float): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                pathData = square(pathName, x0, x1),
                fill = SolidColor(Color(0xFF12A4D9)),
                name = pathName,
            )
        }.build()

    /** Two non-overlapping filled squares named "left" and "right". */
    private fun twoSquareIcon(name: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(square("left", 2f, 10f), fill = SolidColor(Color(0xFF12A4D9)), name = "left")
            addPath(square("right", 14f, 22f), fill = SolidColor(Color(0xFF12A4D9)), name = "right")
        }.build()

    private fun scenePlan(from: ImageVector, to: ImageVector): Scene {
        val plan = MorphPlanner.plan(VectorCompiler.compile(from), VectorCompiler.compile(to))
        return Scene(plan, EvaluatedFrame(plan))
    }

    private fun directionalFill(pathName: String, direction: DrawDirection): VectorAnimationSpec =
        VectorAnimationSpec {
            defaultEasing(LinearEasing)
            path(pathName) { fill(mode = FillMode.DIRECTIONAL, direction = direction) }
        }

    /**
     * Evaluator + [MorphRenderer] plumbing the composition performs, rendered directly onto a
     * bitmap so one renderer instance can span several frames/plans/animations.
     */
    private fun renderFrame(
        renderer: MorphRenderer,
        scene: Scene,
        animation: VectorAnimationSpec,
        progress: Float = 0.5f,
    ): Bitmap {
        val config = MorphConfiguration(animation = com.imorpher.vectormorph.core.model.config.AnimationConfig(animation))
        TimelineEvaluator(
            animation = animation,
            plan = scene.plan,
            colorSpace = config.paint.colorSpace,
            staggerDelay = animation.staggerDelay,
            staggerOrder = animation.staggerOrder,
            customDrawOrder = config.ordering.paintOrder.customNames(),
            timingMode = config.ordering.timing,
        ).evaluate(progress, scene.frame)
        val bitmap = Bitmap.createBitmap(FRAME, FRAME, Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            Canvas(android.graphics.Canvas(bitmap)),
            Size(FRAME.toFloat(), FRAME.toFloat()),
        ) {
            renderer.render(this, scene.plan, scene.frame, progress, config)
        }
        return bitmap
    }

    // ------------------------------------------------------------------ tests

    @Test
    fun swappingTheAnimationInstanceReResolvesRevealDirections() {
        val scene = scenePlan(
            icon("from", "shape", 4f, 20f),
            icon("to", "shape", 4f, 20f),
        )
        val renderer = MorphRenderer()

        val leftToRight = renderFrame(
            renderer, scene, directionalFill("shape", DrawDirection.LEFT_TO_RIGHT),
        )
        val rightToLeft = renderFrame(
            renderer, scene, directionalFill("shape", DrawDirection.RIGHT_TO_LEFT),
        )
        val leftToRightAgain = renderFrame(
            renderer, scene, directionalFill("shape", DrawDirection.LEFT_TO_RIGHT),
        )

        assertTrue("fixture must paint pixels", BitmapAsserts.paintedCount(leftToRight) > 0)
        val swapped = BitmapAsserts.meanAbsDifference(leftToRight, rightToLeft)
        assertTrue(
            "a new animation instance on the same plan must re-resolve its reveal direction: " +
                "mean difference was $swapped",
            swapped > 0.005f,
        )
        assertEquals(
            "switching back must restore the exact first frame",
            0f,
            BitmapAsserts.meanAbsDifference(leftToRight, leftToRightAgain),
            1e-6f,
        )
    }

    @Test
    fun revealConfigsStayScopedToTheirTargetPair() {
        val scene = scenePlan(twoSquareIcon("from"), twoSquareIcon("to"))
        val renderer = MorphRenderer()

        // Revealing the left square keeps its left half; revealing the right square keeps
        // its right half. A pair-index mix-up in the memo would flip these centroids.
        val leftRevealed = renderFrame(
            renderer, scene, directionalFill("left", DrawDirection.LEFT_TO_RIGHT),
        )
        val rightRevealed = renderFrame(
            renderer, scene, directionalFill("right", DrawDirection.RIGHT_TO_LEFT),
        )

        val leftCentroid = leftRevealed.litCentroidX()
        val rightCentroid = rightRevealed.litCentroidX()
        assertTrue(
            "reveal memo must keep pair targeting distinct: left=$leftCentroid, " +
                "right=$rightCentroid",
            leftCentroid > rightCentroid + 0.05f,
        )
    }

    @Test
    fun switchingPlansReResolvesTheRevealMemo() {
        val revealedScene = scenePlan(
            icon("from", "shape", 4f, 20f),
            icon("to", "shape", 4f, 20f),
        )
        // Same geometry, different path name: the "shape" reveal must not match this plan.
        val plainScene = scenePlan(
            icon("from-plain", "alpha", 4f, 20f),
            icon("to-plain", "alpha", 4f, 20f),
        )
        val animation = directionalFill("shape", DrawDirection.LEFT_TO_RIGHT)
        val renderer = MorphRenderer()

        val revealed = renderFrame(renderer, revealedScene, animation)
        val plain = renderFrame(renderer, plainScene, animation)
        val revealedAgain = renderFrame(renderer, revealedScene, animation)

        assertTrue(
            "the non-matching plan must paint the whole square, not inherit the previous " +
                "plan's half-painted reveal: revealed=${BitmapAsserts.paintedCount(revealed)}, " +
                "plain=${BitmapAsserts.paintedCount(plain)}",
            BitmapAsserts.paintedCount(plain) > BitmapAsserts.paintedCount(revealed),
        )
        assertEquals(
            "switching back to the first plan must restore its reveal",
            0f,
            BitmapAsserts.meanAbsDifference(revealed, revealedAgain),
            1e-6f,
        )
    }

    private companion object {
        const val FRAME = 96
    }
}
