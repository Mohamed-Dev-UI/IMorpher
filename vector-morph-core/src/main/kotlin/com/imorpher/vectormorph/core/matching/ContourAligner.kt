package com.imorpher.vectormorph.core.matching

import com.imorpher.vectormorph.core.geometry.ArcLengthData
import com.imorpher.vectormorph.core.geometry.ContourData
import com.imorpher.vectormorph.core.geometry.bounds
import com.imorpher.vectormorph.core.geometry.measureContour
import com.imorpher.vectormorph.core.geometry.signedArea
import com.imorpher.vectormorph.core.model.PathDirectionStrategy
import com.imorpher.vectormorph.core.model.StartPointStrategy
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Contour-level alignment: winding normalization and start-point selection for closed contours.
 *
 * This is where morph quality is won or lost. Two identical squares whose paths begin at
 * different corners must not "rotate" through each other; two contours wound in opposite
 * directions must not twist inside out. Both artifacts are eliminated here, before any
 * subdivision happens.
 */
object ContourAligner {

    /**
     * Normalizes winding of [target] relative to [source] per [strategy].
     * Returns (source, target, targetWasReversed).
     */
    fun normalizeDirection(
        source: ContourData,
        target: ContourData,
        strategy: PathDirectionStrategy,
    ): Triple<ContourData, ContourData, Boolean> {
        val srcArea = signedArea(source)
        val tgtArea = signedArea(target)
        // Sign convention: shoelace area is positive for clockwise traversal in a Y-down
        // (screen) coordinate system, negative for counter-clockwise.
        return when (strategy) {
            PathDirectionStrategy.PRESERVE -> Triple(source, target, false)
            PathDirectionStrategy.CLOCKWISE -> {
                val s = if (srcArea < 0f) source.reversed() else source
                val t = if (tgtArea < 0f) target.reversed() else target
                Triple(s, t, tgtArea < 0f)
            }
            PathDirectionStrategy.COUNTER_CLOCKWISE -> {
                val s = if (srcArea > 0f) source.reversed() else source
                val t = if (tgtArea > 0f) target.reversed() else target
                Triple(s, t, tgtArea > 0f)
            }
            PathDirectionStrategy.AUTO -> {
                // Match the target's winding to the source so correspondence doesn't twist.
                if (srcArea * tgtArea < 0f) {
                    Triple(source, target.reversed(), true)
                } else {
                    Triple(source, target, false)
                }
            }
        }
    }

    /**
     * Aligns the start point of a closed contour pair.
     *
     * [StartPointStrategy.AUTO] evaluates every candidate start vertex on the target and keeps
     * the rotation that minimizes the summed distance between arc-length-corresponding sample
     * points — the direct cure for rotational deformation. [StartPointStrategy.BEST_GEOMETRIC_MATCH]
     * aligns by dominant feature
     * (topmost point) which is more robust when the shapes themselves rotate.
     *
     * Returns (source, target, appliedOffsetFraction).
     */
    fun alignStartPoints(
        source: ContourData,
        target: ContourData,
        strategy: StartPointStrategy,
        customSourceOffset: Float? = null,
        customTargetOffset: Float? = null,
    ): Triple<ContourData, ContourData, Float> {
        if (!source.closed || !target.closed || source.segments.isEmpty() || target.segments.isEmpty()) {
            return Triple(source, target, 0f)
        }
        return when (strategy) {
            StartPointStrategy.MATCH_SOURCE -> {
                val t = rotateToNearest(target, source.startX, source.startY)
                Triple(source, t, rotationOffsetFraction(target, t))
            }
            StartPointStrategy.MATCH_TARGET -> {
                val s = rotateToNearest(source, target.startX, target.startY)
                Triple(s, target, rotationOffsetFraction(source, s))
            }
            StartPointStrategy.BEST_GEOMETRIC_MATCH -> {
                // align both to their topmost (then leftmost) boundary point
                val s = rotateToExtreme(source)
                val t = rotateToExtreme(target)
                Triple(s, t, rotationOffsetFraction(source, t))
            }
            StartPointStrategy.CUSTOM -> {
                val s = customSourceOffset?.let { rotateToArcFraction(source, it) } ?: source
                val t = customTargetOffset?.let { rotateToArcFraction(target, it) } ?: target
                Triple(s, t, customTargetOffset ?: 0f)
            }
            StartPointStrategy.AUTO -> autoAlign(source, target)
        }
    }

    // ------------------------------------------------------------------ AUTO

    /**
     * The AUTO start-point strategy: every target boundary vertex is tried as the new start,
     * then intra-segment refinements of the winning segment (plus the original first segment,
     * for backward compatibility) are probed. The rotation with the smallest arc-correspondence
     * error against [source] wins — the direct cure for rotational deformation.
     *
     * Candidate scoring shifts the arc walk instead of rotating and re-measuring a contour per
     * candidate, so aligning a dense contour stays linear in its segment count rather than
     * quadratic.
     */
    internal fun autoAlign(source: ContourData, target: ContourData): Triple<ContourData, ContourData, Float> {
        // Try every boundary vertex of the target as its start point; keep the rotation that
        // minimizes correspondence error against the source (sampled at equal arc fractions).
        //
        // Rotating a closed contour only shifts WHERE its arc-length walk starts, so every
        // candidate is scored against the original arc tables instead of re-measuring a
        // freshly rotated copy (previously O(n) measures per candidate, O(n²) per align).
        val srcArc = measureContour(source)
        val targetArc = measureContour(target)
        val sampleCount = min(24, maxOf(source.segments.size, target.segments.size) * 2).coerceAtLeast(8)
        val srcSamples = sampleByArcFractionFlat(source, srcArc, sampleCount)
        if (targetArc.totalLength <= 0f) return Triple(source, target, 0f)

        val total = targetArc.totalLength
        val point = FloatArray(2)

        fun errorFrom(startArc: Float): Float {
            var error = 0f
            for (k in 0 until sampleCount) {
                var position = startArc + (k.toFloat() / sampleCount) * total
                if (position >= total) position -= total
                val segIndex = segmentAtArc(targetArc, position)
                val segLen = targetArc.segmentLengths[segIndex]
                val t = if (segLen <= 1e-6f) 0f
                else ((position - targetArc.cumulativeLength[segIndex]) / segLen).coerceIn(0f, 1f)
                target.segments[segIndex].pointAt(t, point)
                val dx = srcSamples[2 * k] - point[0]
                val dy = srcSamples[2 * k + 1] - point[1]
                error += dx * dx + dy * dy
            }
            return error
        }

        var bestSeg = 0
        var bestT = 0f
        var bestError = Float.MAX_VALUE
        var bestOffset = 0f

        for (segIdx in target.segments.indices) {
            val error = errorFrom(targetArc.cumulativeLength[segIdx])
            if (error < bestError) {
                bestError = error
                bestSeg = segIdx
                bestT = 0f
                bestOffset = segIdx.toFloat() / target.segments.size
            }
        }

        // Historical AUTO also probes intra-segment starts inside the contour's first segment.
        if (target.segments.isNotEmpty()) {
            for (t in listOf(0.25f, 0.5f, 0.75f)) {
                val error = errorFrom(t * targetArc.segmentLengths[0])
                if (error < bestError) {
                    bestError = error
                    bestSeg = 0
                    bestT = t
                    bestOffset = t / target.segments.size
                }
            }

            // Boundaries alone can miss the true best start on smooth contours: refine inside
            // the winning segment. This can only lower the measured correspondence error.
            val winningBase = targetArc.cumulativeLength[bestSeg]
            val winningLength = targetArc.segmentLengths[bestSeg]
            for (t in listOf(0.25f, 0.5f, 0.75f)) {
                val error = errorFrom(winningBase + t * winningLength)
                if (error < bestError) {
                    bestError = error
                    bestT = t
                    bestOffset = (bestSeg + t) / target.segments.size
                }
            }
        }

        val aligned = if (bestSeg == 0 && bestT == 0f) target else target.rotateStart(bestSeg, bestT)
        return Triple(source, aligned, bestOffset)
    }

    /** Index of the segment containing normalized arc position [position]. */
    private fun segmentAtArc(arc: ArcLengthData, position: Float): Int {
        var lo = 0
        var hi = arc.segmentLengths.size
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (arc.cumulativeLength[mid + 1] < position) lo = mid + 1 else hi = mid
        }
        return lo.coerceAtMost(arc.segmentLengths.size - 1)
    }

    /**
     * [count] points sampled at equal arc fractions along [contour] — the correspondence
     * basis for alignment scoring.
     */
    internal fun sampleByArcFraction(
        contour: ContourData,
        arc: ArcLengthData,
        count: Int,
    ): List<FloatArray> {
        val flat = sampleByArcFractionFlat(contour, arc, count)
        return List(count) { i -> floatArrayOf(flat[2 * i], flat[2 * i + 1]) }
    }

    /**
     * Flat (x0, y0, x1, y1, …) variant of [sampleByArcFraction] used by the alignment hot
     * path: no per-point object or list allocation.
     */
    internal fun sampleByArcFractionFlat(
        contour: ContourData,
        arc: ArcLengthData,
        count: Int,
    ): FloatArray {
        val out = FloatArray(count * 2)
        if (arc.totalLength <= 0f || contour.segments.isEmpty()) return out
        val point = FloatArray(2)
        for (i in 0 until count) {
            val fraction = i.toFloat() / count
            val targetLen = fraction * arc.totalLength
            val segIndex = segmentAtArc(arc, targetLen)
            val segStart = arc.cumulativeLength[segIndex]
            val segLen = arc.segmentLengths[segIndex]
            val t = if (segLen <= 1e-6f) 0f else ((targetLen - segStart) / segLen).coerceIn(0f, 1f)
            contour.segments[segIndex].pointAt(t, point)
            out[2 * i] = point[0]
            out[2 * i + 1] = point[1]
        }
        return out
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Rotates [contour]'s start point to the boundary point nearest to ([x], [y]), sampling
     * every segment at five parameters. Used by the MATCH_SOURCE / MATCH_TARGET strategies.
     */
    internal fun rotateToNearest(contour: ContourData, x: Float, y: Float): ContourData {
        var bestSeg = 0
        var bestT = 0f
        var bestDist = Float.MAX_VALUE
        val p = FloatArray(2)
        for ((si, seg) in contour.segments.withIndex()) {
            for (k in 0..4) {
                seg.pointAt(k.toFloat() / 4f, p)
                val dx = p[0] - x; val dy = p[1] - y
                val d = dx * dx + dy * dy
                if (d < bestDist) {
                    bestDist = d; bestSeg = si; bestT = k.toFloat() / 4f
                }
            }
        }
        return contour.rotateStart(bestSeg, bestT)
    }

    /** Rotates the contour to start at its topmost (then leftmost) boundary point. */
    internal fun rotateToExtreme(contour: ContourData): ContourData {
        var bestSeg = 0
        var bestT = 0f
        var bestY = Float.MAX_VALUE
        var bestX = Float.MAX_VALUE
        val p = FloatArray(2)
        for ((si, seg) in contour.segments.withIndex()) {
            seg.pointAt(0f, p)
            if (p[1] < bestY - 1e-4f || (abs(p[1] - bestY) <= 1e-4f && p[0] < bestX - 1e-4f)) {
                bestY = p[1]; bestX = p[0]; bestSeg = si; bestT = 0f
            }
        }
        return contour.rotateStart(bestSeg, bestT)
    }

    /** Rotates the start point to [fraction] (0..1) along the contour's arc length. */
    internal fun rotateToArcFraction(contour: ContourData, fraction: Float): ContourData {
        val arc = measureContour(contour)
        if (arc.totalLength <= 0f) return contour
        val target = fraction.coerceIn(0f, 1f) * arc.totalLength
        var acc = 0f
        for ((i, len) in arc.segmentLengths.withIndex()) {
            if (acc + len >= target) {
                val t = if (len <= 1e-6f) 0f else (target - acc) / len
                return contour.rotateStart(i, t.coerceIn(0f, 1f))
            }
            acc += len
        }
        return contour
    }

    /**
     * Arc fraction of the contour's ORIGINAL perimeter where [rotated]'s new start point
     * landed — the "how far did we rotate" diagnostic.
     */
    private fun rotationOffsetFraction(original: ContourData, rotated: ContourData): Float {
        // fraction of total arc length represented by the new start point
        val originalArc = measureContour(original)
        val start = rotated.startX to rotated.startY
        var acc = 0f
        for ((i, seg) in original.segments.withIndex()) {
            if (abs(seg.x0 - start.first) < 1e-4f && abs(seg.y0 - start.second) < 1e-4f) {
                return if (originalArc.totalLength <= 0f) 0f else acc / originalArc.totalLength
            }
            acc += originalArc.segmentLengths[i]
        }
        return 0f
    }

    /**
     * Whether [contour] is a fill-rule hole within [universe]: it winds opposite to the
     * smallest-area contour of [universe] that bounds-contains it (its enclosing shape).
     * Icon families disagree on the absolute winding convention (some author outer CW +
     * holes CCW, others the reverse), so hole-ness is judged by relative winding against
     * the encloser, never an absolute sign. Contours with no encloser, or contained in a
     * same-winding encloser (islands inside holes), are not holes. Renderers and the
     * planner share this test: the planner must never flip such a contour's parity, or
     * the inner symbols of solid icons paint over the fill and vanish.
     */
    fun isFillRuleHole(contour: ContourData, universe: List<ContourData>): Boolean {
        val winding = signedAreaSign(contour)
        if (winding == 0) return false
        val b = bounds(contour)
        var encloser: ContourData? = null
        var encloserArea = Float.MAX_VALUE
        for (other in universe) {
            if (other === contour) continue
            val ob = bounds(other)
            val contains = ob[0] - CONTAINMENT_EPSILON <= b[0] && ob[1] - CONTAINMENT_EPSILON <= b[1] &&
                ob[2] + CONTAINMENT_EPSILON >= b[2] && ob[3] + CONTAINMENT_EPSILON >= b[3]
            if (!contains) continue
            val area = kotlin.math.abs(signedArea(other))
            if (area > AREA_EPSILON && area < encloserArea) {
                encloserArea = area
                encloser = other
            }
        }
        val encloserWinding = encloser?.let { signedAreaSign(it) } ?: return false
        return encloserWinding != winding
    }

    /**
     * Batch form of [isFillRuleHole] over [universe]: measures each contour's bounds and signed
     * area once, then applies the identical enclosing/relative-winding rule. The planner calls
     * this per path side, where the per-contour checks would otherwise re-measure every contour
     * for every candidate encloser.
     */
    internal fun anyFillRuleHole(universe: List<ContourData>): Boolean {
        if (universe.size < 2) return false
        val n = universe.size
        val boxes = Array(n) { bounds(universe[it]) }
        val areas = FloatArray(n) { signedArea(universe[it]) }
        val signs = IntArray(n) {
            val area = areas[it]
            if (area > AREA_EPSILON) 1 else if (area < -AREA_EPSILON) -1 else 0
        }
        for (i in 0 until n) {
            val winding = signs[i]
            if (winding == 0) continue
            val b = boxes[i]
            var encloserSign = 0
            var encloserArea = Float.MAX_VALUE
            for (j in 0 until n) {
                // The standalone check skips the *same instance*, not merely the same index.
                if (universe[j] === universe[i]) continue
                val ob = boxes[j]
                val contains = ob[0] - CONTAINMENT_EPSILON <= b[0] &&
                    ob[1] - CONTAINMENT_EPSILON <= b[1] &&
                    ob[2] + CONTAINMENT_EPSILON >= b[2] &&
                    ob[3] + CONTAINMENT_EPSILON >= b[3]
                if (!contains) continue
                val area = kotlin.math.abs(areas[j])
                if (area > AREA_EPSILON && area < encloserArea) {
                    encloserArea = area
                    encloserSign = signs[j]
                }
            }
            if (encloserSign != 0 && encloserSign != winding) return true
        }
        return false
    }

    /** +1 clockwise on screen, -1 counter-clockwise, 0 degenerate (area under the epsilon). */
    private fun signedAreaSign(contour: ContourData): Int {
        val area = signedArea(contour)
        return if (area > AREA_EPSILON) 1 else if (area < -AREA_EPSILON) -1 else 0
    }

    private const val CONTAINMENT_EPSILON = 1e-3f
    private const val AREA_EPSILON = 1e-6f

    /** Distance between arc-corresponding samples; used by tests to assert alignment quality. */
    fun correspondenceError(a: ContourData, b: ContourData, count: Int = 24): Float {
        val arcA = measureContour(a)
        val arcB = measureContour(b)
        val sa = sampleByArcFraction(a, arcA, count)
        val sb = sampleByArcFraction(b, arcB, count)
        var e = 0f
        for (i in 0 until count) {
            val dx = sa[i][0] - sb[i][0]
            val dy = sa[i][1] - sb[i][1]
            e += sqrt(dx * dx + dy * dy)
        }
        return e / count
    }
}
