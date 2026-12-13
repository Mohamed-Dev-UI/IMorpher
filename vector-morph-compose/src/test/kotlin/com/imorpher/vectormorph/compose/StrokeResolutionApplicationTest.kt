package com.imorpher.vectormorph.compose

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.imorpher.vectormorph.core.animation.EvaluatedFrame
import com.imorpher.vectormorph.core.animation.TimelineEvaluator
import com.imorpher.vectormorph.core.animation.VectorAnimation as VectorAnimationSpec
import com.imorpher.vectormorph.core.compiler.VectorCompiler
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.config.customNames
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.plan.MorphPlanner
import com.imorpher.vectormorph.core.reveal.DrawResolutionWarning
import com.imorpher.vectormorph.compose.renderer.MorphRenderer
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Application probes for stroke anchor resolution: the stroke reveal must anchor through
 * [com.imorpher.vectormorph.core.reveal.DirectionMath.resolve].
 *
 * The typed effect vocabulary makes the old start/direction contradictions unrepresentable
 * (`StrokeAnchor` is one value, not two that can disagree), so these probes pin the
 * surviving contract: an explicit corner anchors its own region, the effect-less default pen
 * anchors top-left, and `OutsideIn` carries no anchor and reports that through the
 * renderer's warning seam.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class StrokeResolutionApplicationTest {

    private lateinit var harness: RenderProbeHarness

    @Before
    fun setUp() {
        harness = RenderProbeHarness(Robolectric.buildActivity(ComponentActivity::class.java).setup().get())
    }

    // ------------------------------------------------------------------ fixtures

    /**
     * Open shoulder polyline: right-shoulder (21,3) → elbow (14,3) → down-left to (3,20).
     * The bounding box's top-right corner lands EXACTLY on the authored arc-0 vertex, so an
     * explicit [StrokeReveal.StrokeAnchor.Corner] `TOP_RIGHT` anchor resolves to literal
     * arc 0 unambiguously (d=0 sample) and the 15% reveal hugs the top-right stretch.
     */
    private val shoulderFrom by lazy {
        harness.stroked("from", listOf(PathNode.MoveTo(21f, 3f), PathNode.LineTo(14f, 3f), PathNode.LineTo(3f, 20f)))
    }
    private val shoulderTo by lazy {
        harness.stroked("to", listOf(PathNode.MoveTo(21f, 4f), PathNode.LineTo(14f, 4f), PathNode.LineTo(3f, 21f)))
    }

    /** Open chevron (left foot (4,18) → apex (12,6) → right foot (20,18)). */
    private val chevronFrom by lazy {
        harness.stroked("from", listOf(PathNode.MoveTo(4f, 18f), PathNode.LineTo(12f, 6f), PathNode.LineTo(20f, 18f)))
    }
    private val chevronTo by lazy {
        harness.stroked("to", listOf(PathNode.MoveTo(4f, 20f), PathNode.LineTo(12f, 8f), PathNode.LineTo(20f, 20f)))
    }

    /**
     * Open diagonal authored bottom-right → top-left: arc 0 sits at (21, 21) while the
     * bounding box's top-left corner lies exactly ON an interior vertex (3, 3), so the
     * default (top-left) pen must light the top-left half at low reveal progress.
     */
    private val diagonalFrom by lazy {
        harness.stroked("from", listOf(PathNode.MoveTo(21f, 21f), PathNode.LineTo(3f, 3f), PathNode.LineTo(12f, 8f)))
    }
    private val diagonalTo by lazy {
        harness.stroked("to", listOf(PathNode.MoveTo(21f, 19f), PathNode.LineTo(4f, 2f), PathNode.LineTo(13f, 9f)))
    }

    // ------------------------------------------------------------------ probes

    /** An explicit corner anchor lights its own region. */
    @Test
    fun explicitCornerAnchorLightsItsRegion() {
        val frame = revealed(
            shoulderFrom, shoulderTo, t = 0.15f,
            animation = revealAnimation(
                StrokeReveal.AlongPath(
                    StrokeReveal.StrokeTravel.Forward,
                    StrokeReveal.StrokeAnchor.Corner(StrokeReveal.Corner.TOP_RIGHT),
                ),
            ),
        )
        val key = frame.litPixelsKey()
        assertTrue("TOP_RIGHT anchor must paint pixels at t=0.15", key.count > 0)
        assertTrue(
            "explicit TOP_RIGHT must light the right side: centroidX=${key.centroidX}",
            key.centroidX > 0.65f,
        )
    }

    /** The effect-less default pen keeps the top-left anchor mid-reveal. */
    @Test
    fun defaultPenAnchorsTopLeft() {
        val frame = ProbeFrame(
            harness.renderMorph(diagonalFrom, diagonalTo, 0.15f, animation = defaultDrawAnimation()),
        )
        val key = frame.litPixelsKey()
        assertTrue("default reveal must paint pixels at t=0.15", key.count > 0)
        assertTrue(
            "default pen must anchor the top-left region: centroid (${key.centroidX}, ${key.centroidY})",
            key.centroidX < 0.5f && key.centroidY < 0.5f,
        )
    }

    /** `OutsideIn` carries no anchor and reports the anchorless mode through the seam. */
    @Test
    fun outsideInHasNoAnchorAndWarns() {
        // Rendered through a locally owned MorphRenderer (see renderViaMorphRenderer) so the
        // per-frame warnings collector is observable; pixels still come from the real render.
        val frame = renderViaMorphRenderer(
            chevronFrom, chevronTo, t = 0.3f,
            animation = revealAnimation(StrokeReveal.OutsideIn),
        )
        assertTrue("OUTSIDE_IN must paint pixels", frame.litPixelsKey().count > 0)
        assertTrue(
            "OUTSIDE_IN must deliver ANCHOR_IGNORED_BY_MODE",
            DrawResolutionWarning.ANCHOR_IGNORED_BY_MODE in frame.warnings,
        )
    }

    // ------------------------------------------------------------------ harness

    /** One [MorphVector] frame + its lit-pixel fingerprint. */
    private data class ProbeFrame(
        private val bitmap: Bitmap,
        /** Draw-resolution warnings observed while rendering (direct route only). */
        val warnings: List<DrawResolutionWarning> = emptyList(),
    ) {
        fun litPixelsKey(): LitPixelsKey = bitmap.litPixelsKey()

        fun sameAs(other: ProbeFrame): Boolean = bitmap.sameAs(other.bitmap)
    }

    private fun revealed(
        from: androidx.compose.ui.graphics.vector.ImageVector,
        to: androidx.compose.ui.graphics.vector.ImageVector,
        t: Float,
        animation: VectorAnimationSpec,
    ): ProbeFrame = ProbeFrame(harness.renderMorph(from, to, t, animation = animation))

    /** Plain draw progress with no typed effect: the renderer's default pen applies. */
    private fun defaultDrawAnimation(): VectorAnimationSpec = VectorAnimationSpec {
        defaultEasing(LinearEasing)
        allPaths { drawProgress(from = 0f, to = 1f, interval = 0f..1f) }
    }

    private fun revealAnimation(effect: StrokeReveal): VectorAnimationSpec =
        VectorAnimationSpec {
            defaultEasing(LinearEasing)
            allPaths { draw(effect, from = 0f, to = 1f, interval = 0f..1f) }
        }

    /**
     * Pin through a locally owned [MorphRenderer] rendered onto a canvas, so the per-frame
     * warnings collector is readable.
     *
     * NOTE: this mirrors the evaluator plumbing the [MorphVector] composition performs
     * (plan → [TimelineEvaluator] → [MorphRenderer] with the same [MorphConfiguration]).
     * If the composition path gains evaluator/renderer parameters, keep this helper in
     * step so the direct-render route stays a faithful pixel mirror.
     */
    private fun renderViaMorphRenderer(
        from: androidx.compose.ui.graphics.vector.ImageVector,
        to: androidx.compose.ui.graphics.vector.ImageVector,
        t: Float,
        animation: VectorAnimationSpec,
    ): ProbeFrame {
        val config = MorphConfiguration(animation = com.imorpher.vectormorph.core.model.config.AnimationConfig(animation))
        val preparedFrom = VectorCompiler.compile(from)
        val preparedTo = VectorCompiler.compile(to)
        val plan = MorphPlanner.plan(preparedFrom, preparedTo, config.copy(animation = null))
        val frame = EvaluatedFrame(plan)
        TimelineEvaluator(
            animation = animation,
            plan = plan,
            colorSpace = config.paint.colorSpace,
            staggerDelay = animation.staggerDelay,
            staggerOrder = animation.staggerOrder,
            customDrawOrder = config.ordering.paintOrder.customNames(),
            timingMode = config.ordering.timing,
        ).evaluate(t, frame)
        val bitmap = Bitmap.createBitmap(harness.framePx, harness.framePx, Bitmap.Config.ARGB_8888)
        val androidCanvas = android.graphics.Canvas(bitmap)
        val renderer = MorphRenderer()
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(androidCanvas), Size(harness.framePx.toFloat(), harness.framePx.toFloat())) {
            renderer.render(this, plan, frame, t, config)
        }
        return ProbeFrame(bitmap, renderer.frameDrawWarnings())
    }
}
