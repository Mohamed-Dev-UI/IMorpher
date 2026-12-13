package com.imorpher.vectormorph.core.animation

import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp
import com.imorpher.vectormorph.core.compiler.VectorCompiler
import com.imorpher.vectormorph.core.model.ColorInterpolationSpace
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.TimingMode
import com.imorpher.vectormorph.core.model.effect.ClipAxis
import com.imorpher.vectormorph.core.model.effect.ClipReveal
import com.imorpher.vectormorph.core.model.effect.FillAxis
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.plan.MorphPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Per-frame typed effect slots ([PathFrameValues.strokeReveal]/[fillReveal]/[clipReveal]).
 *
 * Each active effect track overwrites the slot of its own property, group-scope effects
 * land in the group's own values, and the renderer folds them with its "only when the
 * target slot is null" group-merge rule (MorphRenderer.mergeGroupVisuals).
 */
class FrameSlotMergeTest {

    private fun vectorOf(vararg pairsOf: Pair<String, List<PathNode>>): ImageVector {
        val builder = ImageVector.Builder("v", 24.dp, 24.dp, 24f, 24f)
        pairsOf.forEach { (name, pathData) ->
            builder.addPath(pathData = pathData, fill = SolidColor(Color.Black), name = name)
        }
        return builder.build()
    }

    /** One path named [member] inside the named group "g". */
    private fun groupedVector(member: String): ImageVector {
        val builder = ImageVector.Builder("grouped", 24.dp, 24.dp, 24f, 24f)
        builder.addGroup(name = "g", pivotX = 12f, pivotY = 12f)
        builder.addPath(pathData = line(), fill = SolidColor(Color.Black), name = member)
        builder.clearGroup()
        return builder.build()
    }

    private fun line() = listOf(PathNode.MoveTo(3f, 12f), PathNode.LineTo(21f, 12f))

    private fun plan(vector: ImageVector) = MorphPlanner.plan(
        VectorCompiler.compile(vector), VectorCompiler.compile(vector), MorphConfiguration.Default,
    )

    private fun evaluate(
        animation: VectorAnimation,
        vector: ImageVector,
        progress: Float = 0.5f,
    ): EvaluatedFrame {
        val p = plan(vector)
        val frame = EvaluatedFrame(p)
        TimelineEvaluator(
            animation, p, ColorInterpolationSpace.SRGB,
            timingMode = TimingMode.UNIFORM,
        ).evaluate(progress, frame)
        return frame
    }

    // ------------------------------------------------------------ slot = last-writer semantics

    @Test
    fun allPathsThenPerPathTracksResolveTheStrokeSlotByLastActiveWriter() {
        val vector = vectorOf("p" to line())
        val perPath = StrokeReveal.AlongPath(
            StrokeReveal.StrokeTravel.Reverse,
            StrokeReveal.StrokeAnchor.Corner(StrokeReveal.Corner.BOTTOM_LEFT),
        )
        val animation = VectorAnimation {
            defaultEasing(LinearEasing)
            allPaths { drawProgress(interval = 0f..1f) }
            path("p") { strokeReveal(perPath, interval = 0f..1f) }
        }
        val frame = evaluate(animation, vector)
        // Both stroke tracks are active at 0.5; the later (per-path) declaration wins.
        assertEquals(perPath, frame.pathProps[0].strokeReveal)
    }

    @Test
    fun oneEvaluationPopulatesAllThreeRevealSlotsAtOnce() {
        val vector = vectorOf("p" to line())
        val stroke = StrokeReveal.AlongPath(
            StrokeReveal.StrokeTravel.Forward,
            StrokeReveal.StrokeAnchor.Corner(StrokeReveal.Corner.TOP_LEFT),
        )
        val fill = FillReveal.Linear(FillAxis.BOTTOM_TO_TOP)
        val clip = ClipReveal(ClipAxis.LEFT_TO_RIGHT)
        val animation = VectorAnimation {
            defaultEasing(LinearEasing)
            allPaths {
                strokeReveal(stroke, interval = 0f..1f)
                fill(fill, interval = 0f..1f)
                clipReveal(clip, interval = 0f..1f)
            }
        }
        val frame = evaluate(animation, vector)
        val values = frame.pathProps[0]
        // DRAW+FILL+CLIP tracks simultaneously: each writes its own typed slot in the
        // same evaluation — no slot borrows another property's effect.
        assertEquals(stroke, values.strokeReveal)
        assertEquals(fill, values.fillReveal)
        assertEquals(clip, values.clipReveal)
    }

    // ------------------------------------------------------------ group-merge parity inputs

    @Test
    fun groupScopeRevealsStayInGroupSlotsSoTheNullOnlyMergePreservesPathOwns() {
        val vector = groupedVector("member")
        val groupStroke = StrokeReveal.AlongPath(
            StrokeReveal.StrokeTravel.Forward,
            StrokeReveal.StrokeAnchor.Corner(StrokeReveal.Corner.TOP_LEFT),
        )
        val pathFill = FillReveal.Linear(FillAxis.TOP_TO_BOTTOM)
        val animation = VectorAnimation {
            defaultEasing(LinearEasing)
            group("g") { strokeReveal(groupStroke, interval = 0f..1f) }
            path("member") { fill(pathFill, interval = 0f..1f) }
        }
        val frame = evaluate(animation, vector)

        // The group's stroke reveal lives in the GROUP's own values; the direct pair
        // values carry only the path's own fill reveal. At render time the group-merge
        // ("only when the target slot is null") therefore leaves the path's own slots
        // untouched and lifts the group's stroke reveal into the null stroke slot.
        val direct = frame.pathProps[0]
        assertNull(direct.strokeReveal)
        assertEquals(pathFill, direct.fillReveal)

        val group = direct.groupProps.getValue("g")
        assertEquals(groupStroke, group.strokeReveal)
        assertNull(group.fillReveal)
        assertNull(group.clipReveal)
    }

    @Test
    fun frameValueCopyCarriesAllThreeRevealSlots() {
        // The renderer's merged-frame optimization copies per-frame visuals from the
        // evaluated values; the three typed slots must ride along.
        val source = PathFrameValues()
        source.strokeReveal = StrokeReveal.OutsideIn
        source.fillReveal = FillReveal.Radial
        source.clipReveal = ClipReveal(ClipAxis.RIGHT_TO_LEFT)
        val target = PathFrameValues()
        target.copyVisualsFrom(source)
        assertEquals(StrokeReveal.OutsideIn, target.strokeReveal)
        assertEquals(FillReveal.Radial, target.fillReveal)
        assertEquals(ClipReveal(ClipAxis.RIGHT_TO_LEFT), target.clipReveal)
    }

    @Test
    fun clearOnEachEvaluationKeepsReveallessSegmentsFromInheritingThePreviousSlot() {
        // One (target, prop) track can mix a reveal-bearing segment (fill) with a plain
        // one (fillProgress). The per-evaluate reset of the three typed slots is the ONLY
        // clear path a slot ever gets: a reveal-less active segment performs no write at
        // all (last non-null writer wins), so cross-frame staleness must be handled by
        // that reset — never by leaking a previous frame's fill reveal into the next.
        val vector = vectorOf("p" to line())
        val animation = VectorAnimation {
            defaultEasing(LinearEasing)
            path("p") {
                fill(FillReveal.Linear(FillAxis.TOP_TO_BOTTOM), interval = 0.6f..1f)
                fillProgress(0f, 1f, interval = 0.2f..0.4f)
            }
        }
        val p = plan(vector)
        val frame = EvaluatedFrame(p)
        val evaluator = TimelineEvaluator(
            animation, p, ColorInterpolationSpace.SRGB, timingMode = TimingMode.UNIFORM,
        )
        evaluator.evaluate(0.8f, frame)
        assertNotNull(frame.pathProps[0].fillReveal)
        // A fresh evaluation starts slot-null; the active reveal-less segment must not
        // re-light the slot, and the previous frame's effect must not leak either.
        evaluator.evaluate(0.3f, frame)
        assertNull(frame.pathProps[0].fillReveal)
    }

    @Test
    fun laterNullRevealTrackDoesNotClearAnEarlierWriterOnTheSameSlot() {
        // Two DIFFERENT targets (AllPaths then path("p")) both resolve onto path pair 0
        // and drive the same FILL_PROGRESS slot. The earlier writer's segment carries the
        // FillReveal; the later writer runs a reveal-less fillProgress()-only segment.
        // The rule applies an active effect only when it is non-null, so the later
        // reveal-less writer must NOT clear the earlier FillReveal — the last NON-NULL
        // writer wins, never the last active track.
        val vector = vectorOf("p" to line())
        val effect = FillReveal.Linear(FillAxis.TOP_TO_BOTTOM)
        val animation = VectorAnimation {
            defaultEasing(LinearEasing)
            allPaths { fill(effect, interval = 0f..1f) }
            path("p") { fillProgress(0f, 1f, interval = 0f..1f) }
        }
        val frame = evaluate(animation, vector)
        assertEquals(effect, frame.pathProps[0].fillReveal)
    }
}
