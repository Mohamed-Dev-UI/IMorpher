package com.imorpher.vectormorph.core.animation

import com.imorpher.vectormorph.core.model.config.PaintOrder
import com.imorpher.vectormorph.core.model.effect.ClipReveal
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.MorphEffect
import com.imorpher.vectormorph.core.model.effect.MorphTarget
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.model.effect.VectorEffect
import com.imorpher.vectormorph.core.model.effect.VectorTransform

/**
 * A stable, content-derived key for an entire timeline.
 *
 * Recomposing compositions must key `remember`/`LaunchedEffect` on semantics, not on
 * identity: an inline-DSL one-shot rebuilt per recomposition gets a NEW
 * [VectorAnimation] instance every pass, and keying an effect on that identity restarts
 * the animation forever. [stableKey] returns the same value for both builds so such
 * compositions settle.
 *
 * Folding rules: track targets, property ordinals, segment from/to/interval floats,
 * easing identity, reveal payload fields, and brush specs fold structurally — any
 * difference changes the key. `CustomVectorAnimation` callbacks fold as
 * [System.identityHashCode] (presence marker plus instance identity: callbacks cannot be
 * compared structurally, so the key is deliberately unequal across processes for those
 * timelines; `BrushSpec.Unknown` holds a custom brush by reference and folds through its
 * identity hash for the same reason).
 * Build-time warnings are diagnostics and do NOT fold into the key.
 *
 * Pure fold over already-validated immutable data: safe on any thread.
 */
public fun VectorAnimation.stableKey(): Int {
    var hash = 0xF1E5D9C7.toInt()
    fun mix(int: Int) {
        hash = (hash xor int) * 0x01000193.toInt()
    }
    fun mixFloat(float: Float) = mix(float.toRawBits())

    fun mixTarget(target: MorphTarget) {
        when (target) {
            MorphTarget.All -> mix(1)
            MorphTarget.Vector -> mix(2)
            is MorphTarget.Path -> { mix(3); mix(target.name.hashCode()); mix(target.occurrence) }
            is MorphTarget.PathIndex -> { mix(4); mix(target.index) }
            is MorphTarget.Group -> { mix(5); mix(target.name.hashCode()) }
        }
    }

    fun mixTravel(travel: StrokeReveal.StrokeTravel) {
        when (travel) {
            StrokeReveal.StrokeTravel.Forward -> mix(1)
            StrokeReveal.StrokeTravel.Reverse -> mix(2)
            is StrokeReveal.StrokeTravel.CenterOut -> { mix(3); mix(if (travel.wrap) 1 else 0) }
            is StrokeReveal.StrokeTravel.Winding -> { mix(4); mix(travel.direction.ordinal) }
        }
    }

    fun mixAnchor(anchor: StrokeReveal.StrokeAnchor) {
        when (anchor) {
            StrokeReveal.StrokeAnchor.Start -> mix(1)
            StrokeReveal.StrokeAnchor.End -> mix(2)
            StrokeReveal.StrokeAnchor.Center -> mix(3)
            is StrokeReveal.StrokeAnchor.Corner -> { mix(4); mix(anchor.corner.ordinal) }
            is StrokeReveal.StrokeAnchor.Edge -> { mix(5); mix(anchor.edge.ordinal) }
            is StrokeReveal.StrokeAnchor.Custom -> { mix(6); mixFloat(anchor.arcFraction) }
        }
    }

    fun mixTransform(transform: VectorTransform) {
        when (transform) {
            VectorTransform.Identity -> mix(1)
            is VectorTransform.Translate -> {
                mix(2); mixFloat(transform.dx); mixFloat(transform.dy)
            }
            is VectorTransform.Scale -> {
                mix(3); mixFloat(transform.sx); mixFloat(transform.sy)
                mixFloat(transform.pivotX); mixFloat(transform.pivotY)
            }
            is VectorTransform.Rotate -> {
                mix(4); mixFloat(transform.degrees)
                mixFloat(transform.pivotX); mixFloat(transform.pivotY)
            }
        }
    }

    fun mixEffect(effect: MorphEffect?) {
        when (effect) {
            null -> mix(0)
            StrokeReveal.OutsideIn -> mix(1)
            is StrokeReveal.AlongPath -> {
                mix(2); mixTravel(effect.travel); mixAnchor(effect.anchor)
            }
            FillReveal.Fade -> mix(3)
            FillReveal.Radial -> mix(4)
            is FillReveal.Linear -> {
                mix(5); mix(effect.axis.ordinal); mixFloat(effect.feather)
            }
            is FillReveal.Sweep -> {
                mix(6); mixFloat(effect.startAngle); mix(if (effect.clockwise) 1 else 0)
            }
            FillReveal.PathTraversal -> mix(7)
            is ClipReveal -> { mix(8); mix(effect.direction.ordinal) }
            is VectorEffect -> { mix(9); mixTransform(effect.transform) }
        }
        if (effect != null) {
            mixTarget(effect.target)
            mixFloat(effect.interval.start)
            mixFloat(effect.interval.endInclusive)
        }
    }

    for (track in tracks) {
        when (val target = track.target) {
            AnimationTarget.Vector -> mix(0)
            AnimationTarget.AllPaths -> mix(1)
            is AnimationTarget.Path -> {
                mix(2); mix(target.name.hashCode()); mix(target.occurrence)
            }
            is AnimationTarget.PathIndex -> { mix(3); mix(target.index) }
            is AnimationTarget.Group -> { mix(4); mix(target.name.hashCode()) }
        }
        mix(track.prop.ordinal)
        for (segment in track.segments) {
            mixFloat(segment.start); mixFloat(segment.end)
            mixFloat(segment.from); mixFloat(segment.to)
            mix(System.identityHashCode(segment.easing))
            mixEffect(segment.reveal)
        }
    }

    for (track in brushTracks) {
        when (val target = track.target) {
            AnimationTarget.Vector -> mix(10)
            AnimationTarget.AllPaths -> mix(11)
            is AnimationTarget.Path -> { mix(12); mix(target.name.hashCode()); mix(target.occurrence) }
            is AnimationTarget.PathIndex -> { mix(13); mix(target.index) }
            is AnimationTarget.Group -> { mix(14); mix(target.name.hashCode()) }
        }
        mix(track.channel.ordinal)
        for (segment in track.segments) {
            mixFloat(segment.start); mixFloat(segment.end)
            mix(segment.from.hashCode())
            mix(segment.to.hashCode())
            mix(System.identityHashCode(segment.easing))
        }
    }

    mix(staggerDelay.toRawBits())
    when (val order = staggerOrder) {
        PaintOrder.DeclarationOrder -> mix(0)
        PaintOrder.ByName -> mix(1)
        is PaintOrder.Spatial -> { mix(2); mix(order.axis.ordinal) }
        is PaintOrder.Custom -> {
            mix(3)
            mix(order.names.size)
            for (name in order.names) mix(name.hashCode())
        }
    }
    val customizer = customizer
    if (customizer == null) {
        mix(0)
    } else {
        mix(1)
        mix(System.identityHashCode(customizer))
    }
    return hash
}
