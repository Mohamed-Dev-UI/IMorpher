package com.imorpher.vectormorph.compose.renderer

import com.imorpher.vectormorph.core.animation.PropKey
import com.imorpher.vectormorph.core.animation.VectorAnimation
import com.imorpher.vectormorph.core.model.DrawDirection
import com.imorpher.vectormorph.core.model.DrawMode
import com.imorpher.vectormorph.core.model.FillMode
import com.imorpher.vectormorph.core.model.PathStart
import com.imorpher.vectormorph.core.model.effect.ClipAxis
import com.imorpher.vectormorph.core.model.effect.FillAxis
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.model.effect.WindingDirection

/*
 * Transitional bridge from typed [StrokeReveal]/[FillReveal] effects to the legacy
 * geometry knobs the current render passes still consume. The passes migrate to effect
 * applications directly in the renderer task; until then this file is the single place
 * that knows both vocabularies.
 */

internal fun VectorAnimation.strokeEffectFor(
    fromName: String?,
    toName: String?,
    fromIndex: Int,
    toIndex: Int,
    property: PropKey = PropKey.DRAW_PROGRESS,
    fromGroups: List<String> = emptyList(),
    toGroups: List<String> = emptyList(),
): StrokeReveal? = revealsFor(fromName, toName, fromIndex, toIndex, property, fromGroups, toGroups)
    .firstNotNullOfOrNull { it as? StrokeReveal }

internal fun VectorAnimation.fillEffectFor(
    fromName: String?,
    toName: String?,
    fromIndex: Int,
    toIndex: Int,
    property: PropKey = PropKey.FILL_PROGRESS,
    fromGroups: List<String> = emptyList(),
    toGroups: List<String> = emptyList(),
): FillReveal? = revealsFor(fromName, toName, fromIndex, toIndex, property, fromGroups, toGroups)
    .firstNotNullOfOrNull { it as? FillReveal }

internal val StrokeReveal?.strokeMode: DrawMode
    get() = when (this) {
        null -> DrawMode.FORWARD
        StrokeReveal.OutsideIn -> DrawMode.OUTSIDE_IN
        is StrokeReveal.AlongPath -> when (travel) {
            StrokeReveal.StrokeTravel.Forward -> DrawMode.FORWARD
            StrokeReveal.StrokeTravel.Reverse -> DrawMode.REVERSE
            is StrokeReveal.StrokeTravel.CenterOut -> DrawMode.CENTER_OUT
            is StrokeReveal.StrokeTravel.Winding -> DrawMode.FORWARD
        }
    }

internal val StrokeReveal?.strokeStart: PathStart
    get() = when (this) {
        null, StrokeReveal.OutsideIn -> PathStart.AUTO
        is StrokeReveal.AlongPath -> when (val a = anchor) {
            StrokeReveal.StrokeAnchor.Start -> PathStart.START
            StrokeReveal.StrokeAnchor.End -> PathStart.END
            StrokeReveal.StrokeAnchor.Center -> PathStart.CENTER
            is StrokeReveal.StrokeAnchor.Corner -> when (a.corner) {
                StrokeReveal.Corner.TOP_LEFT -> PathStart.TOP_LEFT
                StrokeReveal.Corner.TOP_RIGHT -> PathStart.TOP_RIGHT
                StrokeReveal.Corner.BOTTOM_LEFT -> PathStart.BOTTOM_LEFT
                StrokeReveal.Corner.BOTTOM_RIGHT -> PathStart.BOTTOM_RIGHT
            }
            is StrokeReveal.StrokeAnchor.Edge -> when (a.edge) {
                StrokeReveal.Edge.LEFT -> PathStart.LEFT
                StrokeReveal.Edge.RIGHT -> PathStart.RIGHT
                StrokeReveal.Edge.TOP -> PathStart.TOP
                StrokeReveal.Edge.BOTTOM -> PathStart.BOTTOM
            }
            is StrokeReveal.StrokeAnchor.Custom -> PathStart.CUSTOM
        }
    }

internal val StrokeReveal?.strokeDirection: DrawDirection
    get() = when (this) {
        is StrokeReveal.AlongPath -> when (val travel = travel) {
            is StrokeReveal.StrokeTravel.Winding -> when (travel.direction) {
                WindingDirection.CLOCKWISE -> DrawDirection.CLOCKWISE
                WindingDirection.COUNTER_CLOCKWISE -> DrawDirection.COUNTER_CLOCKWISE
            }
            else -> DrawDirection.AUTO
        }
        else -> DrawDirection.AUTO
    }

/** The effect's own pen-anchor fraction, or null to fall back to the config alignment map. */
internal val StrokeReveal?.customAnchorFraction: Float?
    get() = (this as? StrokeReveal.AlongPath)?.anchor
        ?.let { it as? StrokeReveal.StrokeAnchor.Custom }
        ?.arcFraction

internal val FillReveal.fillMode: FillMode
    get() = when (this) {
        FillReveal.Fade -> FillMode.FADE
        FillReveal.Radial -> FillMode.RADIAL
        is FillReveal.Linear -> FillMode.DIRECTIONAL
        is FillReveal.Sweep -> FillMode.SWEEP
        FillReveal.PathTraversal -> FillMode.PATH_TRAVERSAL
    }

internal val FillReveal.fillDirection: DrawDirection
    get() = when (this) {
        is FillReveal.Linear -> axis.toDrawDirection()
        is FillReveal.Sweep -> if (clockwise) DrawDirection.CLOCKWISE else DrawDirection.COUNTER_CLOCKWISE
        else -> DrawDirection.AUTO
    }

internal fun FillAxis.toDrawDirection(): DrawDirection = when (this) {
    FillAxis.LEFT_TO_RIGHT -> DrawDirection.LEFT_TO_RIGHT
    FillAxis.RIGHT_TO_LEFT -> DrawDirection.RIGHT_TO_LEFT
    FillAxis.TOP_TO_BOTTOM -> DrawDirection.TOP_TO_BOTTOM
    FillAxis.BOTTOM_TO_TOP -> DrawDirection.BOTTOM_TO_TOP
    FillAxis.TOP_LEFT_TO_BOTTOM_RIGHT -> DrawDirection.TOP_LEFT_TO_BOTTOM_RIGHT
    FillAxis.TOP_RIGHT_TO_BOTTOM_LEFT -> DrawDirection.TOP_RIGHT_TO_BOTTOM_LEFT
    FillAxis.BOTTOM_LEFT_TO_TOP_RIGHT -> DrawDirection.BOTTOM_LEFT_TO_TOP_RIGHT
    FillAxis.BOTTOM_RIGHT_TO_TOP_LEFT -> DrawDirection.BOTTOM_RIGHT_TO_TOP_LEFT
}

internal fun ClipAxis.toDrawDirection(): DrawDirection = when (this) {
    ClipAxis.LEFT_TO_RIGHT -> DrawDirection.LEFT_TO_RIGHT
    ClipAxis.RIGHT_TO_LEFT -> DrawDirection.RIGHT_TO_LEFT
    ClipAxis.TOP_TO_BOTTOM -> DrawDirection.TOP_TO_BOTTOM
    ClipAxis.BOTTOM_TO_TOP -> DrawDirection.BOTTOM_TO_TOP
}
