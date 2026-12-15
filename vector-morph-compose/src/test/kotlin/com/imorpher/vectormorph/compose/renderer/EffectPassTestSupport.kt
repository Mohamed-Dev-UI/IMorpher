package com.imorpher.vectormorph.compose.renderer

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.imorpher.vectormorph.core.animation.EvaluatedFrame
import com.imorpher.vectormorph.core.animation.TimelineEvaluator
import com.imorpher.vectormorph.core.animation.VectorAnimation as VectorAnimationSpec
import com.imorpher.vectormorph.core.compiler.VectorCompiler
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.config.AnimationConfig
import com.imorpher.vectormorph.core.model.config.customNames
import com.imorpher.vectormorph.core.plan.MorphPlan
import com.imorpher.vectormorph.core.plan.MorphPlanner

/** One directly rendered frame plus the plan it came from. */
internal class DirectRender(val bitmap: Bitmap, val plan: MorphPlan)

/**
 * Plans with [animation] attached to the configuration so the plan carries populated
 * `resolvedEffects`, evaluates the timeline at [progress], and renders through a fresh
 * [MorphRenderer] onto a direct canvas.
 *
 * This mirrors the production planning → evaluation → render pipeline (unlike the composition
 * harness whose PlanRemember currently strips animation before planning).
 */
internal fun renderWithResolvedEffects(
    from: ImageVector,
    to: ImageVector,
    progress: Float,
    animation: VectorAnimationSpec?,
    configuration: MorphConfiguration = MorphConfiguration.Default,
    framePx: Int = 96,
): DirectRender {
    val config = configuration.copy(
        animation = animation?.let { AnimationConfig(it) } ?: configuration.animation,
    )
    val preparedFrom = VectorCompiler.compile(from)
    val preparedTo = VectorCompiler.compile(to)
    val plan = MorphPlanner.plan(preparedFrom, preparedTo, config)
    val frame = EvaluatedFrame(plan)
    if (animation != null) {
        TimelineEvaluator(
            animation = animation,
            plan = plan,
            colorSpace = config.paint.colorSpace,
            staggerDelay = animation.staggerDelay,
            staggerOrder = animation.staggerOrder,
            customDrawOrder = config.ordering.paintOrder.customNames(),
            timingMode = config.ordering.timing,
        ).evaluate(progress.coerceIn(0f, 1f), frame)
    }
    val bitmap = Bitmap.createBitmap(framePx, framePx, Bitmap.Config.ARGB_8888)
    val renderer = MorphRenderer()
    CanvasDrawScope().draw(
        Density(1f),
        LayoutDirection.Ltr,
        Canvas(android.graphics.Canvas(bitmap)),
        Size(framePx.toFloat(), framePx.toFloat()),
    ) {
        renderer.render(this, plan, frame, progress, config)
    }
    return DirectRender(bitmap, plan)
}
