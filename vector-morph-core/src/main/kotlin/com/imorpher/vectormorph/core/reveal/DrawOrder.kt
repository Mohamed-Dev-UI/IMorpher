package com.imorpher.vectormorph.core.reveal

import com.imorpher.vectormorph.core.model.config.PaintOrder
import com.imorpher.vectormorph.core.model.config.SpatialAxis
import com.imorpher.vectormorph.core.model.config.customNames
import com.imorpher.vectormorph.core.plan.MorphPlan
import kotlin.math.atan2

/**
 * Computes the order in which paths reveal/draw and the stagger offsets between them.
 * Order affects only *timing* (which path starts drawing first); rendering paint order
 * is set by [com.imorpher.vectormorph.core.model.config.OrderingConfig.paintOrder].
 */
object DrawOrder {

    /** Returns pair indices in reveal order for [order]. */
    fun orderIndices(plan: MorphPlan, order: PaintOrder): IntArray {
        val pairs = plan.pairs
        val idx = IntArray(pairs.size) { it }
        when (order) {
            PaintOrder.DeclarationOrder -> Unit
            PaintOrder.ByName -> {
                val names = pairs.mapNotNull { pathOf(it)?.name }.sorted()
                sortByNames(idx, pairs, names)
            }
            is PaintOrder.Spatial -> when (order.axis) {
                SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT ->
                    sortByCorner(idx, pairs) { p -> p.bounds[0] + p.bounds[1] } // min x + min y
                SpatialAxis.TOP_RIGHT_TO_BOTTOM_LEFT ->
                    sortByCorner(idx, pairs) { p -> -p.bounds[2] + p.bounds[1] } // -max x + min y
                SpatialAxis.BOTTOM_LEFT_TO_TOP_RIGHT ->
                    sortByCorner(idx, pairs) { p -> p.bounds[0] - p.bounds[3] }
                SpatialAxis.BOTTOM_RIGHT_TO_TOP_LEFT ->
                    sortByCorner(idx, pairs) { p -> -p.bounds[2] - p.bounds[3] }
                SpatialAxis.CLOCKWISE -> sortByAngle(idx, plan, clockwise = true)
                SpatialAxis.COUNTER_CLOCKWISE -> sortByAngle(idx, plan, clockwise = false)
                SpatialAxis.LEFT_TO_RIGHT -> sortByCorner(idx, pairs) { p -> p.bounds[0] }
                SpatialAxis.RIGHT_TO_LEFT -> sortByCorner(idx, pairs) { p -> -p.bounds[2] }
                SpatialAxis.TOP_TO_BOTTOM -> sortByCorner(idx, pairs) { p -> p.bounds[1] }
                SpatialAxis.BOTTOM_TO_TOP -> sortByCorner(idx, pairs) { p -> -p.bounds[3] }
            }
            is PaintOrder.Custom -> sortByNames(idx, pairs, order.customNames())
        }
        return idx
    }

    /** The path whose geometry drives this pair's ordering (target preferred). */
    private fun pathOf(pair: com.imorpher.vectormorph.core.plan.PathPairPlan) =
        pair.toPath ?: pair.fromPath

    /** Stable sort of [idx] by a scalar corner key computed from each pair's representative path. */
    private fun sortByCorner(
        idx: IntArray,
        pairs: List<com.imorpher.vectormorph.core.plan.PathPairPlan>,
        key: (com.imorpher.vectormorph.core.model.PreparedPath) -> Float,
    ) {
        val keyed = idx.sortedBy { i -> pairs[i].let { pathOf(it) }?.let(key) ?: Float.MAX_VALUE }
        keyed.forEachIndexed { o, v -> idx[o] = v }
    }

    /** Stable sort of [idx] by each pair's rank in the [order] list (unknown names last). */
    private fun sortByNames(
        idx: IntArray,
        pairs: List<com.imorpher.vectormorph.core.plan.PathPairPlan>,
        order: List<String>,
    ) {
        val rank = HashMap<String, Int>(order.size)
        order.forEachIndexed { i, n -> rank[n] = i }
        val keyed = idx.sortedBy { i ->
            val p = pairs[i]
            val name = p.toPath?.name ?: p.fromPath?.name
            name?.let { rank[it] } ?: Int.MAX_VALUE
        }
        keyed.forEachIndexed { o, v -> idx[o] = v }
    }

    /**
     * Stable sort of [idx] by each pair's polar angle around the viewport center; ascending
     * atan2 in Y-down space walks the screen clockwise.
     */
    private fun sortByAngle(idx: IntArray, plan: MorphPlan, clockwise: Boolean) {
        val cx = plan.maxViewportWidth / 2f
        val cy = plan.maxViewportHeight / 2f
        val keyed = idx.sortedBy { i ->
            val p = pathOf(plan.pairs[i]) ?: return@sortedBy Float.MAX_VALUE
            var a = atan2(p.centroidY - cy, p.centroidX - cx)
            if (!clockwise) a = -a
            a
        }
        keyed.forEachIndexed { o, v -> idx[o] = v }
    }

    /**
     * Stagger delays per pair: `pairDelay = orderRank * staggerDelay`, squeezed proportionally
     * so the last path still starts within the timeline (`max offset ≤ 0.95`): when the raw
     * schedule overruns, every offset scales by `0.95 / maxOffset`, preserving the relative
     * rank spacing instead of clamping collinear starts onto one instant.
     */
    fun staggerOffsets(
        plan: MorphPlan,
        order: IntArray,
        staggerDelay: Float,
    ): FloatArray {
        val offsets = FloatArray(plan.pairs.size)
        if (staggerDelay <= 0f) return offsets
        val rankOf = IntArray(plan.pairs.size)
        order.forEachIndexed { rank, pairIndex -> rankOf[pairIndex] = rank }
        var maxOffset = 0f
        for (i in offsets.indices) {
            offsets[i] = staggerDelay * rankOf[i]
            if (offsets[i] > maxOffset) maxOffset = offsets[i]
        }
        if (maxOffset > 0.95f) {
            val scale = 0.95f / maxOffset
            for (i in offsets.indices) offsets[i] *= scale
        }
        return offsets
    }
}
