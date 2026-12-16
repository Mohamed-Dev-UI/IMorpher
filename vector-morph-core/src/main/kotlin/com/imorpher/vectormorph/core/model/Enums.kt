package com.imorpher.vectormorph.core.model

/**
 * Public configuration enums for the vector morph engine.
 * Kept in one file: they are small, leaf-level types referenced across the API surface.
 */

/** How a path reveals itself when "drawing" (progressive stroke rendering). */
enum class DrawMode {
    /** Start → end along the (normalized) path direction. */
    FORWARD,
    /** End → start. */
    REVERSE,
    /** Grows from the arc midpoint outwards to both ends simultaneously. */
    CENTER_OUT,
    /** Grows from both ends inwards towards the arc midpoint. */
    OUTSIDE_IN,
    /** Revealed through an expanding circular clip centred on the path centroid. */
    RADIAL,
    /** Supplied by a custom [com.imorpher.vectormorph.core.animation.CustomVectorAnimation]. */
    CUSTOM,
}

/** Overall travel direction of a reveal, used by both stroke draws and fill sweeps. */
enum class DrawDirection {
    /** Chooses the top-left geometric anchor when no explicit [PathStart] is supplied. */
    AUTO,
    TOP_LEFT_TO_BOTTOM_RIGHT,
    TOP_RIGHT_TO_BOTTOM_LEFT,
    BOTTOM_LEFT_TO_TOP_RIGHT,
    BOTTOM_RIGHT_TO_TOP_LEFT,
    LEFT_TO_RIGHT,
    RIGHT_TO_LEFT,
    TOP_TO_BOTTOM,
    BOTTOM_TO_TOP,
    /**
     * Fill-sweep semantics: valid as a [FillMode.SWEEP] start-angle selector — the sweep
     * starts at the angle derived from the direction's anchor. On a stroke reveal it
     * carries no travel meaning; `DirectionMath.resolve` emits
     * `DrawResolutionWarning.CENTER_OUT_DIRECTION_ON_STROKE`.
     */
    CENTER_OUT,
    /**
     * Fill-sweep semantics: valid as a [FillMode.SWEEP] start-angle selector — the sweep
     * starts at the angle derived from the direction's anchor (today the same top-left
     * corner angle as `CENTER_OUT`). On a stroke reveal it carries no travel meaning;
     * `DirectionMath.resolve` emits `DrawResolutionWarning.CENTER_OUT_DIRECTION_ON_STROKE`.
     */
    OUTSIDE_IN,
    CLOCKWISE,
    COUNTER_CLOCKWISE,
    CUSTOM,
}

/**
 * How a `DrawMode.FORWARD` stroke reveal travels along an **open** contour
 * (start/direction coordination plan, Target Contract rule 4: "direction owns travel").
 *
 * Closed contours and explicit non-FORWARD draw modes are untouched by this policy:
 * `CLOCKWISE`/`COUNTER_CLOCKWISE` flips stay winding-driven, and `REVERSE`/`CENTER_OUT`/
 * `OUTSIDE_IN` always win over whatever this flag requests.
 */
enum class DirectionTraversal {
    /**
     * Reveal traversal follows the contour's own point order — the historical behavior.
     * A direction that contradicts the contour's authored travel has no effect.
     */
    LEGACY,

    /**
     * `FORWARD` reveals traverse **toward the requested axis**: when the contour
     * leaves the resolved anchor heading opposite [DrawDirection]'s axis, the reveal
     * plays the anchor's backwards arc instead so the travel honors the direction.
     */
    HONOR_DIRECTION,
}

/** Where a path's drawing/reveal begins. */
enum class PathStart {
    /**
     * Derived from `DrawDirection` (top-left when direction is AUTO).
     * Never a literal anchor itself.
     */
    AUTO,
    /** The contour's own first point (after start-point normalization). */
    START,
    END,
    CENTER,
    TOP,
    RIGHT,
    BOTTOM,
    LEFT,
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    /** A custom normalized arc-length anchor; pen anchors now live on
     * [com.imorpher.vectormorph.core.model.effect.StrokeReveal.StrokeAnchor.Custom]. */
    CUSTOM,
}

/**
 * How a target vector's viewport is mapped into the source viewport before planning.
 *
 * Icons are authored against different viewport boxes; morphing requires both sides in one
 * coordinate space.
 */
enum class ViewportNormalization {
    /** Scale X and Y independently so the target fills the source viewport exactly. */
    STRETCH,

    /**
     * Scale uniformly by the smaller axis ratio and centre the result: the target keeps its
     * authored aspect ratio, letterboxed inside the source viewport instead of distorted.
     */
    FIT,
}

/** How closed contours align their starting points before morphing. */
enum class StartPointStrategy {
    /**
     * Rotates the target contour's start point so the correspondence between source and target
     * minimizes total point-to-point distance. Prevents "rotational deformation" when two
     * otherwise identical shapes start their paths at different vertices.
     */
    AUTO,
    /** Target aligns to the source's start point. */
    MATCH_SOURCE,
    /** Source aligns to the target's start point. */
    MATCH_TARGET,
    /** Both aligned to the same geometric feature (e.g. dominant extreme point) before matching. */
    BEST_GEOMETRIC_MATCH,
    /**
     * Uses the custom start-alignment maps (normalized arc fraction per path):
     * [com.imorpher.vectormorph.core.model.config.PairingConfig.customStartAlignments]
     * first. This map moves geometry only; it never anchors stroke pens (pen anchors live
     * on [com.imorpher.vectormorph.core.model.effect.StrokeReveal.StrokeAnchor]).
     */
    CUSTOM,
}

/** How contour winding (clockwise vs counter-clockwise) is normalized before morphing. */
enum class PathDirectionStrategy {
    /** Reverse the target contour when its signed winding opposes the source. */
    AUTO,
    /** Never reverse; morphs may twist if windings oppose. */
    PRESERVE,
    /** Force both contours clockwise. */
    CLOCKWISE,
    /** Force both contours counter-clockwise. */
    COUNTER_CLOCKWISE,
}

/** How source paths are paired with target paths. */
enum class PathMatchingStrategy {
    /** Pair by declaration order (requires equal path counts). */
    BY_INDEX,
    /** Pair by path name. */
    BY_NAME,
    /** Pair by an explicit id assigned at compile time (path index in the vector). */
    BY_ID,
    /** Pair by geometric similarity (centroid, area, length, contour structure). */
    BY_GEOMETRY,
    /** Pair by filled area similarity. */
    BY_AREA,
    /** Pair by centroid proximity. */
    BY_CENTROID,
    /** Index when counts match & geometry corroborates, otherwise geometry matching. */
    AUTO,
    /** Uses [MorphConfiguration.customMappings] exclusively. */
    CUSTOM,
}

/** What happens to paths that only exist on one side of the morph. */
enum class MissingPathBehavior {
    /** Fade alpha in/out. */
    FADE,
    /** Draw the path in with the stroke reveal / draw animation. */
    DRAW,
    /** Scale from/to 0 at its centroid. */
    SCALE,
    /** Scale to 0 with an ease-out "pop" (slight overshoot). */
    COLLAPSE,
    /** Morph from the geometrically nearest path that exists on the other side. */
    MORPH_FROM_NEAREST,
    /** Keep rendering the existing side while the other fades in on top. */
    KEEP,
    /** Supplied by a [com.imorpher.vectormorph.core.animation.CustomVectorAnimation]. */
    CUSTOM,
}

/** How draw/reveal time maps onto geometry. */
enum class TimingMode {
    /** Distance along the path — a short line finishes early, a long curve late (constant speed). */
    BY_PATH_LENGTH,
    /** Linear in command/segment index. */
    BY_COMMAND,
    /** Whole paths complete one after another. */
    BY_PATH,
    /** Everything at the same normalized rate. */
    UNIFORM,
}

/** Fill reveal mode. */
enum class FillMode {
    /** Plain alpha fade. */
    FADE,
    /** Expanding circle from the centroid. */
    RADIAL,
    /** Hard-edged linear sweep across the bounds. */
    LINEAR,
    /** Directional sweep between two corners/edges of the bounds. */
    DIRECTIONAL,
    /** Angular sweep around the centroid. */
    SWEEP,
    /** The fill boundary follows the actual path traversal (thick-stroke dash trick). */
    PATH_TRAVERSAL,
}

/** Color interpolation space for color and gradient animation. */
enum class ColorInterpolationSpace {
    SRGB,
    LINEAR_SRGB,
    OKLAB,
    OKLCH,
}

/** Strategy for stroke↔fill transitions (e.g. outlined icon → filled icon). */
enum class StrokeFillStrategy {
    /** Shrink stroke to nothing while the fill grows in. */
    MORPH,
    /** Straight alpha crossfade. */
    CROSSFADE,
    /** Stroke draws itself first, then the fill sweeps in. */
    DRAW,
    /** Analyze the pair and pick the most visually stable strategy. */
    AUTO,
}

/** What to do when a clean geometric morph is impossible. */
enum class FallbackStrategy {
    /** Pick the best available: geometry for compatible pairs, crossfade otherwise. */
    AUTO,
    /** Always attempt geometry morph even when the report warns about artifacts. */
    BEST_EFFORT,
    /** Pure alpha crossfade between the two vectors. */
    CROSSFADE,
    /** Crossfade combined with a subtle scale pulse (0.94 → 1). */
    SCALE_CROSSFADE,
    /** Reveal the target with the draw animation over the fading source. */
    DRAW_REVEAL,
    /** Throw at planning time instead of silently degrading. */
    THROW,
}

/** Ordering of path drawing/reveals. */
enum class DrawOrderStrategy {
    /** Declaration order. */
    BY_INDEX,
    /** Sorted by path name; `customDrawOrder` is ignored (reserved for `CUSTOM`). */
    BY_NAME,
    /**
     * Alias of `TOP_LEFT_TO_BOTTOM_RIGHT` (top-left corner sort).
     *
     * Deprecated in 0.3.0: the canonical spelling is [TOP_LEFT_TO_BOTTOM_RIGHT], and the
     * stagger-only stance is [AUTO]. Removal in 0.4.
     */
    @Deprecated(
        "Alias of TOP_LEFT_TO_BOTTOM_RIGHT; use AUTO/TOP_LEFT_TO_BOTTOM_RIGHT. Removal in 0.4",
    )
    BY_POSITION,
    /** Diagonal sweep from the top-left corner. */
    TOP_LEFT_TO_BOTTOM_RIGHT,
    /** Diagonal sweep from the top-right corner. */
    TOP_RIGHT_TO_BOTTOM_LEFT,
    /** Diagonal sweep from the bottom-left corner. */
    BOTTOM_LEFT_TO_TOP_RIGHT,
    /** Diagonal sweep from the bottom-right corner. */
    BOTTOM_RIGHT_TO_TOP_LEFT,
    /** Polar angle around the viewport center. */
    CLOCKWISE,
    /** Reverse polar angle around the viewport center. */
    COUNTER_CLOCKWISE,
    /** Horizontal sweep from the left edge. */
    LEFT_TO_RIGHT,
    /** Horizontal sweep from the right edge. */
    RIGHT_TO_LEFT,
    /** Vertical sweep from the top edge. */
    TOP_TO_BOTTOM,
    /** Vertical sweep from the bottom edge. */
    BOTTOM_TO_TOP,
    /** Geometry-based top-left to bottom-right order for stagger timing. */
    AUTO,
    /** Uses the explicit `customDrawOrder` list. */
    CUSTOM,
}

/** Accessibility motion preference, resolved from system settings or configuration. */
enum class MotionPreference {
    /** Full animation. */
    FULL,
    /** Shortened, gentler animation (~30% duration). */
    REDUCED,
    /** Replace geometry morphs with a simple crossfade. */
    CROSSFADE_ONLY,
    /** No animation: jump to the end state. */
    INSTANT,
}

/**
 * Per-path transform origin.
 *
 * @param x Fractional X within the target's bounds (0 = left, 1 = right).
 * @param y Fractional Y within the target's bounds (0 = top, 1 = bottom).
 */
data class TransformOrigin(val x: Float, val y: Float) {
    companion object {
        val Center = TransformOrigin(0.5f, 0.5f)
        val TopLeft = TransformOrigin(0f, 0f)
        val TopRight = TransformOrigin(1f, 0f)
        val BottomLeft = TransformOrigin(0f, 1f)
        val BottomRight = TransformOrigin(1f, 1f)
        /** Fractional coordinates relative to the path/group/vector bounds. */
        fun Custom(x: Float, y: Float) = TransformOrigin(x, y)
    }
}
