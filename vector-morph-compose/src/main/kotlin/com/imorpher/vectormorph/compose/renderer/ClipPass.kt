package com.imorpher.vectormorph.compose.renderer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import com.imorpher.vectormorph.core.geometry.ContourData
import com.imorpher.vectormorph.core.model.DrawDirection
import com.imorpher.vectormorph.core.model.PreparedPath
import com.imorpher.vectormorph.core.model.effect.ClipAxis
import com.imorpher.vectormorph.core.model.effect.ClipReveal
import com.imorpher.vectormorph.core.model.effect.FillAxis
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.plan.PathPairPlan
import com.imorpher.vectormorph.core.plan.interpolatedClipContours
import com.imorpher.vectormorph.core.reveal.DirectionMath
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Clip pass: applies inherited group clips, directional/radial clip reveals, and the moving
 * masks that reveal fills.
 *
 * The pass owns its scratch masks ([maskPath], [wedgePath], [radialPath]) and borrows contour
 * geometry through [pathOf], so clip drawing never builds a path twice. Helpers take the
 * [DrawScope] explicitly (inline member extensions cannot be invoked on a dispatch receiver
 * from another class), and stay inline: the per-frame reveal lambdas must not allocate.
 *
 * Clip reveal input is a typed [ClipReveal] ([ClipAxis] direction). Legacy `DrawDirection`
 * conversions stay internal. Fill reveal input is a typed [FillReveal]; [FillReveal.Linear]
 * carries its own [FillAxis] and feather band fraction (`0f` = hard clip, `0.15f` ≈ old fixed
 * band).
 */
internal class ClipPass(
    /** Immutable contour geometry as a Compose [Path] (the renderer's static cache). */
    private val pathOf: (ContourData) -> Path,
    /**
     * Appends one [ContourData]'s segments to a path without touching the static cache.
     * Interpolated clip contours are fresh instances every frame, so they must not be fed
     * to the identity-keyed [pathOf] cache — it would grow without bound while a looping
     * animation keeps the clip masks mid-morph.
     */
    private val appendContour: (Path, ContourData) -> Unit,
) {

    /** Mask for directional/sweep fill and clip reveals. */
    private val maskPath = Path()

    /** Clip wedge for directional clip reveals. */
    private val wedgePath = Path()

    /** Clip circle for radial clip reveals. */
    private val radialPath = Path()

    /** Reused bounds scratch for the per-frame clip-reveal path. */
    private val boundsScratch = FloatArray(4)

    /** Reused layer paint for [featheredSweep] (saveLayer state is reset by restore). */
    private val featherPaint = Paint()

    /**
     * Prebuilt masks for this frame's interpolated clip contours, keyed by the list instance
     * [contoursFor] returned. Cleared at the start of every render: the lists are rebuilt per
     * frame, so entries never accumulate across frames.
     */
    private val prebuiltMasks = java.util.IdentityHashMap<List<ContourData>, Path>()

    /** Reusable interpolated mask path per pair (viewport-space group clips). */
    private val interpolatedMasks = HashMap<Int, Path>()

    /** Drops frame-keyed prebuilt masks; call once at the start of each render. */
    fun onFrameStart() {
        prebuiltMasks.clear()
    }

    /** Drops all per-plan state; call when the renderer switches plans. */
    fun onPlanChanged() {
        prebuiltMasks.clear()
        interpolatedMasks.clear()
    }

    /** Tight (minX, minY, maxX, maxY) of the contours' control points; zeros when empty. */
    fun boundsOf(contours: List<ContourData>): FloatArray =
        FloatArray(4).also { boundsInto(contours, it) }

    /** [boundsInto] writing into [out], so hot per-frame callers allocate nothing. */
    private fun boundsInto(contours: List<ContourData>, out: FloatArray) {
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        for (contour in contours) {
            for (s in contour.segments) {
                minX = min(minX, min(min(s.x0, s.x1), min(s.x2, s.x3)))
                minY = min(minY, min(min(s.y0, s.y1), min(s.y2, s.y3)))
                maxX = max(maxX, max(max(s.x0, s.x1), max(s.x2, s.x3)))
                maxY = max(maxY, max(max(s.y0, s.y1), max(s.y2, s.y3)))
            }
        }
        if (!minX.isFinite()) {
            out[0] = 0f; out[1] = 0f; out[2] = 0f; out[3] = 0f
        } else {
            out[0] = minX; out[1] = minY; out[2] = maxX; out[3] = maxY
        }
    }

    /**
     * The clip contours one morphing pair paints with at [morphT]. Aligned group clip masks
     * morph with the geometry instead of switching at the midpoint: endpoints keep the exact
     * source/target masks (pixel-identical resting frames) and misaligned or one-sided clips
     * keep the historical switch to the active endpoint. Group clips live in viewport space,
     * so the active endpoint is used while its contents morph.
     */
    fun contoursFor(
        pair: PathPairPlan,
        from: PreparedPath,
        to: PreparedPath,
        morphT: Float,
    ): List<ContourData> = when {
        pair.clipPairs.isNotEmpty() && morphT > 0f && morphT < 1f -> {
            // Interpolated contours are fresh immutable instances every frame, so build their
            // mask directly into a per-pair reusable path and hand that mask to the reveal
            // calls through [prebuiltMasks]. Never route them through the identity cache.
            val contours = pair.interpolatedClipContours(morphT)
            val mask = interpolatedMasks.getOrPut(pair.index) { Path() }
            mask.rewind()
            for (i in contours.indices) appendContour(mask, contours[i])
            prebuiltMasks[contours] = mask
            contours
        }
        morphT < 0.5f -> from.clipContours
        else -> to.clipContours
    }

    /**
     * Clips [block] to the pair's inherited group clip paths, optionally revealing the clip
     * itself along a directional moving edge when [progress] is mid-reveal. No contours or
     * full progress draw unclipped.
     */
    internal inline fun withClipReveal(
        drawScope: DrawScope,
        contours: List<ContourData>,
        progress: Float,
        direction: DrawDirection,
        block: DrawScope.() -> Unit,
    ) {
        if (contours.isEmpty()) { drawScope.block(); return }
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0.003f) return
        // Interpolated clip lists arrive with their mask prebuilt once per pair per frame;
        // static endpoint lists build into the shared scratch as before.
        val prebuilt = prebuiltMasks[contours]
        val mask = if (prebuilt != null) {
            prebuilt
        } else {
            maskPath.rewind()
            for (i in contours.indices) maskPath.addPath(pathOf(contours[i]))
            maskPath
        }
        drawScope.clipPath(mask) {
            if (p >= 0.997f) {
                block()
            } else {
                // Bounds only feed the moving-edge wedge, so a fully revealed clip (the
                // common case: no clip-reveal track) never walks every clip segment.
                val box = boundsScratch
                boundsInto(contours, box)
                val axis = DirectionMath.axisFor(direction)
                val width = (box[2] - box[0]).coerceAtLeast(1e-3f)
                val height = (box[3] - box[1]).coerceAtLeast(1e-3f)
                val ax = box[0] + axis[0] * width; val ay = box[1] + axis[1] * height
                val bx = box[0] + axis[2] * width; val by = box[1] + axis[3] * height
                val ex = ax + (bx - ax) * p; val ey = ay + (by - ay) * p
                var nx = -(by - ay); var ny = bx - ax
                val normalLength = hypot(nx, ny).coerceAtLeast(1e-6f)
                val reach = hypot(width, height) * 4f
                nx = nx / normalLength * reach; ny = ny / normalLength * reach
                wedgePath.rewind()
                wedgePath.moveTo(ax + nx, ay + ny)
                wedgePath.lineTo(ex + nx, ey + ny)
                wedgePath.lineTo(ex - nx, ey - ny)
                wedgePath.lineTo(ax - nx, ay - ny)
                wedgePath.close()
                clipPath(wedgePath) { block() }
            }
        }
    }

    /**
     * Clips [block] to an expanding circle centered in the given bounds — the fill-mode
     * RADIAL and DrawMode.RADIAL reveal implementation.
     */
    internal inline fun withRadialClip(
        drawScope: DrawScope,
        minX: Float,
        minY: Float,
        maxX: Float,
        maxY: Float,
        progress: Float,
        block: DrawScope.() -> Unit,
    ) {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0.003f) return
        if (p >= 0.997f) { drawScope.block(); return }
        val centerX = (minX + maxX) * 0.5f
        val centerY = (minY + maxY) * 0.5f
        val radius = hypot(maxX - minX, maxY - minY) * 0.5f * p
        radialPath.rewind()
        radialPath.addOval(Rect(centerX - radius, centerY - radius, centerX + radius, centerY + radius))
        drawScope.clipPath(radialPath) { block() }
    }

    /**
     * Clips [block] to the portion of the path box already reached by a fill reveal at
     * [progress]: directional/sweep masks grow across the interpolated bounds, radial
     * grows from the center. Used when a stroke reveal owns the whole path — the fill
     * sweeps in behind the pen without touching the brush itself (gradients stay true).
     *
     * [fillReveal] names the active fill effect:
     * - `null` or `Fade` → no clip (block runs unclipped)
     * - `Radial` → expanding circle clip
     * - `Linear(axis, feather)` → feather > 0 routes to [featheredSweep]; feather == 0 uses
     *   a hard directional clip along [axis]
     * - `Sweep(startAngle, clockwise)` → angular wedge clip from [startAngle]
     * - `PathTraversal` → no clip (block runs unclipped; handled elsewhere)
     *
     * [feather] is the band fraction (0.15 ≈ old fixed band); only used by `Linear`.
     */
    internal inline fun withFillRevealClip(
        drawScope: DrawScope,
        progress: Float,
        fillReveal: FillReveal?,
        bMinX: Float, bMinY: Float, bMaxX: Float, bMaxY: Float,
        crossinline block: DrawScope.() -> Unit,
    ) {
        val p = progress.coerceIn(0f, 1f)
        if (p >= 0.997f) { drawScope.block(); return }
        if (p <= 0.003f) return
        val w = (bMaxX - bMinX).coerceAtLeast(1e-3f)
        val h = (bMaxY - bMinY).coerceAtLeast(1e-3f)
        when (fillReveal) {
            null, FillReveal.Fade -> drawScope.block()

            FillReveal.Radial -> {
                val cx = (bMinX + bMaxX) / 2f
                val cy = (bMinY + bMaxY) / 2f
                val r = p * (hypot(w, h) / 2f)
                maskPath.rewind()
                maskPath.addOval(Rect(cx - r, cy - r, cx + r, cy + r))
                drawScope.clipPath(maskPath) { block() }
            }

            is FillReveal.Linear -> {
                val feather = fillReveal.feather
                if (feather > 0f) {
                    featheredSweep(drawScope, p, fillReveal.axis, bMinX, bMinY, bMaxX, bMaxY, bandFraction = feather) { scope -> scope.block() }
                } else {
                    val axis = DirectionMath.axisFor(fillReveal.axis.toDrawDirection())
                    val ax0 = bMinX + axis[0] * w; val ay0 = bMinY + axis[1] * h
                    val ax1 = bMinX + axis[2] * w; val ay1 = bMinY + axis[3] * h
                    val ex = ax0 + (ax1 - ax0) * p
                    val ey = ay0 + (ay1 - ay0) * p
                    var nx = -(ay1 - ay0); var ny = (ax1 - ax0)
                    val nLen = hypot(nx, ny).coerceAtLeast(1e-6f)
                    nx /= nLen; ny /= nLen
                    val reach = hypot(w, h) * 2f
                    maskPath.rewind()
                    maskPath.moveTo(ex, ey)
                    maskPath.lineTo(ex + nx * reach, ey + ny * reach)
                    maskPath.lineTo(ex + (ax0 - ax1) * 4f + nx * reach, ey + (ay0 - ay1) * 4f + ny * reach)
                    maskPath.lineTo(ex + (ax0 - ax1) * 4f - nx * reach, ey + (ay0 - ay1) * 4f - ny * reach)
                    maskPath.lineTo(ex - nx * reach, ey - ny * reach)
                    maskPath.close()
                    drawScope.clipPath(maskPath) { block() }
                }
            }

            is FillReveal.Sweep -> {
                val cx = (bMinX + bMaxX) / 2f
                val cy = (bMinY + bMaxY) / 2f
                val r = hypot(w, h)
                val clockwise = fillReveal.clockwise
                maskPath.rewind()
                maskPath.moveTo(cx, cy)
                maskPath.arcTo(
                    rect = Rect(cx - r, cy - r, cx + r, cy + r),
                    startAngleDegrees = fillReveal.startAngle,
                    sweepAngleDegrees = (if (clockwise) 1f else -1f) * 360f * p,
                    forceMoveTo = false,
                )
                maskPath.close()
                drawScope.clipPath(maskPath) { block() }
            }

            FillReveal.PathTraversal -> drawScope.block()
        }
    }

    /**
     * Paints [paintBlock] into an offscreen layer, then multiplies the destination alpha by a
     * linear ramp straddling the moving edge of a directional reveal: fully opaque behind the
     * edge (ramp fraction 0.5), a `[bandFraction] × axis length` band ramping down in front,
     * fully transparent ahead. The layer composites back untouched everywhere else, and the
     * underlying brush is never a mask — gradients and paints stay exactly as authored.
     *
     * [bandFraction] is the feather band as a fraction of the axis length (`0.15f` ≈ the
     * historical fixed band; `0f` = hard edge).
     */
    internal fun featheredSweep(
        drawScope: DrawScope,
        progress: Float,
        axis: FillAxis,
        bMinX: Float, bMinY: Float, bMaxX: Float, bMaxY: Float,
        bandFraction: Float = 0.15f,
        paintBlock: (DrawScope) -> Unit,
    ) {
        val w = (bMaxX - bMinX).coerceAtLeast(1e-3f)
        val h = (bMaxY - bMinY).coerceAtLeast(1e-3f)
        val axisVec = DirectionMath.axisFor(axis.toDrawDirection())
        val ax0 = bMinX + axisVec[0] * w; val ay0 = bMinY + axisVec[1] * h
        val ax1 = bMinX + axisVec[2] * w; val ay1 = bMinY + axisVec[3] * h
        val axisLen = hypot(ax1 - ax0, ay1 - ay0).coerceAtLeast(1e-3f)
        val band = bandFraction * axisLen
        val ux = (ax1 - ax0) / axisLen
        val uy = (ay1 - ay0) / axisLen
        val ex = ax0 + (ax1 - ax0) * progress
        val ey = ay0 + (ay1 - ay0) * progress
        val inflate = band.coerceAtLeast(2f)
        val layerBounds = Rect(bMinX - inflate, bMinY - inflate, bMaxX + inflate, bMaxY + inflate)
        drawScope.drawIntoCanvas { canvas ->
            canvas.saveLayer(layerBounds, featherPaint)
            paintBlock(drawScope)
            // Color is irrelevant to DstIn; only the gradient's alpha multiplies the layer.
            drawScope.drawRect(
                brush = Brush.linearGradient(
                    colorStops = arrayOf(
                        0f to Color.Black,
                        0.5f to Color.Black,
                        1f to Color.Transparent,
                    ),
                    start = Offset(ex - ux * band, ey - uy * band),
                    end = Offset(ex + ux * band, ey + uy * band),
                ),
                topLeft = Offset(layerBounds.left, layerBounds.top),
                size = Size(layerBounds.width, layerBounds.height),
                blendMode = BlendMode.DstIn,
            )
            canvas.restore()
        }
    }

}

/** Converts a [ClipAxis] to its [DrawDirection] vector for clip wedge math. */
internal fun ClipAxis.toDrawDirection(): DrawDirection = when (this) {
    ClipAxis.LEFT_TO_RIGHT -> DrawDirection.LEFT_TO_RIGHT
    ClipAxis.RIGHT_TO_LEFT -> DrawDirection.RIGHT_TO_LEFT
    ClipAxis.TOP_TO_BOTTOM -> DrawDirection.TOP_TO_BOTTOM
    ClipAxis.BOTTOM_TO_TOP -> DrawDirection.BOTTOM_TO_TOP
}
