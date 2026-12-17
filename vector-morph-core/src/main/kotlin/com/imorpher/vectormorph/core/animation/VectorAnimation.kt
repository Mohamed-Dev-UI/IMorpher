package com.imorpher.vectormorph.core.animation

import androidx.compose.ui.graphics.Brush
import com.imorpher.vectormorph.core.gradients.BrushSpec
import com.imorpher.vectormorph.core.model.config.PaintOrder
import com.imorpher.vectormorph.core.model.config.SpatialAxis
import com.imorpher.vectormorph.core.model.effect.MorphEffect

/**
 * Scalar properties that can be animated per target (vector, group or path).
 * Values live in [EvaluatedFrame] float arrays indexed by [ordinal].
 */
enum class PropKey {
    /** Multiplies the path's overall alpha. Default 1. */
    ALPHA,
    /** Stroke draw-on progress 0..1. Default 1 (fully drawn). */
    DRAW_PROGRESS,
    /** Fill reveal progress 0..1. Default 1 (fully filled). */
    FILL_PROGRESS,
    /** Progressive reveal of inherited group clip paths. */
    CLIP_PROGRESS,
    /** Geometry morph fraction for this path pair. Default: global animation progress. */
    MORPH_PROGRESS,
    /** Scale factor (uniform X/Y unless SCALE_Y is separately animated). Default 1. */
    SCALE_X,
    /** Separate Y scale; -1 means "follow SCALE_X". */
    SCALE_Y,
    /** Degrees, clockwise on screen. Default 0, interpolated shortest-path. */
    ROTATION_DEG,
    TRANSLATION_X,
    TRANSLATION_Y,
    /** Transform origin, fractional within the target's bounds. Default (0.5, 0.5). */
    PIVOT_X,
    PIVOT_Y,
    /** Stroke width override in viewport units. NaN = use the path's own width. */
    STROKE_WIDTH,
    /** Multiplier over the path's own fill alpha. Default 1. */
    FILL_ALPHA,
    /** Multiplier over the path's own stroke alpha. Default 1. */
    STROKE_ALPHA;

    companion object {
        val COUNT = entries.size
    }
}

/** Which part of the vector a track applies to. */
sealed class AnimationTarget {
    /** The whole rendered vector (applies one transform/alpha over everything). */
    data object Vector : AnimationTarget()

    /** Every path individually (e.g. staggered reveals with per-path draw configs). */
    data object AllPaths : AnimationTarget()

    /** Path by declared name (with optional occurrence when names repeat). */
    data class Path(val name: String, val occurrence: Int = 0) : AnimationTarget()

    /** Path by source index (declaration order). */
    data class PathIndex(val index: Int) : AnimationTarget()

    /** All paths under the named group (any depth). */
    data class Group(val name: String) : AnimationTarget()
}

/**
 * Whether an animated brush affects a path's fill or its stroke paint. A FILL track is
 * deliberately ignored on stroke-only paths (it would invent a fill over the implicit
 * close); use a STROKE track to recolor them.
 */
enum class BrushChannel { FILL, STROKE }

/**
 * A resolved animation: an immutable list of tracks. Built with [VectorAnimationBuilder]
 * (the `VectorAnimation { ... }` DSL). Cheap to build, evaluated per frame by
 * [TimelineEvaluator].
 */
class VectorAnimation internal constructor(
    internal val tracks: List<Track>,
    internal val brushTracks: List<BrushTrack>,
    /** Normalized delay between ordered path animations. */
    val staggerDelay: Float = 0f,
    /** Order used to assign stagger offsets. */
    val staggerOrder: PaintOrder = PaintOrder.Spatial(SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT),
    /** Optional per-pair custom rendering callback. */
    val customizer: CustomVectorAnimation? = null,
    /**
     * Build-time diagnostics collected by the DSL: dropped degenerate intervals, duplicate
     * keyframe times, and overlapping explicit segments. Warnings are advisory and are never
     * serialized by [VectorAnimationCodec] (decoded animations start with an empty list).
     */
    val warnings: List<String> = emptyList(),
) {
    /** One interval of a scalar track: [from]→[to] eased across the normalized timeline. */
    internal class Segment(
        /** Normalized timeline position where this segment takes over. */
        val start: Float,
        /** Normalized timeline position where this segment hands over (inclusive). */
        val end: Float,
        /** Value at [start]. */
        val from: Float,
        /** Value at [end]. */
        val to: Float,
        /** Easing applied to the local progress between [start] and [end]. */
        val easing: androidx.compose.animation.core.Easing,
        /**
         * Typed effect payload for the property this track drives: a stroke draw carries a
         * [com.imorpher.vectormorph.core.model.effect.StrokeReveal], a fill reveal a
         * [com.imorpher.vectormorph.core.model.effect.FillReveal], a clip reveal a
         * [com.imorpher.vectormorph.core.model.effect.ClipReveal] (null for non-reveal or
         * keyframe-only segments). The segment is the single home for the interval; the
         * effect carries only its visual configuration.
         */
        val reveal: com.imorpher.vectormorph.core.model.effect.MorphEffect? = null,
    )

    /** One interval of a brush track: [from]→[to] paint interpolation. */
    internal class BrushSegment(
        /** Normalized timeline position where this segment takes over. */
        val start: Float,
        /** Normalized timeline position where this segment hands over. */
        val end: Float,
        /** Paint at [start]. */
        val from: BrushSpec,
        /** Paint at [end]. */
        val to: BrushSpec,
        /** Easing applied to the local progress between [start] and [end]. */
        val easing: androidx.compose.animation.core.Easing,
    )

    /** All [Segment]s of one (target, property) combination, evaluated independently. */
    internal class Track(
        /** Which part of the vector this track drives. */
        val target: AnimationTarget,
        /** Which scalar property this track drives. */
        val prop: PropKey,
        /** Intervals in timeline order; may tile sequentially or overlap. */
        val segments: List<Segment>,
    )

    /** All [BrushSegment]s of one (target, [channel]) combination. */
    internal class BrushTrack(
        /** Which part of the vector this track drives. */
        val target: AnimationTarget,
        /** Intervals in timeline order. */
        val segments: List<BrushSegment>,
        /** Whether the interpolated paint drives fills or strokes. */
        val channel: BrushChannel = BrushChannel.FILL,
    )

    /**
     * Every typed effect declared on a [property] track that applies to the pair identity
     * (names at [occurrence], indices, or group membership). Tracks are scanned in reverse
     * declaration order, so the first element is the winner under the historical
     * last-declaration-wins rule; [AnimationTarget.Vector] tracks never match a path.
     */
    fun revealsFor(
        fromName: String?,
        toName: String?,
        fromIndex: Int,
        toIndex: Int,
        property: PropKey = PropKey.DRAW_PROGRESS,
        fromGroups: List<String> = emptyList(),
        toGroups: List<String> = emptyList(),
    ): List<MorphEffect> = tracks.asReversed().mapNotNull { track ->
        if (track.prop != property) return@mapNotNull null
        val reveal = track.segments.asReversed().firstNotNullOfOrNull { it.reveal }
            ?: return@mapNotNull null
        val matches = when (val target = track.target) {
            AnimationTarget.Vector -> false
            AnimationTarget.AllPaths -> true
            is AnimationTarget.Path -> matchesPathName(fromName, target.name, target.occurrence) ||
                matchesPathName(toName, target.name, target.occurrence)
            // PathIndex targets the source (declaration) index only — the same rule
            // TimelineEvaluator applies. Matching the target index too would resolve a
            // reveal on a different pair after reordered matching.
            is AnimationTarget.PathIndex -> target.index == fromIndex
            is AnimationTarget.Group -> target.name in fromGroups || target.name in toGroups
        }
        if (matches) reveal else null
    }

    /**
     * Typed effects declared on the exact [target] track for [property], in declaration
     * order. Used by plan-time capability resolution, which needs every scoped effect
     * rather than the renderer's last-wins winner.
     */
    fun revealsFor(target: AnimationTarget, property: PropKey): List<MorphEffect> =
        tracks.filter { it.target == target && it.prop == property }
            .flatMap { track -> track.segments.mapNotNull { it.reveal } }

    /**
     * True when [actual] (a compiled, disambiguated path name) matches [requested] at
     * [occurrence] — repeated names compile to "name[1]", "name[2]"… per declaration order.
     */
    private fun matchesPathName(actual: String?, requested: String, occurrence: Int): Boolean {
        if (actual == null) return false
        val expected = if (occurrence == 0) requested else "$requested[$occurrence]"
        return actual == expected
    }
}

/** Package-level shorthand for a timeline effect payload. */
typealias VectorAnimationEffect = com.imorpher.vectormorph.core.model.effect.MorphEffect

/** Scratch evaluation buffers, reused across frames (no per-frame allocation of the arrays). */
class PathFrameValues {
    /** Reused scalar overrides, indexed by [PropKey]. NaN means use the vector's own value. */
    val props = FloatArray(PropKey.COUNT) { Float.NaN }
    /** Active stroke effect from the pair's active DRAW_PROGRESS segment. */
    var strokeReveal: com.imorpher.vectormorph.core.model.effect.StrokeReveal? = null
    /** Active fill effect from the pair's active FILL_PROGRESS segment. */
    var fillReveal: com.imorpher.vectormorph.core.model.effect.FillReveal? = null
    /** Active clip effect from the pair's active CLIP_PROGRESS segment. */
    var clipReveal: com.imorpher.vectormorph.core.model.effect.ClipReveal? = null
    /** Shared named-group bounds in viewport coordinates, set for group transform tracks. */
    val groupBounds = FloatArray(4) { Float.NaN }
    /** Transient custom callback result, replaced on each renderer pass. */
    var customOverrides: CustomVectorPathOverrides? = null
    /** Preallocated independent state for each enclosing named group. */
    val groupProps: MutableMap<String, PathFrameValues> = LinkedHashMap()
    /** Brush override mode. */
    var brushMode: Int = BRUSH_NONE
    /** Primary brush used by an animation color/gradient track. */
    var primaryBrush: Brush? = null
    /** Secondary brush used while crossfading incompatible gradients. */
    var secondaryBrush: Brush? = null
    /** From-to brush interpolation fraction when [brushMode] is a crossfade. */
    var brushProgress: Float = 0.5f
    /** Stroke brush override mode ([BRUSH_NONE] when no stroke track applies). */
    var strokeBrushMode: Int = BRUSH_NONE

    /** Primary stroke brush when [strokeBrushMode] is active. */
    var primaryStrokeBrush: Brush? = null

    /** Secondary stroke brush of a stroke crossfade. */
    var secondaryStrokeBrush: Brush? = null

    /** From→to fraction of a stroke crossfade. */
    var strokeBrushProgress: Float = 0.5f

    /**
     * Copies every per-frame visual (scalar overrides, reveal configs, group bounds,
     * brush state) from [other]. Used by the renderer's merged-frame optimization; group
     * tracks are merged separately since they compose rather than replace.
     */
    fun copyVisualsFrom(other: PathFrameValues) {
        other.props.copyInto(props)
        strokeReveal = other.strokeReveal
        fillReveal = other.fillReveal
        clipReveal = other.clipReveal
        other.groupBounds.copyInto(groupBounds)
        customOverrides = other.customOverrides
        brushMode = other.brushMode; primaryBrush = other.primaryBrush
        secondaryBrush = other.secondaryBrush; brushProgress = other.brushProgress
        strokeBrushMode = other.strokeBrushMode; primaryStrokeBrush = other.primaryStrokeBrush
        secondaryStrokeBrush = other.secondaryStrokeBrush; strokeBrushProgress = other.strokeBrushProgress
    }

    companion object {
        const val BRUSH_NONE = 0
        const val BRUSH_INTERPOLATED = 1
        const val BRUSH_CROSSFADE = 2
    }
}
