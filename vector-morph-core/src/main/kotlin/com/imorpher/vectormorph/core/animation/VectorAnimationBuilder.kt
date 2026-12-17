package com.imorpher.vectormorph.core.animation

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.Color
import com.imorpher.vectormorph.core.gradients.BrushSpec
import com.imorpher.vectormorph.core.animation.BrushChannel
import com.imorpher.vectormorph.core.model.config.PaintOrder
import com.imorpher.vectormorph.core.model.config.SpatialAxis
import com.imorpher.vectormorph.core.model.effect.ClipReveal
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.MorphEffect
import com.imorpher.vectormorph.core.model.effect.StrokeReveal

/**
 * `VectorAnimation { ... }` — the effect-based timeline DSL.
 *
 * Two styles mix freely:
 *
 * 1. Keyframe style (`at`) — declarative points on a global 0..1 timeline:
 * ```
 * VectorAnimation {
 *     at(0f)  { alpha = 0f; scale = 0.9f }
 *     at(0.2f){ drawProgress = 1f }
 *     at(0.7f){ fillProgress = 1f }
 *     at(1f)  { scale = 1f }
 * }
 * ```
 *
 * 2. Track style — per-path or per-group property tracks with independent intervals:
 * ```
 * VectorAnimation {
 *     path("outline") {
 *         draw(
 *             StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start),
 *             interval = 0f..0.5f,
 *         )
 *     }
 *     path("fill") {
 *         fill(FillReveal.Linear(FillAxis.LEFT_TO_RIGHT), interval = 0.4f..0.9f)
 *     }
 * }
 * ```
 *
 * All times are normalized 0..1 fractions of the driving animation (the `AnimationSpec`
 * passed to the `com.imorpher.vectormorph.compose.MorphIcon` composable or the driver
 * behind its `DrawIcon`). Tracks carry typed effects (`StrokeReveal`, `FillReveal`,
 * `ClipReveal`) whose applicability is resolved against the actual icon pair at plan
 * time; only `APPLIED` effects reach a paint pass.
 */
class VectorAnimationBuilder internal constructor() {

    /** Easing used by any track or keyframe that does not name its own. */
    internal var defaultEasing: Easing = androidx.compose.animation.core.FastOutSlowInEasing

    /** Application callback installed by [customAnimation]; rejected by the codec. */
    private var customizer: CustomVectorAnimation? = null

    // keyframe storage: time -> (prop -> value)
    /** Keyframe values per normalized time, merged across [at] calls at the same time. */
    private val keyframes = sortedMapOf<Float, MutableMap<PropKey, Float>>()

    /** Easing leaving each keyed time (nulls fall back to [defaultEasing]). */
    private val keyframeEasings = mutableMapOf<Float, Easing>()

    /** Solid color keyframes, forming the paint timeline. */
    private val keyframeColors = sortedMapOf<Float, Color>()

    // explicit segments
    private data class ScalarRequest(
        val target: AnimationTarget,
        val prop: PropKey,
        val start: Float,
        val end: Float,
        val from: Float,
        val to: Float,
        val easing: Easing,
        val reveal: MorphEffect?,
    )

    private data class BrushRequest(
        val target: AnimationTarget,
        val channel: BrushChannel,
        val start: Float,
        val end: Float,
        val from: BrushSpec,
        val to: BrushSpec,
        val easing: Easing,
    )

    /** Human-readable build diagnostics (dropped intervals, duplicate keys, overlaps). */
    private val warnings = ArrayList<String>()

    /** Scalar track requests recorded by the DSL scopes. */
    private val scalars = ArrayList<ScalarRequest>()

    /** Paint track requests recorded by the DSL scopes. */
    private val brushes = ArrayList<BrushRequest>()
    /** Delay between ordered path animations, in normalized timeline units (see [stagger]). */
    internal var staggerDelay: Float = 0f

    /** Order used to assign the stagger offsets (see [stagger]). */
    internal var staggerOrder: PaintOrder = PaintOrder.Spatial(SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT)

    // ------------------------------------------------------------------ entry points

    /** Sets the easing used by every later track or keyframe that does not name its own. */
    fun defaultEasing(easing: Easing) {
        defaultEasing = easing
    }

    /** Install a path callback for fully custom geometry, paint, reveal, and transforms. */
    fun customAnimation(animation: CustomVectorAnimation) {
        customizer = animation
    }

    /** Declares property values at a normalized [time]. Consecutive keys interpolate. */
    fun at(time: Float, easing: Easing? = null, block: KeyframeScope.() -> Unit) {
        val scope = KeyframeScope()
        scope.block()
        val t = time.coerceIn(0f, 1f)
        if (keyframes.containsKey(t)) {
            warnings.add("duplicate keyframe time $t: values merge and later keys win")
        }
        val map = keyframes.getOrPut(t) { mutableMapOf() }
        map.putAll(scope.values)
        scope.color?.let { keyframeColors[t] = it }
        if (easing != null) keyframeEasings[t] = easing
    }

    /** Tracks for the path named [name]; repeated names need [occurrence] (0-based). */
    fun path(name: String, occurrence: Int = 0, block: PathAnimationScope.() -> Unit) =
        PathAnimationScope(AnimationTarget.Path(name, occurrence), this).apply(block)

    /** Tracks for the path at declaration [index] (see [com.imorpher.vectormorph.core.model.PreparedPath.index]). */
    fun pathIndex(index: Int, block: PathAnimationScope.() -> Unit) =
        PathAnimationScope(AnimationTarget.PathIndex(index), this).apply(block)

    /** Tracks applied to every path individually (each path evaluates the same intervals). */
    fun allPaths(block: PathAnimationScope.() -> Unit) =
        PathAnimationScope(AnimationTarget.AllPaths, this).apply(block)

    /** Tracks for every path under the named group (any depth), sharing one group clock. */
    fun group(name: String, block: PathAnimationScope.() -> Unit) =
        PathAnimationScope(AnimationTarget.Group(name), this).apply(block)

    /**
     * Offsets each path's timeline clock by `rank × [delay]` in [order] (rank 0 starts
     * immediately; the last rank is squeezed to still finish by progress 1).
     */
    fun stagger(
        delay: Float,
        order: PaintOrder = PaintOrder.Spatial(SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT),
    ) {
        staggerDelay = delay
        staggerOrder = order
    }

    // ------------------------------------------------------------------ vector-level tracks

    /** Draws every path with [effect] (the pen); write a separate fill track to trail it. */
    fun draw(
        effect: StrokeReveal,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ): Unit {
        allPaths { draw(effect = effect, interval = interval, easing = easing ?: defaultEasing) }
    }

    /** Vector-level convenience: draw progress on every path without declaring an effect. */
    fun drawProgress(from: Float = 0f, to: Float = 1f, interval: ClosedFloatingPointRange<Float> = 0f..1f, easing: Easing? = null) {
        allPaths { drawProgress(from, to, interval, easing ?: defaultEasing) }
    }

    /** Vector-level convenience: plain fill reveal progress on every path. */
    fun fillProgress(from: Float = 0f, to: Float = 1f, interval: ClosedFloatingPointRange<Float> = 0f..1f, easing: Easing? = null) {
        allPaths { fillProgress(from, to, interval, easing ?: defaultEasing) }
    }

    /** Fills every path with [effect]; the effect names its own axis, angle, and feather. */
    fun fill(
        effect: FillReveal,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ): Unit {
        allPaths { fill(effect = effect, interval = interval, easing = easing ?: defaultEasing) }
    }

    /** Vector-level convenience: overrides every path's morph fraction (see path-scope morph). */
    fun morphProgress(from: Float = 0f, to: Float = 1f, interval: ClosedFloatingPointRange<Float> = 0f..1f, easing: Easing? = null) {
        allPaths { morph(from, to, interval, easing ?: defaultEasing) }
    }

    /** Whole-vector alpha ramp — fades everything, geometry included. */
    fun alpha(from: Float = 1f, to: Float = 1f, interval: ClosedFloatingPointRange<Float> = 0f..1f, easing: Easing? = null) {
        addScalar(AnimationTarget.Vector, PropKey.ALPHA, from, to, interval, easing ?: defaultEasing)
    }

    /** Whole-vector uniform scale around the fractional [origin]. */
    fun scale(from: Float, to: Float, interval: ClosedFloatingPointRange<Float> = 0f..1f, easing: Easing? = null, origin: com.imorpher.vectormorph.core.model.TransformOrigin = com.imorpher.vectormorph.core.model.TransformOrigin.Center) {
        addScalar(AnimationTarget.Vector, PropKey.SCALE_X, from, to, interval, easing ?: defaultEasing)
        addScalar(AnimationTarget.Vector, PropKey.SCALE_Y, from, to, interval, easing ?: defaultEasing)
        addScalar(AnimationTarget.Vector, PropKey.PIVOT_X, origin.x, origin.x, interval, easing ?: defaultEasing)
        addScalar(AnimationTarget.Vector, PropKey.PIVOT_Y, origin.y, origin.y, interval, easing ?: defaultEasing)
    }

    /** Whole-vector rotation around the fractional [pivot]; takes the shortest angular route. */
    fun rotation(from: Float, to: Float, interval: ClosedFloatingPointRange<Float> = 0f..1f, easing: Easing? = null, pivot: com.imorpher.vectormorph.core.model.TransformOrigin = com.imorpher.vectormorph.core.model.TransformOrigin.Center) {
        addScalar(AnimationTarget.Vector, PropKey.ROTATION_DEG, from, to, interval, easing ?: defaultEasing)
        addScalar(AnimationTarget.Vector, PropKey.PIVOT_X, pivot.x, pivot.x, interval, easing ?: defaultEasing)
        addScalar(AnimationTarget.Vector, PropKey.PIVOT_Y, pivot.y, pivot.y, interval, easing ?: defaultEasing)
    }

    /** Whole-vector translation in viewport units. */
    fun translation(fromX: Float, fromY: Float, toX: Float, toY: Float, interval: ClosedFloatingPointRange<Float> = 0f..1f, easing: Easing? = null) {
        addScalar(AnimationTarget.Vector, PropKey.TRANSLATION_X, fromX, toX, interval, easing ?: defaultEasing)
        addScalar(AnimationTarget.Vector, PropKey.TRANSLATION_Y, fromY, toY, interval, easing ?: defaultEasing)
    }

    /** Whole-vector solid fill color ramp (recolors fills; use strokeColor for strokes). */
    fun color(from: Color, to: Color, interval: ClosedFloatingPointRange<Float> = 0f..1f, easing: Easing? = null) {
        brushes.add(
            BrushRequest(
                AnimationTarget.Vector, BrushChannel.FILL, interval.start, interval.endInclusive,
                BrushSpec.Solid(from), BrushSpec.Solid(to),
                easing ?: defaultEasing,
            )
        )
    }

    /** Reveals inherited group clipping geometry along [effect]'s moving edge. */
    fun clipReveal(
        effect: ClipReveal,
        from: Float = 0f,
        to: Float = 1f,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ): Unit {
        allPaths { clipReveal(effect, from, to, interval, easing ?: defaultEasing) }
    }

    /** Animate every path's stroke paint from one solid color to another. */
    fun strokeColor(from: Color, to: Color, interval: ClosedFloatingPointRange<Float> = 0f..1f, easing: Easing? = null) {
        allPaths { strokeColor(from, to, interval, easing) }
    }

    /** Whole-vector fill gradient ramp; incompatible kinds crossfade instead of interpolating. */
    fun gradient(from: BrushSpec, to: BrushSpec, interval: ClosedFloatingPointRange<Float> = 0f..1f, easing: Easing? = null) {
        brushes.add(BrushRequest(AnimationTarget.Vector, BrushChannel.FILL, interval.start, interval.endInclusive, from, to, easing ?: defaultEasing))
    }

    // ------------------------------------------------------------------ compile

    /**
     * Records one scalar track request; intervals are clamped to 0..1 and degenerate
     * (non-increasing) intervals are dropped.
     */
    internal fun addScalar(
        target: AnimationTarget,
        prop: PropKey,
        from: Float,
        to: Float,
        interval: ClosedFloatingPointRange<Float>,
        easing: Easing,
        reveal: MorphEffect? = null,
    ) {
        val start = interval.start.coerceIn(0f, 1f)
        val end = interval.endInclusive.coerceIn(0f, 1f)
        if (end <= start) {
            warnings.add("degenerate interval $interval for ${prop.name} on $target dropped")
            return
        }
        scalars.add(ScalarRequest(target, prop, start, end, from, to, easing, reveal))
    }

    /** Records one paint track request; clamped and dropped like [addScalar]. */
    internal fun addBrush(
        target: AnimationTarget,
        start: Float,
        end: Float,
        from: BrushSpec,
        to: BrushSpec,
        easing: Easing,
        channel: BrushChannel = BrushChannel.FILL,
    ) {
        val normalizedStart = start.coerceIn(0f, 1f)
        val normalizedEnd = end.coerceIn(0f, 1f)
        if (normalizedStart.isNaN() || normalizedEnd.isNaN() || normalizedEnd <= normalizedStart) {
            warnings.add("degenerate brush interval $start..$end on $target dropped")
            return
        }
        brushes.add(BrushRequest(target, channel, normalizedStart, normalizedEnd, from, to, easing))
    }

    /**
     * Compiles the recorded keyframes and track requests into an immutable [VectorAnimation]:
     * keyframes become per-property vector tracks (a lone key holds its value across the
     * whole timeline), explicit intervals merge per (target, property) so gaps hold their
     * previous value, color keyframes form a paint timeline, and brush requests group by
     * (target, channel).
     */
    internal fun build(): VectorAnimation {
        val compiledScalars = ArrayList<VectorAnimation.Track>(scalars.size + 8)

        // 1) keyframes → segments (vector level)
        val keys = keyframes.keys.toList()
        for (prop in PropKey.entries) {
            val touchedKeys = keys.filter { keyframes.getValue(it).containsKey(prop) }
            if (touchedKeys.isEmpty()) continue
            val segments = ArrayList<VectorAnimation.Segment>(maxOf(1, touchedKeys.size - 1))
            if (touchedKeys.size == 1) {
                val v = keyframes.getValue(touchedKeys[0]).getValue(prop)
                segments.add(
                    VectorAnimation.Segment(0f, 1f, v, v, keyframeEasings[touchedKeys[0]] ?: defaultEasing)
                )
            } else {
                for (i in 0 until touchedKeys.size - 1) {
                    val t0 = touchedKeys[i]
                    val t1 = touchedKeys[i + 1]
                    segments.add(
                        VectorAnimation.Segment(
                            t0, t1,
                            keyframes.getValue(t0).getValue(prop),
                            keyframes.getValue(t1).getValue(prop),
                            // The easing declared at a key applies to the segment LEAVING that
                            // key (t0 -> t1), not the one entering it. See TIMELINE-DSL.md and
                            // the builder field comment on [keyframeEasings].
                            keyframeEasings[t0] ?: defaultEasing,
                        )
                    )
                }
            }
            compiledScalars.add(VectorAnimation.Track(AnimationTarget.Vector, prop, segments))
        }

        // 2) Compile explicit intervals together per (target, property). This preserves every
        //    interval and lets a timeline hold the previous value across gaps. Reveal payloads
        //    are typed effects carried as-is: a fill expresses its own axis/sweep, so there is
        //    no direction-inheritance channel to resolve.
        for ((targetAndProperty, requests) in scalars.groupBy { it.target to it.prop }) {
            val target = targetAndProperty.first
            sortedByStartAndCheckOverlap(requests, targetAndProperty.second)
            val segments = requests.sortedBy { it.start }.map { req ->
                VectorAnimation.Segment(req.start, req.end, req.from, req.to, req.easing, req.reveal)
            }
            compiledScalars.add(
                VectorAnimation.Track(
                    targetAndProperty.first,
                    targetAndProperty.second,
                    segments,
                )
            )
        }

        // 3) color keyframes form a proper color timeline instead of zero-length tracks.
        val compiledBrushes = ArrayList<VectorAnimation.BrushTrack>()
        val colorKeys = keyframeColors.entries.toList()
        if (colorKeys.isNotEmpty()) {
            val segments = ArrayList<VectorAnimation.BrushSegment>(maxOf(1, colorKeys.size - 1))
            if (colorKeys.size == 1) {
                val color = BrushSpec.Solid(colorKeys.first().value)
                segments.add(VectorAnimation.BrushSegment(0f, 1f, color, color, defaultEasing))
            } else {
                for (i in 0 until colorKeys.lastIndex) {
                    val start = colorKeys[i]
                    val end = colorKeys[i + 1]
                    segments.add(
                        VectorAnimation.BrushSegment(
                            start.key,
                            end.key,
                            BrushSpec.Solid(start.value),
                            BrushSpec.Solid(end.value),
                            keyframeEasings[end.key] ?: defaultEasing,
                        )
                    )
                }
            }
            compiledBrushes.add(VectorAnimation.BrushTrack(AnimationTarget.Vector, segments))
        }

        // 4) brush tracks: consecutive same-target brush requests merge into segments
        val brushByTarget = brushes.groupBy { it.target to it.channel }
        for ((targetAndChannel, reqs) in brushByTarget) {
            val sorted = reqs.sortedBy { it.start }
            // single request → one segment; multiple → treat each as a segment
            compiledBrushes.add(
                VectorAnimation.BrushTrack(
                    targetAndChannel.first,
                    sorted.map { VectorAnimation.BrushSegment(it.start, it.end, it.from, it.to, it.easing) },
                    targetAndChannel.second,
                )
            )
        }

        return VectorAnimation(
            compiledScalars, compiledBrushes, staggerDelay, staggerOrder,
            customizer, warnings.toList(),
        )
    }

    /** Records an overlap warning when two explicit intervals for one property intersect. */
    private fun sortedByStartAndCheckOverlap(requests: List<ScalarRequest>, prop: PropKey) {
        val sorted = requests.sortedBy { it.start }
        for (i in 1 until sorted.size) {
            if (sorted[i].start < sorted[i - 1].end - 1e-6f) {
                warnings.add(
                    "overlapping ${prop.name} intervals " +
                        "${sorted[i - 1].start}..${sorted[i - 1].end} and " +
                        "${sorted[i].start}..${sorted[i].end}; the later segment wins",
                )
            }
        }
    }
}

    // ------------------------------------------------------------------ scopes

/** Property setter available inside `at(t) { ... }` keyframes. */
class KeyframeScope internal constructor() {
    /** Recorded property values for this keyframe time. */
    internal val values = mutableMapOf<PropKey, Float>()

    /** Solid color override recorded by [fillColor]. */
    internal var color: Color? = null

    /** Global alpha (0 = invisible). */
    var alpha: Float
        get() = values[PropKey.ALPHA] ?: 1f
        set(v) { values[PropKey.ALPHA] = v }

    /** Uniform scale. */
    var scale: Float
        get() = values[PropKey.SCALE_X] ?: 1f
        set(v) { values[PropKey.SCALE_X] = v; values[PropKey.SCALE_Y] = v }

    /** Independent horizontal scale (1 = unchanged). */
    var scaleX: Float
        get() = values[PropKey.SCALE_X] ?: 1f
        set(v) { values[PropKey.SCALE_X] = v }

    /** Independent vertical scale; defaults to -1 ("follow [scaleX]"). */
    var scaleY: Float
        get() = values[PropKey.SCALE_Y] ?: -1f
        set(v) { values[PropKey.SCALE_Y] = v }

    /** Degrees, clockwise. */
    var rotation: Float
        get() = values[PropKey.ROTATION_DEG] ?: 0f
        set(v) { values[PropKey.ROTATION_DEG] = v }

    /** Horizontal translation in viewport units. */
    var translationX: Float
        get() = values[PropKey.TRANSLATION_X] ?: 0f
        set(v) { values[PropKey.TRANSLATION_X] = v }

    /** Vertical translation in viewport units. */
    var translationY: Float
        get() = values[PropKey.TRANSLATION_Y] ?: 0f
        set(v) { values[PropKey.TRANSLATION_Y] = v }

    /** Draw/reveal progress shorthand (same property as [com.imorpher.vectormorph.core.animation.PropKey.DRAW_PROGRESS]). */
    var reveal: Float
        get() = values[PropKey.DRAW_PROGRESS] ?: 1f
        set(v) { values[PropKey.DRAW_PROGRESS] = v }

    /** Alias of [reveal] expressing stroke intent. */
    var drawProgress: Float
        get() = reveal
        set(v) { reveal = v }

    /** Fill reveal progress at this keyframe (1 = fully filled). */
    var fillProgress: Float
        get() = values[PropKey.FILL_PROGRESS] ?: 1f
        set(v) { values[PropKey.FILL_PROGRESS] = v }

    /** Geometry morph fraction at this keyframe (0 = source, 1 = target). */
    var morphProgress: Float
        get() = values[PropKey.MORPH_PROGRESS] ?: 0f
        set(v) { values[PropKey.MORPH_PROGRESS] = v }

    /** Stroke width override in viewport units at this keyframe. */
    var strokeWidth: Float
        get() = values[PropKey.STROKE_WIDTH] ?: Float.NaN
        set(v) { values[PropKey.STROKE_WIDTH] = v }

    /** Solid color override at this keyframe. */
    var fillColor: Color?
        get() = color
        set(v) { color = v }
}

/**
 * Property tracks available inside `path("name") { ... }`, `group("g") { ... }`,
 * `allPaths { ... }` scopes. Intervals are normalized 0..1 timeline fractions and may
 * overlap freely (parallel) or tile sequentially.
 */
class PathAnimationScope internal constructor(
    private val target: AnimationTarget,
    private val builder: VectorAnimationBuilder,
) {
    /**
     * Default easing for tracks declared in this scope. Seeding it from the builder lets a
     * `defaultEasing(...)` call before the scope apply here, while per-scope assignment
     * (`easing = SpringEasing.MediumBouncy`) overrides it for everything below.
     */
    var easing: Easing = builder.defaultEasing

    /**
     * Progressive stroke draw-on. This is the pen-drawing effect: [effect] names the
     * travel mode and anchor, so no separate start/direction/mode knobs exist here.
     */
    fun draw(
        effect: StrokeReveal,
        from: Float = 0f,
        to: Float = 1f,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ) {
        builder.addScalar(
            target, PropKey.DRAW_PROGRESS, from, to, interval, easing ?: this.easing,
            reveal = effect,
        )
    }

    /** Alias of [draw] expressing stroke intent. */
    fun strokeReveal(
        effect: StrokeReveal,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ) = draw(effect, interval = interval, easing = easing)

    /** Plain draw progress without a typed effect (the renderer's default pen applies). */
    fun drawProgress(
        from: Float = 0f,
        to: Float = 1f,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ) {
        builder.addScalar(target, PropKey.DRAW_PROGRESS, from, to, interval, easing ?: this.easing)
    }

    /** Fill reveal progress. */
    fun fillProgress(
        from: Float = 0f,
        to: Float = 1f,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ) {
        builder.addScalar(target, PropKey.FILL_PROGRESS, from, to, interval, easing ?: this.easing)
    }

    /** Fills this target with [effect]; the effect carries its own axis/angle/feather. */
    fun fill(
        effect: FillReveal,
        from: Float = 0f,
        to: Float = 1f,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ) {
        builder.addScalar(
            target, PropKey.FILL_PROGRESS, from, to, interval, easing ?: this.easing,
            reveal = effect,
        )
    }

    /** Progressively reveals the inherited clipping mask of this path's named group. */
    fun clipReveal(
        effect: ClipReveal,
        from: Float = 0f,
        to: Float = 1f,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ) {
        builder.addScalar(
            target, PropKey.CLIP_PROGRESS, from, to, interval, easing ?: this.easing,
            reveal = effect,
        )
    }

    /** When this path's geometry morphs (0 = fully source, 1 = fully target). */
    fun morph(
        from: Float = 0f,
        to: Float = 1f,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ) {
        builder.addScalar(target, PropKey.MORPH_PROGRESS, from, to, interval, easing ?: this.easing)
    }

    /** Whole-vector alpha ramp — fades everything, geometry included. */
    fun alpha(from: Float = 1f, to: Float = 1f, interval: ClosedFloatingPointRange<Float> = 0f..1f, easing: Easing? = null) {
        builder.addScalar(target, PropKey.ALPHA, from, to, interval, easing ?: this.easing)
    }

    fun fillAlpha(from: Float = 1f, to: Float = 1f, interval: ClosedFloatingPointRange<Float> = 0f..1f, easing: Easing? = null) {
        builder.addScalar(target, PropKey.FILL_ALPHA, from, to, interval, easing ?: this.easing)
    }

    fun strokeAlpha(from: Float = 1f, to: Float = 1f, interval: ClosedFloatingPointRange<Float> = 0f..1f, easing: Easing? = null) {
        builder.addScalar(target, PropKey.STROKE_ALPHA, from, to, interval, easing ?: this.easing)
    }

    fun scale(
        from: Float,
        to: Float,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
        origin: com.imorpher.vectormorph.core.model.TransformOrigin = com.imorpher.vectormorph.core.model.TransformOrigin.Center,
    ) {
        builder.addScalar(target, PropKey.SCALE_X, from, to, interval, easing ?: this.easing)
        builder.addScalar(target, PropKey.SCALE_Y, from, to, interval, easing ?: this.easing)
        builder.addScalar(target, PropKey.PIVOT_X, origin.x, origin.x, interval, easing ?: this.easing)
        builder.addScalar(target, PropKey.PIVOT_Y, origin.y, origin.y, interval, easing ?: this.easing)
    }

    fun rotation(
        from: Float,
        to: Float,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
        pivot: com.imorpher.vectormorph.core.model.TransformOrigin = com.imorpher.vectormorph.core.model.TransformOrigin.Center,
    ) {
        builder.addScalar(target, PropKey.ROTATION_DEG, from, to, interval, easing ?: this.easing)
        builder.addScalar(target, PropKey.PIVOT_X, pivot.x, pivot.x, interval, easing ?: this.easing)
        builder.addScalar(target, PropKey.PIVOT_Y, pivot.y, pivot.y, interval, easing ?: this.easing)
    }

    fun translation(
        fromX: Float, fromY: Float, toX: Float, toY: Float,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ) {
        builder.addScalar(target, PropKey.TRANSLATION_X, fromX, toX, interval, easing ?: this.easing)
        builder.addScalar(target, PropKey.TRANSLATION_Y, fromY, toY, interval, easing ?: this.easing)
    }

    fun strokeWidth(
        from: Float,
        to: Float,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ) {
        builder.addScalar(target, PropKey.STROKE_WIDTH, from, to, interval, easing ?: this.easing)
    }

    /** Solid color interpolation for this path. */
    fun color(
        from: Color,
        to: Color,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ) {
        builder.addBrush(target, interval.start, interval.endInclusive, BrushSpec.Solid(from), BrushSpec.Solid(to), easing ?: this.easing)
    }

    fun strokeColor(
        from: Color,
        to: Color,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ) {
        builder.addBrush(
            target, interval.start, interval.endInclusive,
            BrushSpec.Solid(from), BrushSpec.Solid(to), easing ?: this.easing,
            channel = BrushChannel.STROKE,
        )
    }

    /** Gradient interpolation for this path (gradient↔gradient, solid↔gradient). */
    fun gradient(
        from: BrushSpec,
        to: BrushSpec,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ) {
        builder.addBrush(target, interval.start, interval.endInclusive, from, to, easing ?: this.easing)
    }

    fun strokeGradient(
        from: BrushSpec,
        to: BrushSpec,
        interval: ClosedFloatingPointRange<Float> = 0f..1f,
        easing: Easing? = null,
    ) {
        builder.addBrush(
            target, interval.start, interval.endInclusive, from, to, easing ?: this.easing,
            channel = BrushChannel.STROKE,
        )
    }
}

/** Top-level factory: `val anim = VectorAnimation { ... }`. */
fun VectorAnimation(block: VectorAnimationBuilder.() -> Unit): VectorAnimation {
    val builder = VectorAnimationBuilder()
    builder.block()
    return builder.build()
}
