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
import com.imorpher.vectormorph.core.model.effect.ClipAxis
import com.imorpher.vectormorph.core.model.effect.ClipReveal
import com.imorpher.vectormorph.core.model.effect.FillAxis
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/**
 * Codec v3 contract: effects are code, not wire data — the writer never serializes a
 * reveal payload, and decoded animations start with empty reveals. Legacy v1/v2 reveal
 * records still decode (validated) and are dropped.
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

    /**
     * Golden-bytes pin for v1 decoding: the version-1 five-slot reveal layout must keep
     * decoding even though the writer no longer emits reveal records. Slots are validated
     * and dropped; the decoded segments carry no effects. Re-encoding writes v3.
     */
    @Test
    fun goldenVersionOneBytesDecodeWithLegacyRevealsDropped() {
        val bytes = goldenVersionOneBytes()
        val decoded = VectorAnimationCodec.decode(bytes)

        assertEquals(3, decoded.tracks.size)
        assertTrue(decoded.tracks.all { track -> track.segments.all { it.reveal == null } })

        val reEncoded = VectorAnimationCodec.encode(decoded)
        val header = java.io.DataInputStream(java.io.ByteArrayInputStream(reEncoded))
        assertEquals(0x564D414E, header.readInt())
        assertEquals("re-encoding a legacy definition writes the current version", 3, header.readInt())
        assertTrue(reEncoded.size != bytes.size)
    }

    /**
     * Legacy-spelling variant of the golden blob: pre-cleanup encoders baked start-anchor
     * `"AUTO"` (not `"START"`) into the FILL and CLIP records. `"AUTO"` is a valid
     * `PathStart` name, so the decode validates the slot and drops the value. Both decodes
     * carry the same (empty) reveal state, so the deterministic encode is byte-identical.
     */
    @Test
    fun legacyAutoStartSpellingDecodes() {
        val legacy = VectorAnimationCodec.decode(goldenVersionOneBytes(fillClipStartSlot = "AUTO"))
        val postSplit = VectorAnimationCodec.decode(goldenVersionOneBytes())

        assertTrue(legacy.tracks.all { track -> track.segments.all { it.reveal == null } })
        assertTrue(postSplit.tracks.all { track -> track.segments.all { it.reveal == null } })
        assertArrayEquals(VectorAnimationCodec.encode(postSplit), VectorAnimationCodec.encode(legacy))
    }

    /**
     * Decode strictness parity: the legacy decoder enum-validated the nullable pair slots
     * on EVERY record. Corrupt bytes must still throw instead of being silently dropped.
     */
    @Test
    fun corruptPairSlotStillThrowsExactlyAsBefore() {
        assertThrows(IllegalArgumentException::class.java) {
            VectorAnimationCodec.decode(goldenVersionOneBytes(strokeFillModeName = "NOT_A_FILL_MODE"))
        }
    }

    /** The documented V1 layout, emitted literally with [DataOutputStream]. */
    private fun goldenVersionOneBytes(
        fillClipStartSlot: String = "START",
        strokeFillModeName: String? = null,
    ): ByteArray {
        val sink = ByteArrayOutputStream()
        val out = DataOutputStream(sink)
        fun easingSamples() {
            out.writeInt(129)   // EASING_SAMPLES: LinearEasing sampled 129 times
            (0 until 129).forEach { sample -> out.writeFloat(sample / 128f) }
        }
        // ---- header
        out.writeInt(0x564D414E)                       // MAGIC "VMAN"
        out.writeInt(1)                                // VERSION
        out.writeBoolean(false)                        // slot reserved, was appearanceOnly ≤ 0.2
        out.writeFloat(0f)                             // staggerDelay
        out.writeUTF("TOP_LEFT_TO_BOTTOM_RIGHT")       // staggerOrder
        // ---- tracks
        out.writeInt(3)                                // track count: one DRAW, one FILL, one CLIP
        // -- track 1 of 3: DRAW_PROGRESS (AllPaths)
        out.writeByte(1)                               // target tag: AllPaths
        out.writeUTF("DRAW_PROGRESS")
        out.writeInt(1)                                // segment count
        out.writeFloat(0f); out.writeFloat(1f)         // segment start / end
        out.writeFloat(0f); out.writeFloat(1f)         // segment from / to
        easingSamples()
        out.writeBoolean(true)                         // hasReveal
        out.writeUTF("FORWARD")                        // mode (real)
        out.writeUTF("AUTO")                           // start anchor (real)
        out.writeUTF("BOTTOM_TO_TOP")                  // direction (real)
        out.writeBoolean(strokeFillModeName != null)
        strokeFillModeName?.let(out::writeUTF)         // nullable fillMode slot — stroke carries none
        out.writeBoolean(false)                        // nullable fillDirection slot — stroke carries none
        // -- track 2 of 3: FILL_PROGRESS (AllPaths)
        out.writeByte(1)
        out.writeUTF("FILL_PROGRESS")
        out.writeInt(1)
        out.writeFloat(0f); out.writeFloat(1f)
        out.writeFloat(0f); out.writeFloat(1f)
        easingSamples()
        out.writeBoolean(true)                         // hasReveal
        out.writeUTF("FORWARD")                        // placeholder — no consumer reads it
        out.writeUTF(fillClipStartSlot)                // placeholder — no consumer reads it
        out.writeUTF("AUTO")                           // placeholder — no consumer reads it
        out.writeBoolean(true); out.writeUTF("DIRECTIONAL")  // fillMode (real)
        out.writeBoolean(false)                        // fillDirection = null
        // -- track 3 of 3: CLIP_PROGRESS (AllPaths)
        out.writeByte(1)
        out.writeUTF("CLIP_PROGRESS")
        out.writeInt(1)
        out.writeFloat(0f); out.writeFloat(1f)
        out.writeFloat(0f); out.writeFloat(1f)
        easingSamples()
        out.writeBoolean(true)                         // hasReveal
        out.writeUTF("FORWARD")                        // placeholder — no consumer reads it
        out.writeUTF(fillClipStartSlot)                // placeholder — no consumer reads it
        out.writeUTF("LEFT_TO_RIGHT")                  // moving clip edge (legacy field)
        out.writeBoolean(false)                        // nullable fillMode slot — clip carries none
        out.writeBoolean(false)                        // nullable fillDirection slot — clip carries none
        // ---- brushes
        out.writeInt(0)                                // brush track count
        out.flush()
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
