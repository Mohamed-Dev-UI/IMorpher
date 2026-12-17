# ImageVector Morph

[![Maven Central](https://img.shields.io/maven-central/v/io.github.mohamed-dev-ui/vector-morph-compose)](https://central.sonatype.com/artifact/io.github.mohamed-dev-ui/vector-morph-compose)
[![CI](https://github.com/Mohamed-dev-ui/IMorpher/actions/workflows/ci.yml/badge.svg)](https://github.com/Mohamed-dev-ui/IMorpher/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/license-Apache--2.0-green.svg)](LICENSE)

An ImageVector-first vector morphing and drawing engine for Jetpack Compose. It compiles
`ImageVector` hierarchies once into normalized cubic geometry, plans path correspondence and
fallbacks before animation starts, then renders frames directly with Compose `DrawScope`.
It does not require hand-authored `AnimatedVectorDrawable` XML.

This is the 0.5.0 surface. All deprecated 0.4-era knobs, legacy enums, migration shims, and
the versioned migration builder have been removed — devs use only the composed
`MorphConfiguration` and typed effects (`StrokeReveal`, `FillReveal`, `ClipReveal`).

The repository is split into two Android library modules:

- `vector-morph-core`: vector compilation, cubic normalization, matching, morph plans,
  timelines, gradients, diagnostics, and caching.
- `vector-morph-compose`: composables and the `DrawScope` renderer.

## Installation

Add it through your version catalog and use it like any other library. IMorpher is
published to Maven Central:

```toml
[versions]
imorpher = "0.5.0"

[libraries]
imorpher-compose = { group = "io.github.mohamed-dev-ui", name = "vector-morph-compose", version.ref = "imorpher" }
```

```kotlin
dependencies {
    implementation(libs.imorpher.compose)
}
```

Without a catalog:

```kotlin
dependencies {
    implementation("io.github.mohamed-dev-ui:vector-morph-compose:0.5.0")
}
```

`mavenCentral()` is already part of every standard Android Studio template. Enable the
Kotlin Compose compiler plugin in the consuming Android app module, as with any Compose
dependency. The latest release number is always visible on the
[Maven Central badge](https://central.sonatype.com/artifact/io.github.mohamed-dev-ui/vector-morph-compose).

## Quickstart

**State-driven morph** — the icon animates from its current progress whenever
`selected` flips, so rapid taps never jump:

```kotlin
MorphIcon(
    from = Icons.Outlined.Home,
    to = Icons.Filled.Home,
    selected = selected,
    tintFrom = MaterialTheme.colorScheme.onSurfaceVariant,
    tintTo = MaterialTheme.colorScheme.primary,
    animationSpec = tween(350),
    contentDescription = "Home",
)
```

**Manual progress** — you own the value; both sides interpolate as one:

```kotlin
MorphVector(
    from = Icons.Outlined.Home,
    to = Icons.Filled.Home,
    progress = dragProgress.coerceIn(0f, 1f),
    configuration = MorphConfiguration(
        pairing = PairingConfig(pathMatching = PathMatchingStrategy.BY_NAME),
    ),
)
```

**Chained targets** — always morphs from the last settled icon; a retarget mid-flight
restarts from that settled state, never from an intermediate frame:

```kotlin
MorphingIcon(
    target = currentIcon,
    contentDescription = "Status",
    motionPreference = MotionPreference.REDUCED,
)
```

**Content transitions** — when the endpoints have no matching geometry (a raster image, an
opaque `Painter`, or arbitrary composable content), composite them instead of morphing. The
same caller-owned progress drives painters, bitmaps, and slots:

```kotlin
MorphImage(
    from = startFrame,
    to = endFrame,
    progress = playbackProgress,
    transition = ContentTransition.Wipe(
        direction = WipeDirection.LEFT_TO_RIGHT,
        feather = 0.2f,
    ),
    contentScale = ContentScale.Crop,
)
```

Changing frames go through `FrameSource`/`MorphFrames` — the host pushes decoded frames into
two latest-wins buffers while the caller owns `progress`:

```kotlin
MorphFrames(
    from = leftDecoder,
    to = rightDecoder,
    progress = playbackProgress,
    transition = ContentTransition.Wipe(direction = WipeDirection.LEFT_TO_RIGHT),
    width = 320.dp,
    height = 180.dp,
    contentScale = ContentScale.Crop,
)
```

Single-vector drawing (`DrawIcon`, `VectorAnimation`), externally controlled timelines
(`VectorAnimator`), and the full timeline DSL are covered in
[the DSL guide](docs/TIMELINE-DSL.md) and
[the configuration guide](docs/CONFIGURATION.md). Detailed walkthroughs live in
[the tutorials folder](tutorial/README.md).

## Feature matrix

| Area | What you get | Guide |
| --- | --- | --- |
| Composables | `MorphIcon`, `MorphVector`, `MorphingIcon`, `VectorAnimator`, `VectorAnimation`, `DrawIcon` — untinted, color-tint, and gradient-tint overloads; `contentScale` + `alignment` place the icon viewport in its box (`Fit` default) | [DSL guide](docs/TIMELINE-DSL.md) |
| Morph intelligence | 8 path-matching strategies, winding normalization, start-point alignment, viewport normalization, compatibility scoring, automatic fallbacks | [Configuration guide](docs/CONFIGURATION.md) |
| Drawing & reveal | Typed stroke reveals (`StrokeReveal.OutsideIn`/`AlongPath`), fill sweeps (`Fade`/`Radial`/`Linear`/`Sweep`/`PathTraversal`), clip reveals (`ClipReveal`), stagger on the timeline; every effect resolved against the icon pair at plan time | [Configuration guide](docs/CONFIGURATION.md) |
| Paint animation | Color and gradient interpolation in `SRGB`/`LINEAR_SRGB`/`OKLAB`/`OKLCH`, gradient geometry + stops | [DSL guide](docs/TIMELINE-DSL.md) |
| Timelines | Vector/path/group/all-path tracks, keyframes, spring easings, stagger, codec serialization | [DSL guide](docs/TIMELINE-DSL.md) |
| Custom geometry | Per-path override callbacks, custom draw/fill contours, boolean path ops | [Custom geometry](docs/CUSTOM-GEOMETRY.md) |
| Shape & path morphing | `MorphShape`, `MorphPath` — true geometry morphs for Compose shapes and explicit paths | [Shape & path guide](docs/SHAPE-PATH-MORPHING.md) |
| Content transitions | `MorphPainter`, `MorphImage`, `MorphFrames`, `MorphContent` — crossfade, fade-over, directional wipe, and per-endpoint effects for opaque content and host-fed frames | [Content transitions](docs/CONTENT-TRANSITIONS.md) |
| Diagnostics | Compatibility reports, validation, debug overlays, plan cache control, precompilation | [Diagnostics guide](docs/DIAGNOSTICS.md) |

## Configuration overview

`MorphConfiguration` is the single tuning surface; the default (`MorphConfiguration.Default`)
plans and renders a sane geometry morph. Every sub-config field has a full entry in
[docs/CONFIGURATION.md](docs/CONFIGURATION.md):

| Sub-config | Key fields | Default | Meaning |
| --- | --- | --- | --- |
| `pairing` | `pathMatching` | `AUTO` | How source paths pair with target paths (index, name, id, geometry, area, centroid, custom). |
| `pairing` | `startPoint` / `pathDirection` | `AUTO` / `AUTO` | Contour start-point alignment and winding normalization. |
| `pairing` | `missingPath` / `fallback` | `FADE` / `AUTO` | Single-sided-path behavior and morph-impossible strategy. |
| `pairing` | `customMappings` / `customStartAlignments` | `[]` / `{}` | Explicit path mappings; per-path arc-fraction start overrides under `CUSTOM`. |
| `geometry` | `segmentBudget` / `simplificationTolerance` | `null` / `0.25f` | Cubic-segment cap per contour pair; bounded detail-loss tolerance. |
| `geometry` | `viewportNormalization` | `STRETCH` | Target-viewport mapping (`STRETCH` per-axis; `FIT` letterboxed). |
| `paint` | `colorSpace` | `SRGB` | Color/gradient interpolation space. |
| `ordering` | `paintOrder` | `DeclarationOrder` | Paint/z-order (`DeclarationOrder`, `ByName`, `Spatial(axis)`, `Custom(names)`). |
| `ordering` | `timing` | `BY_PATH_LENGTH` | How reveal progress maps onto geometry. |
| `ordering` | `defaultFill` | `Linear(TOP_RIGHT_TO_BOTTOM_LEFT)` | Fill reveal used when a fill track omits its own effect. |
| `animation` | `timeline` | `null` | Optional `VectorAnimation` timeline; stagger lives here ([DSL guide](docs/TIMELINE-DSL.md)). |
| `diagnostics` | — | `Strict` | `Strict` throws at plan time on unsupported effects; `Permissive` reports only. |
| `debug` | — | `null` | `DebugConfig?` overlay set for development (see [diagnostics](docs/DIAGNOSTICS.md)). |

## Performance

- Planning results are cached against a content hash (`contentKey`), so equal-but-distinct
  `ImageVector` instances share one plan; the cache enforces an entry cap and a byte budget
  (16 MiB by default). Call `MorphCaches.trim(bytes)` from `onTrimMemory`.
- Path and contour matching solve exactly (Hungarian algorithm) for up to 32 candidates.
- `segmentBudget` plus `simplificationTolerance` bound per-frame interpolation cost.
- Tinting adds one offscreen layer per frame; the untinted overloads avoid it.
- Plan construction is synchronous on first use for a pair — warm big vectors on
  `Dispatchers.Default` with `MorphPrecompiler.warm(...)`.

Details and numbers live in [docs/DIAGNOSTICS.md](docs/DIAGNOSTICS.md).

## Troubleshooting

- **My gradient crossfades instead of interpolating** — only built-in Compose
  linear/radial/sweep brushes of the same kind interpolate; custom `Brush` subclasses and
  mismatched kinds crossfade by design.
- **The icon doesn't react to clicks** — drawing surfaces never consume pointer input;
  put `clickable` on the surrounding composable every time. A supplied `contentDescription`
  is published as Compose semantics.
- **Animations follow the system accessibility setting** — leave `motionPreference` null
  to resolve `MotionPreference` from the system animator-duration scale ("Remove animations"
  is honored automatically); an explicit value always wins.
- **Severe frame jank on the first frame of a new pair** — that is planning cost, not
  rendering. Warm the pair ahead of time or trim the geometry budget, as above.
- **Path matching pairs the wrong paths** — supply `customMappings`, or switch
  `pathMatching` to `BY_NAME` (stable names survive any declaration-order change).

## Showcase app

The `app` module is a runnable tour: every configuration parameter has a control in the
shared playground panel, and dedicated screens cover `MorphingIcon`, fill reveals,
gradient endpoints, plan diagnostics, precompile/cache, codec round-trips, and custom
geometry. Open the project in Android Studio and run the `app` configuration — a tour of the
screens is in [docs/SHOWCASE-APP.md](docs/SHOWCASE-APP.md).

## Documentation

| Document | Purpose |
| --- | --- |
| [docs/README.md](docs/README.md) | Index of all guides. |
| [docs/CONFIGURATION.md](docs/CONFIGURATION.md) | Every composed sub-config field and default; per-effect tables (`StrokeReveal`, `FillReveal`, `ClipReveal`, `VectorEffect`) with visual effect per icon class, required capabilities, interactions, failure behavior; axis mapping tables; enum tables; links to the matrix. |
| [docs/TIMELINE-DSL.md](docs/TIMELINE-DSL.md) | Effect-based `VectorAnimation { ... }` DSL: targets, tracks, keyframes, intervals, stagger, easings, gradient specs, serialization facts (`VERSION=4`, `MIN_SUPPORTED_VERSION=4`). |
| [docs/DIAGNOSTICS.md](docs/DIAGNOSTICS.md) | `validate`/`validateConfiguration` categories; Strict/Permissive effect enforcement; `MorphPlan.diagnostics`/`resolvedEffects`; diagnostics categories; debug overlays; cache and precompiler. |
| [docs/CUSTOM-GEOMETRY.md](docs/CUSTOM-GEOMETRY.md) | Override callbacks, custom contours, clips and boolean operations. |
| [docs/SHAPE-PATH-MORPHING.md](docs/SHAPE-PATH-MORPHING.md) | `MorphShape`/`MorphPath`: exact outlines, path sampling, viewport rules, gradient/stroke paint, and fallback reporting. |
| [docs/CONTENT-TRANSITIONS.md](docs/CONTENT-TRANSITIONS.md) | `MorphPainter`, `MorphImage`, `MorphFrames`, `MorphContent` — transitions for opaque endpoints. |
| [docs/SHOWCASE-APP.md](docs/SHOWCASE-APP.md) | Tour of the demo application. |
| [docs/BENCHMARKS.md](docs/BENCHMARKS.md) | Measured microbenchmark budgets and how to re-run. |
| [CHANGELOG.md](CHANGELOG.md) | Release history. |
| [tutorial/README.md](tutorial/README.md) | 0.5.0 walkthroughs: animation, performance, stability. |

`MorphValidator.validateConfiguration(config)` audits dead-wire knob combos before any
icon renders (see [docs/DIAGNOSTICS.md](docs/DIAGNOSTICS.md)).

API reference HTML is generated with Dokka (`./gradlew dokkaGenerate` → `build/dokka`)
and attached to release uploads by the publish workflow.

## Contributing

- **Tests are the spec's teeth.** JVM suites cover geometry, interpolation, matching,
  planning, animation, the codec, and Robolectric pixel tests that pin every rendered
  behavior named in the guides:
  ```shell
  ./gradlew :vector-morph-core:testDebugUnitTest
  ./gradlew :vector-morph-compose:testDebugUnitTest
  ./gradlew :app:testDebugUnitTest
  ```
- Device-side instrumented tests (screenshot rendering, showcase UI):
  ```shell
  ./gradlew :vector-morph-compose:connectedDebugAndroidTest :app:connectedDebugAndroidTest
  ```
- Keep `ImageVector`s and animation definitions stable (top-level or `remember`) so
  caches can reuse preparation work.
- Custom callbacks run on the drawing thread: deterministic and lightweight.
- Follow [the contributing guide](CONTRIBUTING.md) for pull requests and release steps.

## Releases

1. Bump `VERSION_NAME` in `gradle.properties` and update `CHANGELOG.md`.
2. Tag the commit (`git tag v<version> && git push origin v<version>`) — GitHub Actions
   publishes both artifacts to Maven Central automatically.

## License

This project is licensed under the Apache License 2.0. See [LICENSE](LICENSE)
for the full text.
