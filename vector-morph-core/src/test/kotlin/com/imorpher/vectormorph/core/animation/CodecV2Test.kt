package com.imorpher.vectormorph.core.animation

import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.Color
import com.imorpher.vectormorph.core.gradients.BrushSpec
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
 * Codec v3 contract: the committed v1 fixture still decodes (its legacy reveal records are
 * validated and dropped), the v3 writer emits a version-3 header and never serializes
 * effects, and a round trip preserves timeline structure but starts with empty reveals.
 */
class CodecV2Test {

    @Test
    fun committedFixtureIsVersionOne() {
        val bytes = fixtureBytes()

        assertTrue("fixture must be non-empty", bytes.size > 8)
        val header = java.io.DataInputStream(java.io.ByteArrayInputStream(bytes))
        assertEquals(0x564D414E, header.readInt())
        assertEquals("the golden fixture must stay at wire version 1", 1, header.readInt())
    }

    @Test
    fun v1FixtureDecodesSuccessfullyAndDropsLegacyReveals() {
        val decoded = VectorAnimationCodec.decode(fixtureBytes())

        // The fixture exercises all three reveal kinds plus both brush channels, but
        // effects are code: every decoded segment starts reveal-less.
        assertEquals(4, decoded.tracks.size)
        assertTrue(decoded.tracks.all { track -> track.segments.all { it.reveal == null } })
        assertEquals(2, decoded.brushTracks.size)
        assertTrue(decoded.brushTracks.any { it.channel == BrushChannel.STROKE })
        assertTrue(decoded.brushTracks.any { it.channel == BrushChannel.FILL })
    }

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
    fun encodingWritesVersionThreeHeaderAndDropsRevealRecords() {
        val bytes = VectorAnimationCodec.encode(canonicalAnimation())

        val header = java.io.DataInputStream(java.io.ByteArrayInputStream(bytes))
        assertEquals(0x564D414E, header.readInt())
        assertEquals(3, header.readInt())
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
        assertNotNull(VectorAnimationCodec.decode(fixtureBytes()))
        assertEquals(null, VectorAnimationCodec.decode(fixtureBytes()).customizer)
    }

    private fun fixtureBytes(): ByteArray =
        javaClass.getResourceAsStream("/vman-v1-canonical.vman")?.use { it.readBytes() }
            ?: error("missing golden fixture vman-v1-canonical.vman")

    /** Mirrors the fixture animation: every reveal kind, both brush channels, a keyframe pair. */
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
    }
}
