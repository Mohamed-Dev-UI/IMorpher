package com.imorpher.vectormorph.compose

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.LinearEasing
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
 * Application probe for a custom pen anchor now carried by the effect itself:
 * [StrokeReveal.StrokeAnchor.Custom] names the normalized arc fraction directly, so no
 * configuration alignment map participates in stroke reveals.
 *
 * The fixture is an open chevron, so geometry alignment cannot contribute pixels: the
 * anchor comes from the effect alone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class DrawEffectAnchorApplicationTest {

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
    fun customAnchorOnTheEffectAnchorsThePen() {
        val frame = harness.renderMorph(
            chevronFrom, chevronTo, progress = 0.25f,
            animation = customAnchorDrawAnimation(),
        )
        assertLitRegion(frame, "StrokeAnchor.Custom(0.75) must paint the bottom-right tail")
    }

    // ------------------------------------------------------------------ harness

    /** The reveal animation the probe uses: forward draw from an explicit arc fraction. */
    private fun customAnchorDrawAnimation(): VectorAnimationSpec =
        VectorAnimationSpec {
            defaultEasing(LinearEasing)
            allPaths {
                draw(
                    StrokeReveal.AlongPath(
                        StrokeReveal.StrokeTravel.Forward,
                        StrokeReveal.StrokeAnchor.Custom(0.75f),
                    ),
                    interval = 0f..1f,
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
