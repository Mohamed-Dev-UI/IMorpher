# Custom Geometry, Clips, and Boolean Paths (0.4.0)

## The override callback

`CustomVectorAnimation` runs once per rendered path pair, per frame, on the drawing
thread. It is a `fun interface` registered inside a timeline; return `null` to leave
the normal renderer in control of that pair:

```kotlin
val custom = VectorAnimation {
    path("outline") {
        draw(
            StrokeReveal.AlongPath(
                StrokeReveal.StrokeTravel.Forward,
                StrokeReveal.StrokeAnchor.Start,
            ),
            interval = 0f..1f,
        )
    }
    customAnimation { path ->
        val shape = path.to ?: path.from
        val visible = shape?.contours?.mapIndexed { index, contour ->
            contour.sliceArcFraction(0f, path.drawProgress, shape.arcLengths[index])
        }
        CustomVectorPathOverrides(
            contours = shape?.contours,
            strokeRevealContours = visible,
            alpha = 1f,
        )
    }
}
DrawIcon(vector = icon, animation = custom)
```

Callback inputs (`CustomVectorPathState`) — `pairIndex`, `from`/`to`
(`PreparedPath?`), `progress`, `morphProgress`, `drawProgress`, `fillProgress`.

Each `CustomVectorPathOverrides` field is independent; `null` keeps the normal
renderer's value for that property:

| Field | Effect |
| --- | --- |
| `contours` | Replaces geometry for both paint passes (fills too — contours fill together, so fill-rule holes keep working). |
| `strokeRevealContours` | The progressive stroke-reveal geometry; required for custom stroke reveals (the renderer throws without it). |
| `fillContours` | The fill-reveal geometry; required for custom fill reveals. |
| `alpha`, `fillAlpha`, `strokeAlpha` | Multipliers. |
| `fill`, `stroke` | Paint overrides as `BrushSpec` values. |
| `strokeWidth` | Viewport units; null keeps the path's own. |
| `scaleX`, `scaleY` | Transform (null scaleY follows scaleX). |
| `rotationDegrees`, `translationX/Y`, `pivotX/Y` | Rotation (degrees clockwise, shortest route), translation, and fractional pivot. |

**Rules of engagement:**

- Deterministic and lightweight — no allocations you wouldn't do per-frame, no
  logging of exceptions you don't fix. A callback that throws is disabled
  process-wide after its first failure (`CustomizerFailures`) and the pair renders
  normally; `DrawResolutionWarning.CUSTOM_ANIMATION_FAILED` is recorded.
- `MissingPathBehavior.CUSTOM` requires the callback to return geometry for the
  unmatched paths; a missing result throws with the affected pair index instead of
  silently choosing a fallback.
- Custom callbacks and custom `Brush`es are executable/runtime values: the
  `VectorAnimationCodec` rejects them at encode time with a descriptive error.

## Clip reveals and morphing masks

Group `clipPathData` is retained during compilation. `clipReveal(...)` progressively
opens the inherited mask along a directional edge, and the renderer applies clips to
morphing, static, and fading paths. When both sides of a pair declare the same number
of inherited clip contours, the masks are matched and interpolated **with** the
geometry, so the mask itself morphs; mismatched or one-sided masks switch source/target
at the midpoint.

```kotlin
path("masked") {
    clipReveal(ClipReveal(ClipAxis.LEFT_TO_RIGHT), from = 0f, to = 1f, interval = 0.1f..0.6f)
}
```

`ClipAxis` is orthogonal only (`LEFT_TO_RIGHT`, `RIGHT_TO_LEFT`, `TOP_TO_BOTTOM`,
`BOTTOM_TO_TOP`). A `ClipReveal` on a pair with `ClipCapability.Custom` resolves
`DELEGATED` (handed to the customizer); with `ClipCapability.None` it is unsupported.

## Custom delegate resolution

A pair owned by a `CustomVectorAnimation` (`PairCapability.custom = true`) delegates
every configured effect to the callback rather than resolving it structurally. The
resolution outcome is `DELEGATED` and the diagnostic is `CustomDelegated` (INFO) —
never an error, under both `Strict` and `Permissive`.

## `missingPath = CUSTOM`

`PairingConfig(missingPath = MissingPathBehavior.CUSTOM)` requires the callback to
return geometry for unmatched paths; a missing result throws with the affected pair
index instead of silently choosing a fallback.

## Boolean geometry

Optional boolean operations on Compose `Path`s, for preparation-time work outside the
normal compiler. Convert normalized contours first:

```kotlin
val contourPath = BooleanGeometry.path(contourData)     // normalized contour → Compose Path
val outline = BooleanGeometry.rectangle(0f, 0f, 24f, 24f)

val result = BooleanGeometry.union(outline, contourPath)
// same namespace: intersection, difference, subtract
```

`union`/`intersection`/`difference`/`subtract` run during preparation or in callback
work — they are not part of the per-frame geometry compiler. A classic use is a
custom callback that precomputes one boolean result once, then hands its contours
back per frame (convert the `Path` via `PathNodeNormalizer`-style extraction only at
preparation time).

## Response-time constraints summary

Callbacks run on the drawing thread — keep them pure over their inputs. Anything you
can compute once (boolean results, static keyframe geometry, cached BrushSpec tables)
should be computed at preparation time and closed over, so the per-frame model of the
showcase app remains: decide geometry, return overrides, go home.
