package com.imorpher.vectormorph.core.compiler

import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import com.imorpher.vectormorph.core.geometry.ArcLengthData
import com.imorpher.vectormorph.core.geometry.ContourData
import com.imorpher.vectormorph.core.geometry.measureContourMetrics
import com.imorpher.vectormorph.core.gradients.BrushSpec
import com.imorpher.vectormorph.core.model.PreparedPath
import com.imorpher.vectormorph.core.model.Transform2D
import kotlin.math.abs

/**
 * Builds one [PreparedPath] from already-normalized contours.
 *
 * [VectorCompiler] uses this for `ImageVector` paths; geometry adapters (Compose `Shape` and
 * `Path`) use it so every input family feeds the planner the same precomputed features: bounds,
 * centroid, area, arc lengths, winding signs, and reveal start fractions.
 */
internal object PreparedPathFactory {

    /**
     * Computes every planning feature for [contours] and returns an immutable [PreparedPath].
     * Pure: equal inputs produce equal features, so adapter results cache under the same
     * structural content keys as compiled vectors.
     */
    fun build(
        name: String,
        index: Int,
        groupNames: List<String>,
        contours: List<ContourData>,
        fill: BrushSpec?,
        fillAlpha: Float,
        stroke: BrushSpec?,
        strokeAlpha: Float,
        strokeWidth: Float,
        strokeLineCap: StrokeCap,
        strokeLineJoin: StrokeJoin,
        strokeLineMiter: Float,
        pathFillType: PathFillType,
        clipContours: List<ContourData>,
        sourceTransform: Transform2D,
    ): PreparedPath {
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var sumArea = 0f
        var sumLen = 0f
        val contourLens = FloatArray(contours.size)
        val windings = IntArray(contours.size)
        val arcs = ArrayList<ArcLengthData>(contours.size)
        var cx = 0f
        var cy = 0f
        var cWeight = 0f

        for ((i, c) in contours.withIndex()) {
            // One sampled pass yields bounds, winding, length and centroid together.
            val metrics = measureContourMetrics(c)
            val b = metrics.bounds
            if (b[0] < minX) minX = b[0]
            if (b[1] < minY) minY = b[1]
            if (b[2] > maxX) maxX = b[2]
            if (b[3] > maxY) maxY = b[3]
            val area = metrics.signedArea
            sumArea += abs(area)
            val arc = metrics.arc
            contourLens[i] = arc.totalLength
            sumLen += arc.totalLength
            windings[i] = if (area > 1e-6f) 1 else if (area < -1e-6f) -1 else 0
            arcs.add(arc)
            val w = abs(area).coerceAtLeast(1e-3f)
            cx += metrics.centroidX * w
            cy += metrics.centroidY * w
            cWeight += w
        }
        if (cWeight > 0f) {
            cx /= cWeight
            cy /= cWeight
        }

        return PreparedPath(
            name = name,
            index = index,
            groupNames = groupNames,
            contours = contours,
            fill = fill,
            fillAlpha = fillAlpha,
            stroke = stroke,
            strokeAlpha = strokeAlpha,
            strokeWidth = strokeWidth,
            strokeLineCap = strokeLineCap,
            strokeLineJoin = strokeLineJoin,
            strokeLineMiter = strokeLineMiter,
            pathFillType = pathFillType,
            clipContours = clipContours,
            sourceTransform = sourceTransform,
            bounds = if (contours.isEmpty()) floatArrayOf(0f, 0f, 0f, 0f)
            else floatArrayOf(minX, minY, maxX, maxY),
            centroidX = cx,
            centroidY = cy,
            area = sumArea,
            totalLength = sumLen,
            contourLengths = contourLens,
            windingSigns = windings,
            arcLengths = arcs,
        )
    }
}
