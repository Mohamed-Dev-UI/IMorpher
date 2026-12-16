# Migrating 0.3.0 → 0.4.0

IMorpher 0.4.0 is a **breaking** release: the flat `MorphConfiguration` parameter surface is
replaced by composed sub-configs, overlapping knobs are removed, invalid combinations are
unrepresentable, and every effect is resolved against the actual icon pair at plan time.
Nothing in this file is optional reading if your icons use stroke reveals, fill reveals,
clip reveals, timelines, or saved animation codecs.

The 0.1.x → 0.2.0 guide (`MIGRATION.md`) stays in place unchanged; this file covers 0.3 → 0.4
only.

## The big picture: composed `MorphConfiguration`

**0.3** — one flat `MorphConfiguration` with ~20 fields, several of them overlapping or
silently ineffective (config-level `stagger`, `keepRenderOrder`, `defaultFillMode`/`defaultFillDirection`,
`customStartOffsets`/`customDrawAnchors`, `directionTraversal`, `strokeFill`).

**0.4** — `MorphConfiguration(pairing, geometry, paint, ordering, animation, diagnostics, debug)`,
each sub-config owning one coherent family:

| 0.3 field | 0.4 home |
| --- | --- |
| `pathMatching`, `customMappings`, `startPoint`, `pathDirection`, `missingPath`, `fallback`, `customStartAlignments` | `PairingConfig` |
| `segmentBudget`, `simplificationTolerance`, `viewportNormalization` | `GeometryConfig` |
| `colorSpace` | `PaintConfig` |
| `drawOrder`/`keepRenderOrder`/`customDrawOrder` (render order) | `OrderingConfig.paintOrder` (`PaintOrder`) |
| `timing` | `OrderingConfig.timing` (`TimingMode`) |
| `defaultFillMode`/`defaultFillDirection` | `OrderingConfig.defaultFill` (`FillReveal`, non-null) |
| `animation` | `AnimationConfig(timeline)` |
| `staggerDelay`/`staggerOrder` | removed from config; live on `VectorAnimation { stagger(...) }` |
| `customDrawAnchors` | removed; pen anchors on `StrokeReveal.AlongPath(anchor = StrokeAnchor.Custom(fraction))` |
| `directionTraversal` | removed; `StrokeTravel`/`StrokeAnchor` own reveal travel |
| `strokeFill` | removed; compose `StrokeReveal` + `FillReveal` on one scope |
| `diagnostics` | new: `DiagnosticsConfig.Strict` (default) / `Permissive` |
| `debug` | `DebugConfig?` (was `MorphDebugOptions`; `MorphDebugOptions` is now a deprecated typealias) |

Example:

```kotlin
// 0.3 (flat, deprecated in 0.4)
MorphConfiguration(
    pathMatching = PathMatchingStrategy.BY_NAME,
    drawOrder = DrawOrderStrategy.BY_NAME,
    keepRenderOrder = false,
    defaultFillMode = FillMode.RADIAL,
    staggerDelay = 0.08f,
    staggerOrder = DrawOrderStrategy.CLOCKWISE,
    customDrawAnchors = mapOf("outline" to 0.25f),
    directionTraversal = DirectionTraversal.HONOR_DIRECTION,
    strokeFill = StrokeFillStrategy.MORPH,
    debug = MorphDebugOptions(showDirection = true),
)

// 0.4 (composed)
MorphConfiguration(
    pairing = PairingConfig(pathMatching = PathMatchingStrategy.BY_NAME),
    ordering = OrderingConfig(
        paintOrder = PaintOrder.ByName,
        defaultFill = FillReveal.Radial,
    ),
    animation = AnimationConfig(
        timeline = VectorAnimation {
            stagger(0.08f, DrawOrderStrategy.CLOCKWISE)
            allPaths {
                draw(StrokeReveal.AlongPath(
                    StrokeReveal.StrokeTravel.Forward,
                    StrokeReveal.StrokeAnchor.Custom(0.25f),
                ))
            }
        },
    ),
    debug = DebugConfig(showDirection = true),
)
```

## Removed knobs and their replacements

| Removed | 0.4 replacement |
| --- | --- |
| config-level `staggerDelay` / `staggerOrder` | `VectorAnimation { stagger(delay, order) }` on the timeline |
| `keepRenderOrder` | `PaintOrder.DeclarationOrder` (now the default); set `paintOrder` explicitly to reorder |
| `drawOrder` / `customDrawOrder` | `OrderingConfig.paintOrder` (`PaintOrder.ByName` / `.Spatial(axis)` / `.Custom(names)`) |
| `defaultFillMode` / `defaultFillDirection` | `OrderingConfig.defaultFill` (`FillReveal.Fade` / `.Radial` / `.Linear(axis, feather)` / `.Sweep(angle, clockwise)` / `.PathTraversal`) |
| `customStartOffsets` | `PairingConfig.customStartAlignments` (geometry alignment; never a draw-anchor fallback) |
| `customDrawAnchors` | `StrokeReveal.AlongPath(anchor = StrokeAnchor.Custom(fraction))` (pen anchor) |
| `directionTraversal` | `StrokeTravel` / `StrokeAnchor` on `StrokeReveal.AlongPath` |
| `strokeFill` | Compose `StrokeReveal` + `FillReveal` effects on one scope |
| `MorphDebugOptions` | `DebugConfig` (`MorphDebugOptions` is a deprecated typealias) |
| `MorphIcon.animation` parameter / `rememberVectorAnimation(definition)` | `MorphConfiguration(animation = AnimationConfig(timeline))` |

## `MorphConfiguration.v03(...)` — migration aid (deprecated in 0.4, removal in 0.5)

`MorphConfiguration.v03(...)` compiles every 0.3 flat field into the composed model and
returns `Pair<MorphConfiguration, List<String>>` — a usable config plus warnings for every
lossy, ambiguous, or ignored mapping. All fields keep their 0.3 names and defaults, so a
call site can replace `MorphConfiguration(...)` with `MorphConfiguration.v03(...)` mechanically.

```kotlin
val (config, warnings) = MorphConfiguration.v03(
    pathMatching = PathMatchingStrategy.BY_NAME,
    keepRenderOrder = false,
    drawOrder = DrawOrderStrategy.CUSTOM,
    customDrawOrder = listOf("ring", "cross"),
    defaultFillMode = FillMode.RADIAL,
    staggerDelay = 0.12f,   // warns + ignored: stagger lives on the timeline
    customDrawAnchors = mapOf("outline" to 0.25f), // warns + ignored
    // …
)
```

Behavior notes:

- `keepRenderOrder = true` (the 0.3 default) keeps declaration paint order and ignores
  `drawOrder`; `keepRenderOrder = false` maps `drawOrder` to `paintOrder`:
  - `CUSTOM` + empty list → `DeclarationOrder` + warns.
  - `CUSTOM` + list → `PaintOrder.Custom(list)`.
  - `BY_POSITION` / `AUTO` → warn and fall back to spatial `TOP_LEFT_TO_BOTTOM_RIGHT`.
  - Other spatial entries map to the matching `SpatialAxis`.
  - Non-`CUSTOM` `drawOrder` + non-empty `customDrawOrder` warns (ignored).
- `staggerDelay > 0` / `staggerOrder != TL→BR` / `customDrawAnchors` / `directionTraversal != HONOR_DIRECTION` /
  `strokeFill != AUTO` warn and are ignored.
- `customStartOffsets` entries fold into `customStartAlignments` with a warning; on conflicts
  the new map wins with an extra warning.
- `defaultFillMode` maps `Fade`/`Radial`/`Linear(axis)` for `LINEAR` & `DIRECTIONAL`,
  `Sweep(angle, clockwise)` for `SWEEP`, `PathTraversal` for `PATH_TRAVERSAL`; a
  non-`FillAxis` `defaultFillDirection` warns and falls back to `TOP_LEFT_TO_BOTTOM_RIGHT`.
- `animation` → `AnimationConfig(timeline)`.
- `diagnostics` has no parameter (defaults to `Strict`); warnings are empty when every old
  field has a faithful 0.4 equivalent.

## Diagnostics policy

0.3 drew everything and hoped; 0.4 decides at plan time.

| Policy | Behavior | Default |
| --- | --- | --- |
| `DiagnosticsConfig.Strict` | Throws `UnsupportedMorphEffectException` at plan time when an effect cannot apply to the pair (e.g. `FillReveal` on a stroke-only icon). | Yes |
| `DiagnosticsConfig.Permissive` | Records typed diagnostics (`MorphPlan.diagnostics`) and never throws; unsupported effects draw nothing for that pair. | Showcase default |

Diagnostics are typed: `UnsupportedEffect` (`unsupported-effect`, ERROR), `PartialEffect`
(`partial-effect`, WARNING), `NoTargets` (`no-targets`, ERROR), `ShadowedEffect`
(`shadowed-effect`, WARNING), `CustomDelegated` (`custom-delegated`, INFO). Only
`APPLIED` outcomes draw; exposed on `MorphPlan.diagnostics` and `MorphPlan.resolvedEffects`;
strict failure via `ResolvedEffects.strictFailure(scope)`.

Fade one-sided rule: one-sided stroke/fill on `TraversalCapability.Fade` resolves `APPLIED`;
one-sided on `Morph` stays `PARTIAL`.

## Effect replacements

| 0.3 | 0.4 |
| --- | --- |
| `DrawMode` + `PathStart` + `DrawDirection` + `directionTraversal` | `StrokeReveal.OutsideIn` / `AlongPath(travel, anchor)` with `StrokeTravel` + `StrokeAnchor` |
| `FillMode` + `DrawDirection` + fill-direction inheritance | `FillReveal.Fade` / `.Radial` / `.Linear(axis, feather)` / `.Sweep(angle, clockwise)` / `.PathTraversal`, each carrying its own axis/angle; fallback via `OrderingConfig.defaultFill` |
| `clipReveal(mode = DrawDirection...)` | `clipReveal(ClipReveal(ClipAxis...))` — orthogonal axes only |
| `strokeFill` choreography | Compose `StrokeReveal` + `FillReveal` effects on one scope |

## Axis mappings (`WipeDirection` / `ClipAxis` / `FillAxis`)

Content-transition `WipeDirection` names equal cardinal `ClipAxis`/`FillAxis` entries:

| `WipeDirection` | `ClipAxis` | `FillAxis` |
| --- | --- | --- |
| `LEFT_TO_RIGHT` | `LEFT_TO_RIGHT` | `LEFT_TO_RIGHT` |
| `RIGHT_TO_LEFT` | `RIGHT_TO_LEFT` | `RIGHT_TO_LEFT` |
| `TOP_TO_BOTTOM` | `TOP_TO_BOTTOM` | `TOP_TO_BOTTOM` |
| `BOTTOM_TO_TOP` | `BOTTOM_TO_TOP` | `BOTTOM_TO_TOP` |
| — | — | `TOP_LEFT_TO_BOTTOM_RIGHT` (diagonal fill sweep only) |
| — | — | `TOP_RIGHT_TO_BOTTOM_LEFT` (diagonal fill sweep only) |
| — | — | `BOTTOM_LEFT_TO_TOP_RIGHT` (diagonal fill sweep only) |
| — | — | `BOTTOM_RIGHT_TO_TOP_LEFT` (diagonal fill sweep only) |

`PaintOrder.Spatial(axis)` reuses the same 10-axis `SpatialAxis` vocabulary. Docs mapping
tables only — no runtime conversion helper is needed.

## What changed for timelines

- `VectorAnimation` takes typed effects (`StrokeReveal`, `FillReveal`, `ClipReveal`) instead
  of `DrawMode`/`PathStart`/`DrawDirection`/`FillMode` triples.
- Stagger moved from config to `VectorAnimation { stagger(delay, order) }`.
- `AnimationConfig.animation` replaced the deprecated `MorphIcon.animation` parameter and the
  ignored `rememberVectorAnimation(definition)` overload; `VectorAnimatorCore` overrides config
  animation with definition animation.
- `PlanningKey` includes `VectorAnimation.stableKey()` + diagnostics policy; paint/ordering/debug
  are render-only and never invalidate a cached plan.
- Codec v3: effects are code-defined, never serialized; v1/v2 legacy reveal records discarded;
  customizer/custom brushes rejected at encode.

## Showcase compatibility

The showcase runs `DiagnosticsConfig.Permissive` so any effect/icon pairing surfaces as a
diagnostic instead of a crash. `FillRevealShowcase` and `FollowFillShowcase` were retargeted
to typed effects; `StrokeFillShowcase` was rewritten to compose `StrokeReveal` + `FillReveal`
instead of the removed `StrokeFillStrategy` buttons.

## Links

- [CAPABILITY-MATRIX.md](CAPABILITY-MATRIX.md) — generated effect × icon-class applicability matrix.
- [CONFIGURATION.md](CONFIGURATION.md) — full 0.4 parameter reference and per-effect tables.
- [TIMELINE-DSL.md](TIMELINE-DSL.md) — effect-based timeline DSL.
- [DIAGNOSTICS.md](DIAGNOSTICS.md) — validation categories, Strict/Permissive, cache keying.
- [CUSTOM-GEOMETRY.md](CUSTOM-GEOMETRY.md) — custom callbacks and clip capabilities.
- [CHANGELOG.md](../CHANGELOG.md) — user-visible 0.4 changes.
