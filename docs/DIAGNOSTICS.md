# Diagnostics, Debugging, and Cache Control (0.4.0)

## Planning reports

Planning is deterministic and pure, so it is safe to probe from tests:

```kotlin
val plan = planMorph(fromVector, toVector, configuration)   // compiled + planned
val report = plan.report
```

`MorphReport` carries:

| Field | Meaning |
| --- | --- |
| `compatibility` | 0–1 geometric compatibility score (`MorphCompatibility.score`); below ~0.45 the morph may look elastic; `warnings` lists why. |
| `issues` | `MorphIssue` list with severity (`INFO`/`WARNING`/`ERROR`), category (e.g. "contour-count", "gradient", "missing"), affected path names, and a message. |
| `unmatchedSourcePaths` / `unmatchedTargetPaths` | Paths left without a partner. |
| `fallbackUsed`, `fallbackStrategy`, `fallbackReason` | Whether/why a fallback ran. |

Static pre-flight without planning: `MorphValidator.validate(from, to, config)` returns
the same issue list. `MorphValidator.validateConfiguration(config)` audits **parameter
conflicts** without any geometry: knobs that silently do nothing, contradict each other,
or carry narrow semantics — usable on any configuration at any time (pure, never
throws).

## `validateConfiguration` categories (configuration-only audit)

| Category | Severity | When |
| --- | --- | --- |
| `custom-start-alignments-unused` | WARNING | `pairing.customStartAlignments` non-empty but `startPoint != CUSTOM` (it only moves geometry under `CUSTOM`). |
| `custom-start-alignment-invalid` | WARNING | An active `customStartAlignments` entry is not finite or outside 0..1; finite out-of-range values are clamped, NaN is invalid. |
| `stagger-delay-invalid` | WARNING | Timeline stagger delay is negative or non-finite and is ignored. |
| `custom-callback-missing` | WARNING | A custom reveal geometry or `missingPath = CUSTOM` requires a `CustomVectorAnimation` callback; callback output remains runtime-dependent. |
| `missing-path-under-crossfade` | WARNING | `missingPath != FADE` under `fallback = CROSSFADE`/`SCALE_CROSSFADE` — crossfades discard the behavior. |
| `custom-order-name-empty` | WARNING | A `PaintOrder.Custom` name is blank. |
| `custom-order-name-duplicate` | WARNING | A `PaintOrder.Custom` name repeats; the last occurrence supplies its rank. |
| `simplification-tolerance-invalid` | WARNING | `simplificationTolerance` is negative or non-finite; planning treats it as zero. |
| `custom-mapping-name-empty` | WARNING | An active `AUTO`/`CUSTOM` mapping has a blank source or target selector. |
| `custom-mapping-source-duplicate` | WARNING | An active mapping source occurs more than once; the first mapping wins. |
| `custom-mapping-target-duplicate` | WARNING | Multiple active mappings claim one target; the first source to claim it wins. |
| `fallback-throw-scope` | INFO | `fallback = THROW` throws only when one side has no paths at all; other artifacts degrade silently — check the plan report. |
| `custom-mappings-unused` | INFO | `customMappings` under a matching strategy other than `AUTO`/`CUSTOM`. |
| `segment-budget-clamped` | INFO | `segmentBudget` is below the planner minimum of 2 and is raised to 2. |
| `simplification-tolerance-unused` | INFO | A non-default `simplificationTolerance` has no effect while `segmentBudget = null`. |

Active custom offset values are checked only when their consumer exists; inactive maps
report the unused-map finding instead. Custom callback presence is checked statically, but
callback results cannot be validated without rendering.

## Plan-level effect diagnostics (`MorphPlan.diagnostics`)

When a timeline carries effects, planning resolves each effect against each pair's
capabilities via `CapabilityResolver`. The outcome is one of:

| Outcome | Diagnostic | Severity | Meaning |
| --- | --- | --- | --- |
| `APPLIED` | — | — | The effect renders fully for this pair; only `APPLIED` effects reach a paint pass. |
| `PARTIAL` | `PartialEffect` (`partial-effect`) | WARNING | Renders on one side/leg only; the rest is reported. |
| `UNSUPPORTED` | `UnsupportedEffect` (`unsupported-effect`) | ERROR | The pair lacks a required capability (e.g. fill reveal on a stroke-only icon). |
| `NO_TARGETS` | `NoTargets` (`no-targets`) | ERROR | A declared timeline scope matched zero resolved pairs. |
| `DELEGATED` | `CustomDelegated` (`custom-delegated`) | INFO | A `CustomVectorAnimation` owns the pair; the effect is handed to the callback. |

`MorphPlan.diagnostics` collects every planning-time effect diagnostic across all pairs,
in declaration order. `MorphPlan.resolvedEffects` holds per-pair `ResolvedEffect`
(effect, outcome, diagnostic) entries in parallel with `MorphPlan.pairs`.

### Strict vs Permissive

`DiagnosticsConfig.Strict` (the default) turns the first fatal resolution into
`UnsupportedMorphEffectException` at plan time via `ResolvedEffects.strictFailure(scope)`
— an effect that cannot apply is a programming error, not a silent no-op.
`DiagnosticsConfig.Permissive` records the diagnostics and never throws; unsupported
effects draw nothing for that pair.

The `PlanningKey` includes `animation?.timeline?.stableKey()` and `diagnostics`, so the
two policies never share a cached plan and timelines fragment the cache by content.

Fade one-sided rule: one-sided stroke/fill on `TraversalCapability.Fade` resolves
`APPLIED`; one-sided on `Morph` stays `PARTIAL`.

## Vector-aware selector references

| Category | Severity | When |
| --- | --- | --- |
| `custom-mapping-source-not-found` | WARNING | An active mapping source is not in the source vector. |
| `custom-mapping-target-not-found` | WARNING | An active mapping target is not in the target vector. |
| `custom-order-name-not-found` | WARNING | A `PaintOrder.Custom` name matches no resolved pair representative. |

Unknown mapping endpoints and unknown order names are reported without rejecting the plan;
existing matching/fallback behavior remains in effect. A partial custom order is valid:
omitted path names are not warned about, and their pairs retain stable prior order.

Other plan-level warnings appear through `MorphPlan.report.issues` — e.g. a crossfade
fallback that discards `missingPath` surfaces on the affected `FADE` pairs as a WARNING
in the `missing` category.

The showcase app surfaces both lists in the plan-report card and runs
`DiagnosticsConfig.Permissive`.

## Debug overlays

Enable during development to see what the planner resolved, then remove before
shipping UI:

```kotlin
MorphConfiguration(
    debug = DebugConfig(
        showPathPoints = false,
        showPathNumbers = true,      // 7-segment index labels near centroids
        showBoundingBoxes = false,
        showCentroids = false,
        showDirection = true,        // resolved travel arrow (magenta)
        showStartPoints = true,      // resolved anchor dot (yellow)
        showPathMatching = true,     // cyan centroid↔centroid match lines
        markerArcFraction = 0.5f,    // magenta ring at the half-arc position of each contour
    ),
)
```

`MorphDebugOptions` (the 0.3 name) is a deprecated typealias for `DebugConfig`; removal in 0.5.

The resolution-warning banner paints whenever `debug` is non-null and warnings were
recorded — not gated behind the anchor/arrow toggles.

| Legacy `DrawResolutionWarning` | Meaning (seam only) |
| --- | --- |
| `START_OVERRIDES_DIRECTION` | An explicit start anchor overrode the direction's implicit anchor. |
| `ANCHOR_IGNORED_BY_MODE` | The mode (e.g. `OUTSIDE_IN`) does not use the start anchor. |
| `CENTER_OUT_DIRECTION_ON_STROKE` | A sweep-only direction appeared on a stroke reveal. |
| `MISSING_CONCRETE_ANCHOR` | `start = AUTO` + `direction = CUSTOM` anchored top-left. |
| `CUSTOM_ANIMATION_FAILED` | The custom callback threw; it is now disabled. |

Frame-time resolution warnings are readable from the renderer's test seam; for app-side
checks prefer `DirectionMath.resolve(start, direction, mode)` directly (pure). The
showcase surfaces this in `DrawConflictHint`.

## Plan cache and memory

```kotlin
MorphCaches.trim(bytes = 8L * 1024 * 1024)   // release plans under memory pressure
MorphCaches.size      // cached plan count
MorphCaches.sizeBytes // estimated bytes
```

Wire `trim` to `ComponentCallbacks2.onTrimMemory`; plans rebuild lazily on the next
composition. Rough byte accounting is per-plan (the showcase prints both numbers).
The shared cache keeps up to 64 entries (a `MorphPlanCache(maxEntries = 64)`, 16 MiB
byte budget by default for standalone caches), keyed by
`PreparedVector.contentKey` + `MorphConfiguration.planningKey()` — equal-but-distinct
`ImageVector` instances share one plan, and render-only configuration changes reuse the
cached plan instead of re-planning.

`planningKey()` covers the planning-field subset: `pairing` (matching, start point,
direction, mappings, missing path, fallback, custom start alignments), `geometry`
(segment budget, simplification tolerance, viewport normalization), `animation` via
`VectorAnimation.stableKey()`, and `diagnostics` (Strict/Permissive). Render-only fields
(`paint.colorSpace`, `ordering.paintOrder`/`timing`/`defaultFill`, `debug`) never
invalidate a cached plan.

## Precompilation

Plan construction is synchronous the first time a pair is seen. Warm pairs that must
animate on first display:

```kotlin
LaunchedEffect(expectingSoon) {
    MorphPrecompiler.warm(from, to)                 // or warm(config, pair1, pair2, ...)
}

// Probe the same key `warm` used: planning fields only — render-only config changes
// never invalidate a cached plan. Historical 2-argument calls keep working (Default).
if (MorphPrecompiler.isPrepared(from, to, warmConfig)) { /* will not cost plan time */ }
```

`warm` runs on `Dispatchers.Default`, keys the cache on `config.planningKey()` (which
includes the timeline's `stableKey()` and the diagnostics policy), and is idempotent for
cached pairs (`isPrepared` turns false again after eviction/trim). Under `Strict`,
`warm` may throw `UnsupportedMorphEffectException` before a plan is cached; under
`Permissive` it records diagnostics instead.

## Custom callback health

A throwing `CustomVectorAnimation` is disabled process-wide after its first failure —
the frame falls back to normal rendering instead of crashing:

```kotlin
CustomizerFailures.count       // failures since reset
CustomizerFailures.lastMessage // exception message of the most recent failure
CustomizerFailures.reset()
```

Customization of the surface is covered in [CUSTOM-GEOMETRY.md](CUSTOM-GEOMETRY.md).

## Testing advice

- Pin behavior with Robolectric pixel probes rather than formula tests: the repo's own
  suites assert that each configuration knob changes the rendered frame measurably,
  that reveals stay subsets of their final shapes, and that line morphs never invent
  geometry. Follow the same pattern for new features.
- `Enum`-complete scans catch null-holes cheaply: plan every pair in your icon set
  once per configuration knob set.
