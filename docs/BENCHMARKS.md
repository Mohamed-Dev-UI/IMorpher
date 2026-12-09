# Microbenchmark Budgets (measured)

Measured performance budgets for the `:benchmark` module (AndroidX Microbenchmark,
`androidx.benchmark:benchmark-junit4:1.4.0`). These are **recorded measurements**,
not inferred or estimated numbers. Re-run them as described below whenever the
planner, evaluator, codec, or subdivider hot paths change, and compare against
these baselines (approximate \(±\) variance grows outside the recorded environment).

## Recorded environment

- **Device:** AVD `Pixel_9_Pro_XL` (self-hosted emulator, headless
  `-no-window`, SwiftShader GPU), `Pixel_9_Pro_XL(AVD) - 16`
- **OS/build:** Android 16 (API 36), `google/sdk_gphone64_x86_64`,
  fingerprint `BE2A.250530.026.D1`, ABI x86_64
- **Host runtime:** 4 CPU cores @ 2.0 GHz, ~4.1 GB device RAM,
  ART `compilationMode = verify`
- **Runner:** `androidx.benchmark.junit4.AndroidBenchmarkRunner` (IsolationActivity)
  with `androidx.benchmark.suppressErrors = EMULATOR` — emulator results are
  explicitly **not representative of real user devices**; treat these numbers as
  regression baselines only, and re-measure on a physical device before shipping
  any performance claim.

## Measured budgets (medians over 25+ iterations)

| Benchmark | Median time (µs) | Median allocations | Time CV |
| --- | ---: | ---: | ---: |
| `CodecBenchmark.decode` (v2 stream, small vector) | 194 | 103 | 0.15 |
| `CodecBenchmark.encode` | 843 | 28 | 0.33 |
| `EvaluatorBenchmark.evaluateOneFrame` (one planned frame) | 294 | 958 | 0.15 |
| `PlannerBenchmark.planStructuralCacheHit` | 0.45 | 2 | 0.89 |
| `PlannerBenchmark.planCold` | 433 | 1 338 | 0.25 |
| `SubdividerBenchmark.splitSingleSegmentInto8` | 6.0 | 28 | 0.44 |
| `SubdividerBenchmark.equalizeTo64Segments` | 65 | 234 | 0.67 |

A 2026-12-09 re-run after the planner/subdivider optimization confirmed the allocation win
without replacing the timing baselines: `planCold` allocated 622 medians (down from 1 338),
while its time CV was 0.48 and the subdivider rows had CV > 1.0, so that run's timings are
too noisy to record. Allocation counts and the evaluator's ~958 allocations/frame were
stable across runs.

Memory/GC framing: per-frame allocation is dominated by evaluation geometry
(~958 allocations/frame) and cold planning (~1 338 allocations once, then the
structural cache hit costs ~2 allocations and ≈0.45 µs — the planner cache is
doing its job at these sizes).

## JVM core benchmark (`:vector-morph-core`)

`CorePerfBenchmarkTest` is a dependency-free JVM benchmark for the
planner/compiler/evaluator hot paths. It runs in the normal unit-test JVM, so it
needs no device, and it writes `vector-morph-core/build/perf/core-report.txt`.
The harness warms each benchmark **by time** (150 ms) before recording, then
takes the best of five 80 ms batches. Warmup used to be a fixed small iteration
count, which reported interpreted/C1 code and made benchmark order look like a
performance change; the current harness measures the steady-state C2 path.

```bash
./gradlew :vector-morph-core:testDebugUnitTest \
  --tests "com.imorpher.vectormorph.core.perf.CorePerfBenchmarkTest"
```

Recorded on Windows, OpenJDK 25.0.3, medians of five alternating runs against an
untouched `HEAD` worktree with the identical harness:

| Benchmark | Before | After | Change | Allocation before → after |
| --- | ---: | ---: | ---: | ---: |
| `plan.simple cold (AUTO)` | 155.8 µs | 138.8 µs | 1.12× faster | 69 KB → 24 KB |
| `plan.typical cold (AUTO)` | 503.5 µs | 233.3 µs | 2.16× faster | 380 KB → 71 KB |
| `plan.typical cold (BY_INDEX+MATCH_SOURCE)` | 281.0 µs | 117.1 µs | 2.40× faster | 246 KB → 63 KB |
| `plan.large cold (10 paths, AUTO)` | 1201.1 µs | 474.1 µs | 2.53× faster | 1125 KB → 212 KB |
| `aligner.autoAlign (48 segs)` | 418.4 µs | 44.6 µs | 9.37× faster | 325 KB → 10.6 KB |
| `subdivider.equalize 4→64` | 3.80 µs | 2.69 µs | 1.41× faster | 9.3 KB → 7.5 KB |
| `subdivider.split segment→8` | 456 ns | 418 ns | 1.09× faster | 1.16 KB → 0.92 KB |
| `measureContour (48 segments)` | 6.91 µs | 6.62 µs | ≈ unchanged | 5.1 KB → 5.1 KB |
| `contour features (4 passes → 1 metrics pass)` | 12.01 µs | 8.03 µs | 1.50× less work | 5.3 KB → 5.1 KB |
| `timeline.evaluate (one frame)` | 450 ns | 419 ns | ≈ unchanged | 112 B → 112 B |
| `matcher.geometry 4 paths` | 778 ns | 772 ns | ≈ unchanged | 1.31 KB → 0.75 KB |
| `matcher.auto 4 paths` | 1.16 µs | 1.10 µs | ≈ unchanged | 1.21 KB → 0.93 KB |

The planner gains come from scoring AUTO start points by shifting the target's
arc-length walk instead of re-measuring a rotated contour per candidate
(`autoAlign`), one combined contour-feature pass (`measureContourMetrics`), the
batched fill-rule hole check, reused assignment scratch buffers, and equalizing
from one shared 24-sample arc table. These are desktop JVM numbers: use them for
relative regression checks, and the instrumented `:benchmark` numbers above for
on-device budgets.

## Re-running

```bash
./gradlew :benchmark:connectedBenchmarkAndroidTest   # requires a booted device/emulator
```

The AndroidX JSON output lands in
`benchmark/build/outputs/connected_android_test_additional_output/benchmarkAndroidTest/connected/`(\*)
`*​-benchmarkData.json` (regenerated per run, not versioned). Known flake: on
emulator teardown the instrumentation can die with a
`UiAutomation.disconnect → DeadObjectException` after the run and produce an
empty-failure XML; a clean retry passes (verified locally).

## Benchmark classes

`benchmark/src/androidTest/java/com/imorpher/vectormorph/benchmark/`:
`CodecBenchmark`, `EvaluatorBenchmark`, `PlannerBenchmark`,
`SubdividerBenchmark` — added as the module's four Microbenchmark classes.
Only the `benchmark`-variant build type is instrumented (release-style
optimizations plus a stable, comparable timing signature).
