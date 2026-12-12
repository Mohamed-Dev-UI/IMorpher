package com.imorpher.vectormorph.core.validation

import com.imorpher.vectormorph.core.model.effect.FillAxis
import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.MorphEffect
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.validation.ChannelCapability.Both
import com.imorpher.vectormorph.core.validation.ChannelCapability.FromOnly
import com.imorpher.vectormorph.core.validation.ChannelCapability.None
import com.imorpher.vectormorph.core.validation.ClipCapability.None as ClipNone
import com.imorpher.vectormorph.core.validation.ContourCapability
import com.imorpher.vectormorph.core.validation.Outcome
import com.imorpher.vectormorph.core.validation.PairCapability
import com.imorpher.vectormorph.core.validation.TraversalCapability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins diagnostic metadata: codes, severities, and the data each type carries. */
class MorphDiagnosticTest {

    private fun pair(
        stroke: ChannelCapability = Both,
        fill: ChannelCapability = Both,
        traversal: TraversalCapability = TraversalCapability.Morph,
        clip: ClipCapability = ClipNone,
        paths: List<String> = listOf("outline"),
    ): PairCapability = PairCapability(
        paths = paths,
        stroke = stroke,
        fill = fill,
        traversal = traversal,
        clip = clip,
        contours = ContourCapability(open = 0, closed = 1),
    )

    @Test
    fun partialEffectWhenSomePathsLackStroke() {
        val effect: MorphEffect = StrokeReveal.AlongPath(
            StrokeReveal.StrokeTravel.Forward,
            StrokeReveal.StrokeAnchor.Start,
        )
        val result = CapabilityResolver.resolve(effect, pair(stroke = FromOnly))
        assertEquals(Outcome.PARTIAL, result.outcome)
        val diagnostic = result.diagnostic
        assertTrue("expected PartialEffect, got $diagnostic", diagnostic is PartialEffect)
        diagnostic as PartialEffect
        assertEquals("partial-effect", diagnostic.code)
        assertEquals(DiagnosticSeverity.WARNING, diagnostic.severity)
        assertTrue(diagnostic.message.contains("one side"))
    }

    @Test
    fun fillRevealOnMixedFillIsPartialWithSkippedPaths() {
        val effect: MorphEffect = FillReveal.Linear(FillAxis.TOP_TO_BOTTOM)
        val result = CapabilityResolver.resolve(effect, pair(fill = FromOnly))
        assertEquals(Outcome.PARTIAL, result.outcome)
        val diagnostic = result.diagnostic as PartialEffect
        assertEquals(DiagnosticSeverity.WARNING, diagnostic.severity)
        assertEquals(listOf("outline"), diagnostic.paths)
    }

    @Test
    fun unsupportedEffectCarriesActionableAlternative() {
        val effect: MorphEffect = FillReveal.Linear(FillAxis.TOP_TO_BOTTOM)
        val diagnostic = CapabilityResolver.resolve(effect, pair(fill = None)).diagnostic
        assertTrue(diagnostic is UnsupportedEffect)
        diagnostic as UnsupportedEffect
        assertEquals("unsupported-effect", diagnostic.code)
        assertEquals(DiagnosticSeverity.ERROR, diagnostic.severity)
        assertNotNull("unsupported effects must suggest an alternative", diagnostic.alternative)
        assertTrue(diagnostic.required.isNotBlank())
        assertEquals(listOf("outline"), diagnostic.paths)
    }

    @Test
    fun diagnosticTypesCarryStableCodesAndDefaultSeverities() {
        val unsupported = UnsupportedEffect(required = "stroke", message = "nope")
        val partial = PartialEffect(message = "half")
        val noTargets = NoTargets(message = "typo")
        val shadowed = ShadowedEffect(message = "later wins")
        val delegated = CustomDelegated(message = "customizer owns")

        assertEquals("unsupported-effect", unsupported.code)
        assertEquals(DiagnosticSeverity.ERROR, unsupported.severity)
        assertEquals("partial-effect", partial.code)
        assertEquals(DiagnosticSeverity.WARNING, partial.severity)
        assertEquals("no-targets", noTargets.code)
        assertEquals(DiagnosticSeverity.ERROR, noTargets.severity)
        assertEquals("shadowed-effect", shadowed.code)
        assertEquals(DiagnosticSeverity.WARNING, shadowed.severity)
        assertEquals("custom-delegated", delegated.code)
        assertEquals(DiagnosticSeverity.INFO, delegated.severity)
    }
}
