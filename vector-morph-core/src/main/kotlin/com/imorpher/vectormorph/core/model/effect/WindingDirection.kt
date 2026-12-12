package com.imorpher.vectormorph.core.model.effect

/** Winding-addressed travel for stroke reveals, replacing direction-as-travel (CW/CCW DrawDirection). */
enum class WindingDirection {
    /** Traverse contours clockwise on screen (Y-down). */
    CLOCKWISE,
    /** Traverse contours counter-clockwise on screen. */
    COUNTER_CLOCKWISE,
}
