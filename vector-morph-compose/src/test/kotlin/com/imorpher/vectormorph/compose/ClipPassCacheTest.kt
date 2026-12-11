package com.imorpher.vectormorph.compose

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Size
import com.imorpher.vectormorph.core.compiler.VectorCompiler
import com.imorpher.vectormorph.core.geometry.ContourData
import com.imorpher.vectormorph.core.model.DrawDirection
import com.imorpher.vectormorph.core.plan.MorphPlanner
import com.imorpher.vectormorph.compose.renderer.ClipPass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Regression test for interpolated group-clip masks.
 *
 * [ClipPass.contoursFor] builds fresh [ContourData] instances every mid-morph frame. Those
 * must never be handed to the renderer's identity-keyed static path cache: a looping
 * animation would add one cached path per clip contour per frame, growing without bound.
 * The masks are prebuilt into reusable per-pair paths instead, so the static cache is only
 * ever consulted for the stable endpoint contours.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ClipPassCacheTest {

    @Test
    fun interpolatedClipMasksNeverEnterTheStaticIdentityCache() {
        val from = clipped("from", 0f, 8f)
        val to = clipped("to", 4f, 20f)
        val plan = MorphPlanner.plan(VectorCompiler.compile(from), VectorCompiler.compile(to))
        val pair = plan.pairs.firstOrNull { it.clipPairs.isNotEmpty() }
        assertTrue("fixture must produce aligned clip pairs", pair != null)
        val fromPath = requireNotNull(pair!!.fromPath)
        val toPath = requireNotNull(pair.toPath)

        // The renderer's static cache is identity-keyed; count how often a transient
        // interpolated contour would be routed through it.
        var staticCacheLookups = 0
        val clips = ClipPass(
            pathOf = { contour ->
                staticCacheLookups++
                pathFor(contour)
            },
            appendContour = { path, contour -> appendContour(path, contour) },
        )

        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(android.graphics.Canvas(bitmap))
        val drawScope = CanvasDrawScope()

        // Simulate a long looping clip morph: many frames, each with fresh interpolated
        // contours, and the several withClipReveal calls a fill+stroke pair performs.
        for (frame in 0 until 60) {
            clips.onFrameStart()
            val morphT = 0.1f + frame * 0.01f
            val contours = clips.contoursFor(pair, fromPath, toPath, morphT)
            drawScope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(24f, 24f)) {
                repeat(3) {
                    clips.withClipReveal(this, contours, 0.5f, DrawDirection.AUTO) {
                        drawRect(Color.Black)
                    }
                }
            }
        }

        assertEquals(
            "interpolated clip contours must be prebuilt into reusable masks, not looked up " +
                "in the identity-keyed static cache",
            0,
            staticCacheLookups,
        )
    }

    @Test
    fun endpointClipContoursStillUseTheStaticCache() {
        val from = clipped("from", 0f, 8f)
        val to = clipped("to", 4f, 20f)
        val plan = MorphPlanner.plan(VectorCompiler.compile(from), VectorCompiler.compile(to))
        val pair = plan.pairs.firstOrNull { it.clipPairs.isNotEmpty() }
        assertTrue("fixture must produce aligned clip pairs", pair != null)
        val fromPath = requireNotNull(pair!!.fromPath)
        val toPath = requireNotNull(pair.toPath)

        var staticCacheLookups = 0
        val clips = ClipPass(
            pathOf = { contour ->
                staticCacheLookups++
                pathFor(contour)
            },
            appendContour = { path, contour -> appendContour(path, contour) },
        )

        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(android.graphics.Canvas(bitmap))
        val drawScope = CanvasDrawScope()

        for (morphT in listOf(0f, 1f)) {
            clips.onFrameStart()
            val contours = clips.contoursFor(pair, fromPath, toPath, morphT)
            drawScope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(24f, 24f)) {
                clips.withClipReveal(this, contours, 0.5f, DrawDirection.AUTO) {
                    drawRect(Color.Black)
                }
            }
        }

        // Endpoint frames keep the historical static-cache route (the renderer memoizes the
        // built path by ContourData identity); only transient mid-morph contours bypass it.
        assertTrue(
            "endpoint clip contours must still be resolved through the static cache: " +
                "$staticCacheLookups lookups",
            staticCacheLookups > 0,
        )
    }

    // ------------------------------------------------------------------ helpers

    private fun clipped(name: String, x0: Float, x1: Float): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addGroup(clipPathData = band(x0, x1))
            addPath(pathData = band(0f, 24f), fill = SolidColor(Color.Black), name = "body")
            clearGroup()
        }.build()

    private fun band(x0: Float, x1: Float): List<PathNode> = listOf(
        PathNode.MoveTo(x0, 0f),
        PathNode.LineTo(x1, 0f),
        PathNode.LineTo(x1, 24f),
        PathNode.LineTo(x0, 24f),
        PathNode.Close,
    )

    private fun pathFor(contour: ContourData): Path = Path().also { appendContour(it, contour) }

    private fun appendContour(path: Path, contour: ContourData) {
        val segs = contour.segments
        if (segs.isEmpty()) return
        path.moveTo(segs[0].x0, segs[0].y0)
        for (s in segs) {
            path.cubicTo(s.x1, s.y1, s.x2, s.y2, s.x3, s.y3)
        }
        if (contour.closed) path.close()
    }
}
