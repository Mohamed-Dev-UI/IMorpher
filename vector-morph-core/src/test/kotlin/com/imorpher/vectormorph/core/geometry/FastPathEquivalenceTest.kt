package com.imorpher.vectormorph.core.geometry

import com.imorpher.vectormorph.core.matching.ContourAligner
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

/**
 * Equivalence guards for the measured fast paths.
 *
 * The single-pass [measureContourMetrics] must produce exactly the values of the standalone
 * helpers it replaced, and the shift-based AUTO alignment must choose the same rotation as the
 * legacy "rotate, re-measure, re-sample" loop.
 */
class FastPathEquivalenceTest {

    private fun circle(cx: Float, cy: Float, r: Float): ContourData {
        val k = r * 0.5522848f
        return ContourData(
            listOf(
                Cubic(cx, cy - r, cx + k, cy - r, cx + r, cy - k, cx + r, cy),
                Cubic(cx + r, cy, cx + r, cy + k, cx + k, cy + r, cx, cy + r),
                Cubic(cx, cy + r, cx - k, cy + r, cx - r, cy + k, cx - r, cy),
                Cubic(cx - r, cy, cx - r, cy - k, cx - k, cy - r, cx, cy - r),
            ),
            closed = true,
        )
    }

    private fun square(): ContourData = ContourData.fromPolygon(
        listOf(
            floatArrayOf(0f, 0f),
            floatArrayOf(10f, 0f),
            floatArrayOf(10f, 10f),
            floatArrayOf(0f, 10f),
        ),
        closed = true,
    )

    private fun openCurve(): ContourData = ContourData(
        listOf(
            Cubic(0f, 0f, 2f, 14f, 10f, -8f, 16f, 6f),
            Cubic.line(16f, 6f, 30f, 6f),
            Cubic(30f, 6f, 34f, 12f, 24f, 20f, 8f, 16f),
        ),
        closed = false,
    )

    private val shapes = listOf("circle" to circle(12f, 12f, 10f), "square" to square(), "open" to openCurve())

    @Test
    fun combinedMetricsMatchStandaloneHelpers() {
        for ((name, contour) in shapes) {
            val metrics = measureContourMetrics(contour)
            val arc = measureContour(contour)
            assertEquals("$name total length", arc.totalLength, metrics.arc.totalLength, 0f)
            assertArrayEquals("$name segment lengths", arc.segmentLengths, metrics.arc.segmentLengths, 0f)
            assertArrayEquals("$name cumulative", arc.cumulativeLength, metrics.arc.cumulativeLength, 0f)
            assertArrayEquals("$name bounds", bounds(contour), metrics.bounds, 0f)
            assertEquals("$name signed area", signedArea(contour), metrics.signedArea, 0f)
            val center = centroid(contour)
            assertEquals("$name centroid x", center[0], metrics.centroidX, 0f)
            assertEquals("$name centroid y", center[1], metrics.centroidY, 0f)
        }
    }

    @Test
    fun autoAlignChoosesTheLegacyBestCandidateForSameShapeCounts() {
        assertAlignsLikeLegacy(square(), square().rotateStart(3, 0f))
    }

    @Test
    fun autoAlignChoosesTheLegacyBestCandidateForDifferentShapeCounts() {
        val triangle = ContourData.fromPolygon(
            listOf(floatArrayOf(5f, 0f), floatArrayOf(10f, 10f), floatArrayOf(0f, 10f)),
            closed = true,
        ).rotateStart(1, 0f)
        assertAlignsLikeLegacy(square(), triangle)
    }

    private fun assertAlignsLikeLegacy(source: ContourData, target: ContourData) {
        val (legacyTarget, legacyOffset) = legacyAutoAlign(source, target)
        val (_, aligned, offset) = ContourAligner.autoAlign(source, target)
        assertEquals("chosen offset", legacyOffset, offset, 1e-6f)
        assertEquals("aligned start x", legacyTarget.startX, aligned.startX, 1e-4f)
        assertEquals("aligned start y", legacyTarget.startY, aligned.startY, 1e-4f)
        // And the chosen rotation must genuinely reduce correspondence error.
        assertTrue(
            ContourAligner.correspondenceError(source, aligned) <=
                ContourAligner.correspondenceError(source, target) + 1e-4f,
        )
    }

    /** The pre-optimization AUTO loop: every candidate is rotated, re-measured and re-sampled. */
    private fun legacyAutoAlign(source: ContourData, target: ContourData): Pair<ContourData, Float> {
        val srcArc = measureContour(source)
        val sampleCount = min(24, maxOf(source.segments.size, target.segments.size) * 2).coerceAtLeast(8)
        val srcSamples = ContourAligner.sampleByArcFraction(source, srcArc, sampleCount)

        var bestTarget = target
        var bestError = Float.MAX_VALUE
        var bestOffset = 0f

        fun score(rotated: ContourData): Float {
            val rotArc = measureContour(rotated)
            val tgtSamples = ContourAligner.sampleByArcFraction(rotated, rotArc, sampleCount)
            var error = 0f
            for (k in 0 until sampleCount) {
                val dx = srcSamples[k][0] - tgtSamples[k][0]
                val dy = srcSamples[k][1] - tgtSamples[k][1]
                error += dx * dx + dy * dy
            }
            return error
        }

        for (segIdx in target.segments.indices) {
            val rotated = target.rotateStart(segIdx, 0f)
            val error = score(rotated)
            if (error < bestError) {
                bestError = error
                bestTarget = rotated
                bestOffset = segIdx.toFloat() / target.segments.size
            }
        }
        if (target.segments.isNotEmpty()) {
            for (t in listOf(0.25f, 0.5f, 0.75f)) {
                val rotated = target.rotateStart(0, t)
                val error = score(rotated)
                if (error < bestError) {
                    bestError = error
                    bestTarget = rotated
                    bestOffset = t / target.segments.size
                }
            }
        }
        return bestTarget to bestOffset
    }

    @Test
    fun equalizeKeepsSegmentLengthsBalancedFromTheSharedArcTable() {
        val source = circle(12f, 12f, 10f)
        val equalized = com.imorpher.vectormorph.core.geometry.Subdivider.equalize(source, 32)
        assertEquals(32, equalized.segments.size)
        val metrics = measureContourMetrics(equalized)
        val average = metrics.arc.totalLength / metrics.arc.segmentLengths.size
        // Subdivision is proportional to source segment length (a circle is uniform), so the
        // pieces must stay close to the average; this guards the reused cumulative table.
        for (length in metrics.arc.segmentLengths) {
            assertTrue("piece $length vs average $average", abs(length - average) < average * 0.08f)
        }
    }
}
