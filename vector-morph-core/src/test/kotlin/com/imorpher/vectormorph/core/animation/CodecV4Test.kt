package com.imorpher.vectormorph.core.animation

import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.Color
import com.imorpher.vectormorph.core.gradients.BrushSpec
import com.imorpher.vectormorph.core.model.config.PaintOrder
import com.imorpher.vectormorph.core.model.config.SpatialAxis
import com.imorpher.vectormorph.core.model.effect.ClipAxis
import com.imorpher.vectormorph.core.model.effect.ClipReveal
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Codec v4 contract: the writer emits a version-4 header with typed stagger paint order
 * and never serializes effects; a round trip preserves timeline structure but starts with
 * reveal-less segments.
 */
class CodecV4Test {

    @Test
    fun roundTripPreservesStructureButNotEffects() {
        val original = canonicalAnimation()

        val decoded = VectorAnimationCodec.decode(VectorAnimationCodec.encode(original))

        assertEquals(original.tracks.size, decoded.tracks.size)
        assertEquals(original.brushTracks.size, decoded.brushTracks.size)
        assertEquals(original.staggerDelay, decoded.staggerDelay, 0f)
        assertEquals(original.staggerOrder, decoded.staggerOrder)

        for (i in original.tracks.indices) {
            val expected = original.tracks[i]
            val actual = decoded.tracks[i]
            assertEquals(expected.target, actual.target)
            assertEquals(expected.prop, actual.prop)
            assertEquals(expected.segments.size, actual.segments.size)
            for (j in expected.segments.indices) {
                val e = expected.segments[j]
                val a = actual.segments[j]
                assertEquals(e.start, a.start, 0f)
                assertEquals(e.end, a.end, 0f)
                assertEquals(e.from, a.from, 0f)
                assertEquals(e.to, a.to, 0f)
                assertNull("effects are not wire data", a.reveal)
            }
        }
    }

    @Test
    fun encodingWritesVersionFourHeaderAndDropsRevealRecords() {
        val bytes = VectorAnimationCodec.encode(canonicalAnimation())

        val header = java.io.DataInputStream(java.io.ByteArrayInputStream(bytes))
        assertEquals(0x564D414E, header.readInt())
        assertEquals(4, header.readInt())
        assertEquals(0.1f, header.readFloat(), 0f)
        assertEquals(3, header.readUnsignedByte()) // PaintOrder.Custom tag
        // And the same bytes decode back into the same reveal-less structure.
        val decoded = VectorAnimationCodec.decode(bytes)
        assertEquals(canonicalAnimation().tracks.size, decoded.tracks.size)
        assertTrue(decoded.tracks.all { track -> track.segments.all { it.reveal == null } })
    }

    @Test
    fun encodingIsDeterministic() {
        val animation = canonicalAnimation()

        assertTrue(
            VectorAnimationCodec.encode(animation).contentEquals(VectorAnimationCodec.encode(animation)),
        )
    }

    @Test
    fun decodedAnimationCarriesNoCustomizer() {
        val bytes = VectorAnimationCodec.encode(canonicalAnimation())
        val decoded = VectorAnimationCodec.decode(bytes)
        assertNotNull(decoded)
        assertEquals(null, decoded.customizer)
    }

    @Test
    fun decodedStaggerCustomOrderRoundTrips() {
        val animation = VectorAnimation {
            defaultEasing(LinearEasing)
            stagger(delay = 0.1f, order = PaintOrder.Custom(listOf("filled", "drawn")))
        }
        val decoded = VectorAnimationCodec.decode(VectorAnimationCodec.encode(animation))
        assertEquals(PaintOrder.Custom(listOf("filled", "drawn")), decoded.staggerOrder)
    }

    @Test
    fun decodedSpatialStaggerAxisRoundTrips() {
        val animation = VectorAnimation {
            defaultEasing(LinearEasing)
            stagger(delay = 0.06f, order = PaintOrder.Spatial(SpatialAxis.TOP_RIGHT_TO_BOTTOM_LEFT))
        }
        val decoded = VectorAnimationCodec.decode(VectorAnimationCodec.encode(animation))
        assertEquals(PaintOrder.Spatial(SpatialAxis.TOP_RIGHT_TO_BOTTOM_LEFT), decoded.staggerOrder)
    }

    /** Every reveal kind, both brush channels, keyframe pair, and custom stagger order. */
    private fun canonicalAnimation(): VectorAnimation = VectorAnimation {
        defaultEasing(LinearEasing)
        at(0f) { alpha = 0f }
        at(1f) { alpha = 1f }
        path("drawn") {
            draw(
                StrokeReveal.AlongPath(
                    StrokeReveal.StrokeTravel.Forward,
                    StrokeReveal.StrokeAnchor.Corner(StrokeReveal.Corner.TOP_LEFT),
                ),
                interval = 0f..1f,
            )
        }
        path("filled") {
            fillProgress(interval = 0.2f..1f)
            fill(FillReveal.Radial, interval = 0.2f..1f)
        }
        allPaths {
            clipReveal(ClipReveal(ClipAxis.RIGHT_TO_LEFT), interval = 0.1f..0.9f)
        }
        gradient(
            from = BrushSpec.Solid(Color.Red),
            to = BrushSpec.Solid(Color.Blue),
            interval = 0f..1f,
        )
        strokeColor(from = Color.Green, to = Color.Magenta, interval = 0f..0.5f)
        stagger(delay = 0.1f, order = PaintOrder.Custom(listOf("filled", "drawn")))
    }
}
