package com.imorpher.vectormorph.core.model.config

import com.imorpher.vectormorph.core.model.FallbackStrategy
import com.imorpher.vectormorph.core.model.MissingPathBehavior
import com.imorpher.vectormorph.core.model.PathDirectionStrategy
import com.imorpher.vectormorph.core.model.PathMatchingStrategy
import com.imorpher.vectormorph.core.model.PathMapping
import com.imorpher.vectormorph.core.model.StartPointStrategy

/**
 * One home per path-correspondence concept: how source paths pair with target paths, how
 * their windings and start points align, and what happens to one-sided paths.
 */
data class PairingConfig(
    /** How source paths are paired with target paths. */
    val pathMatching: PathMatchingStrategy = PathMatchingStrategy.AUTO,
    /** How closed contours align their start points before morphing. */
    val startPoint: StartPointStrategy = StartPointStrategy.AUTO,
    /** How contour winding is normalized before morphing. */
    val pathDirection: PathDirectionStrategy = PathDirectionStrategy.AUTO,
    /** What happens to paths that exist on one side only. */
    val missingPath: MissingPathBehavior = MissingPathBehavior.FADE,
    /** What to do when a clean geometric morph is impossible. */
    val fallback: FallbackStrategy = FallbackStrategy.AUTO,
    /** Explicit source→target path name mappings (CUSTOM matching, or AUTO overrides). */
    val customMappings: List<PathMapping> = emptyList(),
    /**
     * Per-path normalized arc-fraction (0..1) start overrides under
     * [StartPointStrategy.CUSTOM] — morph alignment only. Pen anchors live on
     * [com.imorpher.vectormorph.core.model.effect.StrokeReveal.AlongPath], not here.
     */
    val customStartAlignments: Map<String, Float> = emptyMap(),
)
