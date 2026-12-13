package com.imorpher.vectormorph.core.animation

import androidx.compose.animation.core.LinearEasing
import com.imorpher.vectormorph.core.model.effect.ClipAxis
import com.imorpher.vectormorph.core.model.effect.ClipReveal
import com.imorpher.vectormorph.core.model.effect.FillAxis
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.MorphEffect
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Effect-typed timeline DSL: each reveal carries its own typed payload — a fill reveal
 * names its own axis (no stroke direction inheritance), stroke reveals carry travel +
 * anchor, clip reveals carry their own axis. No direction-inheritance channel exists.
 */
class VectorAnimationBuilderEffectTest {

    @Test
    fun fillRevealCarriesItsOwnAxis() {
        val anim = VectorAnimation {
            defaultEasing(LinearEasing)
            path("fill") {
                fill(FillReveal.Linear(FillAxis.TOP_LEFT_TO_BOTTOM_RIGHT), interval = 0f..1f)
            }
        }
        val reveal = anim.revealsFor(AnimationTarget.Path("fill"), PropKey.FILL_PROGRESS)
            .firstOrNull()
        assertNotNull(reveal)
        assertTrue(reveal is FillReveal.Linear)
        assertEquals(FillAxis.TOP_LEFT_TO_BOTTOM_RIGHT, (reveal as FillReveal.Linear).axis)
    }

    @Test
    fun fillRevealHasNoDirectionField() {
        // A fill reveal expresses axis/sweep, never a DrawDirection. There is no
        // direction-inheritance channel from a sibling stroke track.
        val anim = VectorAnimation {
            defaultEasing(LinearEasing)
            path("outline") {
                strokeReveal(
                    StrokeReveal.AlongPath(StrokeReveal.StrokeTravel.Forward, StrokeReveal.StrokeAnchor.Start),
                    interval = 0f..0.5f,
                )
                fill(FillReveal.Linear(FillAxis.TOP_TO_BOTTOM), interval = 0.4f..1f)
            }
        }
        val fill = anim.revealsFor(AnimationTarget.Path("outline"), PropKey.FILL_PROGRESS)
            .firstOrNull()
        assertNotNull(fill)
        assertTrue(fill is FillReveal.Linear)
        assertEquals(FillAxis.TOP_TO_BOTTOM, (fill as FillReveal.Linear).axis)
    }

    @Test
    fun strokeRevealCarriesTravelAndAnchor() {
        val anim = VectorAnimation {
            defaultEasing(LinearEasing)
            path("outline") {
                strokeReveal(
                    StrokeReveal.AlongPath(StrokeReveal.StrokeTravel.Reverse, StrokeReveal.StrokeAnchor.Corner(StrokeReveal.Corner.TOP_RIGHT)),
                    interval = 0f..1f,
                )
            }
        }
        val reveal = anim.revealsFor(AnimationTarget.Path("outline"), PropKey.DRAW_PROGRESS)
            .firstOrNull()
        assertNotNull(reveal)
        assertTrue(reveal is StrokeReveal.AlongPath)
        val along = reveal as StrokeReveal.AlongPath
        assertEquals(StrokeReveal.StrokeTravel.Reverse, along.travel)
        assertEquals(StrokeReveal.StrokeAnchor.Corner(StrokeReveal.Corner.TOP_RIGHT), along.anchor)
    }

    @Test
    fun clipRevealCarriesItsOwnAxis() {
        val anim = VectorAnimation {
            defaultEasing(LinearEasing)
            allPaths {
                clipReveal(ClipReveal(ClipAxis.LEFT_TO_RIGHT), interval = 0.1f..0.9f)
            }
        }
        val reveal = anim.revealsFor(AnimationTarget.AllPaths, PropKey.CLIP_PROGRESS)
            .firstOrNull()
        assertNotNull(reveal)
        assertTrue(reveal is ClipReveal)
        assertEquals(ClipAxis.LEFT_TO_RIGHT, (reveal as ClipReveal).direction)
    }

    @Test
    fun revealsForTargetAndPropertyReturnsAllScopedEffects() {
        // plan-time resolution needs every effect on a target, not just the last-wins one.
        val anim = VectorAnimation {
            defaultEasing(LinearEasing)
            path("a") {
                strokeReveal(StrokeReveal.OutsideIn, interval = 0f..0.5f)
                strokeReveal(
                    StrokeReveal.AlongPath(StrokeReveal.StrokeTravel.Forward, StrokeReveal.StrokeAnchor.Start),
                    interval = 0.5f..1f,
                )
            }
        }
        val effects = anim.revealsFor(AnimationTarget.Path("a"), PropKey.DRAW_PROGRESS)
        assertEquals(2, effects.size)
        assertTrue(effects.first() is StrokeReveal.OutsideIn)
        assertTrue(effects[1] is StrokeReveal.AlongPath)
    }

    @Test
    fun nonRevealTrackHasNullReveal() {
        val anim = VectorAnimation {
            defaultEasing(LinearEasing)
            path("p") { alpha(0f, 1f, interval = 0f..1f) }
        }
        val effects = anim.revealsFor(AnimationTarget.Path("p"), PropKey.ALPHA)
        assertTrue(effects.isEmpty())
    }

    @Test
    fun vectorTargetNeverMatchesPathLookup() {
        // AnimationTarget.Vector tracks never match a path-pair reveal lookup.
        val anim = VectorAnimation(
            listOf(
                VectorAnimation.Track(
                    AnimationTarget.Vector,
                    PropKey.DRAW_PROGRESS,
                    listOf(
                        VectorAnimation.Segment(
                            0f, 1f, 0f, 1f, LinearEasing, StrokeReveal.OutsideIn,
                        ),
                    ),
                ),
            ),
            emptyList(),
        )
        assertNull(anim.revealsFor("other", "other", 0, 0, PropKey.DRAW_PROGRESS).firstOrNull())

        // The same effect on a path-scoped target does match.
        val pathAnim = VectorAnimation {
            defaultEasing(LinearEasing)
            path("other") { strokeReveal(StrokeReveal.OutsideIn, interval = 0f..1f) }
        }
        assertNotNull(pathAnim.revealsFor("other", "other", 0, 0, PropKey.DRAW_PROGRESS).firstOrNull())
    }

    /** StrokeReveal on a DRAW_PROGRESS track, resolved via the pair-identity lookup. */
    private fun VectorAnimation.strokeEffectFor(
        name: String,
        property: PropKey = PropKey.DRAW_PROGRESS,
    ): MorphEffect? = revealsFor(name, name, 0, 0, property).firstOrNull { it is StrokeReveal }
}
