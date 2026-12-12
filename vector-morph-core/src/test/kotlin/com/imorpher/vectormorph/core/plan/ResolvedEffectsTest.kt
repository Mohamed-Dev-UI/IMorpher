package com.imorpher.vectormorph.core.plan

import com.imorpher.vectormorph.core.model.effect.FillReveal
import com.imorpher.vectormorph.core.model.effect.FillAxis
import com.imorpher.vectormorph.core.model.effect.MorphEffect
import com.imorpher.vectormorph.core.model.effect.StrokeReveal
import com.imorpher.vectormorph.core.validation.ChannelCapability
import com.imorpher.vectormorph.core.validation.ClipCapability
import com.imorpher.vectormorph.core.validation.ContourCapability
import com.imorpher.vectormorph.core.validation.PairCapability
import com.imorpher.vectormorph.core.validation.TraversalCapability
import com.imorpher.vectormorph.core.validation.UnsupportedEffect
import com.imorpher.vectormorph.core.validation.UnsupportedMorphEffectException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolvedEffectsTest {

    private val strokeReveal: MorphEffect = StrokeReveal.AlongPath(
        StrokeReveal.StrokeTravel.Forward,
        StrokeReveal.StrokeAnchor.Start,
    )
    private val fillReveal: MorphEffect = FillReveal.Linear(FillAxis.TOP_TO_BOTTOM)

    private fun pair(
        stroke: ChannelCapability = ChannelCapability.Both,
        fill: ChannelCapability = ChannelCapability.Both,
    ): PairCapability = PairCapability(
        paths = listOf("outline"),
        stroke = stroke,
        fill = fill,
        traversal = TraversalCapability.Morph,
        clip = ClipCapability.None,
        contours = ContourCapability(open = 0, closed = 1),
    )

    @Test
    fun allAppliedProducesNoDiagnostics() {
        val resolved = ResolvedEffects.resolve(0, pair(), listOf(strokeReveal, fillReveal))
        assertEquals(2, resolved.applications.size)
        assertEquals(emptyList<Any>(), resolved.diagnostics)
        assertEquals(listOf(strokeReveal, fillReveal), resolved.appliedEffects)
        assertTrue(resolved.isClean)
        assertNull(resolved.strictFailure(scope = "path 'outline'"))
    }

    @Test
    fun unsupportedEffectBecomesFatal() {
        val resolved = ResolvedEffects.resolve(3, pair(stroke = ChannelCapability.None), listOf(strokeReveal))
        val diagnostic = resolved.diagnostics.single()
        assertTrue(diagnostic is UnsupportedEffect)
        assertTrue(resolved.hasFatal)
        assertTrue(!resolved.isClean)
        assertEquals(emptyList<MorphEffect>(), resolved.appliedEffects)
        assertEquals(3, resolved.pairIndex)
        assertEquals(listOf("outline"), resolved.pairPaths)
    }

    @Test
    fun strictFailureNamesEffectScopePathsRequirementAndAlternative() {
        val resolved = ResolvedEffects.resolve(0, pair(fill = ChannelCapability.None), listOf(fillReveal))
        val failure = resolved.strictFailure(scope = "path 'outline'")
        assertNotNull(failure)
        failure as UnsupportedMorphEffectException
        assertEquals(fillReveal, failure.effect)
        assertEquals("path 'outline'", failure.scope)
        assertEquals(listOf("outline"), failure.paths)
        assertTrue(failure.required.isNotBlank())
        assertNotNull(failure.alternative)
        val message = failure.message.orEmpty()
        assertTrue(message.contains("fill reveal"))
        assertTrue(message.contains("path 'outline'"))
        assertTrue(message.contains("Requires"))
    }

    @Test
    fun partialDiagnosticsAreReportedButNeverFatal() {
        val resolved = ResolvedEffects.resolve(
            0,
            pair(stroke = ChannelCapability.FromOnly),
            listOf(strokeReveal),
        )
        assertEquals(1, resolved.diagnostics.size)
        assertTrue(!resolved.hasFatal)
        assertNull(resolved.strictFailure(scope = "path 'outline'"))
        assertEquals(emptyList<MorphEffect>(), resolved.appliedEffects)
    }

    @Test
    fun resolvedPairWithoutEffectsIsClean() {
        val resolved = ResolvedEffects.resolve(1, pair(), emptyList())
        assertTrue(resolved.isClean)
        assertNull(resolved.strictFailure(scope = "pair #1"))
    }
}
