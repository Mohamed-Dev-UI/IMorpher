# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Changed
- **Breaking: composed `MorphConfiguration` (0.4.0).** The flat parameter surface is replaced by
  composed sub-configs — `pairing`, `geometry`, `paint`, `ordering`, `animation`, `diagnostics`,
  `debug` — so no flat field can contradict another and every configured parameter visibly
  affects rendering. `diagnostics` defaults to `Strict`: an effect that cannot apply to the
  configured icon pair throws `UnsupportedMorphEffectException` at plan time; `Permissive`
  records typed diagnostics instead. See [docs/MIGRATION-0.4.md](docs/MIGRATION-0.4.md).
- **Breaking: typed, sealed effects replace overlapping knobs.** `StrokeReveal` (OutsideIn /
  AlongPath with `StrokeTravel` + `StrokeAnchor`), `FillReveal` (Fade / Radial / Linear /
  Sweep / PathTraversal), `ClipReveal` (orthogonal `ClipAxis`), and `VectorEffect` replace the
  flat `DrawMode`/`PathStart`/`DrawDirection`/`FillMode`/`StrokeFillStrategy` triples. Invalid
  combinations are unrepresentable at compile time; applicability is decided against the actual
  icon pair by `CapabilityResolver` at plan time and exposed on `MorphPlan.diagnostics` /
  `resolvedEffects`. Only `APPLIED` effects draw — no silent no-ops.
- **Breaking: overlapping knobs removed.** Config-level `staggerDelay`/`staggerOrder` (stagger
  now lives on the `VectorAnimation` timeline), `keepRenderOrder` (→ `PaintOrder.DeclarationOrder`),
  `drawOrder`/`customDrawOrder` (→ `OrderingConfig.paintOrder`), `defaultFillMode`/
  `defaultFillDirection` (→ `OrderingConfig.defaultFill`), `customStartOffsets`/`customDrawAnchors`
  (pen anchors now on `StrokeReveal.AlongPath`), `directionTraversal`, `strokeFill`, and
  fill-direction inheritance are gone. `MorphDebugOptions` is a deprecated typealias for
  `DebugConfig` (removal in 0.5).
- **Breaking: `MorphIcon`'s `animation` parameter and `rememberVectorAnimation(definition)` are
  removed; set `MorphConfiguration(animation = AnimationConfig(timeline))` instead.**
- **Breaking: `VectorAnimationCodec` wire format is v3.** Effects are code-defined and never
  serialized; v1/v2 legacy reveal records are discarded on decode; custom callbacks and custom
  `Brush`es are rejected at encode.
- Generated effect × icon-class capability matrix checked into `docs/CAPABILITY-MATRIX.md`,
  produced from `CapabilityResolver` tests (`UPDATE_CAPABILITY_MATRIX=true`).
- `MorphConfiguration.v03(...)` migration aid added (deprecated in 0.4, removal in 0.5): returns
  `Pair<MorphConfiguration, List<String>>` compiling 0.3 flat fields into the composed model.
- Planning is substantially faster and allocates less. AUTO start-point alignment now scores
  candidate rotations by shifting the target's arc-length walk instead of re-measuring a
  rotated contour per candidate; contour features (bounds, winding, length, centroid) are
  gathered in one sampled pass; fill-rule hole detection measures each contour once per side;
  the assignment solver reuses scratch buffers; and path-pair scoring no longer builds
  throwaway vectors. On the JVM core benchmark (identical harness, medians of five alternating
  runs), typical AUTO planning is 2.16× faster with 5.3× less allocation, large 10-path
  planning is 2.53× faster, and 48-segment AUTO alignment is 9.37× faster. See
  [docs/BENCHMARKS.md](docs/BENCHMARKS.md).
- `Subdivider.equalize` measures the contour once at split resolution and reuses each segment's
  cumulative-length table, removing duplicate sampling. Equalization is ~1.4× faster and split
  allocation drops by ~20%; the finer 24-sample measurement also distributes split counts more
  accurately on non-uniform contours.
- `measureContourMetrics` replaces separate bounds/area/centroid/arc-length passes in the
  compiler and planner. It is value-identical to the standalone helpers (guarded by
  `FastPathEquivalenceTest`) and cuts feature measurement from ~12.0 µs to ~8.0 µs per dense
  contour on the JVM benchmark.
- Animation frame evaluation and rendering allocate less. Gradient-to-gradient interpolation
  merges both stop ramps directly into Compose's stop array in one pass (about 2× faster with
  ~55% fewer bytes per interpolation, guarded by an equivalence test), reveal direction axes are
  shared constants, static brushes and contour paths are cached per plan, stroke styles and clip
  scratch paths are reused instead of rebuilt per pair per frame, and repeated planning keys hit
  an allocation-free plan-cache memo. Together these cut most of the steady-state per-frame
  garbage in the fill, stroke, clip, and tint passes.

### Fixed
- The JVM core benchmark warms by time and uses time-based batches, so it reports steady-state
  C2 performance instead of interpreted/C1 code whose apparent speed depended on benchmark
  order. Added equivalence tests for the combined contour metrics, batched hole detection, and
  the optimized AUTO alignment.
- Keyframe easing now applies to the segment **leaving** the key (matching the field comment and
  `TIMELINE-DSL.md`), not the segment entering it. `keyframeEasings[t]` drives `t → t+1`.
- `AnimationTarget.PathIndex` matches the source (declaration) index only. Previously it also
  matched the target index, so after reordered matching a source-index track could animate the
  wrong pair.
- `SpringEasing.transform` no longer snaps at fraction ≥ 1: the last baked sample is forced to
  exactly 1, so there is no visible end jump between the interpolated pre-end value and `1`.
- `MorphingIcon` and `MorphingContent` no longer flash the new target at progress 1 for one
  frame on retarget. Progress restarts at 0 (morphing from the last settled target) and
  `displayed`/`settledTarget` only advances once the transition settles.

### Removed
- Config-level `staggerDelay`/`staggerOrder` (stagger moves to `VectorAnimation { stagger(...) }`),
  `keepRenderOrder`, `drawOrder`/`customDrawOrder`, `defaultFillMode`/`defaultFillDirection`,
  `customStartOffsets`/`customDrawAnchors`, `directionTraversal`, `strokeFill`, and
  fill-direction inheritance from `MorphConfiguration`; `MorphIcon.animation` and
  `rememberVectorAnimation(definition)`; legacy `MorphDebugOptions` (use `DebugConfig`).

## [0.3.0] — 2026-11-22

Behavior and reference docs: [docs/CONFIGURATION.md](docs/CONFIGURATION.md),
[docs/MIGRATION.md](docs/MIGRATION.md) §8.

### Added
- Shape and path geometry adapters: `MorphShape` morphs Compose `Shape` outlines and `MorphPath`
  morphs explicit `Path`s through the same matching/interpolation pipeline as `ImageVector`s.
  Rectangle and rounded-rectangle outlines (including `CircleShape`) are emitted exactly; generic
  outlines and paths are sampled adaptively while preserving contour direction, holes, and
  open/closed state. Geometry re-resolves on shape/size/direction/density changes, and empty or
  unmeasurable endpoints report and use the planner's structural fallback. `MorphPaint` adds
  per-endpoint gradient/brush fills, strokes, alpha, and dp stroke widths with the same
  interpolation and crossfade fallbacks as vector paint; the original solid-color overloads
  remain and delegate to it. `PathGeometry` exposes the conversion and prepared-vector compilation
  for preflight and tooling. See [docs/SHAPE-PATH-MORPHING.md](docs/SHAPE-PATH-MORPHING.md).
- Shape & Path paint playground in the `:app` showcase: switch between Compose `Shape`
  and authored `Path` endpoints while tuning linear/radial/sweep/solid fills, per-endpoint
  colors, fill/stroke opacity, dp stroke width, cap, join, and render size. See
  [docs/SHOWCASE-APP.md](docs/SHOWCASE-APP.md).
- Content transitions for endpoints without interpolatable geometry: `MorphPainter`,
  `MorphImage`, and `MorphContent` composite opaque painters, raster images, or composable
  slots over the shared caller-owned progress contract. `ContentTransition.Crossfade`,
  `FadeOver`, and `Wipe` (four cardinal directions, `0..0.5` feather) plus per-endpoint
  `ContentEffect.Fade`/`Scale`/`Translate`/`Rotate` are pure data in `vector-morph-core`
  (`ContentTransitionResolver`), so one definition renders consistently across source
  families. Effects are draw-only (no layout or hit-testing changes), both slots stay
  composed, and endpoints that are fully transparent or unrevealed are hidden from
  accessibility. See [docs/CONTENT-TRANSITIONS.md](docs/CONTENT-TRANSITIONS.md).
- `VectorAnimation.stableKey()`: content key over the whole timeline; recomposing
  compositions should key `remember`/`LaunchedEffect` on it — the compose auto-play
  entries already do, so inline-DSL one-shots rebuilt per recomposition no longer
  restart forever.
- `MorphingContent`: the state-driven autoplay/retarget wrapper for composable content,
  with the `MorphingIcon` contract applied to `MorphContent` endpoints — the first
  composition renders the target slot directly (no intro animation), changes morph from
  the last settled slot content under a caller-chosen progress spec, mid-flight retargets
  restart from the last settled content, and motion preferences control the progress
  clock while `CROSSFADE_ONLY` resolves the visuals to a crossfade.
- `customStartAlignments`: the modern home for the deprecated `customStartOffsets`
  alignment role. `StartPointStrategy.CUSTOM` geometry alignment reads the new map first
  and the deprecated map keeps serving as its legacy fallback (one release window), so
  moving entries one at a time preserves pixels. The flag never anchors `PathStart.CUSTOM`
  draws (that remains `customDrawAnchors`' job). Validation reports
  `custom-start-alignments-unused`, `custom-start-alignment-invalid`, and
  `custom-start-alignment-conflict` (both maps disagreeing for one path). The new map is
  part of the planning key.
- `MorphPrecompiler.isPrepared(from, to, configuration)`: probe the caller's
  configuration with the same `planningKey()` `warm` used (2-argument calls keep
  working via the `Default` default).
- Host-owned frame sources: `FrameSource` is a latest-wins, single-slot frame buffer
  (`submit`/`markUnavailable`/`markEnded`, `READY`/`UNAVAILABLE`/`ENDED` status, and
  submitted/presented/dropped counters) and `MorphFrames` runs the shared content
  transitions over two such sources. The host keeps decoding, playback, timestamps, and
  disposal; progress stays caller-owned (`presentationTimeMillis` is alignment metadata,
  never a second clock), backpressure is one pending frame per source, and an
  unavailable endpoint composites as absent instead of throwing. See
  [docs/CONTENT-TRANSITIONS.md](docs/CONTENT-TRANSITIONS.md).
- `ContentScale` on every vector entry: `MorphVector`, `MorphIcon`, `MorphingIcon`,
  `VectorAnimation`, `VectorAnimator`, `DrawIcon`, `MorphShape`, and `MorphPath` resolve
  their viewport inside the layout box with Compose's own `ContentScale` contract plus
  `alignment` placement. `Fit` (the default) reproduces the previous aspect-fit letterbox
  exactly; `Crop`/`FillBounds`/`FillWidth`/`FillHeight`/`None`, `Inside`, and custom
  implementations follow Compose semantics.
- `MorphValidator.validateConfiguration(config)`: static audit of parameter conflicts
  (dead-wire knobs, cross-fallback conflicts, sweep-on-stroke notes) — no vectors
  compiled, never throws.
- Custom selector diagnostics: `validateConfiguration` reports blank and duplicate
  entries in active `customMappings`/`customDrawOrder` lists, and planning reports
  unresolved mapping endpoints and unknown order names as structured plan issues.
  Resolution behavior is unchanged (first mapping/target wins, last duplicate order
  rank, omitted names stable). See [docs/DIAGNOSTICS.md](docs/DIAGNOSTICS.md).
- `MorphDebugOptions.markerArcFraction` renders moving magenta pen-position rings along
  contour arcs (0/1 draw nothing; previously reserved).

### Fixed
- Staggered reveals are actually squeezed: stagger offsets compress the per-path draw
  windows instead of slipping past them, and a `MIN_STAGGER_WINDOW` floor keeps short
  paths visible under heavy stagger + `BY_PATH_LENGTH`.
- The `:benchmark` module now instruments through `androidx.benchmark.junit4.AndroidBenchmarkRunner`
  (IsolationActivity isolation) with an explicit `EMULATOR` suppression, so
  `connectedBenchmarkAndroidTest` can actually run on emulator/CI configurations; measured
  budgets are recorded in `docs/BENCHMARKS.md`.
- `DrawOrderStrategy.BY_NAME` no longer consults `customDrawOrder` (the list is
  reserved for `CUSTOM`), keeping the two strategies distinguishable.
- `strokeFill = MORPH` applies its documented stroke-shrink-fill-grow transition
  (`AUTO` resolves today's behavior exactly, pixel-stable).
- `FillMode.LINEAR` is the hard wipe (instant behind-the-edge reveal) and
  `DIRECTIONAL` is the feathered sweep (DstIn alpha ramp across the edge band) — the
  two modes rendered identically before.
- One `SWEEP` start angle per direction at both fill sites (clip mask + fill painting
  previously disagreed).
- `directionTraversal`, per-path timing, and custom draw anchors now also apply at the
  missing-side `DRAW` reveal, custom-geometry contours, and `PATH_TRAVERSAL` fill sites
  (previously stroke-pair-only).
- Crossfade fallbacks that discard a meaningful `missingPath` record the conflict on
  the plan (`FallbackStrategy <strategy> crossfades every pair; missingPath <behavior>
  is ignored`) instead of silently dropping it.

### Changed
- **Planning key split.** The plan cache keys on a `planningKey()` — the planning-field
  subset of `MorphConfiguration` — so render-only changes (debug, timing, stagger,
  color space, draw order…) reuse the cached plan instead of re-planning
  (`MorphPrecompiler.warm`/`isPrepared` follow the same key; the embedded timeline no
  longer routes through a configuration fallback).
- Deprecated `DrawOrderStrategy.BY_POSITION` (alias of `TOP_LEFT_TO_BOTTOM_RIGHT`;
  removal in 0.4) and moved the `customStartOffsets` alignment role to
  `customStartAlignments`; the deprecated map remains the legacy fallback for one release.
- Deprecated `MorphIcon`'s `animation` parameter (set `configuration.animation`) and
  the ignored `rememberVectorAnimation(definition)` overload.

## [0.2.0] — 2026-10-24

### Added
- `MorphingIcon` composable: chained morphing to a changing `target` from the last
  settled icon; mid-flight retargets restart from that settled state.
- Typed reveal lookups on `VectorAnimation`: `strokeRevealFor(...)` and
  `fillRevealFor(...)` replace the untyped `drawConfigFor` shim (deprecated).
- `MorphConfiguration.viewportNormalization`: `STRETCH` (historical per-axis scaling)
  or `FIT` (uniform scale, letterboxed center).
- `MorphConfiguration.segmentBudget` and `simplificationTolerance`: cap cubic
  segments per contour pair with a bounded least-squares reduction.
- `MorphConfiguration.directionTraversal`: `HONOR_DIRECTION` (new default) travels
  directional stroke reveals toward their requested axis; `LEGACY` keeps the
  historical contour-order traversal.
- Aligned group clip masks morph with the geometry; one-sided or mismatched masks
  switch at the midpoint.
- Draw anchors split out of the alignment map: `MorphConfiguration.customDrawAnchors`
  drives `PathStart.CUSTOM` pen anchoring (preview shows per-path arc fractions).
- Wire format v2 in `VectorAnimationCodec` with typed reveal records; v1 payloads
  keep decoding, so cached definitions remain compatible.

### Changed
- `PathStart.AUTO` is the derived-anchor sentinel (derives the anchor from the
  direction, geometric top-left when the direction is `AUTO`); `PathStart.START` is a
  literal anchor at arc fraction 0 of the normalized contour.
- `MorphConfiguration.directionTraversal` default flipped to `HONOR_DIRECTION`
  (from `LEGACY`). Restore the historical behavior explicitly when needed.
- Reveal configs are typed per property: stroke reveals carry mode/start/direction,
  fills carry mode/direction, clip reveals carry direction only.
- `customStartOffsets` deprecated: use `customDrawAnchors` for pen anchors and
  `StartPointStrategy.CUSTOM` correspondences for alignment offsets; the legacy map
  remains honored as a fallback for one release.

### Performance
- Plan cache enforces an entry cap and byte budget; trim via `MorphCaches.trim`.
- Tint layers use content bounds plus a stroke margin, and solid tints apply a color
  filter instead of a full-canvas layer.

## [0.1.0] — Initial public release

- Core engine: `ImageVector` compilation to normalized cubic geometry, path matching
  (index, name, id, geometry, area, centroid, custom), winding/start-point alignment,
  subdivision, morph plans with compatibility reports, and plan caching.
- Compose rendering: `MorphIcon`, `MorphVector`, `VectorAnimator`, `VectorAnimation`,
  `DrawIcon` with untinted/color/brush overloads, stroke reveals, fill reveals,
  stagger, keyframe timelines, spring easings, and the binary animation codec.
- Diagnostics: `MorphValidator`, `MorphPlan.report`, debug overlays, and a
  process-wide plan cache with memory trimming.
