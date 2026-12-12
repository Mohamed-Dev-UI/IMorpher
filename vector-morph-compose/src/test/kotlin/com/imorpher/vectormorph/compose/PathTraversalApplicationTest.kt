package com.imorpher.vectormorph.compose

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.vector.PathNode
import com.imorpher.vectormorph.core.animation.VectorAnimation as VectorAnimationSpec
import com.imorpher.vectormorph.core.model.DrawDirection
import com.imorpher.vectormorph.core.model.DrawMode
import com.imorpher.vectormorph.core.model.FallbackStrategy
import com.imorpher.vectormorph.core.model.MissingPathBehavior
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.PathStart
import com.imorpher.vectormorph.core.model.TimingMode
import com.imorpher.vectormorph.core.model.config.OrderingConfig
import com.imorpher.vectormorph.core.model.config.PairingConfig
import com.imorpher.vectormorph.core.model.effect.FillReveal
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Application probes for `FillReveal.PathTraversal` choreography: the fill boundary must obey
 * the configured timing mode and the custom start fraction. The old `directionTraversal`
 * policy is gone — stroke travel always honors its requested axis — so only the fill-side
 * parameters remain configuration-driven.
 *
 * Pixel probes run through the full [MorphVector] pipeline on the shared render harness.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PathTraversalApplicationTest {

    private lateinit var harness: RenderProbeHarness

    @Before
    fun setUp() {
        harness = RenderProbeHarness(Robolectric.buildActivity(ComponentActivity::class.java).setup().get())
    }

    /**
     * The FillPass PATH_TRAVERSAL arm must honor the configuration's timing: with a
     * two-contour missing path under BY_PATH each contour owns an equal-time slice
     * (long zigzag finishes; the tiny tail starts), while UNIFORM reveals the combined
     * arc uniformly.
     */
    @Test
    fun pathTraversalFillHonorsTimingMode() {
        val longContour = listOf(
            PathNode.MoveTo(2f, 2f), PathNode.LineTo(10f, 8f),
            PathNode.LineTo(2f, 14f), PathNode.LineTo(10f, 20f),
        )
        val shortContour = listOf(PathNode.MoveTo(16f, 3f), PathNode.LineTo(17.5f, 4.5f))
        val from = harness.filled("from")
        // BOTH contours concatenated into ONE path (one addPath = one path element; the
        // compiler splits subpaths into contours): the render site's per-contour spread
        // is the unit under test — separate path elements would plan two single-contour
        // pairs and bypass it.
        val to = harness.filled("to", longContour + shortContour)
        val common = MorphConfiguration(
            pairing = PairingConfig(
                fallback = FallbackStrategy.BEST_EFFORT,
                missingPath = MissingPathBehavior.DRAW,
            ),
            ordering = OrderingConfig(defaultFill = FillReveal.PathTraversal),
        )
        val uniform = harness.renderMorph(
            from, to, 0.6f,
            configuration = common.copy(ordering = common.ordering.copy(timing = TimingMode.UNIFORM)),
        )
        val byPath = harness.renderMorph(
            from, to, 0.6f,
            configuration = common.copy(ordering = common.ordering.copy(timing = TimingMode.BY_PATH)),
        )
        val delta = BitmapAsserts.meanAbsDifference(uniform, byPath)
        assertTrue(
            "PATH_TRAVERSAL fill must honor the timing mode (stale would be exactly 0; delta=$delta)",
            delta > 0.01f,
        )
    }

    /**
     * The FillPass PATH_TRAVERSAL arm must resolve the custom start fraction: a timeline
     * `draw(start = PathStart.CUSTOM)` steers the traversal choreography, so
     * `customStartAlignments["stroke"] = 0.5` starts the fill's reveal arc at the half-length
     * point instead of arc 0.
     */
    @Test
    fun pathTraversalFillHonorsCustomStartAlignments() {
        val anchorHook = listOf(
            PathNode.MoveTo(21f, 2f), PathNode.LineTo(6f, 6f),
            PathNode.LineTo(2f, 20f), PathNode.LineTo(21f, 21f),
        )
        val from = harness.filled("from")
        val to = harness.filled("to", anchorHook, pathNames = listOf("stroke"))
        val animation = VectorAnimationSpec {
            defaultEasing(LinearEasing)
            allPaths {
                drawProgress(
                    from = 0f, to = 1f, interval = 0f..1f,
                    mode = DrawMode.FORWARD, start = PathStart.CUSTOM,
                    direction = DrawDirection.AUTO,
                )
            }
        }
        val anchored = harness.renderMorph(
            from, to, 0.5f,
            configuration = MorphConfiguration(
                pairing = PairingConfig(
                    fallback = FallbackStrategy.BEST_EFFORT,
                    missingPath = MissingPathBehavior.DRAW,
                    customStartAlignments = mapOf("stroke" to 0.5f),
                ),
                ordering = OrderingConfig(defaultFill = FillReveal.PathTraversal),
            ),
            animation = animation,
        )
        val atZero = harness.renderMorph(
            from, to, 0.5f,
            configuration = MorphConfiguration(
                pairing = PairingConfig(
                    fallback = FallbackStrategy.BEST_EFFORT,
                    missingPath = MissingPathBehavior.DRAW,
                ),
                ordering = OrderingConfig(defaultFill = FillReveal.PathTraversal),
            ),
            animation = animation,
        )
        val delta = BitmapAsserts.meanAbsDifference(anchored, atZero)
        assertTrue(
            "PATH_TRAVERSAL fill must honor the custom start fraction (stale would be exactly 0; delta=$delta)",
            delta > 0.01f,
        )
    }
}
