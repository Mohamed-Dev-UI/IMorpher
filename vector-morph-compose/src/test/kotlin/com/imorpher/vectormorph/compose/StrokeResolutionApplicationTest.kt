package com.imorpher.vectormorph.compose

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import com.imorpher.vectormorph.core.animation.VectorAnimation as VectorAnimationSpec
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Application probes for typed stroke anchor resolution.
 *
 * `StrokeAnchor` is one value rather than a start/direction pair, so the probes pin the
 * surviving contract: an explicit corner anchor lights its own region, the effect-less
 * default pen anchors top-left mid-reveal, and `OutsideIn` paints its inward travel.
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
        val key = revealed(
            shoulderFrom, shoulderTo, t = 0.15f,
            animation = revealAnimation(
                StrokeReveal.AlongPath(
                    StrokeReveal.StrokeTravel.Forward,
                    StrokeReveal.StrokeAnchor.Corner(StrokeReveal.Corner.TOP_RIGHT),
                ),
            ),
        ).litPixelsKey()
        assertTrue("TOP_RIGHT anchor must paint pixels at t=0.15", key.count > 0)
        assertTrue(
            "explicit TOP_RIGHT must light the right side: centroidX=${key.centroidX}",
            key.centroidX > 0.65f,
        )
    }

    /** The effect-less default pen keeps the top-left anchor mid-reveal. */
    @Test
    fun defaultPenAnchorsTopLeft() {
        val key = harness.renderMorph(diagonalFrom, diagonalTo, 0.15f, animation = defaultDrawAnimation())
            .litPixelsKey()
        assertTrue("default reveal must paint pixels at t=0.15", key.count > 0)
        assertTrue(
            "default pen must anchor the top-left region: centroid (${key.centroidX}, ${key.centroidY})",
            key.centroidX < 0.5f && key.centroidY < 0.5f,
        )
    }

    /** `OutsideIn` paints its inward-growing reveal from both ends. */
    @Test
    fun outsideInPaintsItsReveal() {
        val key = revealed(
            chevronFrom, chevronTo, t = 0.3f,
            animation = revealAnimation(StrokeReveal.OutsideIn),
        ).litPixelsKey()
        assertTrue("OutsideIn must paint pixels", key.count > 0)
    }

    // ------------------------------------------------------------------ harness

    private class ProbeFrame(private val bitmap: Bitmap) {
        fun litPixelsKey(): LitPixelsKey = bitmap.litPixelsKey()
    }

    private fun revealed(
        from: ImageVector,
        to: ImageVector,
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
}
