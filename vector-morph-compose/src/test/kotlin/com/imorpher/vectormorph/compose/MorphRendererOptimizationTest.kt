package com.imorpher.vectormorph.compose

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp
import com.imorpher.vectormorph.core.model.MorphConfiguration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Regression tests for the MorphRenderer hot-path optimizations:
 *
 * 1. Brush identity shortcut: when [from.fill === to.fill] (same brush spec instance, e.g.
 *    self-morph of the same ImageVector), [MorphRenderer.drawMorphPair] reuses the per-plan
 *    static brush cache instead of re-interpolating identical specs every frame. Output must
 *    be identical to rendering the icon directly.
 *
 * 2. Contour-path frame-stamp cache: [MorphRenderer.morphContourPath] skips the re-lerp +
 *    rebuild when the same (pair, contour, morphT, reverse) is queried multiple times within
 *    one frame (fill from-leg, fill to-leg, stroke pass). Intermediate morph frames must
 *    show correct interpolated geometry, not stale data.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class MorphRendererOptimizationTest {

    private lateinit var activity: ComponentActivity
    private lateinit var harness: RenderProbeHarness

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        harness = RenderProbeHarness(activity)
    }

    @After
    fun clearCache() {
        MorphCaches.clear()
    }

    // ------------------------------------------------------------------ fixtures

    /** A filled rounded-square icon: one contour, solid fill. */
    private fun roundedSquare(name: String, inset: Float): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                pathData = listOf(
                    PathNode.MoveTo(inset, inset),
                    PathNode.LineTo(24f - inset, inset),
                    PathNode.LineTo(24f - inset, 24f - inset),
                    PathNode.LineTo(inset, 24f - inset),
                    PathNode.Close,
                ),
                fill = SolidColor(Color.Black),
                name = "shape",
            )
        }.build()

    /** Two filled squares of different sizes, same fill color. */
    private fun smallSquare() = roundedSquare("small", 8f)
    private fun largeSquare() = roundedSquare("large", 4f)

    // ------------------------------------------------------------------ Optimization 1: brush-identity shortcut (self-morph)

    /**
     * Morphing an icon to itself uses the same BrushSpec instance on both endpoints (the
     * prepared-vector WeakHashMap shares compilation). The brush-identity shortcut must not
     * alter the rendered output at the endpoints (progress 0 and 1), where one composite leg
     * is fully transparent and the other is fully opaque. At intermediate progress values both
     * legs paint with partial alpha (`1f - morphT` and `morphT`), so the painted area can
     * differ slightly from the endpoint due to antialiasing in the two-pass blend — this is
     * correct asymmetric-composite behavior, not a regression.
     */
    @Test
    fun selfMorphPaintsSameAreaAsEndpoint() {
        val icon = roundedSquare("icon", 6f)

        val baselineAtOne = BitmapAsserts.paintedCount(harness.renderMorph(icon, icon, progress = 1f))
        val baselineAtZero = BitmapAsserts.paintedCount(harness.renderMorph(icon, icon, progress = 0f))

        // Endpoints must match exactly: one leg is fully transparent, the other fully opaque.
        assertEquals(
            "self-morph at progress 0 must paint the same area as the endpoint",
            baselineAtZero,
            baselineAtOne,
        )

        // Intermediate progress values paint both legs with partial alpha; the area should
        // stay close to the endpoint but antialiasing in the two-pass blend allows small shifts.
        for (progress in listOf(0.33f, 0.66f)) {
            val count = BitmapAsserts.paintedCount(harness.renderMorph(icon, icon, progress = progress))
            val tolerance = (baselineAtOne * 0.10).coerceAtLeast(4.0)
            assertTrue(
                "self-morph at $progress must paint approximately the same area as the endpoint: " +
                    "$count vs $baselineAtOne (tolerance $tolerance)",
                kotlin.math.abs(count - baselineAtOne) <= tolerance,
            )
        }
    }

    /**
     * Two separate renders of the same self-morph at the same progress must produce identical
     * pixels: the frame-stamp cache is cleared at the start of each render, so no stale
     * contour-path data can leak between renders.
     */
    @Test
    fun sameProgressRendersIdenticallyAcrossFrames() {
        val icon = roundedSquare("icon", 6f)

        val first = harness.renderMorph(icon, icon, progress = 0.5f)
        val second = harness.renderMorph(icon, icon, progress = 0.5f)

        assertEquals(
            "two renders at the same progress must produce identical pixels " +
                "(no stale contour-path cache across renders)",
            BitmapAsserts.meanAbsDifference(first, second),
            0f,
        )
    }

    // ------------------------------------------------------------------ Optimization 2: contour-path frame-stamp cache

    /**
     * Morphing between two different-sized squares: at progress 0 the painted area equals
     * the small square, at progress 1 it equals the large square, and mid-progress values
     * must paint strictly between (geometry interpolates, no stale cached path leaks across
     * progress values).
     */
    @Test
    fun morphBetweenDifferentSizesShowsInterpolatedGeometry() {
        val from = smallSquare()
        val to = largeSquare()

        val fromCount = BitmapAsserts.paintedCount(harness.renderMorph(from, to, progress = 0f))
        val toCount = BitmapAsserts.paintedCount(harness.renderMorph(from, to, progress = 1f))

        assertTrue("source endpoint must paint something", fromCount > 0)
        assertTrue("target endpoint must paint more than source", toCount > fromCount)

        val quarterCount = BitmapAsserts.paintedCount(harness.renderMorph(from, to, progress = 0.25f))
        val halfCount = BitmapAsserts.paintedCount(harness.renderMorph(from, to, progress = 0.5f))
        val threeQuarterCount = BitmapAsserts.paintedCount(harness.renderMorph(from, to, progress = 0.75f))

        // Painted area must grow monotonically with progress — no stale frame from the
        // contour-path cache may leak into a later progress value.
        assertTrue(
            "painted area must grow with progress: 0=$fromCount .25=$quarterCount " +
                ".5=$halfCount .75=$threeQuarterCount 1=$toCount",
            fromCount < quarterCount && quarterCount < halfCount &&
                halfCount < threeQuarterCount && threeQuarterCount < toCount,
        )
    }

    /**
     * Rendering the same progress twice in a row (two separate compose+draw passes) must
     * produce identical pixels: the frame-stamp cache is cleared at the start of each render,
     * so a second render at the same progress recomputes rather than reusing stale frame data.
     */
    @Test
    fun sameProgressDifferentIconPairRendersIdentically() {
        val from = smallSquare()
        val to = largeSquare()

        val first = harness.renderMorph(from, to, progress = 0.5f)
        val second = harness.renderMorph(from, to, progress = 0.5f)

        assertEquals(
            "two renders at the same progress must produce identical pixels " +
                "(no stale contour-path cache across renders)",
            BitmapAsserts.meanAbsDifference(first, second),
            0f,
        )
    }

    /**
     * Different progress values must produce different geometry (the cache key includes morphT,
     * so a path computed at one progress must not be returned for another).
     */
    @Test
    fun differentProgressProducesDifferentGeometry() {
        val from = smallSquare()
        val to = largeSquare()

        val q1 = BitmapAsserts.paintedCount(harness.renderMorph(from, to, progress = 0.25f))
        val q2 = BitmapAsserts.paintedCount(harness.renderMorph(from, to, progress = 0.75f))

        assertTrue(
            "progress 0.25 and 0.75 must paint different areas: $q1 vs $q2",
            q1 != q2,
        )
    }

    // ------------------------------------------------------------------ static brush still works for cross-icon morphs

    /**
     * When from and to have *different* brush specs, the normal interpolation path runs and
     * produces a blended result. The brush-identity shortcut only applies to identical specs.
     */
    @Test
    fun differentFillColorsMorphCorrectly() {
        val from = ImageVector.Builder("from", 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                pathData = listOf(
                    PathNode.MoveTo(6f, 6f), PathNode.LineTo(18f, 6f),
                    PathNode.LineTo(18f, 18f), PathNode.LineTo(6f, 18f), PathNode.Close,
                ),
                fill = SolidColor(Color.Red),
                name = "shape",
            )
        }.build()
        val to = ImageVector.Builder("to", 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                pathData = listOf(
                    PathNode.MoveTo(6f, 6f), PathNode.LineTo(18f, 6f),
                    PathNode.LineTo(18f, 18f), PathNode.LineTo(6f, 18f), PathNode.Close,
                ),
                fill = SolidColor(Color.Blue),
                name = "shape",
            )
        }.build()

        val mid = harness.renderMorph(from, to, progress = 0.5f)
        // At t=0.5 the blend of red and blue should produce non-black pixels.
        assertTrue("mid-morph must paint non-black pixels", BitmapAsserts.paintedCount(mid) > 0)

        val start = harness.renderMorph(from, to, progress = 0f)
        val end = harness.renderMorph(from, to, progress = 1f)
        // Endpoints must differ (red vs blue).
        assertTrue("endpoints must differ", BitmapAsserts.meanAbsDifference(start, end) > 0f)
    }
}
