# Configuration Reference (0.4.0)

This document is the authoritative reference for every public parameter of IMorpher
0.4.0: the fields of `MorphConfiguration` and its composed sub-configs, every sealed
effect type, the start/direction/axis vocabulary, and the per-effect applicability
matrix checked into [CAPABILITY-MATRIX.md](CAPABILITY-MATRIX.md).

The default constructor is `MorphConfiguration.Default` — a plain, well-behaved geometry
morph with auto strategies. `MorphConfiguration` is a data class, so remember-style caching
can key on it safely (diagnostics callbacks are not part of it).

Package: `com.imorpher.vectormorph.core.model`.

## MorphConfiguration fields

`MorphConfiguration` owns one sub-config per coherent family:

| Field | Type | Default | Owning family |
| --- | --- | --- | --- |
| `pairing` | `PairingConfig` | `PairingConfig()` | Path correspondence: matching, start point, winding, fallback, missing paths, custom mappings/alignments |
| `geometry` | `GeometryConfig` | `GeometryConfig()` | Segment budget, simplification tolerance, viewport normalization |
| `paint` | `PaintConfig` | `PaintConfig()` | Color interpolation space |
| `ordering` | `OrderingConfig` | `OrderingConfig()` | Paint order, timing, default fill reveal |
| `animation` | `AnimationConfig?` | `null` | Optional timeline; stagger lives inside it |
| `diagnostics` | `DiagnosticsConfig` | `DiagnosticsConfig.Default` (= `Strict`) | Strict (throw at plan time) or permissive (report only) effect enforcement |
| `debug` | `DebugConfig?` | `null` | Debug overlay toggles; null disables debug rendering |

### PairingConfig

| Field | Type | Default | Semantics |
| --- | --- | --- | --- |
| `pathMatching` | `PathMatchingStrategy` | `AUTO` | How source paths pair with target paths before any geometry is touched. |
| `customMappings` | `List<PathMapping>` | `emptyList()` | Explicit `PathMapping(source, target)` pairs; exclusive under `CUSTOM`, overrides under `AUTO`. Active lists are checked for blank and duplicate names; vector-aware unknown endpoints appear as plan warnings. |
| `startPoint` | `StartPointStrategy` | `AUTO` | How closed contours align their starting points before morphing. |
| `pathDirection` | `PathDirectionStrategy` | `AUTO` | How contour winding (cw/ccw) is normalized between the pair. |
| `missingPath` | `MissingPathBehavior` | `FADE` | What happens to paths that only exist on one side of the morph. |
| `fallback` | `FallbackStrategy` | `AUTO` | What to do when a clean geometric morph is impossible. |
| `customStartAlignments` | `Map<String, Float>` | `emptyMap()` | Per-path normalized arc-fraction (0..1) start overrides under `StartPointStrategy.CUSTOM` — geometry alignment only. It never anchors stroke pens; pen anchors live on `StrokeReveal.AlongPath(anchor = ...)`.

`customStartAlignments` is part of the planning key. Inactive values under non-`CUSTOM`
matching report `custom-start-alignments-unused`; active values outside finite 0..1 are
warned and clamped (`custom-start-alignment-invalid`).

### GeometryConfig

| Field | Type | Default | Semantics |
| --- | --- | --- | --- |
| `segmentBudget` | `Int?` | `null` | Target ceiling for cubic segments per contour pair; `null` keeps the natural `max(source, target)` count. Values below 2 are raised to the planner minimum of 2 (`segment-budget-clamped` INFO). |
| `simplificationTolerance` | `Float` | `0.25f` | Maximum sampled deviation (viewport units) tolerated while `segmentBudget` reduces a contour. It has no effect when `segmentBudget` is null (`simplification-tolerance-unused` INFO). Invalid negative/non-finite values are treated as zero and reported (`simplification-tolerance-invalid` WARNING). |
| `viewportNormalization` | `ViewportNormalization` | `STRETCH` | How the target viewport maps into the source viewport during planning (`STRETCH` scales per axis; `FIT` letterboxes uniformly). |

### PaintConfig

| Field | Type | Default | Semantics |
| --- | --- | --- | --- |
| `colorSpace` | `ColorInterpolationSpace` | `SRGB` | Interpolation space for color and gradient animation. |

Stroke↔fill choreography is **not** configured here: it is expressed by composing
`StrokeReveal` and `FillReveal` effects on one timeline scope.

### OrderingConfig

| Field | Type | Default | Semantics |
| --- | --- | --- | --- |
| `paintOrder` | `PaintOrder` | `DeclarationOrder` | Paint order / z-order. Declaration order replaces the historical "keep render order" default. |
| `timing` | `TimingMode` | `BY_PATH_LENGTH` | How reveal progress maps onto geometry when a timeline does not override it. |
| `defaultFill` | `FillReveal` | `Linear(TOP_RIGHT_TO_BOTTOM_LEFT)` | Fill reveal used when a fill track carries no explicit reveal. Non-null: every path-scoped fill animation that omits its own effect falls back here. |

#### `PaintOrder` (sealed)

| Entry | Semantics |
| --- | --- |
| `DeclarationOrder` | Paint in vector declaration order (the 0.4 default; replaces `keepRenderOrder = true`). |
| `ByName` | Paint alphabetically by path name. |
| `Spatial(axis: SpatialAxis)` | Paint by a corner/edge/angular sweep over path positions. `SpatialAxis` mirrors the content-transition `WipeDirection` vocabulary (10 entries; see the axis mapping table below). |
| `Custom(names)` | Paint by an explicit path-name list; unknown names are ignored after a plan warning. |

Render-only: `paintOrder` never invalidates a cached plan. Legacy adapters
`PaintOrder.toDrawOrderStrategy()` and `PaintOrder.customNames()` remain for consumers
still speaking `DrawOrderStrategy`.

### AnimationConfig

| Field | Type | Default | Semantics |
| --- | --- | --- | --- |
| `timeline` | `VectorAnimation?` | `null` | The compiled timeline; null for a plain geometry/paint morph. |

Stagger (`staggerDelay`, `staggerOrder`) lives **only** on the timeline — there is no
config-level stagger in 0.4. `AnimationConfig` participates in the planning key via
`VectorAnimation.stableKey()`, so timelines fragment the plan cache; render-only fields
(`paint`, `ordering`, `debug`) never do.

### DiagnosticsConfig

| Entry | Semantics |
| --- | --- |
| `DiagnosticsConfig.Strict` | Throw `UnsupportedMorphEffectException` at plan time when an effect cannot apply to the configured icon pair. |
| `DiagnosticsConfig.Permissive` | Record typed diagnostics in `MorphPlan.diagnostics` and never throw; unsupported effects draw nothing for that pair. |
| `DiagnosticsConfig.Default` | `Strict` — fail fast. |

Strict failure surfaces through `ResolvedEffects.strictFailure(scope)` at plan time.
Permissive mode is the showcase default so a caller can pair any effect with any icon and
see diagnostics instead of a crash.

### DebugConfig

| Field | Type | Default | Semantics |
| --- | --- | --- | --- |
| `showPathPoints` | `Boolean` | `false` | Segment start points of each contour. |
| `showPathNumbers` | `Boolean` | `false` | Compact 7-segment path index labels near centroids. |
| `showBoundingBoxes` | `Boolean` | `false` | Per-path bounding boxes. |
| `showCentroids` | `Boolean` | `false` | Per-path centroid dots. |
| `showDirection` | `Boolean` | `false` | Resolved travel arrow (magenta) per revealed contour. |
| `showStartPoints` | `Boolean` | `false` | Resolved anchor dot (yellow) per revealed contour. |
| `showPathMatching` | `Boolean` | `false` | Cyan centroid→centroid matching lines. |
| `markerArcFraction` | `Float` | `0f` | Magenta ring at each contour position `length × fraction` along representative contours (PathMeasure). `0` (default) and `1` draw nothing. |

The resolution-warning banner paints whenever `debug` is non-null and warnings were
recorded — not gated behind the anchor/arrow toggles.

---

## Effects (`MorphEffect`)

Effects replace the flat `DrawMode`/`PathStart`/`DrawDirection`/`FillMode`/`StrokeFillStrategy`
triples. Each effect carries exactly what it consumes, so invalid combinations are
unrepresentable at compile time. Applicability is decided against the actual icon pair by
`CapabilityResolver` at plan time; per-pair outcomes live in `MorphPlan.resolvedEffects`.

The generated per-effect × per-icon-class matrix is checked into
[CAPABILITY-MATRIX.md](CAPABILITY-MATRIX.md) and regenerated from `CapabilityResolver`
tests (`UPDATE_CAPABILITY_MATRIX=true`).

### StrokeReveal — progressive stroke draw-on (the pen). Requires stroke channel + traversal.

| Variant | Visual effect per icon class | Required capability | Failure behavior |
| --- | --- | --- | --- |
| `OutsideIn` | Grows from both contour ends inwards to the arc midpoint. Stroke-only: the outline draws itself. Fill-only: nothing to draw → unsupported. Stroke+fill: the stroke leg draws, the fill is left to its own track. | Stroke paint + morph/fade traversal | Unsupported when no stroke paint; partial (one-sided stroke) on morph pairs unless the pair is a fade (then applied). |
| `AlongPath(Forward/Reverse, anchor)` | Travels from `anchor` along `travel` (start→end or end→start along path direction). | Stroke paint + morph/fade traversal | Same as `OutsideIn`. One-sided stroke on a fade pair applies; on a morph pair it is partial. |
| `AlongPath(CenterOut(anchor))` | Grows from the anchor outwards to both ends simultaneously. | Stroke paint + traversal | Same as above. |
| `AlongPath(Winding(direction))` | Winding-addressed travel (CW/CCW replaces direction-as-travel). | Stroke paint + traversal | Same as above. |

`StrokeTravel`: `Forward`, `Reverse`, `CenterOut(wrap)`, `Winding(direction)`.
`StrokeAnchor`: `Start`, `End`, `Center`, `Corner(corner)`, `Edge(edge)`, `Custom(arcFraction)`.

Strict: an unsupported stroke reveal throws `UnsupportedMorphEffectException` at plan time
(`unsupported-effect`, ERROR). Permissive: records the diagnostic and draws nothing for that
effect.

### FillReveal — fill reveal. Requires fill channel.

| Variant | Visual effect per icon class | Required capability | Failure behavior |
| --- | --- | --- | --- |
| `Fade` | Plain alpha fade. Stroke-only: unsupported (no fill paint). Filled: fades the fill in/out. Stroke+fill: fills fade alongside the stroke draw. | Fill paint | Unsupported when no fill paint; one-sided fill on a fade pair applies; on a morph pair it is partial. |
| `Radial` | Expanding circle from the centroid. | Fill paint | Same as `Fade`. |
| `Linear(axis, feather)` | Hard-edged linear sweep across the bounds along `axis`; `feather` (0 = hard clip) softens the edge band as a fraction of sweep distance. | Fill paint | Same as `Fade`. |
| `Sweep(startAngle, clockwise)` | Angular sweep around the centroid. | Fill paint | Same as `Fade`. |
| `PathTraversal` | Fill boundary follows actual path traversal; choreographed by a companion `StrokeReveal` on the same scope. | Fill paint | Same as `Fade`. |

`FillAxis` (8 entries: 4 cardinal + 4 diagonal) mirrors the content-transition `WipeDirection`
vocabulary; see the axis mapping table below. `Linear.feather = 0f` is a hard clip; values
above 0 define a feathered-sweep band fraction.

Fade one-sided rule: one-sided stroke/fill on `TraversalCapability.Fade` resolves `APPLIED`;
one-sided on `Morph` stays `PARTIAL`.

### ClipReveal — progressive reveal of inherited group clip geometry.

| Variant | Visual effect per icon class | Required capability | Failure behavior |
| --- | --- | --- | --- |
| `ClipReveal(direction: ClipAxis)` | Opens the inherited group mask along a directional edge. | `ClipCapability != None` (aligned or endpoint-switch clip geometry) | Unsupported with no clip geometry; delegated to the customizer when `ClipCapability.Custom`. |

`ClipAxis` (4 cardinal: `LEFT_TO_RIGHT`, `RIGHT_TO_LEFT`, `TOP_TO_BOTTOM`, `BOTTOM_TO_TOP`) — orthogonal only.

### VectorEffect — whole-vector transform. Always applicable.

| Variant | Visual effect per icon class | Required capability | Failure behavior |
| --- | --- | --- | --- |
| `VectorEffect(transform)` | Applies `Identity`/`Translate`/`Scale`/`Rotate` to the whole vector over `interval`. | None (always applies) | Never unsupported; drawn on every pair scope. |

### Effect applicability outcomes

| Outcome | Meaning | Strict | Permissive |
| --- | --- | --- | --- |
| `APPLIED` | The effect renders fully for this pair. | Draws. | Draws. |
| `PARTIAL` | The effect renders on one side/leg only; the rest is reported. | Throws `UnsupportedMorphEffectException`. | Records `PartialEffect` (WARNING); the applied side draws. |
| `UNSUPPORTED` | The pair lacks a required capability (e.g. fill reveal on a stroke-only icon). | Throws. | Records `UnsupportedEffect` (WARNING); draws nothing for that effect. |
| `NO_TARGETS` | A declared timeline scope matched zero resolved pairs. | Throws (scope `"timeline"`). | Records `NoTargets` (ERROR). |
| `DELEGATED` | A `CustomVectorAnimation` owns the pair; the effect is handed to the callback. | Records `CustomDelegated` (INFO); never resolves structurally. | Same. |

Only `APPLIED` effects reach a paint pass.

---

## Enums

### `PathMatchingStrategy` (default `AUTO`)

| Entry | Behavior |
| --- | --- |
| `BY_INDEX` | Pair by declaration order; requires equal path counts. |
| `BY_NAME` | Pair by path name. |
| `BY_ID` | Pair by the id assigned at compile time (index in the vector). |
| `BY_GEOMETRY` | Pair by geometric similarity (centroid, area, length, contour structure). |
| `BY_AREA` | Pair by filled-area similarity. |
| `BY_CENTROID` | Pair by centroid proximity. |
| `AUTO` | Index when counts match and geometry corroborates; otherwise geometry matching. |
| `CUSTOM` | Pairs exclusively from `customMappings`. |

### `StartPointStrategy` (default `AUTO`)

| Entry | Behavior |
| --- | --- |
| `AUTO` | Rotate the target contour's start to minimize total point-to-point correspondence distance. |
| `MATCH_SOURCE` | Target aligns to the source's start point. |
| `MATCH_TARGET` | Source aligns to the target's start point. |
| `BEST_GEOMETRIC_MATCH` | Both align to the same geometric feature (e.g. dominant extreme point). |
| `CUSTOM` | Uses `pairing.customStartAlignments` (normalized arc fraction per path). Never a draw-anchor fallback. |

### `PathDirectionStrategy` (default `AUTO`)

| Entry | Behavior |
| --- | --- |
| `AUTO` | Reverse the target contour when its signed winding opposes the source. |
| `PRESERVE` | Never reverse; opposing windings may twist. |
| `CLOCKWISE` | Force both contours clockwise. |
| `COUNTER_CLOCKWISE` | Force both contours counter-clockwise. |

### `MissingPathBehavior` (default `FADE`)

| Entry | Behavior |
| --- | --- |
| `FADE` | Fade alpha in/out. |
| `DRAW` | Enter/exit with the stroke reveal. |
| `SCALE` | Scale from/to 0 at the centroid. |
| `COLLAPSE` | Scale to 0 with an ease-out "pop". |
| `MORPH_FROM_NEAREST` | Morph from the geometrically nearest path on the other side. |
| `KEEP` | Keep rendering the existing side while the other fades in on top. |
| `CUSTOM` | Supplied by a `CustomVectorAnimation`; requires the callback to return contours. |

### `TimingMode` (default `BY_PATH_LENGTH`)

| Entry | Behavior |
| --- | --- |
| `BY_PATH_LENGTH` | Distance along the path — short paths finish early (constant speed). |
| `BY_COMMAND` | Linear in command/segment index. |
| `BY_PATH` | Whole paths complete one after another. |
| `UNIFORM` | Everything at the same normalized rate. |

### `FallbackStrategy` (default `AUTO`)

| Entry | Behavior |
| --- | --- |
| `AUTO` | Best available: geometry for compatible pairs, crossfade otherwise. |
| `BEST_EFFORT` | Always attempt a geometry morph even when the report warns about artifacts. |
| `CROSSFADE` | Pure alpha crossfade between the two vectors. |
| `SCALE_CROSSFADE` | Crossfade plus a subtle scale pulse. |
| `DRAW_REVEAL` | Reveal the target with the draw animation over the fading source. |
| `THROW` | Throw at planning time instead of silently degrading (one side has no paths only). |

### `ColorInterpolationSpace` (default `SRGB`)

| Entry | Behavior |
| --- | --- |
| `SRGB` | sRGB interpolation (historical). |
| `LINEAR_SRGB` | Physically linear; brighter midpoints. |
| `OKLAB` | Perceptual lightness; smooth desaturation. |
| `OKLCH` | Perceptual lightness/hue; hues spin the short way. |

### `ViewportNormalization` (default `STRETCH`)

| Entry | Behavior |
| --- | --- |
| `STRETCH` | Scale X and Y independently so the target fills the source viewport exactly. |
| `FIT` | Scale uniformly by the smaller axis ratio and center: letterboxed inside the source viewport. |

### `MotionPreference` (accessibility)

| Entry | Behavior |
| --- | --- |
| `FULL` | Full animation. |
| `REDUCED` | Shortened, gentler animation. |
| `CROSSFADE_ONLY` | Geometry morphs become a simple crossfade. |
| `INSTANT` | Jump to the end state. |

Leave `motionPreference` null to resolve it from the system animator-duration scale.

### `TransformOrigin`

`TransformOrigin(x, y)` fractional within target bounds (0 = left/top, 1 = right/bottom);
companions `Center`, `TopLeft`, `TopRight`, `BottomLeft`, `BottomRight`, `Custom(x, y)`.

---

## Axis mapping table

Content transitions (`WipeDirection`) and vector reveals (`ClipAxis`, `FillAxis`) share the
same cardinal axis vocabulary. `WipeDirection` names equal cardinal `ClipAxis`/`FillAxis`
entries:

| `WipeDirection` | `ClipAxis` | `FillAxis` | Travel |
| --- | --- | --- | --- |
| `LEFT_TO_RIGHT` | `LEFT_TO_RIGHT` | `LEFT_TO_RIGHT` | left edge → right edge |
| `RIGHT_TO_LEFT` | `RIGHT_TO_LEFT` | `RIGHT_TO_LEFT` | right edge → left edge |
| `TOP_TO_BOTTOM` | `TOP_TO_BOTTOM` | `TOP_TO_BOTTOM` | top edge → bottom edge |
| `BOTTOM_TO_TOP` | `BOTTOM_TO_TOP` | `BOTTOM_TO_TOP` | bottom edge → top edge |
| — | — | `TOP_LEFT_TO_BOTTOM_RIGHT` | diagonal fill sweep only |
| — | — | `TOP_RIGHT_TO_BOTTOM_LEFT` | diagonal fill sweep only |
| — | — | `BOTTOM_LEFT_TO_TOP_RIGHT` | diagonal fill sweep only |
| — | — | `BOTTOM_RIGHT_TO_TOP_LEFT` | diagonal fill sweep only |

`Wipe` is a content-layer mask on the incoming endpoint; `ClipReveal` reveals inherited
vector group clip geometry; `FillReveal.Linear` reveals a vector fill. All three share the
same axis directions and travel toward the named edge.

Spatial paint orders (`PaintOrder.Spatial(axis)`) reuse the same 10-axis `SpatialAxis`
vocabulary (`TOP_LEFT_TO_BOTTOM_RIGHT`, `TOP_RIGHT_TO_BOTTOM_LEFT`,
`BOTTOM_LEFT_TO_TOP_RIGHT`, `BOTTOM_RIGHT_TO_TOP_LEFT`, `LEFT_TO_RIGHT`, `RIGHT_TO_LEFT`,
`TOP_TO_BOTTOM`, `BOTTOM_TO_TOP`, `CLOCKWISE`, `COUNTER_CLOCKWISE`).

---

## Legacy configuration (`MorphConfiguration.v03`)

`MorphConfiguration.v03(...)` compiles a 0.3-style flat configuration into the composed 0.4
model. It is deprecated in 0.4 (removal in 0.5) and returns `Pair<MorphConfiguration, List<String>>`
(config + warnings). See [MIGRATION-0.4.md](MIGRATION-0.4.md) for the full mapping table
and the removed-knob list.

Notable mappings:
- `keepRenderOrder = true` → `PaintOrder.DeclarationOrder`; `keepRenderOrder = false` maps
  `drawOrder` to `OrderingConfig.paintOrder`.
- `defaultFillMode`/`defaultFillDirection` → `OrderingConfig.defaultFill`.
- `customStartOffsets` entries fold into `PairingConfig.customStartAlignments` (the modern map
  wins on conflicts, with an extra warning).
- Config-level `staggerDelay`/`staggerOrder`, `customDrawAnchors`, `directionTraversal`, and
  an explicit `strokeFill` warn and are ignored. Stagger now lives on the timeline; pen
  anchors live on `StrokeReveal.AlongPath`; stroke↔fill choreography on composed effects.

---

## Viewport and layout

Different target viewport dimensions are scaled into source-viewport space during planning
(`ViewportNormalization`). Intrinsic layout dimensions remain caller controlled (`width`/`height`
default to the target vector's). Layout resolves the plan's viewport into the layout box
through Compose's `ContentScale` — `Fit` (the default) keeps the historical aspect-fit
letterbox; crop/fill/custom values follow Compose's own contract with `alignment` placement.
Multiplatform (KMP) rendering is out of scope of this release.

## Limits

The engine preserves what Compose `ImageVector` exposes: viewport and intrinsic size,
static nested group transforms, paths, fill/stroke brushes and alpha, stroke geometry
(width/cap/join/miter are per-path authored; width is animatable through the timeline),
path order, and group clip paths. Boolean geometry functions operate on Compose `Path`s
and are opt-in ([custom geometry](CUSTOM-GEOMETRY.md)). Custom callbacks run on the
drawing thread and must be deterministic and lightweight; a callback that throws is
disabled after its first failure instead of crashing the frame (`CustomizerFailures`).
Unknown custom brushes crossfade.
