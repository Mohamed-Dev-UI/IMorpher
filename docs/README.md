# Documentation Index

Guides for **ImageVector Morph 0.5.0**. The top-level [README](../README.md) is the entry
point; this directory holds the deep dives. All guides are authoritative for 0.5.0 only —
there are no migration shims, no `v03` builder, no `DrawOrderStrategy`/`DrawMode`/`FillMode`
era knobs, and no `MorphDebugOptions`.

| Document | Purpose |
| --- | --- |
| [CONFIGURATION.md](CONFIGURATION.md) | Every `MorphConfiguration` sub-config field and default (`PairingConfig`, `GeometryConfig`, `PaintConfig`, `OrderingConfig` with `paintOrder`/`PaintOrder`/`SpatialAxis`, `timing`, non-null `defaultFill`, `AnimationConfig`, `diagnostics` `Strict`/`Permissive`, `debug: DebugConfig?`), per-effect tables for `StrokeReveal`, `FillReveal`, `ClipReveal`, `VectorEffect` (visual effect per icon class, required capabilities, interactions, failure behavior), axis mapping tables, enum tables, viewport/layout, and limits. References the generated [CAPABILITY-MATRIX.md](CAPABILITY-MATRIX.md). |
| [TIMELINE-DSL.md](TIMELINE-DSL.md) | The effect-based `VectorAnimation { ... }` DSL: targets, tracks, keyframes, intervals, stagger, easings, gradient specs, serialization facts (`VERSION=4`, `MIN_SUPPORTED_VERSION=4`, `EASING_SAMPLES=257`, effects are code-defined and never serialized, custom callbacks/custom `Brush`es rejected at encode). |
| [DIAGNOSTICS.md](DIAGNOSTICS.md) | Plan reports, validation (`validate` + `validateConfiguration` issue categories), Strict/Permissive effect enforcement, `MorphPlan.diagnostics`/`resolvedEffects`, `UnsupportedEffect`/`PartialEffect`/`NoTargets`/`ShadowedEffect`/`CustomDelegated`, debug overlays, cache control (`planningKey` includes timeline + diagnostics), precompilation, custom-callback health. |
| [CUSTOM-GEOMETRY.md](CUSTOM-GEOMETRY.md) | The per-frame override callback (`CustomVectorAnimation`, `CustomVectorPathOverrides`), custom draw/fill contours, clip reveals and morphing masks, `ClipCapability.Custom`/`DELEGATED`, `missingPath = CUSTOM`, boolean path operations, codec rejecting customizer/custom brushes. |
| [CONTENT-TRANSITIONS.md](CONTENT-TRANSITIONS.md) | Visual transitions for opaque painters, raster images, host-fed frame sources (`FrameSource`/`MorphFrames`), and composable slots: modes, effects, progress/semantics/lifecycle contracts, and limits. |
| [SHAPE-PATH-MORPHING.md](SHAPE-PATH-MORPHING.md) | Geometry morphing for Compose `Shape` and `Path`: exact outlines, sampling, coordinate/viewport rules, gradient/stroke paint, diagnostics, and limits. |
| [BENCHMARKS.md](BENCHMARKS.md) | Measured microbenchmark budgets (device codec/evaluator/planner/subdivider timings and allocations), the recorded environment, and how to re-run. |
| [CAPABILITY-MATRIX.md](CAPABILITY-MATRIX.md) | Generated effect × icon-pair applicability matrix from `CapabilityResolver` tests (`Applied`/`Partial`/`Unsupported`/`Delegated` outcomes). Regenerate with `UPDATE_CAPABILITY_MATRIX=true ./gradlew.bat :vector-morph-core:testDebugUnitTest`. |
| [SHOWCASE-APP.md](SHOWCASE-APP.md) | Tour of the demo application and its parameter coverage. |
| [CHANGELOG](../CHANGELOG.md) | Release history. |
| [tutorial/README.md](../tutorial/README.md) | 0.5.0 walkthroughs: animation, performance, stability, each with compilable examples and best-practice instructions. |

The generated HTML API reference comes from Dokka: `./gradlew dokkaGenerate` → `build/dokka`.
