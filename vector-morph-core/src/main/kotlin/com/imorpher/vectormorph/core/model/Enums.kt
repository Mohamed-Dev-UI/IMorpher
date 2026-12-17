package com.imorpher.vectormorph.core.model

/**
 * Public configuration enums for the vector morph engine.
 * Kept in one file: they are small, leaf-level types referenced across the API surface.
 */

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
    /**
     * Uses [com.imorpher.vectormorph.core.model.config.PairingConfig.customMappings]
     * exclusively.
     */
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

/** Color interpolation space for color and gradient animation. */
enum class ColorInterpolationSpace {
    SRGB,
    LINEAR_SRGB,
    OKLAB,
    OKLCH,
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
