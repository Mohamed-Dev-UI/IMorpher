package com.imorpher.vectormorph.core.animation

import androidx.compose.animation.core.LinearEasing
import com.imorpher.vectormorph.core.model.effect.ClipAxis
import com.imorpher.vectormorph.core.model.effect.ClipReveal
import com.imorpher.vectormorph.core.model.effect.FillAxis
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Shape pins for the effect-typed reveals: every reveal property compiles exactly the
 * effect family its renderer consumes, and fill tracks carry no stroke-only travel.
 */
class RevealTypeShapeTest {

    @Test
    fun fillCompilesAFillReveal() {
        val anim = VectorAnimation {
            defaultEasing(LinearEasing)
            allPaths { fill(FillReveal.Linear(FillAxis.BOTTOM_TO_TOP)) }
        }
        val reveal = anim.tracks.first { it.prop == PropKey.FILL_PROGRESS }.segments.single().reveal
        assertTrue(reveal is FillReveal)
    }

    @Test
    fun strokeRevealCompilesAStrokeReveal() {
        val anim = VectorAnimation {
            defaultEasing(LinearEasing)
            path("p") {
                strokeReveal(
                    StrokeReveal.AlongPath(
                        StrokeReveal.StrokeTravel.Reverse,
                        StrokeReveal.StrokeAnchor.Corner(StrokeReveal.Corner.BOTTOM_LEFT),
                    ),
                )
            }
        }
        val reveal = anim.tracks.first { it.prop == PropKey.DRAW_PROGRESS }.segments.single().reveal
        assertTrue(reveal is StrokeReveal)
    }

    @Test
    fun clipRevealCompilesAClipReveal() {
        val anim = VectorAnimation {
            defaultEasing(LinearEasing)
            allPaths { clipReveal(ClipReveal(ClipAxis.LEFT_TO_RIGHT)) }
        }
        val reveal = anim.tracks.first { it.prop == PropKey.CLIP_PROGRESS }.segments.single().reveal
        assertTrue(reveal is ClipReveal)
    }

    @Test
    fun fillTrackCarriesNoStrokeEffect() {
        // Structural assertion: a fill reveal is never a stroke reveal.
        val anim = VectorAnimation {
            defaultEasing(LinearEasing)
            allPaths { fill(FillReveal.Fade) }
        }
        val reveal = anim.tracks.first { it.prop == PropKey.FILL_PROGRESS }.segments.single().reveal
        assertFalse(reveal is StrokeReveal)
    }
}
