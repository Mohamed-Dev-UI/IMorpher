package com.mohamed.dev.ui.imorpher

import com.imorpher.vectormorph.core.model.ColorInterpolationSpace
import com.imorpher.vectormorph.core.model.MissingPathBehavior
import com.imorpher.vectormorph.core.model.MotionPreference
import com.imorpher.vectormorph.core.model.PathDirectionStrategy
import com.imorpher.vectormorph.core.model.PathMatchingStrategy
import com.imorpher.vectormorph.core.model.FallbackStrategy
import com.imorpher.vectormorph.core.model.StartPointStrategy
import com.imorpher.vectormorph.core.model.TimingMode
import com.imorpher.vectormorph.core.model.ViewportNormalization
import com.imorpher.vectormorph.core.model.config.PaintOrder
import com.imorpher.vectormorph.core.model.config.SpatialAxis
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.mohamed.dev.ui.imorpher.showcase.AlignmentKind
import com.mohamed.dev.ui.imorpher.showcase.AnimationSpecKind
import com.mohamed.dev.ui.imorpher.showcase.DefaultPathNames
import com.mohamed.dev.ui.imorpher.showcase.PairSuggestions
import com.mohamed.dev.ui.imorpher.showcase.ShowcaseOptions
import com.mohamed.dev.ui.imorpher.showcase.StrokeTravelChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Guards the shared ConfigurationPanel against coverage drift. The panel is rendered
 * identically by all four playgrounds, so its option lists must stay pinned to the
 * engine enums (minus the documented CUSTOM-only exclusions), the alias enums must map
 * every entry, and the per-path editors must always receive non-empty path names.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConfigurationPanelCoverageTest {

    @Test
    fun strategyListsArePinnedToTheEngineEnums() {
        assertEquals(PathMatchingStrategy.entries.toList(), ShowcaseOptions.pathMatchings)
        assertEquals(MissingPathBehavior.entries.toList(), ShowcaseOptions.missingPaths)
        assertEquals(FallbackStrategy.entries.toList(), ShowcaseOptions.fallbacks)
        assertEquals(TimingMode.entries.toList(), ShowcaseOptions.timings)
        assertEquals(ColorInterpolationSpace.entries.toList(), ShowcaseOptions.colorSpaces)
        assertEquals(StrokeTravelChoice.entries.toList(), ShowcaseOptions.strokeTravelChoices)
        assertEquals(StartPointStrategy.entries.toList(), ShowcaseOptions.startPoints)
        assertEquals(PathDirectionStrategy.entries.toList(), ShowcaseOptions.pathDirections)
        assertEquals(ViewportNormalization.entries.toList(), ShowcaseOptions.viewportNormalizations)
        assertEquals(MotionPreference.entries.toList(), ShowcaseOptions.motionPreferences)
        assertEquals(AlignmentKind.entries.toList(), ShowcaseOptions.alignments)
        assertEquals(AnimationSpecKind.entries.toList(), ShowcaseOptions.specKinds)
    }

    @Test
    fun typedRevealPickersExposeEveryNonCustomChoice() {
        val anchors = ShowcaseOptions.strokeAnchors
        assertTrue(anchors.containsAll(listOf(
            StrokeReveal.StrokeAnchor.Start,
            StrokeReveal.StrokeAnchor.End,
            StrokeReveal.StrokeAnchor.Center,
        )))
        for (corner in StrokeReveal.Corner.entries) {
            assertTrue(
                "every corner is selectable",
                anchors.contains(StrokeReveal.StrokeAnchor.Corner(corner)),
            )
        }
        for (edge in StrokeReveal.Edge.entries) {
            assertTrue(
                "every edge is selectable",
                anchors.contains(StrokeReveal.StrokeAnchor.Edge(edge)),
            )
        }
        assertEquals(
            "3 fixed anchors + 4 corners + 4 edges",
            3 + StrokeReveal.Corner.entries.size + StrokeReveal.Edge.entries.size,
            anchors.size,
        )

        val fills = ShowcaseOptions.fillReveals
        assertTrue(fills.containsAll(listOf(
            FillReveal.Fade,
            FillReveal.Radial,
            FillReveal.PathTraversal,
        )))
        assertTrue("linear axes are selectable", fills.any { it is FillReveal.Linear })
        assertTrue("both sweep winds are selectable", fills.count { it is FillReveal.Sweep } == 2)
    }

    @Test
    fun customOnlyEntriesStayOutOfEveryPanelPicker() {
        // PaintOrder.Custom requires an editor next to its dropdown, so only the plain
        // entries reach the pickers.
        assertEquals(ShowcaseOptions.basePaintOrders, ShowcaseOptions.drawOrders.dropLast(1))
        assertEquals(
            ShowcaseOptions.basePaintOrders,
            ShowcaseOptions.staggerOrders,
        )
        assertEquals(PaintOrder.Custom(emptyList()), ShowcaseOptions.drawOrders.last())
        assertTrue(
            "custom arc offsets are an editor, not a dropdown entry",
            ShowcaseOptions.strokeAnchors.none { it is StrokeReveal.StrokeAnchor.Custom },
        )
    }

    @Test
    fun panelEditorsAlwaysReceiveNonEmptyPathNames() {
        // A cache miss must not block: callers get the placeholder names immediately and
        // the real names arrive through the snapshot-backed cache (each recomposition
        // re-calls this, so warm results replace the placeholder on the next pass).
        for (pair in listOf(
            "AddCircleOutline" to "AddCircleSolid",
            "SealOutline" to "SealSolid",
        )) {
            val names = PairSuggestions.pathNamesFor(pair.first, pair.second)
            assertTrue("editors need at least one name on every call", names.isNotEmpty())
            assertEquals(names, PairSuggestions.pathNamesFor(pair.first, pair.second))
        }
    }

    @Test
    fun defaultPathNamesCoverTheFallbackContract() {
        assertEquals(3, DefaultPathNames.size)
        assertTrue(DefaultPathNames[0].startsWith("path["))
        assertFalse(DefaultPathNames.any { it.isBlank() })
    }
}
