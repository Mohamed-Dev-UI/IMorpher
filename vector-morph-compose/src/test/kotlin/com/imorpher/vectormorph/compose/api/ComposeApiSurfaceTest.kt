package com.imorpher.vectormorph.compose.api

import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.imorpher.vectormorph.compose.DrawIcon
import com.imorpher.vectormorph.compose.FrameSource
import com.imorpher.vectormorph.compose.MorphCaches
import com.imorpher.vectormorph.compose.MorphContent
import com.imorpher.vectormorph.compose.MorphingContent
import com.imorpher.vectormorph.compose.MorphFrames
import com.imorpher.vectormorph.compose.MorphIcon
import com.imorpher.vectormorph.compose.MorphImage
import com.imorpher.vectormorph.compose.MorphPaint
import com.imorpher.vectormorph.compose.MorphPainter
import com.imorpher.vectormorph.compose.MorphPath
import com.imorpher.vectormorph.compose.MorphPrecompiler
import com.imorpher.vectormorph.compose.MorphShape
import com.imorpher.vectormorph.compose.MorphVector
import com.imorpher.vectormorph.compose.MorphingIcon
import com.imorpher.vectormorph.compose.VectorAnimation
import com.imorpher.vectormorph.compose.VectorAnimationDefinition
import com.imorpher.vectormorph.compose.rememberMorphAnimation
import com.imorpher.vectormorph.compose.rememberMotionPreference
import com.imorpher.vectormorph.compose.rememberVectorAnimation
import com.imorpher.vectormorph.core.animation.VectorAnimation as VectorAnimationDsl
import com.imorpher.vectormorph.core.model.MorphConfiguration
import com.imorpher.vectormorph.core.model.MotionPreference
import com.imorpher.vectormorph.core.transition.ContentEffect
import com.imorpher.vectormorph.core.transition.ContentEndpoint
import com.imorpher.vectormorph.core.transition.ContentTransition
import com.imorpher.vectormorph.core.transition.WipeDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Compile-time fixture over `vector-morph-compose`'s public surface.
 *
 * The composable probe below is never invoked: it exists so that renaming a composable,
 * reordering its parameters, or dropping a default breaks this file at compile time. Runtime
 * behavior lives in the dedicated composable test suites.
 */
class ComposeApiSurfaceTest {

    @Test
    fun definitionDataClassSurfaceCompiles() {
        val definition = VectorAnimationDefinition(
            vector = icon("from"),
            animation = VectorAnimationDsl { at(0f) { alpha = 0f } },
        )
        assertEquals(MorphConfiguration.Default, definition.configuration)
        assertNotNull(definition.vector)
        assertNotNull(definition.animation)

        val configured = definition.copy(configuration = MorphConfiguration.Default.copy(geometry = com.imorpher.vectormorph.core.model.config.GeometryConfig(segmentBudget = 8)))
        assertEquals(8, configured.configuration.geometry.segmentBudget)

        assertNotNull(MorphCaches)
    }

    @Test
    fun precompilerAndMotionPreferenceSurfaceCompiles() {
        // Both entry points are callable from non-composable code (suspend warm is type-checked
        // by referencing it, isPrepared runs directly against the shared cache).
        val pairs = arrayOf(icon("a") to icon("b"))
        assertEquals(1, pairs.size)
        assertNotNull(MorphPrecompiler)
    }

    // ------------------------------------------------------------------ deprecation surface (task 15)

    @Test
    fun rememberVectorAnimationDefinitionOverloadIsDeprecated() {
        val methods = Class.forName("com.imorpher.vectormorph.compose.VectorAnimationEntryKt")
            .declaredMethods.filter { it.name == "rememberVectorAnimation" }
        val overload = methods.filter {
            it.parameterTypes.firstOrNull() == Class.forName("com.imorpher.vectormorph.compose.VectorAnimationDefinition")
        }
        assertTrue("the definition-keyed overload must exist: $methods", overload.isNotEmpty())
        for (method in overload) {
            assertTrue(
                "rememberVectorAnimation(definition, ...) is parameter-ignored; it must be deprecated",
                method.isAnnotationPresent(Deprecated::class.java),
            )
        }
    }

    @Test
    fun morphIconAnimationParameterIsDeprecated() {
        // Compose mangles overload facades as `MorphIcon-<hash>`; lambdas carry `_...$lambda`.
        val methods = Class.forName("com.imorpher.vectormorph.compose.MorphIconKt")
            .declaredMethods.filter { it.name.startsWith("MorphIcon-") }
        assertTrue("every MorphIcon overload must exist: $methods", methods.size == 3)
        val animationClass = Class.forName("com.imorpher.vectormorph.core.animation.VectorAnimation")
        // Parameter names survive via -java-parameters? Never assume: find by shadow type.
        val animationParams = methods.flatMap { method ->
            method.parameters.filter { parameter -> parameter.type == animationClass }
        }
        assertEquals("every MorphIcon overload shadows configuration.animation", 3, animationParams.size)
        for (parameter in animationParams) {
            assertTrue(
                "MorphIcon.animation is a two-home knob; it must be deprecated",
                parameter.annotations.any { it.annotationClass.java.name == "java.lang.Deprecated" },
            )
        }
    }
}

/** Never invoked: type-checks both precompiler entry points (suspend, so not callable here). */
@Suppress("unused")
private suspend fun precompilerApiProbe() {
    MorphPrecompiler.warm(icon("from"), icon("to"))
    MorphPrecompiler.warm(MorphConfiguration.Default, icon("a") to icon("b"))
    check(!MorphPrecompiler.isPrepared(icon("from"), icon("to")) || true)
    check(!MorphPrecompiler.isPrepared(icon("from"), icon("to"), MorphConfiguration.Default) || true)
}

/**
 * Never invoked: pure compile-time coverage of the composable entry points. The deprecated
 * definition overload stays type-checked here on purpose (surface probe), so the deprecation
 * warning is suppressed at this one deliberate call.
 */
@Suppress("unused", "DEPRECATION")
@Composable
private fun composableApiSurfaceProbe(
    from: ImageVector,
    to: ImageVector,
    definition: VectorAnimationDefinition,
) {
    val progress = rememberVectorAnimation(
        targetProgress = 1f,
        animationSpec = tween(400),
        motionPreference = MotionPreference.FULL,
    )
    // Deprecated overload (task 15): kept for surface probing only.
    val definitionProgress = rememberVectorAnimation(
        animation = definition,
        targetProgress = 0.5f,
    )
    val settle = rememberMorphAnimation(
        selected = true,
        animationSpec = tween(350),
        motionPreference = MotionPreference.REDUCED,
        onSettled = { settled -> check(settled) },
    )
    val preference = rememberMotionPreference(MotionPreference.FULL)

    MorphVector(
        from = from,
        to = to,
        progress = progress.value,
        modifier = Modifier,
        configuration = MorphConfiguration.Default,
        contentDescription = "probe",
        width = 24.dp,
        height = 24.dp,
        alignment = Alignment.TopStart,
        contentScale = ContentScale.Crop,
    )

    MorphIcon(
        from = from,
        to = to,
        selected = true,
        modifier = Modifier,
        animationSpec = tween(350),
        configuration = MorphConfiguration.Default,
        contentDescription = "probe",
        motionPreference = preference,
        onSettled = { check(it) },
        width = 24.dp,
        height = 24.dp,
        alignment = Alignment.Center,
        contentScale = ContentScale.Crop,
    )

    MorphingIcon(
        target = to,
        modifier = Modifier,
        animationSpec = tween(350),
        configuration = MorphConfiguration.Default,
        contentDescription = "probe",
        motionPreference = preference,
        width = 24.dp,
        height = 24.dp,
        alignment = Alignment.BottomEnd,
        contentScale = ContentScale.Crop,
    )

    MorphPainter(
        from = null,
        to = null,
        progress = progress.value,
        modifier = Modifier,
        transition = ContentTransition.Wipe(direction = WipeDirection.LEFT_TO_RIGHT, feather = 0.1f),
        contentDescription = "probe",
        width = 24.dp,
        height = 24.dp,
        alignment = Alignment.Center,
        contentScale = ContentScale.Fit,
        motionPreference = MotionPreference.FULL,
    )

    MorphImage(
        from = null,
        to = null,
        progress = progress.value,
        modifier = Modifier,
        transition = ContentTransition.Default,
        contentDescription = "probe",
        width = 24.dp,
        height = 24.dp,
        alignment = Alignment.Center,
        contentScale = ContentScale.Crop,
        motionPreference = MotionPreference.REDUCED,
    )

    MorphFrames(
        from = FrameSource(),
        to = null,
        progress = progress.value,
        modifier = Modifier,
        transition = ContentTransition.Default,
        contentDescription = "probe",
        width = 24.dp,
        height = 24.dp,
        alignment = Alignment.Center,
        contentScale = ContentScale.Crop,
        motionPreference = MotionPreference.FULL,
    )

    MorphShape(
        from = RectangleShape,
        to = RectangleShape,
        progress = progress.value,
        modifier = Modifier,
        configuration = MorphConfiguration.Default,
        fillFrom = Color.Red,
        fillTo = Color.Blue,
        contentDescription = "probe",
        width = 24.dp,
        height = 24.dp,
        alignment = Alignment.Center,
        contentScale = ContentScale.Crop,
    )

    MorphShape(
        from = RectangleShape,
        to = RectangleShape,
        progress = progress.value,
        paintFrom = MorphPaint(
            fill = Brush.linearGradient(
                colors = listOf(Color.Red, Color.Blue),
                start = Offset.Zero,
                end = Offset(24f, 24f),
            ),
            fillAlpha = 0.9f,
            stroke = SolidColor(Color.Black),
            strokeAlpha = 0.5f,
            strokeWidth = 1.dp,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            strokeLineMiter = 2f,
        ),
        paintTo = MorphPaint.solid(Color.Blue),
        modifier = Modifier,
        configuration = MorphConfiguration.Default,
        contentDescription = "probe",
        width = 24.dp,
        height = 24.dp,
        alignment = Alignment.Center,
        contentScale = ContentScale.Crop,
    )

    MorphPath(
        from = Path(),
        to = Path(),
        progress = progress.value,
        modifier = Modifier,
        configuration = MorphConfiguration.Default,
        fillFrom = Color.Red,
        fillTo = Color.Blue,
        contentDescription = "probe",
        viewportWidth = 24f,
        viewportHeight = 24f,
        width = 24.dp,
        height = 24.dp,
        alignment = Alignment.Center,
        contentScale = ContentScale.Crop,
    )

    MorphPath(
        from = Path(),
        to = Path(),
        progress = progress.value,
        paintFrom = MorphPaint(
            fill = Brush.radialGradient(
                colors = listOf(Color.Yellow, Color.Magenta),
                center = Offset(12f, 12f),
                radius = 12f,
            ),
            stroke = Brush.sweepGradient(
                colors = listOf(Color.Green, Color.Cyan),
                center = Offset(12f, 12f),
            ),
            strokeWidth = 2.dp,
        ),
        modifier = Modifier,
        configuration = MorphConfiguration.Default,
        pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd,
        contentDescription = "probe",
        viewportWidth = 24f,
        viewportHeight = 24f,
        width = 24.dp,
        height = 24.dp,
        alignment = Alignment.Center,
        contentScale = ContentScale.Crop,
    )

    MorphContent(
        progress = progress.value,
        from = {},
        to = {},
        modifier = Modifier,
        transition = ContentTransition.Crossfade(
            effects = listOf(ContentEffect.Scale(ContentEndpoint.TO, from = 0.5f, to = 1f)),
        ),
        contentAlignment = Alignment.Center,
        contentDescription = "probe",
    )

    MorphingContent(
        target = "probe",
        to = {},
        modifier = Modifier,
        animationSpec = tween(350),
        transition = ContentTransition.Default,
        contentAlignment = Alignment.Center,
        contentDescription = "probe",
        motionPreference = preference,
    )

    VectorAnimation(
        vector = to,
        animation = VectorAnimationDsl { at(0f) { alpha = 1f } },
        progress = 1f,
        modifier = Modifier,
        contentDescription = "probe",
        width = 24.dp,
        height = 24.dp,
        alignment = Alignment.Center,
        contentScale = ContentScale.Crop,
    )

    DrawIcon(
        vector = to,
        animation = VectorAnimationDsl { at(0f) { alpha = 1f } },
        modifier = Modifier,
        contentDescription = "probe",
        width = 24.dp,
        height = 24.dp,
        alignment = Alignment.Center,
        contentScale = ContentScale.Fit,
    )

    // Referenced so the derived values are not optimized away in review; no runtime meaning.
    check(definitionProgress.value.isFinite() && settle.value.isFinite())
}

private fun icon(name: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(
            pathData = listOf(
                PathNode.MoveTo(2f, 2f),
                PathNode.LineTo(22f, 22f),
                PathNode.Close,
            ),
            fill = SolidColor(Color.Black),
            name = "body",
        )
        .build()
