package com.imorpher.vectormorph.core.interpolation

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.geometry.Offset
import com.imorpher.vectormorph.core.gradients.BrushSpec
import com.imorpher.vectormorph.core.model.ColorInterpolationSpace
import kotlin.math.max

/**
 * Interpolates [BrushSpec]s: gradient → gradient, solid → gradient, gradient → solid,
 * in any configured color space. Stops are re-sampled onto the union of both gradients' stop
 * positions (never by inventing geometry) so both sides keep their original look at t=0 and t=1.
 * Pairs that cannot be interpolated (unknown brush kinds, linear vs radial etc.) crossfade.
 */
object GradientInterpolator {

    /** The resolved result of interpolating two brush specs at some fraction. */
    sealed class Result {
        /** One interpolated brush, drawn with the given extra alpha multiplier. */
        data class Interpolated(val brush: Brush, val alpha: Float) : Result()

        /** Two brushes drawn on top of each other with complementary alphas. */
        data class Crossfade(val fromBrush: Brush, val toBrush: Brush, val progress: Float) : Result()

        /** Nothing to draw (both sides empty). */
        object None : Result()
    }

    /**
     * Resolves what to draw between [from] and [to] at fraction [t]:
     *  - both null → [Result.None]
     *  - one side null or either [BrushSpec.Unknown] → [Result.Crossfade] (kept brushes)
     *  - same gradient kind (or a solid promoted to the other side's kind) → [Result.Interpolated]
     *  - different gradient kinds (linear vs radial vs sweep) → [Result.Crossfade]
     */
    fun interpolate(
        from: BrushSpec?,
        to: BrushSpec?,
        t: Float,
        space: ColorInterpolationSpace,
    ): Result {
        // Resolve Compose's sentinel coordinates defensively for direct core callers; compiled
        // vectors already resolved them against their real viewport.
        val a = from?.resolveFinite(1f, 1f)
        val b = to?.resolveFinite(1f, 1f)
        return when {
            a == null && b == null -> Result.None
            a == null -> Result.Crossfade(transparentBrush(), b!!.buildBrush(), t.coerceIn(0f, 1f))
            b == null -> Result.Crossfade(a.buildBrush(), transparentBrush(), t.coerceIn(0f, 1f))
            a is BrushSpec.Unknown || b is BrushSpec.Unknown ->
                Result.Crossfade(a.buildBrush(), b.buildBrush(), t.coerceIn(0f, 1f))
            a is BrushSpec.Solid && b is BrushSpec.Solid ->
                Result.Interpolated(
                    SolidColor(ColorInterpolator.lerp(a.color, b.color, t, space)),
                    1f,
                )
            a is BrushSpec.Solid || b is BrushSpec.Solid -> {
                // solid ↔ gradient: promote the solid to a 2-stop gradient of the other kind
                val gradientA = if (a is BrushSpec.Solid) promoteSolid(a, b) else a
                val gradientB = if (b is BrushSpec.Solid) promoteSolid(b, a) else b
                if (gradientA != null && gradientB != null && compatibleKinds(gradientA, gradientB)) {
                    Result.Interpolated(lerpSameKind(gradientA, gradientB, t, space), 1f)
                } else {
                    Result.Crossfade(a.buildBrush(), b.buildBrush(), t.coerceIn(0f, 1f))
                }
            }
            compatibleKinds(a, b) -> Result.Interpolated(lerpSameKind(a, b, t, space), 1f)
            else -> Result.Crossfade(a.buildBrush(), b.buildBrush(), t.coerceIn(0f, 1f))
        }
    }

    // ------------------------------------------------------------------ kind handling

    /** Whether both specs share the same gradient kind and can interpolate parameter-wise. */
    private fun compatibleKinds(a: BrushSpec, b: BrushSpec): Boolean =
        (a is BrushSpec.Linear && b is BrushSpec.Linear) ||
            (a is BrushSpec.Radial && b is BrushSpec.Radial) ||
            (a is BrushSpec.Sweep && b is BrushSpec.Sweep)

    /** Promotes a solid color to a flat 2-stop gradient shaped like [like]. */
    private fun promoteSolid(solid: BrushSpec.Solid, like: BrushSpec): BrushSpec? = when (like) {
        is BrushSpec.Linear -> BrushSpec.Linear(
            colors = listOf(solid.color, solid.color),
            stops = listOf(0f, 1f),
            startX = like.startX, startY = like.startY,
            endX = like.endX, endY = like.endY,
            angleDegrees = like.angleDegrees,
        )
        is BrushSpec.Radial -> BrushSpec.Radial(
            colors = listOf(solid.color, solid.color),
            stops = listOf(0f, 1f),
            centerX = like.centerX, centerY = like.centerY,
            radius = like.radius,
        )
        is BrushSpec.Sweep -> BrushSpec.Sweep(
            colors = listOf(solid.color, solid.color),
            stops = listOf(0f, 1f),
            centerX = like.centerX, centerY = like.centerY,
        )
        else -> null
    }

    /**
     * Interpolates two same-kind gradients: geometry (axis/center/radius), colors, and
     * stops all move together. Linear gradients with angle metadata rotate along the
     * shortest angular route instead of lerping raw endpoints.
     */
    private fun lerpSameKind(a: BrushSpec, b: BrushSpec, t: Float, space: ColorInterpolationSpace): Brush =
        when {
            a is BrushSpec.Linear && b is BrushSpec.Linear -> {
                val stops = mergedStops(a.colors, a.stops, b.colors, b.stops, t, space)
                val start: Offset
                val end: Offset
                if (a.angleDegrees != null && b.angleDegrees != null) {
                    val centerX = lerpFloat((a.startX + a.endX) * 0.5f, (b.startX + b.endX) * 0.5f, t)
                    val centerY = lerpFloat((a.startY + a.endY) * 0.5f, (b.startY + b.endY) * 0.5f, t)
                    val lengthA = kotlin.math.hypot(a.endX - a.startX, a.endY - a.startY)
                    val lengthB = kotlin.math.hypot(b.endX - b.startX, b.endY - b.startY)
                    val length = lerpFloat(lengthA, lengthB, t)
                    val radians = Math.toRadians(ColorInterpolator.lerpAngleDeg(a.angleDegrees, b.angleDegrees, t).toDouble())
                    val dx = kotlin.math.cos(radians).toFloat() * length * 0.5f
                    val dy = kotlin.math.sin(radians).toFloat() * length * 0.5f
                    start = Offset(centerX - dx, centerY - dy)
                    end = Offset(centerX + dx, centerY + dy)
                } else {
                    start = Offset(a.startX + (b.startX - a.startX) * t, a.startY + (b.startY - a.startY) * t)
                    end = Offset(a.endX + (b.endX - a.endX) * t, a.endY + (b.endY - a.endY) * t)
                }
                Brush.linearGradient(*stops, start = start, end = end)
            }
            a is BrushSpec.Radial && b is BrushSpec.Radial -> {
                val stops = mergedStops(a.colors, a.stops, b.colors, b.stops, t, space)
                Brush.radialGradient(
                    *stops,
                    center = Offset(a.centerX + (b.centerX - a.centerX) * t, a.centerY + (b.centerY - a.centerY) * t),
                    radius = max(0.01f, a.radius + (b.radius - a.radius) * t),
                )
            }
            a is BrushSpec.Sweep && b is BrushSpec.Sweep -> {
                val stops = mergedStops(a.colors, a.stops, b.colors, b.stops, t, space)
                Brush.sweepGradient(
                    *stops,
                    center = Offset(a.centerX + (b.centerX - a.centerX) * t, a.centerY + (b.centerY - a.centerY) * t),
                )
            }
            else -> SolidColor(Color.Gray) // unreachable after compatibleKinds guard
        }

    // ------------------------------------------------------------------ stops

    /**
     * Fast path for the render-time gradient interpolation: computes the same merged ramp as
     * [lerpStops] directly as the `Array<Pair<Float, Color>>` Compose needs, without the
     * intermediate `sortedSetOf`, boxed Pair/Color lists and per-stop index mapping. Ascending
     * stops (the normal, valid case) take the merge path; unsorted/degenerate inputs fall back
     * to [lerpStops] so behavior stays byte-identical.
     */
    private fun mergedStops(
        colorsA: List<Color>,
        stopsA: List<Float>?,
        colorsB: List<Color>,
        stopsB: List<Float>?,
        t: Float,
        space: ColorInterpolationSpace,
    ): Array<Pair<Float, Color>> {
        if (colorsA.isEmpty() || colorsB.isEmpty()) {
            val (colors, stops) = lerpStops(colorsA, stopsA, colorsB, stopsB, t, space)
            return Array(stops.size) { i -> stops[i] to colors[i] }
        }
        val positionsA = normalizedPositions(colorsA.size, stopsA)
        val positionsB = normalizedPositions(colorsB.size, stopsB)
        if (!isAscending(positionsA) || !isAscending(positionsB)) {
            val (colors, stops) = lerpStops(colorsA, stopsA, colorsB, stopsB, t, space)
            return Array(stops.size) { i -> stops[i] to colors[i] }
        }

        val nA = positionsA.size
        val nB = positionsB.size
        val out = ArrayList<Pair<Float, Color>>(nA + nB)
        var scanA = 0
        var scanB = 0
        var sampleA = 0
        var sampleB = 0
        while (scanA < nA || scanB < nB) {
            val position = when {
                scanA >= nA -> positionsB[scanB]
                scanB >= nB -> positionsA[scanA]
                positionsA[scanA].compareTo(positionsB[scanB]) <= 0 -> positionsA[scanA]
                else -> positionsB[scanB]
            }
            // Both sides advance past every stop at/before the union position; duplicates
            // resolve to the same last-index sample the list implementation used.
            while (scanA < nA && positionsA[scanA].compareTo(position) <= 0) {
                sampleA = scanA
                scanA++
            }
            while (scanB < nB && positionsB[scanB].compareTo(position) <= 0) {
                sampleB = scanB
                scanB++
            }
            val colorA = sampleAt(positionsA, colorsA, sampleA, position, space)
            val colorB = sampleAt(positionsB, colorsB, sampleB, position, space)
            out.add(position to ColorInterpolator.lerp(colorA, colorB, t, space))
        }
        return out.toTypedArray()
    }

    /** Position per color, distributing stops evenly when missing or mismatched. */
    private fun normalizedPositions(colorCount: Int, stops: List<Float>?): FloatArray {
        val positions = FloatArray(colorCount)
        if (stops == null || stops.size != colorCount) {
            for (i in 0 until colorCount) {
                positions[i] = if (colorCount <= 1) 0f else i.toFloat() / (colorCount - 1)
            }
        } else {
            for (i in 0 until colorCount) positions[i] = stops[i].coerceIn(0f, 1f)
        }
        return positions
    }

    private fun isAscending(positions: FloatArray): Boolean {
        for (i in 1 until positions.size) {
            if (positions[i].compareTo(positions[i - 1]) < 0) return false
        }
        return true
    }

    /** [sampleAt] over the compact position/color arrays of the fast merge path. */
    private fun sampleAt(
        positions: FloatArray,
        colors: List<Color>,
        idx: Int,
        p: Float,
        space: ColorInterpolationSpace,
    ): Color {
        val s = positions[idx]
        if (s >= p || idx == positions.size - 1) return colors[idx]
        val next = positions[idx + 1]
        val span = next - s
        if (span <= 0f) return colors[idx + 1]
        val f = (p - s) / span
        return ColorInterpolator.lerp(colors[idx], colors[idx + 1], f, space)
    }

    /**
     * Merges two gradient ramps onto the union of their stop positions and lerps the color at
     * every stop by [t]. Both sides keep their authored look at t = 0 / t = 1; stops present on
     * only one side are sampled from the other ramp (constant before its first / after its last
     * stop, linear in between). Used by the same-kind gradient interpolation.
     */
    internal fun lerpStops(
        colorsA: List<Color>,
        stopsA: List<Float>?,
        colorsB: List<Color>,
        stopsB: List<Float>?,
        t: Float,
        space: ColorInterpolationSpace,
    ): Pair<List<Color>, List<Float>> {
        val normA = normalizeStops(colorsA, stopsA)
        val normB = normalizeStops(colorsB, stopsB)

        val positions = sortedSetOf<Float>()
        normA.forEach { positions.add(it.first) }
        normB.forEach { positions.add(it.first) }

        val outColors = ArrayList<Color>(positions.size)
        val outStops = ArrayList<Float>(positions.size)
        var ia = 0
        var ib = 0
        for (p in positions) {
            while (ia < normA.size - 1 && normA[ia + 1].first <= p) ia++
            while (ib < normB.size - 1 && normB[ib + 1].first <= p) ib++
            val ca = sampleAt(normA, p, ia, space)
            val cb = sampleAt(normB, p, ib, space)
            outColors.add(ColorInterpolator.lerp(ca, cb, t, space))
            outStops.add(p)
        }
        return outColors to outStops
    }

    /** Pairs colors with stops, distributing stops evenly when missing or mismatched. */
    private fun normalizeStops(colors: List<Color>, stops: List<Float>?): List<Pair<Float, Color>> {
        return if (stops == null || stops.size != colors.size) {
            val n = colors.size
            colors.mapIndexed { i, c ->
                (if (n <= 1) 0f else i.toFloat() / (n - 1)) to c
            }
        } else {
            colors.mapIndexed { i, c -> stops[i].coerceIn(0f, 1f) to c }
        }
    }

    /** Color of the ramp [stops] at position [p], starting the search at index [idx]. */
    private fun sampleAt(stops: List<Pair<Float, Color>>, p: Float, idx: Int, space: ColorInterpolationSpace): Color {
        val s = stops[idx]
        if (s.first >= p || idx == stops.size - 1) return s.second
        val next = stops[idx + 1]
        val span = next.first - s.first
        if (span <= 0f) return next.second
        val f = (p - s.first) / span
        return ColorInterpolator.lerp(s.second, next.second, f, space)
    }

    // ------------------------------------------------------------------ brush building

    /**
     * Rebuilds a renderable Compose [Brush] from this spec. The inverse of
     * [BrushSpec.from] for built-in brushes; [BrushSpec.Unknown] returns its captured brush.
     */
    fun BrushSpec.buildBrush(): Brush = when (val spec = resolveFinite(1f, 1f)) {
        is BrushSpec.Solid -> SolidColor(spec.color)
        is BrushSpec.Linear -> if (spec.stops == null) {
            Brush.linearGradient(spec.colors, start = Offset(spec.startX, spec.startY), end = Offset(spec.endX, spec.endY))
        } else {
            Brush.linearGradient(*spec.stops.mapIndexed { i, stop -> stop to spec.colors[i] }.toTypedArray(), start = Offset(spec.startX, spec.startY), end = Offset(spec.endX, spec.endY))
        }
        is BrushSpec.Radial -> if (spec.stops == null) {
            Brush.radialGradient(spec.colors, center = Offset(spec.centerX, spec.centerY), radius = max(0.01f, spec.radius))
        } else {
            Brush.radialGradient(*spec.stops.mapIndexed { i, stop -> stop to spec.colors[i] }.toTypedArray(), center = Offset(spec.centerX, spec.centerY), radius = max(0.01f, spec.radius))
        }
        is BrushSpec.Sweep -> if (spec.stops == null) {
            Brush.sweepGradient(spec.colors, center = Offset(spec.centerX, spec.centerY))
        } else {
            Brush.sweepGradient(*spec.stops.mapIndexed { i, stop -> stop to spec.colors[i] }.toTypedArray(), center = Offset(spec.centerX, spec.centerY))
        }
        is BrushSpec.Unknown -> spec.brush
    }

    /** Scalar lerp helper for gradient geometry. */
    private fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /** The fully transparent paint used when one crossfade endpoint is absent. */
    private val TransparentSolid: Brush = SolidColor(Color.Transparent)

    private fun transparentBrush(): Brush = TransparentSolid
}
