# Animations — compiled, seekable, stagger-driven reveals

This tutorial covers the `VectorAnimation { … }` DSL and the Compose entry points that
consume it: `VectorAnimator` (manual progress), `VectorAnimation`/`DrawIcon` (auto-play
one-shots), and `MorphIcon`/`MorphVector` (state-driven morphs).

Every snippet below compiles against IMorpher 0.5.0.

## 1. Setup: a stable vector and timeline

Keep `ImageVector`s and `VectorAnimation`s stable across recompositions so plan caching
and `stableKey()` work. Rebuilding an inline DSL every frame restarts timelines.

```kotlin
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.imorpher.vectormorph.compose.*
import com.imorpher.vectormorph.core.animation.VectorAnimation

// Stable vector definitions — hoist them out of composables.
val iconHome = ImageVector.Builder("Home", 24.dp, 24.dp, 24f, 24f)
    .addPath(pathData = listOf(/* ... */), fill = SolidColor(Color.Blue), name = "body")
    .build()

// Stable timeline — remember at definition time; it is immutable.
val revealTimeline = VectorAnimation {
    draw(
        StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start),
        interval = 0f..0.7f,
    )
    fill(FillReveal.Linear(FillAxis.LEFT_TO_RIGHT), interval = 0.3f..1f)
    alpha(from = 0f, to = 1f, interval = 0f..0.3f)
    stagger(delay = 0.06f, order = PaintOrder.Spatial(SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT))
}
```

## 2. Manual progress — `VectorAnimator`

Use `VectorAnimator` when you own progress (drag, pager, scroll). Progress 0 draws the
source; progress 1 draws the target. Interruption is smooth: retargeting restarts from the
current value, never from an endpoint.

```kotlin
val definition = VectorAnimationDefinition(
    vector = iconHome,
    animation = revealTimeline,
)

// In a composable, owned by a slider/drag:
var progress by remember { mutableFloatStateOf(0f) }

VectorAnimator(
    animation = definition,
    progress = progress,
    contentDescription = "Home icon",
    width = 48.dp,
    height = 48.dp,
)
```

**Best results:** key `remember` on `definition.stableKey()` when you rebuild the timeline
from content that can change, so content-identical rebuilds do not restart the animation.

## 3. Auto-play one-shot — `VectorAnimation` / `DrawIcon`

Play 0 → 1 once on composition, or follow external progress when `progress` is supplied.

```kotlin
// Auto-play once, driven by Compose (tween 400 ms by default).
VectorAnimation(
    vector = iconHome,
    animation = revealTimeline,
    animationSpec = tween(600),
    contentDescription = "Home reveal",
)

// Follow a gesture value instead:
DrawIcon(
    vector = iconHome,
    animation = revealTimeline,
    progress = dragProgress.coerceIn(0f, 1f),
)
```

## 4. State-driven icon morph — `MorphIcon`

`MorphIcon` owns progress from `selected`. Retargeting mid-flight restarts from the last
settled icon, so rapid toggles never flash the new target.

```kotlin
var selected by remember { mutableStateOf(false) }

MorphIcon(
    from = Icons.Default.Home,
    to = Icons.Default.Settings,
    selected = selected,
    tintFrom = MaterialTheme.colorScheme.onSurfaceVariant,
    tintTo = MaterialTheme.colorScheme.primary,
    animationSpec = tween(350),
    contentDescription = "Home → Settings",
    motionPreference = MotionPreference.REDUCED,
)
```

The optional reveal/fill timeline lives in `configuration.animation` — there is no separate
animation parameter:

```kotlin
MorphIcon(
    from = Icons.Default.Home,
    to = Icons.Default.Settings,
    selected = selected,
    configuration = MorphConfiguration(
        animation = AnimationConfig(timeline = revealTimeline),
    ),
)
```

## 5. Keyframed timeline

`at(time) { … }` declares values on a normalized 0..1 timeline; consecutive keys
interpolate. Easing declared at a key drives the segment leaving that key.

```kotlin
val keyframed = VectorAnimation {
    defaultEasing(SpringEasing.MediumBouncy)
    at(0f) { alpha = 0f; scale = 0.9f; fillColor = Color.Red }
    at(0.28f) { rotation = 12f }
    at(0.65f) { fillProgress = 1f }
    at(1f) { scale = 1f; rotation = 8f; drawProgress = 1f; fillProgress = 1f }
    path("body") {
        easing = SpringEasing.NoBouncy
        alpha(from = 0f, to = 1f, interval = 0.35f..0.8f)
    }
}
```

**Best results:** keep key times unique; duplicate times merge with later keys winning.
Non-increasing intervals are dropped with a warning.

## 6. Stagger

`stagger(delay, order)` offsets each path's clock by `rank × delay`, squeezed so the last
path still starts within the timeline. Order affects stagger position only; z-order stays in
declaration order unless `paintOrder` reorders it.

```kotlin
val staggered = VectorAnimation {
    stagger(delay = 0.08f, order = PaintOrder.Spatial(SpatialAxis.TOP_LEFT_TO_BOTTOM_RIGHT))
    path("leaf_1") { draw(StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start)) }
    path("leaf_2") { draw(StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start)) }
    path("leaf_3") { draw(StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start)) }
}
```

Available orders:
- `PaintOrder.DeclarationOrder` — vector declaration order.
- `PaintOrder.ByName` — alphabetical by path name.
- `PaintOrder.Spatial(SpatialAxis.<AXIS>)` — corner/edge/angular sweep (10 axes).
- `PaintOrder.Custom(listOf("a", "b"))` — explicit name list; unknown names ignored + warned.

**Best results:** set the delay small enough (0.03–0.12s) that staggered reveals still
finish inside the driving spec; a delay larger than the spec compresses early paths out of
view.

## 7. Fill and clip reveals

Compose `StrokeReveal` + `FillReveal` on one scope to choreograph stroke→fill. There is no
`strokeFill` knob.

```kotlin
val choreographed = VectorAnimation {
    path("outline") {
        draw(
            StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.Start),
            interval = 0f..0.6f,
        )
        fill(
            FillReveal.Linear(FillAxis.TOP_LEFT_TO_BOTTOM_RIGHT, feather = 0.1f),
            interval = 0.4f..1f,
        )
    }
    clipReveal(ClipReveal(ClipAxis.LEFT_TO_RIGHT), interval = 0.1f..0.6f)
}
```

- `OutsideIn` grows from both ends to the midpoint.
- `AlongPath(Forward, anchor)` travels from anchor along path direction; `Reverse` goes
  end→start; `CenterOut(anchor)` grows from anchor to both ends; `Winding(direction)` is
  CW/CCW travel.
- Fill anchors: `Start` → 0, `End` → 1, `Center` → 0.5, `Corner`/`Edge` → bounds fraction,
  `Custom(arcFraction)` → arc fraction.
- `FillReveal.Linear` uses a `FillAxis`; `Sweep` takes `startAngle` + `clockwise`; `Radial`
  expands from the centroid; `PathTraversal` follows a companion `StrokeReveal`.

**Best results:** match effect capabilities to the icon pair. A `FillReveal` on a
stroke-only icon is `UNSUPPORTED` (throws in `Strict`, draws nothing in `Permissive`). Run
the showcase in `Permissive` while experimenting, then ship with `Strict`.

## 8. Serialization (codec v4)

```kotlin
import com.imorpher.vectormorph.core.animation.VectorAnimationCodec

val bytes = VectorAnimationCodec.encode(keyframed)
val restored = VectorAnimationCodec.decode(bytes)
VectorAnimator(
    animation = VectorAnimationDefinition(iconHome, restored),
    progress = progress,
)
```

Effects are code-defined and never serialized; decoded segments start with `reveal == null`.
Custom `CustomVectorAnimation` callbacks and custom `Brush` subclasses are rejected at
encode. Pre-v4 streams throw at decode.

## 9. Cheat sheet: choose the right entry point

| Goal | Entry point | Who owns progress |
| --- | --- | --- |
| State-driven icon (selected↔unselected) | `MorphIcon` | Compose (`rememberVectorAnimation`) |
| Chained/retargetable icon | `MorphingIcon` | Compose, from last settled |
| Manual scrub / gesture | `VectorAnimator` | You (`progress` param) |
| Auto-play reveal on show | `VectorAnimation` / `DrawIcon` | Compose one-shot |
| Two opaque images/painters | `MorphPainter` / `MorphImage` | You (`progress` param) |
| Host-fed video frames | `MorphFrames` / `FrameSource` | You (`progress` param) |
| Composable slot transitions | `MorphContent` / `MorphingContent` | You (`progress` param) |
| Shape / Path geometry morph | `MorphShape` / `MorphPath` | You (`progress` param) |
