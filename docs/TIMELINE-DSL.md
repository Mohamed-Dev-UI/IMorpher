# Timeline DSL (0.5.0)

The timeline is a `VectorAnimation`, built with the top-level factory:

```kotlin
VectorAnimation { /* builder scope */ }
```

A timeline with no tracks is a plain morph evaluation; tracks overlay per-property
interpolation on top of the planned geometry. Attach it through the Compose API family:

```kotlin
// definition + manual driver (you own progress)
val definition = VectorAnimationDefinition(vector = icon, animation = timeline)
VectorAnimator(animation = definition, progress = progress)

// auto-playing one-shot (plays 0→1 once; pass progress = x to follow external progress)
VectorAnimation(vector = icon, animation = timeline)

// convenience alias of VectorAnimation
DrawIcon(vector = icon, animation = animationSpecDrivenTimeline)
```

Reuse one `VectorAnimationDefinition` across compositions, remember the built
`VectorAnimation` at definition time (it is immutable), and pass a Compose
`AnimationSpec<Float>` (tween/spring/infinite repeatables) to drive overall progress.

Wire format facts: `VectorAnimationCodec.VERSION = 4`,
`MIN_SUPPORTED_VERSION = 4`, `EASING_SAMPLES = 257`. Effects are code-defined and never
serialized; decoded animations start with reveal-less segments and no customizer. Custom
`CustomVectorAnimation` callbacks and custom `Brush`es are rejected at encode time;
trailing bytes are rejected; 64 MiB cap; warnings are not serialized (decoded animations
start with an empty list). Pre-v4 streams are rejected at decode time.

---

## Scopes and targets

Within the builder scope:

| Method | Target |
| --- | --- |
| (top-level calls) | The whole rendered vector. |
| `path("name") { }` | Every occurrence of that named path. |
| `pathIndex(n) { }` | The path at that declaration index. |
| `allPaths { }` | Each path individually (stagger interacts naturally). |
| `group("name") { }` | All paths under a named group, at any depth. |

Duplicate `at(time)` keyframes merge; later keys win. Every `interval` is normalized
`0f..1f`; non-increasing (degenerate) intervals are dropped with the warning
`"degenerate interval … dropped"`; overlapping explicit segments for one `(target, prop)`
warn `"later segment wins"`; overlapping same `(target, prop)` scalar intervals warn
`"later segment wins"`; duplicate `at(time)` warns and merges (later keys win).

**Per-scope easing:** inside `path/group/allPaths`, set `easing = ...` to override the
default easing for everything below it in that scope. The scalar keyframe easing applies
to the segment **leaving** the key (`keyframeEasings[t0]` drives `t0 → t1`); the color
keyframe track uses `keyframeEasings[end.key]`.

---

## Vector-level tracks (inside the builder scope)

```kotlin
VectorAnimation {
    draw(StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start),
         interval = 0f..0.7f)
    drawProgress(from = 0f, to = 1f, interval = 0f..0.7f)   // raw reveal shorthand
    fillProgress(from = 0f, to = 1f, interval = 0.5f..0.9f)
    fill(FillReveal.Linear(FillAxis.LEFT_TO_RIGHT), interval = 0.5f..0.9f)
    alpha(from = 0f, to = 1f, interval = 0f..0.3f)
    scale(from = 0.92f, to = 1f, interval = 0.2f..1f, origin = TransformOrigin.Center)
    rotation(from = -24f, to = 0f, interval = 0f..1f, pivot = TransformOrigin.Center)
    translation(fromX = 0f, fromY = -4f, toX = 0f, toY = 0f)
    color(from = Color.Gray, to = Color.Black)          // fills — use strokeColor for strokes
    strokeColor(from = Color.Gray, to = Color.Black)
    gradient(from = linearGradientSpec(...), to = radialGradientSpec(...))
    morphProgress(from = 0f, to = 1f, interval = 0f..1f)
    clipReveal(ClipReveal(ClipAxis.LEFT_TO_RIGHT), from = 0f, to = 1f)
    stagger(delay = 0.08f, order = PaintOrder.Spatial(SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT))
}
```

Notes that pin behavior:

- Effect-less `drawProgress`/`fillProgress` fall back to the renderer's default pen and
  to `OrderingConfig.defaultFill` respectively; they carry no typed effect payload.
- `draw(effect)` / `fill(effect)` / `clipReveal(effect)` carry a typed effect whose
  applicability is resolved at plan time against the actual icon pair (see
  [CONFIGURATION.md](CONFIGURATION.md#effects)). Only `APPLIED` effects reach a paint pass;
  unsupported/partial effects are reported via diagnostics, never silently draw nothing.
- `gradient`/`strokeGradient` interpolate known linear/radial/sweep pairs of the same
  kind (geometry, colors, stops). Mismatched kinds crossfade.
- `rotation` takes degrees, clockwise, shortest angular route; anchors via `pivot`.
- Stroke widths animate per path (`strokeWidth(from, to)` in a path scope; viewport
  units).
- No fill-direction inheritance: a fill track names its own `FillReveal` axis/angle, or
  falls back to `OrderingConfig.defaultFill`. There is no `strokeFill` knob — compose a
  `StrokeReveal` and a `FillReveal` on one scope to choreograph stroke→fill.
- Z-order comes from `OrderingConfig.paintOrder`, not from the timeline.
- Stagger: `pairDelay = rank × delay`, squeezed proportionally when `maxOffset > 0.95`
  (`0.95 / maxOffset`). Order affects position in the stagger queue; rendering z-order
  stays in declaration order unless `paintOrder` reorders it.

## Keyframes

```kotlin
VectorAnimation {
    at(0f) { alpha = 0f; scale = 0.9f }
    at(0.28f) { rotation = 12f }
    at(0.65f) { fillProgress = 1f }
    at(1f) { scale = 1f; rotation = 8f }
    path("highlight") {
        easing = SpringEasing.MediumBouncy
        alpha(from = 0f, to = 1f, interval = 0.35f..0.8f)
    }
}
```

Available keyframe properties: `alpha`, `scale`, `scaleX`, `scaleY`, `rotation`,
`translationX`, `translationY`, `reveal` (draw/reveal shorthand), `drawProgress`,
`fillProgress`, `morphProgress`, `strokeWidth`, `fillColor`.

Intervals normalized 0..1; non-increasing intervals dropped with warning
`"degenerate interval … dropped"`; overlapping same `(target, prop)` scalar intervals warn
`"later segment wins"`; duplicate `at(time)` warns + merges, later keys win.

---

## Per-path tracks

Inside `path("name") { }`, `pathIndex(n) { }`, `allPaths { }`, `group("name") { }`:

```kotlin
path("outline") {
    draw(StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start),
         interval = 0f..0.55f)
    drawProgress(from = 0f, to = 1f, interval = 0f..0.6f)
    fillProgress(from = 0f, to = 1f, interval = 0.4f..0.8f)
    fill(FillReveal.Linear(FillAxis.LEFT_TO_RIGHT), interval = 0.4f..0.8f)
    fill(FillReveal.PathTraversal, interval = 0.35f..1f)
    clipReveal(ClipReveal(ClipAxis.LEFT_TO_RIGHT), interval = 0.1f..0.6f)
    alpha / fillAlpha / strokeAlpha / translation / strokeWidth (viewport units)
    color(from, to, interval)            // fill paint
    strokeColor(from, to, interval)      // stroke paint
    gradient(from, to, interval)         // fill from BrushSpec
    strokeGradient(from, to, interval)   // stroke from BrushSpec
    scale(from, to, interval, origin = TransformOrigin.Center)
    rotation(from, to, interval, pivot)
    morph(from = 0f, to = 1f, interval = 0f..1f)
}
```

`strokeReveal(effect)` is an alias of `draw(effect)`.

`FillReveal.PathTraversal` reads only its own `FILL_PROGRESS`; it is choreographed by a
companion `StrokeReveal` on the same scope.

---

## Easings

Composing `AnimationSpec<Float>` drives the total progress; tracks accept a deterministic
spring shape:

```kotlin
SpringEasing.MediumBouncy   // damping 0.5, stiffness 30
SpringEasing.LowBouncy      // damping 0.75, stiffness 400
SpringEasing.NoBouncy       // critically damped
SpringEasing.of(dampingRatio, stiffness)
```

Springs are numerically integrated once at construction and baked into a sampled curve, so
per-frame evaluation stays deterministic. For cycling icon states:

```kotlin
MorphIcon(
    from = a, to = b, selected = selected,
    animationSpec = infiniteRepeatable(tween(1600), repeatMode = RepeatMode.Reverse),
)
```

---

## Stagger

```kotlin
VectorAnimation {
    stagger(delay = 0.08f, order = PaintOrder.Spatial(SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT))
    ...
}
```

`pairDelay = rank × delay`, optionally squeezed so the last path still starts within the
timeline (capped at 0.95). Order affects position in the stagger queue; rendering z-order
stays in declaration order unless `OrderingConfig.paintOrder` reorders it. Stagger has no
config-level home in 0.5 — it lives only on the timeline. The default order is
`PaintOrder.Spatial(SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT)`.

---

## Gradient specs

Compose `Brush` does not expose a stable parameter-reading API, so the engine's
`BrushSpec` model carries the geometry. Built-in factories (viewport/unit space):

```kotlin
linearGradientSpec(colors, startX = 0f, startY = 0f, endX = 1f, endY = 0f)
linearGradientSpecAtAngle(colors, angleDegrees, length = 1f,
                          centerX = 0.5f, centerY = 0.5f, stops = null)
radialGradientSpec(colors, centerX = 0.5f, centerY = 0.5f, radius = 0.7f)
sweepGradientSpec(colors, centerX = 0.5f, centerY = 0.5f)
```

Angle-marked linear endpoints interpolate along the shortest angular arc while keeping
their center and axis length. `BrushSpec.from(brush)` extracts parameters from Compose's
built-in brushes; unknown brushes degrade to crossfades.

---

## Serialization

```kotlin
val bytes = VectorAnimationCodec.encode(animation)
val restored = VectorAnimationCodec.decode(bytes)
VectorAnimator(VectorAnimationDefinition(icon, restored), progress)
```

Effects are code-defined and never serialized; custom animation callbacks and custom
`Brush` subclasses are rejected at encode time with descriptive errors. The decoded
animation carries no customizer and its segments start with `reveal == null`.
