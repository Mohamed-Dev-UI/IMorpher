package com.mohamed.dev.ui.imorpher.showcase

import com.imorpher.vectormorph.core.model.effect.FillAxis
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.model.effect.WindingDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Typed reveal coverage for the showcase: the playground pickers must collapse into
 * exactly one [StrokeReveal], and the choice (travel + anchor) must survive persistence.
 * Robolectric so org.json, used by persistence, has a real implementation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StrokeRevealChoiceTest {

    @Test
    fun defaultChoiceIsForwardFromTheSelectedAnchor() {
        val state = ShowcaseState()
        assertEquals(
            StrokeReveal.AlongPath(
                StrokeReveal.StrokeTravel.Forward,
                StrokeReveal.StrokeAnchor.Corner(StrokeReveal.Corner.TOP_LEFT),
            ),
            state.strokeReveal(),
        )
    }

    @Test
    fun everyTravelChoiceMapsToItsTypedEffect() {
        val anchor = StrokeReveal.StrokeAnchor.End
        val state = ShowcaseState().apply { strokeAnchor = anchor }

        state.strokeTravelChoice = StrokeTravelChoice.REVERSE
        assertEquals(StrokeReveal.AlongPath(StrokeReveal.StrokeTravel.Reverse, anchor), state.strokeReveal())

        state.strokeTravelChoice = StrokeTravelChoice.CENTER_OUT
        assertEquals(StrokeReveal.AlongPath(StrokeReveal.StrokeTravel.CenterOut(), anchor), state.strokeReveal())

        state.strokeTravelChoice = StrokeTravelChoice.WINDING_CLOCKWISE
        assertEquals(
            StrokeReveal.AlongPath(
                StrokeReveal.StrokeTravel.Winding(WindingDirection.CLOCKWISE),
                anchor,
            ),
            state.strokeReveal(),
        )

        // Outside-in grows from both contour ends and carries no anchor at all.
        state.strokeTravelChoice = StrokeTravelChoice.OUTSIDE_IN
        assertEquals(StrokeReveal.OutsideIn, state.strokeReveal())
    }

    @Test
    fun travelAndAnchorSurvivePersistenceRoundTrip() {
        val original = ShowcaseState().apply {
            strokeTravelChoice = StrokeTravelChoice.WINDING_CLOCKWISE
            strokeAnchor = StrokeReveal.StrokeAnchor.Edge(StrokeReveal.Edge.BOTTOM)
            fillReveal = FillReveal.Sweep(startAngle = -90f, clockwise = false)
        }
        val restored = ShowcaseState()
        assertTrue(
            ShowcaseStatePersistence.applyJsonForTest(
                ShowcaseStatePersistence.toJsonForTest(original),
                restored,
            ),
        )
        assertEquals(original.strokeTravelChoice, restored.strokeTravelChoice)
        assertEquals(original.strokeAnchor, restored.strokeAnchor)
        assertEquals(original.fillReveal, restored.fillReveal)
    }

    @Test
    fun customAnchorIsNotOfferedByThePlaygroundPicker() {
        assertTrue(
            ShowcaseOptions.strokeAnchors.none { it is StrokeReveal.StrokeAnchor.Custom },
        )
    }

    @Test
    fun fillRevealPickerCarriesEveryTypedFamily() {
        assertTrue(ShowcaseOptions.fillReveals.contains(FillReveal.Fade))
        assertTrue(ShowcaseOptions.fillReveals.contains(FillReveal.Radial))
        assertTrue(ShowcaseOptions.fillReveals.contains(FillReveal.PathTraversal))
        assertTrue(ShowcaseOptions.fillReveals.any { it is FillReveal.Linear })
        assertTrue(ShowcaseOptions.fillReveals.any { it is FillReveal.Sweep })
        assertEquals(
            FillReveal.Linear(FillAxis.TOP_RIGHT_TO_BOTTOM_LEFT),
            ShowcaseState().fillReveal,
        )
    }
}
