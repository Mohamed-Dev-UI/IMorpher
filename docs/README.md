# Documentation Index

Guides for **ImageVector Morph 0.4.0**. The top-level
[README](../README.md) is the entry point; this directory holds the deep dives.

| Document | Purpose |
| --- | --- |
| [CONFIGURATION.md](CONFIGURATION.md) | Every `MorphConfiguration` sub-config field and default (`PairingConfig`, `GeometryConfig`, `PaintConfig`, `OrderingConfig` with `paintOrder`/`PaintOrder`/`SpatialAxis`, `timing`, non-null `defaultFill`, `AnimationConfig`, `diagnostics` `Strict`/`Permissive`, `debug: DebugConfig?`), per-effect tables for `StrokeReveal`, `FillReveal`, `ClipReveal`, `VectorEffect` (visual effect per icon class, required capabilities, interactions, failure behavior), axis mapping tables, enum tables, the `v03` migration builder, viewport/layout, and limits. References the generated [CAPABILITY-MATRIX.md](CAPABILITY-MATRIX.md). |
| [TIMELINE-DSL.md](TIMELINE-DSL.md) | The effect-based `VectorAnimation { ... }` DSL: targets, tracks, keyframes, intervals, stagger, easings, gradient specs, serialization facts (`VERSION=3`, `MIN_SUPPORTED_VERSION=1`, `EASING_SAMPLES=257`, v3 effects code-defined and never serialized, v1/v2 legacy reveal records discarded, customizer/custom `BrushSpec` rejected at encode). |
| [MIGRATION-0.4.md](MIGRATION-0.4.md) | 0.3.0 → 0.4.0 breaking migration: composed config, removed knobs and replacements, `MorphConfiguration.v03(...)` (`Pair<MorphConfiguration, List<String>>`, deprecated 0.4, removal 0.5), effect and axis mappings, `DiagnosticsConfig`, timeline changes, showcase compatibility. |
| [DIAGNOSTICS.md](DIAGNOSTICS.md) | Plan reports, validation (`validate` + `validateConfiguration` issue categories), Strict/Permissive effect enforcement, `MorphPlan.diagnostics`/`resolvedEffects`, `ResolvedEffects` API, `UnsupportedEffect`/`PartialEffect`/`NoTargets`/`ShadowedEffect`/`CustomDelegated`, debug overlays, cache control (`planningKey` includes timeline + diagnostics), precompilation, custom-callback health. |
| [CUSTOM-GEOMETRY.md](CUSTOM-GEOMETRY.md) | The per-frame override callback (`CustomVectorAnimation`, `CustomVectorPathOverrides`), custom draw/fill contours, clip reveals and morphing masks, `ClipCapability.Custom`/`DELEGATED`, `missingPath = CUSTOM`, boolean path operations, codec rejecting customizer/custom brushes. |
| [CONTENT-TRANSITIONS.md](CONTENT-TRANSITIONS.md) | Visual transitions for opaque painters, raster images, host-fed frame sources (`FrameSource`/`MorphFrames`), and composable slots: modes, effects, progress/semantics/lifecycle contracts, and limits. |
| [SHAPE-PATH-MORPHING.md](SHAPE-PATH-MORPHING.md) | Geometry morphing for Compose `Shape` and `Path`: exact outlines, sampling, coordinate/viewport rules, gradient/stroke paint, diagnostics, and limits. |
| [BENCHMARKS.md](BENCHMARKS.md) | Measured microbenchmark budgets (device codec/evaluator/planner/subdivider timings and allocations), the recorded environment, and how to re-run. |
| [MIGRATION.md](MIGRATION.md) | 0.1.x → 0.2.0 changes with restore recipes, plus the 0.3.0 deprecation sweep. |
| [SHOWCASE-APP.md](SHOWCASE-APP.md) | Tour of the demo application and its parameter coverage. |
| [CAPABILITY-MATRIX.md](CAPABILITY-MATRIX.md) | Generated effect × icon-pair applicability matrix from `CapabilityResolver` tests (`Applied`/`Partial`/`Unsupported`/`Delegated` outcomes). Regenerate with `UPDATE_CAPABILITY_MATRIX=true ./gradlew.bat :vector-morph-core:testDebugUnitTest`. |
| [CHANGELOG](../CHANGELOG.md) | Release history. |

The generated HTML API reference comes from Dokka: `./gradlew dokkaGenerate` → `build/dokka`.

## Internal working documents

`docs/superpowers/` holds this repository's *process* artifacts used during
development — design specs (`docs/superpowers/specs/`) and implementation plans with
their execution ledgers (`docs/superpowers/plans/`). They are internal history: they
describe how releases were built, not how the library behaves. When a guide here and
an internal document disagree, trust the guides and CHANGELOG.
