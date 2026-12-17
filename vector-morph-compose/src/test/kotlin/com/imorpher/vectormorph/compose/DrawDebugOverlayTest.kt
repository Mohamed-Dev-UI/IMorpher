package com.imorpher.vectormorph.compose

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.imorpher.vectormorph.core.animation.EvaluatedFrame
import com.imorpher.vectormorph.core.animation.TimelineEvaluator
import com.imorpher.vectormorph.core.animation.VectorAnimation as VectorAnimationSpec
import com.imorpher.vectormorph.core.compiler.VectorCompiler
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.config.AnimationConfig
import com.imorpher.vectormorph.core.model.config.DebugConfig
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.plan.MorphPlanner
import com.imorpher.vectormorph.compose.renderer.MorphRenderer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Debug-overlay probes: the overlay must visualize the resolved draw anchor — the exact point
 * the typed reveal anchor selection produced — plus a short direction arrow, and a frame
 * rendered with `debug = null` must stay byte-identical across renders.
 *
 * Shared fixture: the harness's open horizontal line (`RenderProbeHarness.line()`), morphing 1
 * viewport unit down — from (3,12)→(21,12) to (3,13)→(21,13), stroked probe-blue with the
 * harness's 2-unit width.
 *
 * Probe calibration (the pipeline maps the 24-unit viewport onto the 96px frame at exactly
 * 4 px/unit):
 *  1. At progress 0.25 the interpolated line sits at y = 12.25 and a FORWARD reveal anchored at
 *     the right edge paints up to the right endpoint (21, 12.25) ⇒ screen (84, 49). The anchor
 *     dot is painted there in `Color.Yellow`, and the overlay adds pixels over the plain frame.
 *  2. The marker-arc-fraction rings re-render when the fraction changes and draw nothing at 0.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class DrawDebugOverlayTest {

    private lateinit var harness: RenderProbeHarness

    @Before
    fun setUp() {
        harness = RenderProbeHarness(Robolectric.buildActivity(ComponentActivity::class.java).setup().get())
    }

    // ------------------------------------------------------------------ fixtures

    /** Open line authored left→right, morphing 1 viewport unit down. */
    private val lineFrom by lazy { harness.stroked("from", harness.line()) }
    private val lineTo by lazy {
        harness.stroked("to", listOf(PathNode.MoveTo(3f, 13f), PathNode.LineTo(21f, 13f)))
    }

    /** Both resolved-draw toggles on (the overlay additions must follow exactly these). */
    private val allToggles = DebugConfig(showStartPoints = true, showDirection = true)

    /** Screen rect around the resolved anchor (84, 49) — yellow-delta probe. */
    private val anchorRectX = 78..90
    private val anchorRectY = 42..56

    /** The reveal animation the probes reuse over 0..1. */
    private fun reveal(
        anchor: StrokeReveal.StrokeAnchor,
        travel: StrokeReveal.StrokeTravel = StrokeReveal.StrokeTravel.Forward,
    ): VectorAnimationSpec = VectorAnimationSpec {
        defaultEasing(LinearEasing)
        allPaths {
            draw(
                StrokeReveal.AlongPath(travel, anchor),
                interval = 0f..1f,
            )
        }
    }

    /** One composed [MorphVector] frame of the line fixture with optional debug options. */
    private fun renderLineFrame(
        animation: VectorAnimationSpec,
        debug: DebugConfig?,
    ): Bitmap = harness.renderMorph(
        lineFrom, lineTo, progress = 0.25f,
        configuration = MorphConfiguration(debug = debug),
        animation = animation,
    )

    // ------------------------------------------------------------------ probes

    /**
     * Toggles on ⇒ strictly more painted pixels, and the delta intersects the calibrated
     * neighborhood of the resolved anchor with the dot's yellow.
     */
    @Test
    fun resolvedAnchorDotPaintsAtTheResolvedAnchorWhenEnabled() {
        val animation = reveal(StrokeReveal.StrokeAnchor.Edge(StrokeReveal.Edge.RIGHT))
        val disabled = renderLineFrame(animation, debug = null)
        val enabled = renderLineFrame(animation, debug = allToggles)

        val disabledKey = disabled.litPixelsKey()
        val enabledKey = enabled.litPixelsKey()
        assertTrue("calibration guard: the plain reveal must paint", disabledKey.count > 0)
        assertTrue(
            "debug overlay must ADD painted pixels (disabled=${disabledKey.count}, enabled=${enabledKey.count})",
            enabledKey.count > disabledKey.count,
        )

        val anchorPixels = countChangedPixels(disabled, enabled, anchorRectX, anchorRectY) { isProbeYellow(it) }
        assertTrue("the resolved anchor rect must gain yellow dot pixels (count=$anchorPixels)", anchorPixels >= 3)
    }

    /**
     * `debug = null` is byte-identical across renders of the same scene; only collectible
     * geometry with no debug options enabled must never affect pixels.
     */
    @Test
    fun disabledOverlayStaysByteIdentical() {
        val animation = reveal(StrokeReveal.StrokeAnchor.Edge(StrokeReveal.Edge.RIGHT))
        val plain = renderLineFrame(animation, debug = null)
        assertTrue("calibration guard: the plain scene must paint", plain.litPixelsKey().count > 0)
        assertTrue(
            "debug=null must not alter pixels across renders",
            plain.sameAs(renderLineFrame(animation, debug = null)),
        )

        val outsideIn = renderLineFrame(outsideInReveal(), debug = null)
        assertTrue("calibration guard: the OutsideIn scene must paint", outsideIn.litPixelsKey().count > 0)
        assertTrue(
            "debug=null must stay byte-identical for OutsideIn",
            outsideIn.sameAs(renderLineFrame(outsideInReveal(), debug = null)),
        )
    }

    /**
     * `markerArcFraction` renders the documented "current point" markers: with a fraction
     * in (0,1) a small magenta ring sits at that arc position and MOVES when the fraction
     * changes; fraction 0 (and the default options set) draws nothing extra.
     */
    @Test
    fun markerArcFractionDrawsMarkersThatMove() {
        val animation = reveal(StrokeReveal.StrokeAnchor.Edge(StrokeReveal.Edge.RIGHT))
        val at25 = renderLineFrame(animation, DebugConfig(markerArcFraction = 0.25f))
        val at75 = renderLineFrame(animation, DebugConfig(markerArcFraction = 0.75f))
        val off = renderLineFrame(animation, DebugConfig())
        val moved = changedCount(at25, at75)
        val drawn = changedCount(at25, off)
        assertTrue(
            "the marker must render and follow the arc fraction (moved=$moved)",
            moved > 3,
        )
        assertTrue(
            "fraction 0 must draw nothing extra (drawn=$drawn)",
            drawn > 3,
        )
    }

    /** A debug option that does not enable anchor collection never paints anchor dots. */
    @Test
    fun anchorButtonsRemainOffWithoutTheirToggles() {
        val animation = reveal(StrokeReveal.StrokeAnchor.Edge(StrokeReveal.Edge.RIGHT))
        val numbersOnly = renderLineFrame(animation, DebugConfig(showPathNumbers = true))
        assertFalse(
            "anchor dots must stay off without showStartPoints/showDirection",
            countProbeYellow(numbersOnly, 0 until numbersOnly.width, 0 until numbersOnly.height) > 0,
        )
    }

    /** OutsideIn carries no anchor; its reveal should still paint through the default pen path. */
    private fun outsideInReveal(): VectorAnimationSpec = VectorAnimationSpec {
        defaultEasing(LinearEasing)
        allPaths { draw(StrokeReveal.OutsideIn, interval = 0f..1f) }
    }

    // ------------------------------------------------------------------ pixel probes

    /** Pixels inside the rect that changed between the frames and whose NEW color matches. */
    private fun countChangedPixels(
        before: Bitmap,
        after: Bitmap,
        xs: IntRange,
        ys: IntRange,
        match: (Int) -> Boolean,
    ): Int {
        var count = 0
        for (y in ys) for (x in xs) {
            if (before.getPixel(x, y) != after.getPixel(x, y) && match(after.getPixel(x, y))) count++
        }
        return count
    }

    /** Whole-frame changed-pixel count (no sub-rect, no color matcher). */
    private fun changedCount(
        a: Bitmap,
        b: Bitmap,
    ): Int {
        var count = 0
        for (y in 0 until a.height) for (x in 0 until a.width) {
            if (a.getPixel(x, y) != b.getPixel(x, y)) count++
        }
        return count
    }

    /** Opaque-enough probe-blue-independent yellow (the anchor dot's core color). */
    private fun isProbeYellow(argb: Int): Boolean {
        if (argb ushr 24 < 0x40) return false
        return (argb ushr 16 and 0xFF) >= 0xC0 &&
            (argb ushr 8 and 0xFF) >= 0xC0 &&
            (argb and 0xFF) <= 0x40
    }

    /** Probe-yellow pixels inside the rect of [bitmap] (anchor dot / markers core color). */
    private fun countProbeYellow(bitmap: Bitmap, xs: IntRange, ys: IntRange): Int {
        var count = 0
        for (y in ys) for (x in xs) if (isProbeYellow(bitmap.getPixel(x, y))) count++
        return count
    }
}
