# Stability — diagnostics, validation, fallbacks, debug overlays

This tutorial covers how to keep IMorpher 0.5.0 predictable in production: Strict vs
Permissive diagnostics, `validateConfiguration` categories, fallback selection, custom-order
hygiene, debug overlays, and crash-proof custom callbacks. Every snippet compiles against
0.5.0.

## 1. Strict vs Permissive

`DiagnosticsConfig.Strict` (the default) turns the first fatal effect resolution into
`UnsupportedMorphEffectException` at plan time — an effect that cannot apply is a
programming error, not a silent no-op. `DiagnosticsConfig.Permissive` records typed
diagnostics and never throws; unsupported effects draw nothing for that pair.

```kotlin
import com.imorpher.vectormorph.core.model.config.DiagnosticsConfig

// Fail fast in development / CI:
val strict = MorphConfiguration(diagnostics = DiagnosticsConfig.Strict)

// Report instead of crash (showcase default; good for user-facing experimentation):
val permissive = MorphConfiguration(diagnostics = DiagnosticsConfig.Permissive)
```

Outcomes: `APPLIED` (draws), `PARTIAL` (one side only), `UNSUPPORTED` (throws in Strict),
`NO_TARGETS` (scope matched nothing), `DELEGATED` (customizer owns the pair).

**Best results:** develop with `Strict` so invalid effect/icon pairings surface immediately;
ship with `Strict` unless you intentionally pair arbitrary effects with arbitrary icons,
in which case use `Permissive` and inspect `MorphPlan.diagnostics`.

## 2. Pre-flight validation — `validateConfiguration`

Pure, never throws, no geometry compiled. Audits knob conflicts before anything renders:

```kotlin
import com.imorpher.vectormorph.core.validation.MorphValidator

val issues = MorphValidator.validateConfiguration(config)
issues.forEach { issue ->
    println("${issue.severity} ${issue.category}: ${issue.message} (${issue.paths.joinToString()})")
}
```

Key categories:

| Category | Severity | When |
| --- | --- | --- |
| `custom-start-alignments-unused` | WARNING | `customStartAlignments` set but `startPoint != CUSTOM`. |
| `stagger-delay-invalid` | WARNING | Timeline `staggerDelay` negative or non-finite. |
| `custom-callback-missing` | WARNING | `missingPath = CUSTOM` or custom reveal geometry without a callback. |
| `missing-path-under-crossfade` | WARNING | `missingPath != FADE` under `CROSSFADE`/`SCALE_CROSSFADE`. |
| `custom-order-name-empty` / `-duplicate` | WARNING | `PaintOrder.Custom` blank or repeated name. |
| `custom-mapping-name-empty` / `-source-duplicate` / `-target-duplicate` | WARNING | Blank or duplicated mapping sides. |
| `segment-budget-clamped` | INFO | `segmentBudget < 2` raised to 2. |
| `simplification-tolerance-unused` | INFO | Tolerance set while `segmentBudget = null`. |

**Best results:** run `validateConfiguration` in CI for every shipped configuration so
dead-wire knobs are caught before users see them.

## 3. Plan-level diagnostics

After planning, inspect `MorphPlan.diagnostics` and `MorphPlan.resolvedEffects`:

```kotlin
val plan = planMorph(from, to, config)

plan.diagnostics.forEach { diagnostic ->
    when (diagnostic) {
        is PartialEffect    -> println("PARTIAL: ${diagnostic.message}")
        is UnsupportedEffect -> println("UNSUPPORTED: ${diagnostic.message}")
        is NoTargets        -> println("NO_TARGETS: ${diagnostic.message}")
        is CustomDelegated  -> println("DELEGATED: ${diagnostic.message}")
    }
}

plan.resolvedEffects.forEach { resolved ->
    resolved.applications.forEach { app ->
        println("pair ${resolved.pairIndex}: ${app.effect} -> ${app.outcome} (${app.diagnostic})")
    }
}
```

Cross-pair partial: an effect `UNSUPPORTED` on one pair but `APPLIED` on another upgrades
to `PARTIAL` on the failing pair (warning, never fatal).

## 4. Fallback selection

When a clean morph is impossible, the planner degrades visibly and reports it:

```kotlin
MorphConfiguration(
    pairing = PairingConfig(
        fallback = FallbackStrategy.AUTO,   // geometry when compatible, crossfade otherwise
        missingPath = MissingPathBehavior.FADE,
    ),
)
```

- `AUTO`: best available; crossfade when structurally incompatible.
- `BEST_EFFORT`: always attempt geometry even with warnings.
- `CROSSFADE` / `SCALE_CROSSFADE`: pure crossfade for every pair (discards `missingPath`,
  warned as `missing-path-under-crossfade`).
- `DRAW_REVEAL`: reveal target with draw animation over fading source.
- `THROW`: throw at planning when one side has no paths.

Inspect the result:

```kotlin
plan.report.fallbackUsed      // whether a fallback ran
plan.report.fallbackStrategy  // which strategy decided it
plan.report.fallbackReason    // human-readable reason
plan.report.compatibility.score // 0–1; below ~0.45 may look elastic
```

**Best results:** prefer `AUTO` and read `fallbackReason`; avoid `THROW` unless you want
hard failures on structural incompatibility.

## 5. Custom-order hygiene

`PaintOrder.Custom(names)` is valid when partial: omitted names keep stable prior order.
But blank/duplicate names and unknown names are diagnosed:

```kotlin
ordering = OrderingConfig(
    paintOrder = PaintOrder.Custom(listOf("ring", "cross", "ring")), // "ring" duplicate → warned
)
```

- Blank name → `custom-order-name-empty` WARNING.
- Duplicate → `custom-order-name-duplicate` WARNING (last occurrence supplies rank).
- Name matching no resolved pair → `custom-order-name-not-found` WARNING (ignored).

**Best results:** build custom orders from real compiled path names, validate them, and
expect unknown/omitted names to be silently ignored.

## 6. Custom callbacks — crash-proof by design

A throwing `CustomVectorAnimation` is disabled process-wide after its first failure; the
frame falls back to normal rendering. Failures are recorded on `CustomizerFailures`:

```kotlin
import com.imorpher.vectormorph.compose.renderer.CustomizerFailures

CustomizerFailures.count      // failures since last reset
CustomizerFailures.lastMessage // most recent failure message
CustomizerFailures.reset()
```

**Best results:**
- Keep callbacks deterministic and lightweight (no per-frame allocations you wouldn't
  otherwise do).
- Precompute boolean results, static keyframe geometry, and `BrushSpec` tables at
  preparation time; close them over.
- Return `null` to leave the normal renderer in control of a pair.
- `missingPath = CUSTOM` requires the callback to return geometry for unmatched paths; a
  missing result throws with the affected pair index.

## 7. Debug overlays — development only

Enable during development, remove before shipping:

```kotlin
MorphConfiguration(
    debug = DebugConfig(
        showPathNumbers = true,   // 7-segment index labels near centroids
        showDirection = true,     // resolved travel arrow (magenta)
        showStartPoints = true,   // resolved anchor dot (yellow)
        showPathMatching = true,  // cyan centroid↔centroid match lines
        markerArcFraction = 0.5f, // magenta ring at half-arc of each contour
    ),
)
```

`debug` is `DebugConfig?`; null disables debug rendering. Overlays are render-only and
never invalidate a cached plan.

**Best results:** gate debug behind a build flag or dev-only switch so it never ships to
users.

## 8. Checklist: best stability results

- [ ] Develop with `DiagnosticsConfig.Strict`; ship with `Strict` or an intentional `Permissive`.
- [ ] Run `MorphValidator.validateConfiguration` in CI for every shipped config.
- [ ] Inspect `plan.diagnostics` / `plan.resolvedEffects` for new effect/icon pairings.
- [ ] Read `fallbackUsed` / `fallbackReason` / `compatibility.score` on every plan.
- [ ] Build `PaintOrder.Custom` from real names; expect unknown names to be ignored.
- [ ] Keep custom callbacks deterministic, lightweight, and precomputed.
- [ ] Gate debug overlays behind dev-only switches; never ship `debug != null`.
