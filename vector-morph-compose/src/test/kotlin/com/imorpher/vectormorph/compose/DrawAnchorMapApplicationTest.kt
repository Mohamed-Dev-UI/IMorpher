package com.imorpher.vectormorph.compose

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.vector.PathNode
import com.imorpher.vectormorph.core.animation.VectorAnimation as VectorAnimationSpec
import com.imorpher.vectormorph.core.model.DrawDirection
import com.imorpher.vectormorph.core.model.DrawMode
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.PathStart
import com.imorpher.vectormorph.core.model.StartPointStrategy
import com.imorpher.vectormorph.core.model.config.PairingConfig
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Application probe for a custom pen anchor: [PairingConfig.customStartAlignments] is the one
 * start-fraction map left in the composed configuration. The old `customDrawAnchors` /
 * `customStartOffsets` split is gone; a `PathStart.CUSTOM` reveal resolves its anchor from the
 * alignment map until pen anchors move fully into `StrokeReveal.AlongPath` (Task 6).
 *
 * The fixture is an open chevron, so `StartPointStrategy.CUSTOM` performs no geometry rotation:
 * the pixels show the pen anchor alone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class DrawAnchorMapApplicationTest {

    private lateinit var harness: RenderProbeHarness

    /** Minimum painted pixels before a centroid is trusted. */
    private val minPainted = 50

    @Before
    fun setUp() {
        harness = RenderProbeHarness(Robolectric.buildActivity(ComponentActivity::class.java).setup().get())
    }

    /**
     * Open chevron (left foot (4,18) → apex (12,6) → right foot (20,18)) with the stroke path
     * named "p". Anchor 0.75 at progress 0.25 lights the final arc quarter (bottom-right).
     */
    private val chevronFrom by lazy {
        harness.stroked(
            "p-vector",
            listOf(PathNode.MoveTo(4f, 18f), PathNode.LineTo(12f, 6f), PathNode.LineTo(20f, 18f)),
            pathName = "p",
        )
    }
    private val chevronTo by lazy {
        harness.stroked(
            "p-vector",
            listOf(PathNode.MoveTo(4f, 20f), PathNode.LineTo(12f, 8f), PathNode.LineTo(20f, 20f)),
            pathName = "p",
        )
    }

    @Test
    fun customStartAlignmentAnchorsThePen() {
        val frame = harness.renderMorph(
            chevronFrom, chevronTo, progress = 0.25f,
            configuration = MorphConfiguration(
                pairing = PairingConfig(
                    startPoint = StartPointStrategy.CUSTOM,
                    customStartAlignments = mapOf("p" to 0.75f),
                ),
            ),
            animation = customStartDrawAnimation(),
        )
        assertLitRegion(frame, "customStartAlignments=0.75 must paint the bottom-right tail")
    }

    // ------------------------------------------------------------------ harness

    /** The reveal animation the probe uses: FORWARD draw with `PathStart.CUSTOM`. */
    private fun customStartDrawAnimation(): VectorAnimationSpec =
        VectorAnimationSpec {
            defaultEasing(LinearEasing)
            allPaths {
                drawProgress(
                    from = 0f, to = 1f, interval = 0f..1f,
                    mode = DrawMode.FORWARD, start = PathStart.CUSTOM, direction = DrawDirection.AUTO,
                )
            }
        }

    /** Lit pixels must sit in the arc-0.75 region (bottom-right foot) with a painted guard. */
    private fun assertLitRegion(bitmap: android.graphics.Bitmap, message: String) {
        val key = bitmap.litPixelsKey()
        assertTrue("$message (painted ${key.count})", key.count >= minPainted)
        assertTrue(
            "$message: centroid (${key.centroidX}, ${key.centroidY})",
            key.centroidX > 0.62f && key.centroidY > 0.55f,
        )
    }
}
