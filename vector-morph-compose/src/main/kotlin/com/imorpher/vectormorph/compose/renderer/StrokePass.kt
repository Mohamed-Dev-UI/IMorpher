package com.imorpher.vectormorph.compose.renderer

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.imorpher.vectormorph.core.animation.PathFrameValues
import com.imorpher.vectormorph.core.geometry.ArcLengthData
import com.imorpher.vectormorph.core.geometry.ContourData
import com.imorpher.vectormorph.core.interpolation.GeometryInterpolator
import com.imorpher.vectormorph.core.interpolation.GradientInterpolator
import com.imorpher.vectormorph.core.model.PreparedPath
import com.imorpher.vectormorph.core.model.TimingMode
import com.imorpher.vectormorph.core.model.effect.ClipAxis
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.model.effect.WindingDirection
import com.imorpher.vectormorph.core.plan.ContourPairPlan
import com.imorpher.vectormorph.core.plan.PathPairPlan
import kotlin.math.hypot
import kotlin.math.max

/** Arc samples used to approximate a geometric start anchor on a measured contour. */
private const val START_SAMPLES = 48

/** How the pen traverses the measured contour. */
private sealed interface StrokeTravel {
    /** Start → end along the contour direction. */
    data object Forward : StrokeTravel

    /** End → start. */
    data object Reverse : StrokeTravel

    /** Grows from the resolved anchor outwards to both ends. */
    data object CenterOut : StrokeTravel

    /** Grows inwards from both ends towards the arc midpoint. */
    data object OutsideIn : StrokeTravel
}

/** Maps a typed [StrokeReveal] (or the effect-less default) to its traversal. */
private fun StrokeReveal?.travelOf(): StrokeTravel = when (this) {
    null -> StrokeTravel.Forward
    StrokeReveal.OutsideIn -> StrokeTravel.OutsideIn
    is StrokeReveal.AlongPath -> when (travel) {
        StrokeReveal.StrokeTravel.Forward -> StrokeTravel.Forward
        StrokeReveal.StrokeTravel.Reverse -> StrokeTravel.Reverse
        is StrokeReveal.StrokeTravel.CenterOut -> StrokeTravel.CenterOut
        is StrokeReveal.StrokeTravel.Winding -> StrokeTravel.Forward
    }
}

/**
 * Stroke pass: paints strokes and extracts the visible arc of the pen-drawing reveal.
 *
 * The pass owns the reveal scratch [strokePath] and [measure] and the reversed-contour cache.
 * It borrows static contour geometry through [pathOf], interpolated geometry through [morphOf]
 * (the renderer caches both, shared with the fill pass), and reveal clipping through [clips].
 * Stroke painting itself is stateless and lives in top-level [DrawScope] extensions.
 *
 * Reveal input is a typed [StrokeReveal] (from the timeline track or the pair's applied
 * effect). The effect-less default is a forward traversal anchored near the bounds'
 * top-left corner.
 */
internal class StrokePass(
    /** Reveal clipping. */
    private val clips: ClipPass,
    /** Immutable contour geometry as a Compose [Path] (the renderer's static cache). */
    private val pathOf: (ContourData) -> Path,
    /** Interpolated contour geometry of one morphing pair, from the renderer's shared cache. */
    private val morphOf: MorphContourPathOf,
) {

    /** Revealed stroke geometry for the segment currently being extracted. */
    private val strokePath = Path()

    /** Arc-length engine behind every stroke reveal. */
    private val measure = PathMeasure()

    /** Positions sampled along the measured contour for start-anchor resolution. */
    private val startSampleXs = FloatArray(START_SAMPLES + 1)
    private val startSampleYs = FloatArray(START_SAMPLES + 1)

    /** Reversed contours for winding-ordered reveals, built once per plan. */
    private val reversedContourCache = HashMap<ContourData, ContourData>()

    /** Drops per-plan state; called when the renderer switches plans. */
    internal fun onPlanChanged() {
        reversedContourCache.clear()
    }

    /**
     * Paints the stroke of one morphing pair at [morphT], inside the caller's already
     * transformed [drawScope] — the pen effect.
     *
     * Custom reveal contours replace the traversal entirely; otherwise every paired contour is
     * revealed through [buildRevealedStrokePath], and each side's unmatched contours fade in
     * and out with the pair's own alphas.
     *
     * [strokeReveal] is the active typed effect (timeline track first, pair-level applied
     * effect second, default last). [timing] carries the configuration's traversal policy.
     * [anchorCollector] feeds the debug overlay's sink (null unless anchors are actually being
     * collected, so a debug-free frame resolves geometry exactly as before).
     */
    internal fun drawMorph(
        drawScope: DrawScope,
        pair: PathPairPlan,
        f: PreparedPath,
        t: PreparedPath,
        morphT: Float,
        result: GradientInterpolator.Result,
        alpha: Float,
        strokeWidth: Float,
        props: PathFrameValues,
        strokeReveal: StrokeReveal?,
        clipContours: List<ContourData>,
        clipProgress: Float,
        clipAxis: ClipAxis?,
        drawProgress: Float?,
        timing: TimingMode,
        anchorCollector: ((anchorX: Float, anchorY: Float, travelLength: Float) -> Unit)?,
    ) {
        if (result is GradientInterpolator.Result.None || alpha <= 0.003f || strokeWidth <= 0f) return
        val style = Stroke(
            width = strokeWidth,
            cap = t.strokeLineCap,
            join = t.strokeLineJoin,
            miter = t.strokeLineMiter,
        )
        val customStrokeContours = props.customOverrides?.strokeRevealContours
        if (customStrokeContours != null) {
            customStrokeContours.forEach { contour ->
                clips.withClipReveal(drawScope, clipContours, clipProgress, clipAxis) {
                    paintStroke(pathOf(contour), result, alpha, style)
                }
            }
            return
        }
        val contourPairs = pair.contourPairs
        for (ci in contourPairs.indices) {
            val cp = contourPairs[ci]
            val path = morphOf(pair.index, ci, cp, morphT, false)
            if (drawProgress != null && drawProgress <= 0f) continue
            if (drawProgress != null && drawProgress < 1f) {
                val strokeGeometry = if (cp.from.closed && shouldReverseWinding(cp.from.windingSign, strokeReveal))
                    morphOf(pair.index, ci, cp, morphT, true) else path
                val revealed = buildRevealedStrokePath(
                    source = strokeGeometry,
                    progress = drawProgress,
                    strokeReveal = strokeReveal,
                    cp = cp,
                    timingMode = timing,
                    contourIndex = ci,
                    contourCount = pair.contourPairs.size,
                    totalPathLength = max(f.totalLength, t.totalLength),
                    closed = cp.from.closed && cp.to.closed,
                    anchorCollector = anchorCollector,
                )
                if (revealed.isEmpty) continue
                clips.withClipReveal(drawScope, clipContours, clipProgress, clipAxis) {
                    paintStroke(revealed, result, alpha, style)
                }
            } else {
                clips.withClipReveal(drawScope, clipContours, clipProgress, clipAxis) {
                    paintStroke(path, result, alpha, style)
                }
            }
        }
        pair.fromOnlyContours.forEach { c ->
            clips.withClipReveal(drawScope, clipContours, clipProgress, clipAxis) {
                paintStroke(pathOf(c), result, alpha * (1f - morphT), style)
            }
        }
        pair.toOnlyContours.forEach { c ->
            clips.withClipReveal(drawScope, clipContours, clipProgress, clipAxis) {
                paintStroke(pathOf(c), result, alpha * morphT, style)
            }
        }
    }

    /**
     * Strokes one unchanged endpoint side, contour by contour, with the side's own style.
     * [strokeWidthOverride] replaces the authored width when the timeline animates it.
     */
    internal fun paintStaticSide(
        drawScope: DrawScope,
        side: PreparedPath,
        result: GradientInterpolator.Result,
        alpha: Float,
        strokeWidthOverride: Float?,
        strokeAlphaOverride: Float = 1f,
    ) {
        val width = strokeWidthOverride ?: side.strokeWidth
        if (result is GradientInterpolator.Result.None || side.strokeAlpha <= 0f || width <= 0f) return
        val strokeAlpha = alpha * side.strokeAlpha * strokeAlphaOverride
        val style = Stroke(
            width = width,
            cap = side.strokeLineCap,
            join = side.strokeLineJoin,
            miter = side.strokeLineMiter,
        )
        side.contours.forEach { drawScope.paintStroke(pathOf(it), result, strokeAlpha, style) }
    }

    /**
     * Draws one single-sided path on contour by contour with the pen effect, winding-ordered
     * per [strokeReveal]; [clipProgress]/[clipAxis] reveal the path's own inherited group clip.
     * [anchorCollector] feeds the debug overlay and is null unless anchors are collected.
     */
    internal fun drawMissingSide(
        drawScope: DrawScope,
        side: PreparedPath,
        result: GradientInterpolator.Result,
        alpha: Float,
        drawProgress: Float,
        strokeReveal: StrokeReveal?,
        clipProgress: Float,
        clipAxis: ClipAxis?,
        timing: TimingMode,
        anchorCollector: ((anchorX: Float, anchorY: Float, travelLength: Float) -> Unit)?,
    ) {
        // Width/style/alpha are side constants: build the Stroke once, not per contour.
        if (result is GradientInterpolator.Result.None || side.strokeWidth <= 0f) return
        val style = Stroke(
            width = side.strokeWidth,
            cap = side.strokeLineCap,
            join = side.strokeLineJoin,
            miter = side.strokeLineMiter,
        )
        val alphaTotal = alpha * side.strokeAlpha
        for (contourIndex in side.contours.indices) {
            val contour = side.contours[contourIndex]
            val path = pathOf(contour)
            val winding = side.windingSigns.getOrNull(contourIndex) ?: 0
            val strokeSource = if (contour.closed && shouldReverseWinding(winding, strokeReveal))
                pathOf(reversedContour(contour)) else path
            val revealed = buildRevealedStrokePath(
                source = strokeSource,
                progress = drawProgress,
                strokeReveal = strokeReveal,
                cp = null,
                timingMode = timing,
                contourIndex = contourIndex,
                contourCount = side.contours.size,
                totalPathLength = side.totalLength,
                staticArc = side.arcLengths.getOrNull(contourIndex),
                closed = contour.closed,
                anchorCollector = anchorCollector,
            )
            clips.withClipReveal(drawScope, side.clipContours, clipProgress, clipAxis) {
                paintStroke(revealed, result, alphaTotal, style)
            }
        }
    }

    /**
     * Extracts the visible portion of [source] according to [progress] and the typed reveal,
     * using arc-length measurement — constant visual speed, exact geometry.
     *
     * [anchorCollector] feeds the debug overlay the resolved anchor — the exact point the
     * start-fraction selection chose, as PathMeasure.getPosition reports it — plus a
     * travel-arrow length sized to ≈10% of the measured contour's bounds diagonal. It is
     * consulted only for mid-reveal windows and only when the callers supply it (debug toggles
     * on), so resolution behavior and default pixel output are untouched.
     */
    internal fun buildRevealedStrokePath(
        source: Path,
        progress: Float,
        strokeReveal: StrokeReveal?,
        cp: ContourPairPlan?,
        timingMode: TimingMode = TimingMode.UNIFORM,
        contourIndex: Int = 0,
        contourCount: Int = 1,
        totalPathLength: Float = cp?.from?.totalLength ?: 0f,
        staticArc: ArcLengthData? = null,
        closed: Boolean = true,
        anchorCollector: ((anchorX: Float, anchorY: Float, travelLength: Float) -> Unit)? = null,
    ): Path {
        measure.setPath(source, false)
        val len = measure.length
        strokePath.rewind()
        if (len <= 0f) return strokePath

        val rawProgress = progress.coerceIn(0f, 1f)
        val arc = cp?.from?.arcLength ?: staticArc
        val p = when (timingMode) {
            TimingMode.BY_COMMAND -> if (arc == null) rawProgress else
                GeometryInterpolator.mapDrawProgress(rawProgress, timingMode, arc, contourIndex, contourCount)
            TimingMode.BY_PATH -> if (arc == null) rawProgress else
                GeometryInterpolator.mapDrawProgress(rawProgress, timingMode, arc, contourIndex, contourCount)
            TimingMode.BY_PATH_LENGTH -> if (arc == null || arc.totalLength <= 1e-5f || totalPathLength <= 1e-5f) rawProgress
                else (rawProgress * totalPathLength / arc.totalLength).coerceIn(0f, 1f)
            TimingMode.UNIFORM -> rawProgress
        }
        if (p >= 1f) return source

        val startFrac = resolveStartFraction(strokeReveal, measure, len)
        val s = startFrac * len

        // Debug overlay collection: measure the resolved anchor point and an arrow length
        // from the contour's own bounds — once, before any traversal decision.
        anchorCollector?.let { collector ->
            val position = measure.getPosition(s)
            if (position.x.isFinite() && position.y.isFinite()) {
                var minX = position.x; var minY = position.y
                var maxX = position.x; var maxY = position.y
                val samples = 48
                for (i in 0..samples) {
                    val sample = measure.getPosition(len * i / samples)
                    if (!sample.x.isFinite() || !sample.y.isFinite()) continue
                    if (sample.x < minX) minX = sample.x
                    if (sample.y < minY) minY = sample.y
                    if (sample.x > maxX) maxX = sample.x
                    if (sample.y > maxY) maxY = sample.y
                }
                collector(position.x, position.y, hypot(maxX - minX, maxY - minY) * 0.1f)
            }
        }

        when (val travel = strokeReveal.travelOf()) {
            StrokeTravel.Forward -> {
                val end = s + p * len
                if (end <= len) {
                    measure.getSegment(s, end, strokePath, true)
                } else if (s >= len - 1e-3f) {
                    measure.getSegment(0f, end - len, strokePath, true)
                } else {
                    val opened = measure.getSegment(s, len, strokePath, true)
                    if (opened) {
                        measure.getSegment(0f, end - len, strokePath, !opened || !closed)
                    } else {
                        measure.getSegment(0f, end - len, strokePath, true)
                    }
                }
            }

            StrokeTravel.Reverse -> {
                val begin = s - p * len
                if (begin >= 0f) {
                    measure.getSegment(begin, s, strokePath, true)
                } else if (s <= 1e-3f) {
                    measure.getSegment(len + begin, len, strokePath, true)
                } else {
                    val wrapped = measure.getSegment(len + begin, len, strokePath, true)
                    measure.getSegment(0f, s, strokePath, !wrapped || !closed)
                }
            }

            StrokeTravel.CenterOut -> {
                // Constant-speed fronts that continue across the contour seam (arc 0).
                val half = p * len / 2f
                if (half * 2f >= len) return source
                val lo = s - half
                val hi = s + half
                when {
                    hi <= lo -> Unit
                    lo >= 0f && hi <= len -> measure.getSegment(lo, hi, strokePath, true)
                    lo < 0f -> {
                        val opened = if (len + lo >= len - 1e-3f) false else
                            measure.getSegment(len + lo, len, strokePath, true)
                        if (hi > 1e-3f) measure.getSegment(0f, hi, strokePath, !opened || !closed)
                    }
                    else -> {
                        val opened = if (lo >= len - 1e-3f) false else
                            measure.getSegment(lo, len, strokePath, true)
                        if (hi - len > 1e-3f) measure.getSegment(0f, hi - len, strokePath, !opened || !closed)
                    }
                }
            }

            StrokeTravel.OutsideIn -> {
                val quarter = p * len / 2f
                measure.getSegment(0f, quarter, strokePath, true)
                measure.getSegment(len - quarter, len, strokePath, true)
            }
        }
        return strokePath
    }

    /**
     * Resolves where the "pen" starts on the measured contour: the arc fraction nearest the
     * typed anchor's bounds position, or the literal `0`/`1`/`0.5` fractions for
     * Start/End/Center (and the explicit arc fraction for Custom). The effect-less default
     * and `OutsideIn` resolve near the bounds' top-left corner; `OutsideIn` ignores the
     * resolved position while traversing inwards from both ends.
     */
    private fun resolveStartFraction(
        strokeReveal: StrokeReveal?,
        measure: PathMeasure,
        len: Float,
    ): Float = when (strokeReveal) {
        null, StrokeReveal.OutsideIn -> fractionNear(measure, len, 0f, 0f)
        is StrokeReveal.AlongPath -> when (val anchor = strokeReveal.anchor) {
            StrokeReveal.StrokeAnchor.Start -> 0f
            StrokeReveal.StrokeAnchor.End -> 1f
            StrokeReveal.StrokeAnchor.Center -> 0.5f
            is StrokeReveal.StrokeAnchor.Custom -> anchor.arcFraction.coerceIn(0f, 1f)
            is StrokeReveal.StrokeAnchor.Corner -> when (anchor.corner) {
                StrokeReveal.Corner.TOP_LEFT -> fractionNear(measure, len, 0f, 0f)
                StrokeReveal.Corner.TOP_RIGHT -> fractionNear(measure, len, 1f, 0f)
                StrokeReveal.Corner.BOTTOM_LEFT -> fractionNear(measure, len, 0f, 1f)
                StrokeReveal.Corner.BOTTOM_RIGHT -> fractionNear(measure, len, 1f, 1f)
            }
            is StrokeReveal.StrokeAnchor.Edge -> when (anchor.edge) {
                StrokeReveal.Edge.LEFT -> fractionNear(measure, len, 0f, 0.5f)
                StrokeReveal.Edge.RIGHT -> fractionNear(measure, len, 1f, 0.5f)
                StrokeReveal.Edge.TOP -> fractionNear(measure, len, 0.5f, 0f)
                StrokeReveal.Edge.BOTTOM -> fractionNear(measure, len, 0.5f, 1f)
            }
        }
    }

    /**
     * Samples the measured contour once, derives its sampled bounds, and returns the sampled
     * arc fraction (0..1) nearest the bounds-relative point ([nx], [ny] in 0..1).
     */
    private fun fractionNear(measure: PathMeasure, len: Float, nx: Float, ny: Float): Float {
        val samples = START_SAMPLES
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (i in 0..samples) {
            val position = measure.getPosition(len * i / samples)
            startSampleXs[i] = position.x
            startSampleYs[i] = position.y
            if (!position.x.isFinite() || !position.y.isFinite()) continue
            if (position.x < minX) minX = position.x
            if (position.y < minY) minY = position.y
            if (position.x > maxX) maxX = position.x
            if (position.y > maxY) maxY = position.y
        }
        if (minX == Float.MAX_VALUE) return 0f

        val ax = minX + (maxX - minX) * nx
        val ay = minY + (maxY - minY) * ny
        var best = 0f
        var bestD = Float.MAX_VALUE
        for (i in 0..samples) {
            val px = startSampleXs[i]
            val py = startSampleYs[i]
            if (!px.isFinite() || !py.isFinite()) continue
            val dx = px - ax
            val dy = py - ay
            val d = dx * dx + dy * dy
            if (d < bestD) {
                bestD = d
                best = i.toFloat() / samples
            }
        }
        return best
    }

    /**
     * Strokes caller-supplied custom contours, in order. [reveal] false means the callback
     * already produced the geometry to show and it is painted as-is; true runs each contour
     * through [buildRevealedStrokePath]. Contours with nothing to show, or a zero width, skip
     * the draw entirely.
     */
    internal fun drawCustomContours(
        drawScope: DrawScope,
        contours: List<ContourData>,
        result: GradientInterpolator.Result,
        alpha: Float,
        strokeWidth: Float,
        side: PreparedPath,
        reveal: Boolean,
        strokeReveal: StrokeReveal?,
        drawProgress: Float,
        timing: TimingMode,
        anchorCollector: ((anchorX: Float, anchorY: Float, travelLength: Float) -> Unit)?,
    ) {
        val style = Stroke(
            width = strokeWidth,
            cap = side.strokeLineCap,
            join = side.strokeLineJoin,
            miter = side.strokeLineMiter,
        )
        for (contour in contours) {
            val path = pathOf(contour)
            val shown = if (!reveal) path else buildRevealedStrokePath(
                source = path,
                progress = drawProgress,
                strokeReveal = strokeReveal,
                cp = null,
                timingMode = timing,
                anchorCollector = anchorCollector,
            )
            if (shown.isEmpty || strokeWidth <= 0f) continue
            drawScope.paintStroke(shown, result, alpha, style)
        }
    }

    /** The contour traversed end→start, cached so repeated reveals share one instance. */
    internal fun reversedContour(contour: ContourData): ContourData =
        reversedContourCache.getOrPut(contour) { contour.reversed() }

    /** Whether a contour must run backwards to honor a winding-addressed reveal. */
    internal fun shouldReverseWinding(windingSign: Int, strokeReveal: StrokeReveal?): Boolean {
        val winding = ((strokeReveal as? StrokeReveal.AlongPath)?.travel as? StrokeReveal.StrokeTravel.Winding)?.direction
        return when (winding) {
            WindingDirection.CLOCKWISE -> windingSign < 0
            WindingDirection.COUNTER_CLOCKWISE -> windingSign > 0
            null -> false
        }
    }
}

/** Strokes [path] with the resolved paint (one draw for interpolated, two for a crossfade). */
private fun DrawScope.paintStroke(
    path: Path,
    result: GradientInterpolator.Result,
    alpha: Float,
    style: Stroke,
) {
    when (result) {
        is GradientInterpolator.Result.Interpolated ->
            drawPathP(path, result.brush, alpha * result.alpha, style)
        is GradientInterpolator.Result.Crossfade -> {
            drawPathP(path, result.fromBrush, alpha * (1f - result.progress), style)
            drawPathP(path, result.toBrush, alpha * result.progress, style)
        }
        GradientInterpolator.Result.None -> Unit
    }
}

/** Alpha-guarded stroke draw: alphas at or below the visibility floor skip the op. */
private fun DrawScope.drawPathP(path: Path, brush: Brush, alpha: Float, style: Stroke) {
    if (alpha <= 0.003f) return
    drawPath(path, brush, alpha = alpha.coerceIn(0f, 1f), style = style)
}
