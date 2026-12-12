package com.imorpher.vectormorph.core.model.config

/** Optional debug visualization toggles rendered on top of the animated vector. */
data class DebugConfig(
    val showPathPoints: Boolean = false,
    val showPathNumbers: Boolean = false,
    val showBoundingBoxes: Boolean = false,
    val showCentroids: Boolean = false,
    val showDirection: Boolean = false,
    val showStartPoints: Boolean = false,
    val showPathMatching: Boolean = false,
    /**
     * 0..1 arc fraction along each contour where the debug overlay's "current point"
     * marker rings are drawn; `0` (the default) and `1` draw nothing.
     */
    val markerArcFraction: Float = 0f,
)
