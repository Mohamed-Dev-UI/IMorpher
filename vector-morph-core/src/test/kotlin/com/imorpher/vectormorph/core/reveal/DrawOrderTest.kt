package com.imorpher.vectormorph.core.reveal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.dp
import com.imorpher.vectormorph.core.compiler.VectorCompiler
import com.imorpher.vectormorph.core.model.config.PaintOrder
import com.imorpher.vectormorph.core.model.config.SpatialAxis
import com.imorpher.vectormorph.core.plan.MorphPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reveal/paint ordering and stagger offsets. */
class DrawOrderTest {

    private fun squareAt(left: Float, top: Float): List<PathNode> = listOf(
        PathNode.MoveTo(left, top), PathNode.LineTo(left + 4f, top),
        PathNode.LineTo(left + 4f, top + 4f), PathNode.LineTo(left, top + 4f), PathNode.Close,
    )

    private fun vector(vararg paths: Pair<String, List<PathNode>>): ImageVector {
        val builder = ImageVector.Builder("v", 24.dp, 24.dp, 24f, 24f)
        paths.forEach { (name, data) ->
            builder.addPath(pathData = data, fill = SolidColor(Color.Black), name = name)
        }
        return builder.build()
    }

    private fun twoSquarePlan(): com.imorpher.vectormorph.core.plan.MorphPlan {
        val v = vector(
            "left" to squareAt(2f, 10f),
            "right" to squareAt(18f, 10f),
            "top" to squareAt(10f, 2f),
            "bottom" to squareAt(10f, 18f),
        )
        val compiled = VectorCompiler.compile(v)
        return MorphPlanner.plan(compiled, compiled)
    }

    @Test
    fun declarationOrderKeepsDeclarationOrder() {
        val plan = twoSquarePlan()
        val order = DrawOrder.orderIndices(plan, PaintOrder.DeclarationOrder)
        assertEquals(listOf(0, 1, 2, 3), order.toList())
    }

    @Test
    fun topLeftToBottomRightOrdersByCornerDistance() {
        val plan = twoSquarePlan()
        val order = DrawOrder.orderIndices(plan, PaintOrder.Spatial(SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT))
        // left (2,10) and top (10,2) share x+y=12 → tie broken by sort stability/index
        assertEquals(3, order.last()) // bottom (10,18 → x+y=28) is last
        assertTrue(order.first() == 0 || order.first() == 2)
    }

    @Test
    fun topRightToBottomLeftReversesTheCornerPriority() {
        val plan = twoSquarePlan()
        val order = DrawOrder.orderIndices(plan, PaintOrder.Spatial(SpatialAxis.TOP_RIGHT_TO_BOTTOM_LEFT))
        // right/top squares (largest max-x) come first, left square last
        assertTrue("right before left", order.indexOf(1) < order.indexOf(0))
        assertTrue("top before bottom", order.indexOf(2) < order.indexOf(3))
    }

    @Test
    fun clockwiseOrdersAroundTheViewportCenter() {
        val plan = twoSquarePlan()
        val order = DrawOrder.orderIndices(plan, PaintOrder.Spatial(SpatialAxis.CLOCKWISE))
        // Ascending atan2 in Y-down space walks top → right → bottom → left.
        val rightRank = order.indexOf(1)
        val bottomRank = order.indexOf(3)
        val leftRank = order.indexOf(0)
        val topRank = order.indexOf(2)
        assertTrue("top before right", topRank < rightRank)
        assertTrue("right before bottom", rightRank < bottomRank)
        assertTrue("bottom before left", bottomRank < leftRank)
    }

    @Test
    fun counterClockwiseIsTheMirrorOfClockwise() {
        val plan = twoSquarePlan()
        val cw = DrawOrder.orderIndices(plan, PaintOrder.Spatial(SpatialAxis.CLOCKWISE))
        val ccw = DrawOrder.orderIndices(plan, PaintOrder.Spatial(SpatialAxis.COUNTER_CLOCKWISE))
        assertTrue("mirrored orders", cw.withIndex().all { (rank, index) -> ccw[cw.size - 1 - rank] == index })
    }

    @Test
    fun customOrderFollowsTheCustomOrderList() {
        val plan = twoSquarePlan()
        val order = DrawOrder.orderIndices(
            plan, PaintOrder.Custom(listOf("bottom", "top", "right", "left")),
        )
        assertEquals(listOf(3, 2, 1, 0), order.toList())
    }

    @Test
    fun customOrderDuplicatesUseLastRankAndUnknownNamesSortLastStably() {
        val plan = twoSquarePlan()
        val order = DrawOrder.orderIndices(
            plan, PaintOrder.Custom(listOf("right", "unknown", "top", "right")),
        )

        assertEquals(listOf(2, 1, 0, 3), order.toList())
    }

    @Test
    fun partialCustomOrderKeepsUnlistedPairsStable() {
        val plan = twoSquarePlan()
        val order = DrawOrder.orderIndices(plan, PaintOrder.Custom(listOf("bottom")))

        assertEquals(listOf(3, 0, 1, 2), order.toList())
    }

    @Test
    fun byNameSortsAlphabetically() {
        val plan = twoSquarePlan()
        val order = DrawOrder.orderIndices(plan, PaintOrder.ByName)
        // bottom, left, right, top → pair indices 3, 0, 1, 2
        assertEquals(listOf(3, 0, 1, 2), order.toList())
    }

    @Test
    fun staggerOffsetsFollowRevealRanks() {
        val plan = twoSquarePlan()
        val order = intArrayOf(2, 0, 3, 1)
        val offsets = DrawOrder.staggerOffsets(plan, order, staggerDelay = 0.1f)
        assertEquals(0f, offsets[2], 0f)
        assertEquals(0.1f, offsets[0], 0f)
        assertEquals(0.2f, offsets[3], 0f)
        assertEquals(0.3f, offsets[1], 0f)
    }

    @Test
    fun staggerOffsetsAreZeroWithoutDelay() {
        val plan = twoSquarePlan()
        val offsets = DrawOrder.staggerOffsets(plan, intArrayOf(0, 1, 2, 3), staggerDelay = 0f)
        assertTrue(offsets.all { it == 0f })
    }

    /** Six left-to-right squares; used to drive offsets past the timeline end. */
    private fun sixPairPlan(): com.imorpher.vectormorph.core.plan.MorphPlan {
        val v = vector(
            "p0" to squareAt(0f, 10f),
            "p1" to squareAt(4f, 10f),
            "p2" to squareAt(8f, 10f),
            "p3" to squareAt(12f, 10f),
            "p4" to squareAt(16f, 10f),
            "p5" to squareAt(20f, 10f),
        )
        val compiled = VectorCompiler.compile(v)
        return MorphPlanner.plan(compiled, compiled)
    }

    @Test
    fun staggerOffsetsSqueezeToKeepTheLastPathOnTimeline() {
        // delay 0.4 × ranks 0..5 sums past progress 1; the flat clamps would pile paths
        // 3..5 onto the same instant — the squeeze keeps every rank distinct and in frame.
        val offsets = DrawOrder.staggerOffsets(sixPairPlan(), intArrayOf(0, 1, 2, 3, 4, 5), staggerDelay = 0.4f)
        assertTrue("last offset must fit the timeline", offsets.max() <= 0.95f)
        assertTrue("late paths keep distinct starts", offsets[4] > offsets[3])
        assertEquals(0f, offsets[0], 0f)
        assertEquals(0.19f, offsets[1], 1e-5f)
        assertEquals(0.95f, offsets[5], 1e-5f)

        // A schedule that already fits is untouched (scaling only when it must).
        val mild = DrawOrder.staggerOffsets(sixPairPlan(), intArrayOf(0, 1, 2, 3, 4, 5), staggerDelay = 0.05f)
        assertEquals(listOf(0f, 0.05f, 0.1f, 0.15f, 0.2f, 0.25f), mild.toList())
    }
}
