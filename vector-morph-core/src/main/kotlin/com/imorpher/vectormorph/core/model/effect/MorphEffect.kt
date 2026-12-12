package com.imorpher.vectormorph.core.model.effect

/**
 * A single visual outcome applied to a morph scope. Effects replace the flat
 * DrawMode/PathStart/DrawDirection/FillMode/StrokeFillStrategy/TimingMode knobs.
 *
 * Each effect carries exactly what it consumes, so invalid combinations are
 * unrepresentable at compile time — e.g. "fill direction" only exists on fill modes
 * that travel along an axis, and "anchor" only exists on stroke modes that need one.
 *
 * Applicability is decided against the actual icon pair by
 * [com.imorpher.vectormorph.core.validation.CapabilityResolver] at plan time, not by
 * guessing at render time.
 */
sealed interface MorphEffect {
    /** Paths this effect targets; [All] = every path in this pair scope. */
    val target: MorphTarget
    /** Normalized time window this effect runs within (0..1). */
    val interval: ClosedFloatingPointRange<Float>
}

/** One path or group target. */
sealed interface MorphTarget {
    /** Every path in the pair scope. */
    object All : MorphTarget
    /** Whole-vector transforms only. */
    object Vector : MorphTarget
    /** Path by declared name (with optional occurrence when names repeat). */
    data class Path(val name: String, val occurrence: Int = 0) : MorphTarget
    /** Path by declaration index. */
    data class PathIndex(val index: Int) : MorphTarget
    /** All paths under the named group (any depth). */
    data class Group(val name: String) : MorphTarget
}

/** Progressive stroke draw-on — the pen effect. Requires stroke channel + traversal. */
sealed interface StrokeReveal : MorphEffect {
    /** Grows from both ends inwards towards the arc midpoint. */
    object OutsideIn : StrokeReveal {
        override val target = MorphTarget.All
        override val interval = 0f..1f
    }
    /** Travels from [anchor] along [travel]. */
    data class AlongPath(
        val travel: StrokeTravel,
        val anchor: StrokeAnchor,
        override val target: MorphTarget = MorphTarget.All,
        override val interval: ClosedFloatingPointRange<Float> = 0f..1f,
    ) : StrokeReveal

    sealed interface StrokeTravel {
        /** Start → end along the path direction. */
        object Forward : StrokeTravel
        /** End → start. */
        object Reverse : StrokeTravel
        /** Grows from the anchor outwards to both ends simultaneously. */
        data class CenterOut(val wrap: Boolean = true) : StrokeTravel
        /** Winding-addressed travel: CW/CCW replaces direction-as-travel. */
        data class Winding(val direction: WindingDirection) : StrokeTravel
    }

    sealed interface StrokeAnchor {
        /** The contour's own first point (arc fraction 0). */
        object Start : StrokeAnchor
        /** The contour's last point (arc fraction 1). */
        object End : StrokeAnchor
        /** The arc midpoint (arc fraction 0.5). */
        object Center : StrokeAnchor
        /** A corner of the path bounds. */
        data class Corner(val corner: StrokeReveal.Corner) : StrokeAnchor
        /** An edge midpoint of the path bounds. */
        data class Edge(val edge: StrokeReveal.Edge) : StrokeAnchor
        /** A custom normalized arc fraction (0..1). */
        data class Custom(val arcFraction: Float) : StrokeAnchor
    }

    enum class Corner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }
    enum class Edge { LEFT, RIGHT, TOP, BOTTOM }
}

/** Fill reveal — requires fill channel. */
sealed interface FillReveal : MorphEffect {
    /** Plain alpha fade. */
    object Fade : FillReveal {
        override val target = MorphTarget.All
        override val interval = 0f..1f
    }
    /** Expanding circle from the centroid. */
    object Radial : FillReveal {
        override val target = MorphTarget.All
        override val interval = 0f..1f
    }
    /** Hard-edged linear sweep across the bounds along [axis]; [feather] softens the edge. */
    data class Linear(
        val axis: FillAxis,
        val feather: Float = 0f,
        override val target: MorphTarget = MorphTarget.All,
        override val interval: ClosedFloatingPointRange<Float> = 0f..1f,
    ) : FillReveal
    /** Angular sweep around the centroid. */
    data class Sweep(
        val startAngle: Float,
        val clockwise: Boolean,
        override val target: MorphTarget = MorphTarget.All,
        override val interval: ClosedFloatingPointRange<Float> = 0f..1f,
    ) : FillReveal
    /** Fill boundary follows the actual path traversal; choreographed by a companion StrokeReveal. */
    object PathTraversal : FillReveal {
        override val target = MorphTarget.All
        override val interval = 0f..1f
    }
}

/** Axis of a fill sweep / wipe. Mirrors the content-transition WipeDirection vocabulary. */
enum class FillAxis {
    LEFT_TO_RIGHT, RIGHT_TO_LEFT, TOP_TO_BOTTOM, BOTTOM_TO_TOP,
    TOP_LEFT_TO_BOTTOM_RIGHT, TOP_RIGHT_TO_BOTTOM_LEFT,
    BOTTOM_LEFT_TO_TOP_RIGHT, BOTTOM_RIGHT_TO_TOP_LEFT,
}

/** Clip axis for clip reveals. */
enum class ClipAxis {
    LEFT_TO_RIGHT, RIGHT_TO_LEFT, TOP_TO_BOTTOM, BOTTOM_TO_TOP,
}

/** Progressive reveal of inherited group clip geometry. Requires ClipCapability != None. */
data class ClipReveal(
    val direction: ClipAxis,
    override val target: MorphTarget = MorphTarget.All,
    override val interval: ClosedFloatingPointRange<Float> = 0f..1f,
) : MorphEffect

/** One path-pair whole-vector transform target (alpha, scale, rotation, translation). */
data class VectorEffect(
    val transform: VectorTransform,
    override val interval: ClosedFloatingPointRange<Float> = 0f..1f,
) : MorphEffect {
    override val target = MorphTarget.Vector
}

/** Whole-vector transform. */
sealed interface VectorTransform {
    object Identity : VectorTransform
    data class Translate(val dx: Float, val dy: Float) : VectorTransform
    data class Scale(val sx: Float, val sy: Float, val pivotX: Float = 0.5f, val pivotY: Float = 0.5f) : VectorTransform
    data class Rotate(val degrees: Float, val pivotX: Float = 0.5f, val pivotY: Float = 0.5f) : VectorTransform
}
