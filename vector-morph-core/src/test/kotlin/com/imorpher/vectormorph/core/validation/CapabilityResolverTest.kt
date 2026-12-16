package com.imorpher.vectormorph.core.validation

import com.imorpher.vectormorph.core.model.effect.ClipReveal
import com.imorpher.vectormorph.core.model.effect.ClipAxis
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.FillAxis
import com.imorpher.vectormorph.core.model.effect.MorphEffect
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.model.effect.StrokeReveal.StrokeAnchor
import com.imorpher.vectormorph.core.model.effect.StrokeReveal.StrokeTravel
import com.imorpher.vectormorph.core.model.effect.StrokeReveal.Corner
import com.imorpher.vectormorph.core.model.effect.VectorEffect
import com.imorpher.vectormorph.core.model.effect.VectorTransform
import com.imorpher.vectormorph.core.validation.ChannelCapability.Both
import com.imorpher.vectormorph.core.validation.ChannelCapability.None
import com.imorpher.vectormorph.core.validation.ClipCapability.Aligned
import com.imorpher.vectormorph.core.validation.ClipCapability.Custom as ClipCustom
import com.imorpher.vectormorph.core.validation.ClipCapability.None as ClipNone
import com.imorpher.vectormorph.core.validation.ContourCapability
import com.imorpher.vectormorph.core.validation.CustomDelegated
import com.imorpher.vectormorph.core.validation.MorphDiagnostic
import com.imorpher.vectormorph.core.validation.Outcome
import com.imorpher.vectormorph.core.validation.PairCapability
import com.imorpher.vectormorph.core.validation.ResolutionResult
import com.imorpher.vectormorph.core.validation.TraversalCapability
import com.imorpher.vectormorph.core.validation.UnsupportedEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CapabilityResolverTest {

    private fun pair(
        stroke: ChannelCapability = Both,
        fill: ChannelCapability = Both,
        traversal: TraversalCapability = TraversalCapability.Morph,
        clip: ClipCapability = ClipNone,
        custom: Boolean = false,
        paths: List<String> = listOf("a"),
    ): PairCapability = PairCapability(
        paths = paths,
        stroke = stroke,
        fill = fill,
        traversal = traversal,
        clip = clip,
        contours = ContourCapability(open = 0, closed = 1),
        custom = custom,
    )

    @Test
    fun strokeRevealOnFillOnlyIconIsUnsupported() {
        val effect: MorphEffect = StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Corner(Corner.TOP_LEFT))
        val result = CapabilityResolver.resolve(
            effect = effect,
            capability = pair(stroke = None, fill = Both, paths = listOf("a")),
        )
        assertEquals(Outcome.UNSUPPORTED, result.outcome)
        assertTrue("expected an UnsupportedEffect diagnostic, got ${result.diagnostic}",
            result.diagnostic is UnsupportedEffect)
    }

    @Test
    fun strokeRevealOnStrokeAndFillIconIsApplied() {
        val effect: MorphEffect = StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Corner(Corner.TOP_LEFT))
        val result = CapabilityResolver.resolve(effect = effect, capability = pair())
        assertEquals(Outcome.APPLIED, result.outcome)
        assertTrue(result.diagnostic == null || result.diagnostic !is UnsupportedEffect)
    }

    @Test
    fun fillRevealOnStrokeOnlyIconIsUnsupported() {
        val effect: MorphEffect = FillReveal.Linear(axis = FillAxis.TOP_LEFT_TO_BOTTOM_RIGHT)
        val result = CapabilityResolver.resolve(
            effect = effect,
            capability = pair(stroke = Both, fill = None),
        )
        assertEquals(Outcome.UNSUPPORTED, result.outcome)
        assertTrue(result.diagnostic is UnsupportedEffect)
    }

    @Test
    fun fillRevealOnFillOnlyIconIsApplied() {
        val effect: MorphEffect = FillReveal.Linear(axis = FillAxis.TOP_LEFT_TO_BOTTOM_RIGHT)
        val result = CapabilityResolver.resolve(effect = effect, capability = pair(fill = Both))
        assertEquals(Outcome.APPLIED, result.outcome)
    }

    @Test
    fun clipRevealWithoutGroupClipIsUnsupported() {
        val effect: MorphEffect = ClipReveal(direction = ClipAxis.LEFT_TO_RIGHT)
        val result = CapabilityResolver.resolve(effect = effect, capability = pair(clip = ClipNone))
        assertEquals(Outcome.UNSUPPORTED, result.outcome)
        assertTrue(result.diagnostic is UnsupportedEffect)
    }

    @Test
    fun clipRevealWithAlignedClipIsApplied() {
        val effect: MorphEffect = ClipReveal(direction = ClipAxis.LEFT_TO_RIGHT)
        val result = CapabilityResolver.resolve(effect = effect, capability = pair(clip = Aligned))
        assertEquals(Outcome.APPLIED, result.outcome)
    }

    @Test
    fun strokeRevealOnCrossfadePairIsUnsupported() {
        val effect: MorphEffect = StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Corner(Corner.TOP_LEFT))
        val result = CapabilityResolver.resolve(
            effect = effect,
            capability = pair(stroke = Both, traversal = TraversalCapability.Crossfade),
        )
        assertEquals(Outcome.UNSUPPORTED, result.outcome)
    }

    @Test
    fun strokeRevealOnFadeInPairIsApplied() {
        // FADE_IN: the target side is the only rendered side, so its stroke is the whole pair.
        val effect: MorphEffect = StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start)
        val result = CapabilityResolver.resolve(
            effect = effect,
            capability = pair(
                stroke = ChannelCapability.ToOnly,
                traversal = TraversalCapability.Fade,
            ),
        )
        assertEquals(Outcome.APPLIED, result.outcome)
        assertEquals(null, result.diagnostic)
    }

    @Test
    fun strokeRevealOnOneSidedMorphPairIsPartial() {
        val effect: MorphEffect = StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start)
        val result = CapabilityResolver.resolve(
            effect = effect,
            capability = pair(
                stroke = ChannelCapability.FromOnly,
                traversal = TraversalCapability.Morph,
            ),
        )
        assertEquals(Outcome.PARTIAL, result.outcome)
        assertTrue(result.diagnostic is PartialEffect)
    }

    @Test
    fun fillRevealOnFadeOutPairIsApplied() {
        // FADE_OUT: the source side is the only rendered side, so its fill is the whole pair.
        val effect: MorphEffect = FillReveal.Fade
        val result = CapabilityResolver.resolve(
            effect = effect,
            capability = pair(
                fill = ChannelCapability.FromOnly,
                traversal = TraversalCapability.Fade,
            ),
        )
        assertEquals(Outcome.APPLIED, result.outcome)
        assertEquals(null, result.diagnostic)
    }

    @Test
    fun fillRevealOnOneSidedMorphPairIsPartial() {
        val effect: MorphEffect = FillReveal.Fade
        val result = CapabilityResolver.resolve(
            effect = effect,
            capability = pair(fill = ChannelCapability.ToOnly, traversal = TraversalCapability.Morph),
        )
        assertEquals(Outcome.PARTIAL, result.outcome)
    }

    @Test
    fun vectorEffectIsAlwaysApplied() {
        val effect: MorphEffect = VectorEffect(transform = VectorTransform.Identity, interval = 0f..1f)
        val result = CapabilityResolver.resolve(
            effect = effect,
            capability = pair(stroke = None, fill = None),
        )
        assertEquals(Outcome.APPLIED, result.outcome)
    }

    @Test
    fun customPairDelegatesEveryEffect() {
        val effect: MorphEffect = StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start)
        val result = CapabilityResolver.resolve(
            effect = effect,
            capability = pair(custom = true, stroke = None, traversal = TraversalCapability.Crossfade),
        )
        assertEquals(Outcome.DELEGATED, result.outcome)
        assertTrue(result.diagnostic is CustomDelegated)
    }

    @Test
    fun customClipGeometryDelegatesClipReveal() {
        val effect: MorphEffect = ClipReveal(direction = ClipAxis.LEFT_TO_RIGHT)
        val result = CapabilityResolver.resolve(
            effect = effect,
            capability = pair(clip = ClipCustom),
        )
        assertEquals(Outcome.DELEGATED, result.outcome)
        assertTrue(result.diagnostic is CustomDelegated)
    }
}
