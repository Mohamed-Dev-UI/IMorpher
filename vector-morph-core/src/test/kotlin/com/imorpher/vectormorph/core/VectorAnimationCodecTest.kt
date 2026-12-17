package com.imorpher.vectormorph.core

import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.Color
import com.imorpher.vectormorph.core.animation.AnimationTarget
import com.imorpher.vectormorph.core.animation.PropKey
import com.imorpher.vectormorph.core.animation.VectorAnimation
import com.imorpher.vectormorph.core.animation.VectorAnimationCodec
import com.imorpher.vectormorph.core.gradients.linearGradientSpecAtAngle
import com.imorpher.vectormorph.core.interpolation.GradientInterpolator
import com.imorpher.vectormorph.core.model.ColorInterpolationSpace
import com.imorpher.vectormorph.core.model.config.PaintOrder
import com.imorpher.vectormorph.core.model.config.SpatialAxis
import com.imorpher.vectormorph.core.model.effect.ClipAxis
import com.imorpher.vectormorph.core.model.effect.ClipReveal
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/**
 * Codec v4 contract: effects are code, not wire data — the writer never serializes a
 * reveal payload, and decoded animations start with reveal-less segments. Stagger ordering
 * is serialized as a typed paint order. Legacy versions (≤ 3) are rejected.
 */
class VectorAnimationCodecTest {
    @Test
    fun binaryRoundTripPreservesTracksAndBrushesButDropsEffects() {
        val source = VectorAnimation {
            defaultEasing(LinearEasing)
            path("outline", occurrence = 1) {
                alpha(0f, 1f, 0.1f..0.8f)
                clipReveal(ClipReveal(ClipAxis.BOTTOM_TO_TOP))
                strokeReveal(
                    StrokeReveal.AlongPath(
                        StrokeReveal.StrokeTravel.Forward,
                        StrokeReveal.StrokeAnchor.Corner(StrokeReveal.Corner.TOP_RIGHT),
                    ),
                )
            }
            group("body") { rotation(-20f, 30f) }
            gradient(
                linearGradientSpecAtAngle(listOf(Color.Red, Color.Blue), 350f),
                linearGradientSpecAtAngle(listOf(Color.Green, Color.White), 10f),
            )
        }

        val decoded = VectorAnimationCodec.decode(VectorAnimationCodec.encode(source))

        assertEquals(source.tracks.size, decoded.tracks.size)
        assertEquals(source.brushTracks.size, decoded.brushTracks.size)
        val pathTrack = decoded.tracks.single { it.target == AnimationTarget.Path("outline", 1) && it.prop == PropKey.ALPHA }
        assertEquals(0.1f, pathTrack.segments.single().start, 0f)
        assertEquals(0.8f, pathTrack.segments.single().end, 0f)
        // Effects are code-defined: no segment carries one after a decode.
        assertTrue(
            "decoded segments must carry no effects",
            decoded.tracks.flatMap { it.segments }.all { it.reveal == null },
        )
        val linear = decoded.brushTracks.single().segments.first().from as com.imorpher.vectormorph.core.gradients.BrushSpec.Linear
        assertEquals(350f, linear.angleDegrees!!, 0f)
    }

    @Test
    fun codecRejectsRuntimeCallbacksAndInvalidHeaders() {
        val callbackAnimation = VectorAnimation { customAnimation { null } }
        assertThrows(IllegalArgumentException::class.java) { VectorAnimationCodec.encode(callbackAnimation) }
        assertThrows(IllegalArgumentException::class.java) { VectorAnimationCodec.decode(byteArrayOf(1, 2, 3)) }
    }

    @Test
    fun headerIsVersionFourAndLegacyVersionsAreRejected() {
        val bytes = VectorAnimationCodec.encode(VectorAnimation { defaultEasing(LinearEasing) })
        val header = java.io.DataInputStream(java.io.ByteArrayInputStream(bytes))
        assertEquals(0x564D414E, header.readInt())
        assertEquals(4, header.readInt())

        for (version in 1..3) {
            val legacyHeader = headerOnly(version)
            assertThrows(IllegalArgumentException::class.java) {
                VectorAnimationCodec.decode(legacyHeader)
            }
        }
    }

    @Test
    fun unknownPaintOrderTagAndAxisAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            VectorAnimationCodec.decode(headerWithPaintOrderTag(9))
        }

        val sink = ByteArrayOutputStream()
        DataOutputStream(sink).use { out ->
            out.writeInt(0x564D414E)
            out.writeInt(4)
            out.writeFloat(0f)
            out.writeByte(2)
            out.writeUTF("NOT_AN_AXIS")
        }
        assertThrows(IllegalArgumentException::class.java) {
            VectorAnimationCodec.decode(sink.toByteArray())
        }
    }

    @Test
    fun everyStaggerPaintOrderKindRoundTrips() {
        val orders = listOf(
            PaintOrder.DeclarationOrder,
            PaintOrder.ByName,
            PaintOrder.Spatial(SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT),
            PaintOrder.Spatial(SpatialAxis.CLOCKWISE),
            PaintOrder.Custom(listOf("second", "first")),
            PaintOrder.Custom(emptyList()),
        )
        for (order in orders) {
            val source = VectorAnimation {
                defaultEasing(LinearEasing)
                stagger(delay = 0.1f, order = order)
            }
            val decoded = VectorAnimationCodec.decode(VectorAnimationCodec.encode(source))
            assertEquals(order, decoded.staggerOrder)
            assertEquals(0.1f, decoded.staggerDelay, 0f)
        }
    }

    private fun headerOnly(version: Int): ByteArray {
        val sink = ByteArrayOutputStream()
        DataOutputStream(sink).use { out ->
            out.writeInt(0x564D414E)
            out.writeInt(version)
        }
        return sink.toByteArray()
    }

    private fun headerWithPaintOrderTag(tag: Int): ByteArray {
        val sink = ByteArrayOutputStream()
        DataOutputStream(sink).use { out ->
            out.writeInt(0x564D414E)
            out.writeInt(4)
            out.writeFloat(0f)
            out.writeByte(tag)
        }
        return sink.toByteArray()
    }

    @Test
    fun angleGradientsTakeTheShortAngularRouteWithoutCollapsingTheirAxis() {
        val from = linearGradientSpecAtAngle(listOf(Color.Red, Color.Blue), 0f)
        val to = linearGradientSpecAtAngle(listOf(Color.Red, Color.Blue), 180f)
        val result = GradientInterpolator.interpolate(from, to, 0.5f, ColorInterpolationSpace.SRGB)
            as GradientInterpolator.Result.Interpolated
        val middle = com.imorpher.vectormorph.core.gradients.BrushSpec.from(result.brush)
            as com.imorpher.vectormorph.core.gradients.BrushSpec.Linear

        assertEquals(0f, middle.endX - middle.startX, 0.02f)
        assertEquals(1f, kotlin.math.abs(middle.endY - middle.startY), 0.02f)
    }
}
