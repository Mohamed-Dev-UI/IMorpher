# Performance — cache, precompile, budget, measure

This tutorial covers the performance surfaces of IMorpher 0.5.0: planning cache, byte
budgets, `MorphPrecompiler.warm`, segment budgets, simplification tolerance, and what to
measure vs what to avoid. Every snippet compiles against 0.5.0.

## 1. Planning cache — the biggest win

Planning (matching, subdivision, measurement, effect resolution) is the only expensive
path. Results are cached by content hash, so equal-but-distinct `ImageVector` instances
share one plan. A cache hit re-plans nothing (~2 allocations, sub-ms).

```kotlin
import com.imorpher.vectormorph.compose.MorphPrecompiler
import com.imorpher.vectormorph.compose.MorphCaches
import com.imorpher.vectormorph.core.model.MorphConfiguration

// Warm a pair off the main thread before it must animate on first display.
LifecycleEventObserver { _, event ->
    if (event == LifecycleEvent.ON_START) {
        lifecycleScope.launch(Dispatchers.Default) {
            MorphPrecompiler.warm(iconA, iconB)
        }
    }
}

// Probe without planning: true only while the plan is cached.
val ready = MorphPrecompiler.isPrepared(iconA, iconB, MorphConfiguration.Default)
```

**Best results:**
- Warm pairs that must animate on first display; lazy planning is fine elsewhere.
- Call `MorphCaches.trim(bytes)` from `ComponentCallbacks2.onTrimMemory` to release plans
  under memory pressure (default budget 16 MiB / 64 entries for the shared cache).
- Render-only changes (`paint.colorSpace`, `ordering.paintOrder`/`timing`/`defaultFill`,
  `debug`) never invalidate a cached plan — only `pairing`, `geometry`, `animation` via
  `stableKey()`, and `diagnostics` do.

## 2. Stable definitions keep cache hits

Rebuilding an inline `VectorAnimation { … }` or `ImageVector.Builder` every composition
changes `contentKey` / `stableKey()`, fragmenting the cache and forcing re-plans.

```kotlin
// Bad: rebuilt every recomposition → new content key → cache miss every frame.
VectorAnimation(vector = icon, animation = VectorAnimation { draw(...) })

// Good: hoist to a stable value.
val icon = ImageVector.Builder(...).build()          // top-level
val timeline = VectorAnimation { ... }                 // top-level / remember
```

**Best results:** define vectors and timelines at file top-level, or `remember` them with a
stable key. Never construct `ImageVector.Builder` inside a composable body.

## 3. Segment budget and simplification tolerance

Bound per-frame interpolation cost when icons are dense:

```kotlin
MorphConfiguration(
    geometry = GeometryConfig(
        segmentBudget = 16,      // null = natural max; values < 2 raised to 2
        simplificationTolerance = 0.25f,  // viewport units; ignored when segmentBudget is null
    ),
)
```

**Best results:**
- Start with `segmentBudget = null` (natural detail) and only constrain when profiling
  shows interpolation cost.
- Lower budgets soften silhouette detail; keep `simplificationTolerance` at the default
  `0.25f` unless you have measured a need.
- The tolerance has no effect while `segmentBudget` is null (`simplification-tolerance-unused`
  INFO diagnostic).

## 4. Tinting cost

Tinting adds one offscreen layer per frame. The untinted overloads avoid it:

```kotlin
// Cheaper — no tint layer:
MorphIcon(from = a, to = b, selected = selected)

// More expensive — one offscreen layer per frame:
MorphIcon(from = a, to = b, selected = selected, tintFrom = c1, tintTo = c2)
```

**Best results:** prefer untinted overloads when endpoint colors already carry the desired
paint; reserve tinting for recoloring flows.

## 5. What to measure

| Concern | How to check |
| --- | --- |
| First-frame jank for a new pair | Planning cost, not rendering — warm the pair or trim the budget. |
| Steady-state per-frame garbage | Evaluation geometry (~958 allocations/frame on the recorded baseline). |
| Cold planning cost | `planMorph(from, to)` once, then again — the second hit is cached. |
| Cache pressure | `MorphCaches.size` / `sizeBytes`; trim under memory pressure. |

Recorded baselines (emulator, not representative of physical devices — re-measure before
shipping claims):

| Benchmark | Median time | Allocations |
| --- | --- | --- |
| `planCold` | ~433 µs | ~1,338 |
| `planStructuralCacheHit` | ~0.45 µs | ~2 |
| `evaluateOneFrame` | ~294 µs | ~958 |
| `encode` | ~843 µs | ~28 |
| `decode` | ~194 µs | ~103 |

JVM planner gains (relative, same harness): typical AUTO planning ~2.16× faster with
5.3× less allocation; large 10-path planning ~2.53× faster; 48-segment AUTO alignment
~9.37× faster.

See [docs/BENCHMARKS.md](../docs/BENCHMARKS.md) for the on-device Microbenchmark setup
and how to re-run.

## 6. What to avoid

- Do not rebuild `ImageVector` or `VectorAnimation` per frame.
- Do not call `planMorph` on the UI thread for large pairs; use `Dispatchers.Default`.
- Do not disable the plan cache or set byte budgets so low that hot pairs evict each
  frame.
- Do not assume emulator timings reflect user devices — treat them as regression baselines
  only.

## 7. Checklist: best performance results

- [ ] Vectors and timelines are top-level or `remember`d (stable keys).
- [ ] First-display pairs are pre-warmed with `MorphPrecompiler.warm` on `Dispatchers.Default`.
- [ ] `MorphCaches.trim` is wired to `onTrimMemory`.
- [ ] `segmentBudget` only set after profiling shows interpolation cost.
- [ ] Untinted overloads used unless recoloring is required.
- [ ] Emulator numbers treated as baselines; physical-device re-measurement done before
  publishing performance claims.
