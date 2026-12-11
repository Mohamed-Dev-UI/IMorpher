# Parameter model redesign — IMorpher 0.4.0

**Status:** proposed (awaiting user review)  
**Date:** 2026-12-11  
**Branch:** master (HEAD `35059bb`, post-v0.3.0)  
**Replaces:** overlapping `DrawMode`/`PathStart`/`DrawDirection`/`FillMode`/`StrokeFillStrategy`/`TimingMode`/`DrawOrderStrategy` knobs and the flat `MorphConfiguration` surface with a capability-aware, sealed-effect model.

## 1. Problem

Every public config field currently competes with at least one other field for the same visual outcome:

- `DrawMode` vs `DrawDirection` vs `PathStart` — mode or start can make direction meaningless.
- Config-level stagger vs timeline stagger; `drawOrder` vs `staggerOrder` vs `keepRenderOrder` vs `customDrawOrder`.
- `defaultFillMode`/`defaultFillDirection` vs explicit `fill()`; three `customStart*` maps; `fallback` vs `missingPath`.
- `MorphValidator.validateConfiguration` is advisory and config-only; it never inspects icon capabilities per pair, so a stroke reveal on a fill-only icon silently does nothing.

The result: changed parameters can produce no visual difference, and developers must random-tune to learn precedence.

## 2. Goals and non-goals

### Goals

- **One canonical home per effect.** Each visual outcome is expressed by exactly one typed object; no two knobs compete.
- **Invalid combinations unrepresentable.** "Fill direction" only exists on fill modes that consume it; "anchor" only on stroke modes that honor it; clip reveal only on groups with clip geometry.
- **Enforced against the actual icon pair.** A stroke reveal on a fill-only icon, a fill sweep on a stroke-only icon, a clip reveal with no group clip: strict mode fails at planning with an actionable error; permissive mode reports a diagnostic and never runs the pass.
- **Per-parameter docs.** Every effect documents what it changes visually, which icon capabilities it requires, what it interacts with, and what happens when it cannot apply.
- **Consistent structure.** Composed sub-configs own coherent families; no flat field can contradict another family.
- **Entire public surface.** Vector and content-transition entry points share one parameter language; 0.4.0 is a breaking release.

### Non-goals

- No change to the geometric core (matching, alignment, subdivision, interpolation) beyond what the new config surfaces need.
- No KMP rendering, no `ContentScale` changes beyond what already exists.
- Content transitions (`MorphContent`, `MorphPainter`, `MorphImage`, `MorphFrames`, `MorphingContent`) keep their existing sealed `ContentTransition`/`ContentEffect` model unchanged in shape; only naming/axis vocabulary aligns where it is free.
- `GradientInterpolator.mergedStops` allocation reduction stays deferred.

## 3. Capability and diagnostic model

Capabilities are structural facts about a resolved pair, computed while planning:

| Capability | Values | Meaning |
|---|---|---|
| `StrokeCapability` | `Both`, `FromOnly`, `ToOnly`, `None`, `Custom` | whether the pair carries stroke paint on either side |
| `FillCapability` | `Both`, `FromOnly`, `ToOnly`, `None`, `Custom` | whether the pair carries fill paint on either side |
| `TraversalCapability` | `Morph`, `Fade`, `Crossfade`, `None` | how the pair's geometry moves; crossfaded pairs cannot receive stroke reveals |
| `ContourCapability` | open/closed counts | open contours cannot use winding-based travel |
| `ClipCapability` | `None`, `Aligned`, `EndpointSwitch`, `Custom` | inherited group-clip geometry availability |
| `CustomCapability` | set when a `CustomVectorAnimation` owns the pair | customizer overrides the effect |

### Resolution outcomes

Each effect resolves per target scope to one of:

| Outcome | Strict | Permissive |
|---|---|---|
| `Applied` | ok | ok |
| `Partial` | warning naming paths | warning |
| `Unsupported` | throws | warning |
| `NoTargets` (scope matched no pair) | throws | warning |
| `Delegated` (customizer owns pair) | info | info |

`DiagnosticsConfig.Strict` (default) throws `UnsupportedMorphEffectException` at plan creation: effect, scope, failing path names, required capability, and nearest applicable alternative. `DiagnosticsConfig.Permissive` never throws; every result lands in `plan.report` as a typed diagnostic:

```kotlin
sealed interface MorphDiagnostic {
    val severity: Severity
    val code: String
    val effect: MorphEffect?
    val paths: List<String>
}
```

Initial types: `UnsupportedEffect`, `PartialEffect`, `NoTargets`, `ShadowedEffect` (timeline later-wins), `CustomDelegated`.

Partial is always a warning, never fatal — mixed fill/stroke icons remain animatable with one call. Strict failures surface from the planning API, including from Compose composition; `MorphPrecompiler.warm(from, to, configuration)` is the documented production preflight.

The renderer consumes resolved applications only; it never re-derives whether an effect can apply.

## 4. Vector effect types

Sealed effects replace `DrawMode`, `PathStart`, `DrawDirection`, `FillMode`, `StrokeFillStrategy`, and `TimingMode` on vector entry points. Each effect names exactly one visual outcome and carries only what it consumes.

```kotlin
sealed interface MorphEffect {
    val target: MorphTarget
    val interval: ClosedFloatingPointRange<Float>  // normalized 0..1 window
}

sealed interface MorphTarget {
    object All : MorphTarget
    object Vector : MorphTarget  // whole-vector transforms only
    data class Path(val name: String, val occurrence: Int = 0) : MorphTarget
    data class PathIndex(val index: Int) : MorphTarget
    data class Group(val name: String) : MorphTarget
}

/** Progressive stroke draw-on — the pen effect. Requires stroke channel + traversal. */
sealed interface StrokeReveal : MorphEffect {
    object OutsideIn : StrokeReveal
    data class AlongPath(val travel: StrokeTravel, val anchor: StrokeAnchor) : StrokeReveal
    sealed interface StrokeTravel {
        object Forward : StrokeTravel
        object Reverse : StrokeTravel
        data class CenterOut(val wrap: Boolean = true) : StrokeTravel
        data class Winding(val direction: WindingDirection) : StrokeTravel
    }
    sealed interface StrokeAnchor {
        object Start : StrokeAnchor
        object End : StrokeAnchor
        object Center : StrokeAnchor
        data class Corner(val corner: Corner) : StrokeAnchor  // TL/TR/BL/BR
        data class Edge(val edge: Edge) : StrokeAnchor  // L/R/T/B
        data class Custom(val arcFraction: Float) : StrokeAnchor
    }
}

/** Fill reveal — requires fill channel. */
sealed interface FillReveal : MorphEffect {
    object Fade : FillReveal
    object Radial : FillReveal  // expanding circle from centroid
    data class Linear(val axis: FillAxis, val feather: Float = 0f) : FillReveal  // hard sweep, feathered variant ramps alpha
    data class Sweep(val startAngle: Float, val clockwise: Boolean) : FillReveal  // angular around centroid
    object PathTraversal : FillReveal  // fill boundary follows actual path traversal; choreographed by the stroke reveal on the same scope
}

/** Progressive reveal of inherited group clip geometry. Requires ClipCapability != None. */
data class ClipReveal(val direction: ClipAxis) : MorphEffect

/** One path-pair whole-vector transform target (alpha, scale, rotation, translation). */
data class VectorEffect(
    val transform: VectorTransform,
    val interval: ClosedFloatingPointRange<Float>,
) : MorphEffect { override val target = MorphTarget.Vector }
```

The old `StrokeFillStrategy` is absorbed: on a stroke→fill pair, `StrokeReveal` owns draw-first choreography and `FillReveal` owns the behind-pen sweep — two effects on one scope, not one cross-slot knob. `DrawMode.RADIAL` becomes `StrokeReveal` + `FillReveal.Radial` composed by the caller; `FillMode.PATH_TRAVERSAL` becomes `FillReveal.PathTraversal`, which reads only its own track (the hidden cross-slot read of the stroke slot is deleted).

## 5. Composed MorphConfiguration

```kotlin
data class MorphConfiguration(
    val pairing: PairingConfig,
    val geometry: GeometryConfig,
    val paint: PaintConfig,
    val ordering: OrderingConfig,
    val animation: AnimationConfig?,
    val diagnostics: DiagnosticsConfig,
    val debug: DebugConfig?,
)
```

- **`PairingConfig`** — matching strategy, start point, winding, fallback, missing path, start alignments (`customStartAlignments` only; `customStartOffsets` removed). One home per correspondence concept.
- **`GeometryConfig`** — segment budget, simplification tolerance, viewport normalization.
- **`PaintConfig`** — color space only (stroke↔fill moves into effects).
- **`OrderingConfig`** — paint order (`DeclarationOrder`, `ByName`, `Spatial(axis)`, `Custom(list)`) plus timing defaults and `defaultFill` (`FillReveal?` replacing `defaultFillMode`/`defaultFillDirection`).
- **`AnimationConfig`** — the timeline (`stagger`, `tracks`, `customizer`), replacing flat `animation`.
- **`DiagnosticsConfig`** — `Strict` (default) vs `Permissive`; `reportOnly` override set.
- **`DebugConfig`** — debug overlay toggles.

## 6. Timeline DSL and ordering (one home for time vs paint)

Time lives only on the track:

```kotlin
VectorAnimation {
    path("outline") {
        strokeReveal(
            StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.TopLeft),
            interval = 0f..0.5f,
        )
        fill(
            FillReveal.Linear(FillAxis.TopLeftToBottomRight, feather = 0.15f),
            interval = 0.4f..0.9f,
        )
    }
    stagger(delay = 0.1f, order = Ordering.Spatial(DrawOrder.TopLeftToBottomRight))
}
```

Rules:

- One track per `(target, property)`; multiple declarations merge or overlap per current behavior; overlaps still warn.
- No fill-direction inheritance channel: `FillReveal.Linear` carries its own axis; `FillReveal.Sweep` carries its own start angle. Explicit is required, or fall back to `OrderingConfig.defaultFill`. The old "inherit the first non-AUTO stroke direction" behavior is removed.
- `reveal(...)` becomes `draw(...)` — one `StrokeReveal` per path scoped by interval. `followWithFill` is deleted; fill trails stroke only when the caller writes a separate explicit `fill(...)` track.
- Stagger assigns per-path clock offsets from interval ranks; `staggerOrder` orders ranks by declaration order, name, or spatial axis — never by paint order. `staggerDelay`/`staggerOrder` live only in `AnimationConfig`; config-level stagger no longer shadows the timeline's.

Paint order (`OrderingConfig`) replaces `drawOrder`/`keepRenderOrder`/`customDrawOrder`:

- `DeclarationOrder` — paths paint in declaration order (today's default via `keepRenderOrder = true`).
- `ByName` — alphabetical by path name.
- `Spatial(axis)` — corner/edge sweep order.
- `Custom(list)` — explicit path-name order; unknown names are ignored and warned.

There is no longer a separate "render order vs timing order" split: `Ordering` is paint order; stagger ranks come from the same ordering but are documented as timing only. The renderer consumes `Ordering` once per plan.

Clip reveal targets a named group and requires that group to carry inherited clip geometry; on a pair without clips it is `Unsupported` in strict mode.

## 7. Entry points (entire public surface)

| Entry | Parameters after redesign |
|---|---|
| `MorphIcon(from, to, selected, ...)` | `configuration: MorphConfiguration`; deprecated `animation` parameter removed — `configuration.animation` is the single home; `motionPreference`, `onSettled`, layout/size/scale unchanged |
| `MorphVector(from, to, progress, ...)` | `configuration: MorphConfiguration` only |
| `MorphShape(from, to, progress, ..., paintFrom, paintTo)` | `configuration` only; effects target geometry pairs |
| `MorphPath(from, to, progress, ..., paintFrom, paintTo, viewportWidth/Height)` | `configuration` only |
| `MorphingIcon(target, to, ..., configuration)` | `configuration` only |
| `MorphingContent / MorphPainter / MorphImage / MorphFrames` | unchanged shape; `transition: ContentTransition` reuses the already-sealed model; axis vocabulary aligned with `Ordering` where free |

Every geometry-morphing entry point takes exactly one `MorphConfiguration` plus optional `VectorAnimation` inside it. No parameter shadows the configuration field anymore.

## 8. Migration (0.3 → 0.4)

This is a breaking release. Removed from the public vector surface:

- `DrawMode`, `PathStart`, `DrawDirection`, `FillMode`, `StrokeFillStrategy`, `TimingMode`, `DrawOrderStrategy` on vector entry points (replaced by effect objects).
- `customStartOffsets`; `customStartAlignments` is the single alignment map.
- `drawOrder`, `keepRenderOrder`, `customDrawOrder`, config-level `staggerDelay`/`staggerOrder` → `OrderingConfig`.
- Entry-point `animation` parameter → `MorphConfiguration.animation`.
- `defaultFillMode`/`defaultFillDirection` → `OrderingConfig.defaultFill`.

A `MorphConfiguration.v03(...)` compatibility builder is shipped in 0.4.0 (deprecated there, removed in 0.5): it accepts old flat fields and compiles them to effect objects, warning on ambiguous mappings, so large codebases can migrate incrementally. `docs/CONFIGURATION.md` carries a per-parameter "old → new" table.

## 9. Docs

`docs/CONFIGURATION.md` is rewritten as per-effect tables. Each effect documents:

- What it changes visually, per icon class (stroke-only, fill-only, open, closed, filled→outlined)
- Required capabilities
- What it interacts with (timing interval, ordering, color space, diagnostic policy)
- What happens when it cannot apply

`docs/TIMELINE-DSL.md` is rewritten for the effect-based DSL.

A generated parameter/capability matrix (effect × icon capability → `Applied`/`Partial`/`Unsupported`) is checked into docs and produced from `CapabilityResolver` unit tests so docs cannot drift from behavior.

## 10. Testing

- `CapabilityResolverTest` — every effect × fixture icon (stroke-only, fill-only, open, closed, missing path, no clip, customizer) asserts outcome + diagnostic code.
- `MorphValidatorTest` — strict-throw cases and permissive diagnostics.
- Renderer tests pin that a resolved `Applied` effect draws and an `Unsupported` one never runs its pass.
- Existing `RevealConfigMemoTest` regression coverage moves to the plan-cache keyed on `MorphConfiguration` equality.
- Compose/app tests and release assemble must stay green (CI gate).

## 11. Open questions for review

1. Is `DiagnosticsConfig.Strict` the right default for Compose entry points, or should strict failures be deferred to `MorphPrecompiler.warm`?
2. Should `FillReveal.PathTraversal` require an explicit companion `StrokeReveal` on the same scope (it is meaningless without one)?
3. Is the `v03` compatibility builder worth the 0.4 surface, or should migration be manual only?
