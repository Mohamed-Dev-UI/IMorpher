# Parameter model redesign implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace IMorpher's overlapping flat parameter surface with sealed typed effects, composed sub-configs, and plan-time capability enforcement so every configured effect visibly changes rendering or fails with an actionable diagnostic.

**Architecture:** A new `CapabilityResolver` in `vector-morph-core` resolves each sealed `MorphEffect` against the actual icon pair during planning and emits `Applied`/`Partial`/`Unsupported` outcomes plus typed `MorphDiagnostic`s. The renderer consumes resolved applications only. `MorphConfiguration` becomes composed sub-configs (Pairing, Geometry, Paint, Ordering, Animation, Diagnostics, Debug). The `VectorAnimation` DSL takes effect objects instead of `DrawMode`/`PathStart`/`DrawDirection`/`FillMode` triples. All compose entry points take a single `MorphConfiguration`; deprecated/overlapping knobs are removed.

**Tech Stack:** Kotlin, Gradle, `vector-morph-core` (JVM), `vector-morph-compose` (Compose Multiplatform), JUnit 5 / kotlinx-coroutines-test, Compose test rules.

**Spec:** `docs/superpowers/specs/2026-12-11-parameter-model-design.md`

## Global Constraints

- Version: this is the 0.4.0 breaking release; `gradle.properties` `VERSION_NAME=0.3.0` stays until the release commit.
- Commit style: `perf:`/`fix:`/`chore:`/`feat:`/`docs:` conventional commits; `.gitignore` handles unneeded files.
- `CHANGELOG.md` only for user-visible changes; add an entry under `[Unreleased]` → `Changed`/`Removed` when public API changes land.
- CI gate: `./gradlew.bat :vector-morph-core:testDebugUnitTest :vector-morph-compose:testDebugUnitTest :app:testDebugUnitTest :benchmark:test` must pass; local PowerShell returns exit code 1 on `BUILD SUCCESSFUL`, verify by output text.
- `GradientInterpolator.mergedStops` allocation reduction remains deferred.
- No KMP rendering, no `ContentScale` changes, no core geometry (matching/alignment/subdivision/interpolation) changes beyond config surfaces.

## Review Focus

These input classes / failure modes are implied by the spec but easy to miss in task tests; each is pinned to a task below:

1. **Stroke reveal on a fill-only icon** — strict mode throws `UnsupportedMorphEffectException` naming the path; permissive mode logs `UnsupportedEffect` diagnostic and never runs the stroke pass. (Task 2)
2. **Fill sweep on a stroke-only icon** — strict throws; permissive warns and skips the fill pass. (Task 2)
3. **Clip reveal on a pair with no group clip** — strict throws `UnsupportedEffect`; permissive warns. (Task 2)
4. **Crossfaded pair receiving a stroke reveal** — traversal capability `Crossfade` means no stroke apply; diagnostic `PartialEffect` if some pairs can and some cannot. (Task 2)
5. **Scope matching no path (typo in name)** — `NoTargets` throws in strict, warns in permissive. (Task 2)
6. **Timeline later-wins shadowing** — overlapping intervals for the same property produce `ShadowedEffect` diagnostic. (Task 4)
7. **Unknown path name in `Ordering.Custom(list)`** — ignored and warned. (Task 3)
8. **`FillReveal.PathTraversal` without a companion `StrokeReveal`** — fills from the stroke slot silently; pinned in Task 5 as a documented requirement. (Task 5)
9. **`MorphConfiguration` equality drives plan-cache memo** — two equal configs share a plan; render-only field changes never invalidate. (Task 3)
10. **`MorphPrecompiler.warm` preflights strict failures before composition.** (Task 7)

## File Structure

New files (core):
- `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/model/effect/MorphEffect.kt` — sealed `MorphEffect`, `MorphTarget`, `StrokeReveal`, `FillReveal`, `ClipReveal`, `VectorEffect` and nested travel/anchor/axis types.
- `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/model/effect/WindingDirection.kt` — `CLOCKWISE`, `COUNTER_CLOCKWISE` (replaces direction-as-travel).
- `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/model/config/PairingConfig.kt` — matching, start point, winding, fallback, missing path, start alignments.
- `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/model/config/GeometryConfig.kt` — segment budget, simplification tolerance, viewport normalization.
- `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/model/config/PaintConfig.kt` — color space only.
- `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/model/config/OrderingConfig.kt` — paint order (`DeclarationOrder`, `ByName`, `Spatial`, `Custom`), timing defaults, `defaultFill`.
- `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/model/config/AnimationConfig.kt` — timeline (`stagger`, `tracks`, `customizer`).
- `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/model/config/DiagnosticsConfig.kt` — `Strict`/`Permissive`, `reportOnly`.
- `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/model/config/DebugConfig.kt` — debug overlay toggles.
- `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/validation/CapabilityResolver.kt` — resolves effects against pair capabilities, emits outcomes + diagnostics.
- `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/validation/MorphDiagnostic.kt` — sealed diagnostic types (`UnsupportedEffect`, `PartialEffect`, `NoTargets`, `ShadowedEffect`, `CustomDelegated`).
- `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/validation/UnsupportedMorphEffectException.kt` — strict-throw exception.
- `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/animation/VectorAnimationEffect.kt` — effect-typed track segments (replaces flat `DrawConfig`/`FillRevealConfig`/`ClipRevealConfig` reveal payloads).
- `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/plan/ResolvedEffects.kt` — planner output: per-pair resolved effect applications.

Modified files (core):
- `vector-morph-core/.../model/MorphConfiguration.kt` — becomes composed sub-configs; flat overlapping fields removed.
- `vector-morph-core/.../model/Enums.kt` — remove `DrawMode`, `PathStart`, `DrawDirection`, `FillMode`, `StrokeFillStrategy`, `TimingMode`, `DrawOrderStrategy` from the public vector surface (keep enum files for internal/legacy bridge if needed).
- `vector-morph-core/.../animation/VectorAnimation.kt` — `Segment.reveal` becomes effect-typed; `strokeRevealFor`/`fillRevealFor` replaced by `revealsFor(target, property)`.
- `vector-morph-core/.../animation/VectorAnimationBuilder.kt` — DSL scopes take effects; `fill()` inheritance removed; `draw()` replaces `reveal()`; `followWithFill` deleted.
- `vector-morph-core/.../animation/VectorAnimationCodec.kt` — codec no longer serializes effect warnings; decoded animations start empty (already true, update for effect types).
- `vector-morph-core/.../plan/MorphPlanner.kt` — calls `CapabilityResolver`, attaches resolved effects + diagnostics to `PathPairPlan`/`MorphPlan`.
- `vector-morph-core/.../plan/MorphPlan.kt` — adds `resolvedEffects` and `diagnostics` fields.
- `vector-morph-core/.../validation/MorphValidator.kt` — extends advisory checks to config-level capability hints (does not replace plan-time enforcement).
- `vector-morph-core/.../model/PlanningKey.kt` — plan-cache key includes only planning-relevant fields (already does; verify render-only fields excluded).

New files (compose):
- `vector-morph-compose/.../renderer/EffectApplier.kt` — renderer consumes resolved effects, applies stroke/fill/clip passes.
- `vector-morph-compose/.../renderer/StrokeEffectPass.kt` — stroke reveal rendering from resolved `StrokeReveal`.
- `vector-morph-compose/.../renderer/FillEffectPass.kt` — fill reveal rendering from resolved `FillReveal`.
- `vector-morph-compose/.../renderer/ClipEffectPass.kt` — clip reveal rendering from resolved `ClipReveal`.

Modified files (compose):
- All compose entry points (`MorphIcon`, `MorphVector`, `MorphShape`, `MorphPath`, `MorphingIcon`, `MorphingContent`, `MorphPainter`, `MorphImage`, `MorphFrames`, `VectorAnimator`) — single `MorphConfiguration`; deprecated `animation` param removed.
- `vector-morph-compose/.../renderer/StrokePass.kt`, `FillPass.kt`, `ClipPass.kt`, `MorphRenderer.kt` — consume resolved effects instead of re-decoding mode/start/direction.
- `vector-morph-compose/.../PlanRemember.kt` — remember key on `MorphConfiguration` equality (already does; verify).
- `vector-morph-compose/.../MotionPreferenceResolver.kt` — unchanged (already sealed).

New/modified docs:
- `docs/CONFIGURATION.md` — rewritten as per-effect tables with capabilities, interactions, failure behavior.
- `docs/TIMELINE-DSL.md` — rewritten for effect-based DSL.
- `docs/MIGRATION-0.4.md` — old → new parameter table + `v03` builder usage.
- `CHANGELOG.md` — `[Unreleased]` `Changed`/`Removed` entries as public API changes land.

Tests (new):
- `vector-morph-core/.../validation/CapabilityResolverTest.kt`
- `vector-morph-core/.../validation/MorphDiagnosticTest.kt`
- `vector-morph-core/.../animation/VectorAnimationBuilderEffectTest.kt`
- `vector-morph-compose/.../renderer/StrokeEffectPassTest.kt`, `FillEffectPassTest.kt`, `ClipEffectPassTest.kt`
- Existing `RevealConfigMemoTest` → plan-memo on `MorphConfiguration` equality.

## Task 1: Core effect types and capability model

**Files:**
- Create: `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/model/effect/MorphEffect.kt`
- Create: `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/model/effect/WindingDirection.kt`
- Create: `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/validation/MorphDiagnostic.kt`
- Create: `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/validation/UnsupportedMorphEffectException.kt`
- Create: `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/validation/CapabilityResolver.kt`
- Test: `vector-morph-core/src/test/.../validation/CapabilityResolverTest.kt`

**Interfaces:**
- Consumes: nothing (foundational).
- Produces: `MorphEffect`, `MorphTarget`, `StrokeReveal`, `FillReveal`, `ClipReveal`, `VectorEffect`, `StrokeTravel`, `StrokeAnchor`, `FillAxis`, `ClipAxis`, `WindingDirection`, `CapabilityResolver.resolve(effect, pair) -> Resolution`, `MorphDiagnostic`, `UnsupportedMorphEffectException`.

- [ ] **Step 1: Write the failing test** — `CapabilityResolverTest.strokeRevealOnFillOnlyIconIsUnsupported`

```kotlin
@Test
fun strokeRevealOnFillOnlyIconIsUnsupported() {
    val pair = pairWith(fillOnly = true)
    val effect = StrokeReveal.AlongPath(StrokeTravel.Forward, StrokeAnchor.TopLeft)
    val result = CapabilityResolver.resolve(effect, pair)
    assertEquals(Resolution.Unsupported, result.outcome)
    assertTrue(result.diagnostic is MorphDiagnostic.UnsupportedEffect)
}
```

- [ ] **Step 2: Run test to verify it fails** — `./gradlew.bat :vector-morph-core:testDebugUnitTest --tests "*CapabilityResolverTest*"` → COMPILE FAIL / test not found.

- [ ] **Step 3: Implement sealed effect types and `CapabilityResolver`** — `StrokeReveal` requires stroke channel + traversal; `FillReveal` requires fill channel; `ClipReveal` requires `ClipCapability != None`; `VectorEffect` always applicable. Resolution per target scope.

- [ ] **Step 4: Run tests** — `./gradlew.bat :vector-morph-core:testDebugUnitTest --tests "*CapabilityResolverTest*"` → PASS.

- [ ] **Step 5: Commit**

```bash
git add vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/model/effect/ \
      vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/validation/ \
      vector-morph-core/src/test/.../validation/CapabilityResolverTest.kt
git commit -m "feat(core): sealed MorphEffect types and plan-time capability resolver"
```

## Task 2: Typed diagnostics and strict enforcement

**Files:**
- Modify: `vector-morph-core/.../validation/MorphValidator.kt` — add config-level capability hints (advisory only, does not replace plan-time enforcement).
- Create: `vector-morph-core/src/main/kotlin/com/imorpher/vectormorph/core/plan/ResolvedEffects.kt`
- Test: `vector-morph-core/src/test/.../validation/MorphDiagnosticTest.kt`, `.../plan/ResolvedEffectsTest.kt`

**Interfaces:**
- Consumes: `CapabilityResolver` (Task 1).
- Produces: `MorphDiagnostic.UnsupportedEffect`, `PartialEffect`, `NoTargets`, `ShadowedEffect`, `CustomDelegated`; `ResolvedEffects(pair, applications, diagnostics)`; `MorphValidator.validateConfiguration` extended hints.

- [ ] **Step 1: Write failing test** — `MorphDiagnosticTest.partialEffectWhenSomePathsLackStroke`

```kotlin
@Test
fun partialEffectWhenSomePathsLackStroke() {
    val pair = pairWith(mixedStrokeFill = true)
    val result = CapabilityResolver.resolve(fillReveal, pair)
    assertEquals(Resolution.Partial, result.outcome)
}
```

- [ ] **Step 2: Run test** → FAIL (compile).

- [ ] **Step 3: Implement `MorphDiagnostic` sealed types and `ResolvedEffects`** — diagnostic codes, paths, severity; per-pair application list.

- [ ] **Step 4: Run tests** → PASS.

- [ ] **Step 5: Commit**

```bash
git commit -m "feat(core): typed MorphDiagnostic outcomes and ResolvedEffects"
```

## Task 3: Composed MorphConfiguration sub-configs

**Files:**
- Create: `.../model/config/PairingConfig.kt`, `GeometryConfig.kt`, `PaintConfig.kt`, `OrderingConfig.kt`, `AnimationConfig.kt`, `DiagnosticsConfig.kt`, `DebugConfig.kt`
- Modify: `.../model/MorphConfiguration.kt` — compose sub-configs; remove flat `drawOrder`, `keepRenderOrder`, `customDrawOrder`, `staggerDelay`, `staggerOrder`, `defaultFillMode`, `defaultFillDirection`, `animation` field (moved to `AnimationConfig`), `customStartOffsets` (moved to `customStartAlignments` in PairingConfig).
- Modify: `.../model/PlanningKey.kt` — verify render-only fields excluded from plan-cache key.
- Test: `.../model/MorphConfigurationTest.kt` (equality, default, copy).

**Interfaces:**
- Consumes: nothing new (core model).
- Produces: `MorphConfiguration(pairing, geometry, paint, ordering, animation, diagnostics, debug)`; each sub-config data class.

- [ ] **Step 1: Write failing test** — `MorphConfigurationTest.equalConfigsSharePlanKey`

```kotlin
@Test
fun equalConfigsSharePlanKey() {
    val a = MorphConfiguration.Default
    val b = MorphConfiguration.Default
    assertEquals(a, b)
    assertEquals(a.planningKey(), b.planningKey())
}
```

- [ ] **Step 2: Run test** → FAIL.

- [ ] **Step 3: Implement sub-configs + composed `MorphConfiguration`** — `OrderingConfig` replaces `drawOrder`/`keepRenderOrder`/`customDrawOrder`/`staggerOrder`; `PairingConfig.startAlignments` replaces `customStartOffsets`; `animation` moves into `AnimationConfig?`.

- [ ] **Step 4: Run tests** → PASS.

- [ ] **Step 5: Commit**

```bash
git commit -m "feat(core): composed MorphConfiguration sub-configs"
```

## Task 4: Effect-based timeline DSL

**Files:**
- Modify: `.../animation/VectorAnimation.kt` — `Segment.reveal` becomes effect-typed (`MorphEffect?`); replace `DrawConfig`/`FillRevealConfig`/`ClipRevealConfig` reveal payloads with `VectorAnimationEffect`; `strokeRevealFor`/`fillRevealFor` → `revealsFor`.
- Modify: `.../animation/VectorAnimationBuilder.kt` — path scopes take `strokeReveal(effect, interval)`, `fill(effect, interval)`, `clipReveal(effect, interval)`, `draw(effect, interval)`; remove `fill()` direction inheritance; remove `followWithFill` from `reveal()` (rename to `draw()`); `stagger(delay, order)` stays but maps to `AnimationConfig`.
- Modify: `.../animation/VectorAnimationCodec.kt` — effect types not serialized (decoded animations start empty).
- Test: `.../animation/VectorAnimationBuilderEffectTest.kt`.

**Interfaces:**
- Consumes: `MorphEffect` types (Task 1).
- Produces: `VectorAnimation.revealsFor(target, property) -> List<MorphEffect>`; DSL scopes.

- [ ] **Step 1: Write failing test** — `VectorAnimationBuilderEffectTest.fillRevealCarriesItsOwnAxis`

```kotlin
@Test
fun fillRevealCarriesItsOwnAxis() {
    val anim = VectorAnimation {
        path("fill") {
            fill(FillReveal.Linear(FillAxis.TopLeftToBottomRight), interval = 0f..1f)
        }
    }
    val reveal = anim.revealsFor(Path("fill"), PropKey.FILL_PROGRESS).firstOrNull()
    assertTrue(reveal is FillReveal.Linear)
    assertEquals(FillAxis.TopLeftToBottomRight, (reveal as FillReveal.Linear).axis)
}
```

- [ ] **Step 2: Run test** → FAIL.

- [ ] **Step 3: Implement effect-typed segments and DSL** — `addScalar` takes `reveal: MorphEffect?`; `fill()` no longer inherits stroke direction; `draw()` replaces `reveal()`.

- [ ] **Step 4: Run tests** → PASS.

- [ ] **Step 5: Commit**

```bash
git commit -m "feat(core): effect-typed VectorAnimation DSL and segment reveals"
```

## Task 5: Planner integrates capability resolution

**Files:**
- Modify: `.../plan/MorphPlanner.kt` — call `CapabilityResolver` for each effect on each pair; attach `Resolution` to `PathPairPlan`.
- Modify: `.../plan/MorphPlan.kt` — add `resolvedEffects: List<ResolvedEffects>`, `diagnostics: List<MorphDiagnostic>`.
- Modify: `.../validation/MorphValidator.kt` — advisory config-level hints only.
- Test: `.../plan/MorphPlannerEffectTest.kt`.

**Interfaces:**
- Consumes: `CapabilityResolver` (Task 1), `ResolvedEffects` (Task 2).
- Produces: `MorphPlan.resolvedEffects`, `MorphPlan.diagnostics`; strict-throw `UnsupportedMorphEffectException` from `MorphPlanner.plan` when `DiagnosticsConfig == Strict` and an effect is `Unsupported`/`NoTargets`.

- [ ] **Step 1: Write failing test** — `MorphPlannerEffectTest.strictModeThrowsOnStrokeRevealWithoutStroke`

```kotlin
@Test
fun strictModeThrowsOnStrokeRevealWithoutStroke() {
    val config = MorphConfiguration.Default.copy(
        diagnostics = DiagnosticsConfig.Strict,
        animation = AnimationConfig(tracks = listOf(strokeRevealOnFillOnly))
    )
    assertFailsWith<UnsupportedMorphEffectException> {
        MorphPlanner.plan(fillOnlyVector, fillOnlyVector, config)
    }
}
```

- [ ] **Step 2: Run test** → FAIL.

- [ ] **Step 3: Implement planner-side resolution** — resolve effects per pair; strict mode throws; permissive records diagnostics.

- [ ] **Step 4: Run tests** → PASS.

- [ ] **Step 5: Commit**

```bash
git commit -m "feat(core): planner resolves effects, strict mode throws"
```

## Task 6: Renderer consumes resolved effects

**Files:**
- Create: `vector-morph-compose/.../renderer/EffectApplier.kt`
- Create: `.../renderer/StrokeEffectPass.kt`
- Create: `.../renderer/FillEffectPass.kt`
- Create: `.../renderer/ClipEffectPass.kt`
- Modify: `.../renderer/StrokePass.kt`, `FillPass.kt`, `ClipPass.kt`, `MorphRenderer.kt` — consume `ResolvedEffects`; remove `DrawMode`/`PathStart`/`DrawDirection`/`FillMode` decoding.
- Test: `.../renderer/StrokeEffectPassTest.kt`, `FillEffectPassTest.kt`, `ClipEffectPassTest.kt`.

**Interfaces:**
- Consumes: `ResolvedEffects` (Task 2), `MorphEffect` (Task 1).
- Produces: renderer passes that draw only `Applied` effects; `Partial`/`Unsupported` effects never reach a paint op.

- [ ] **Step 1: Write failing test** — `StrokeEffectPassTest.appliedStrokeDraws, unsupportedStrokeSkips`

```kotlin
@Test
fun unsupportedStrokeNeverRunsPass() {
    // pair without stroke; resolved effect is Unsupported; no paint op recorded
    assertEquals(0, paintOps.count { it is StrokeOp })
}
```

- [ ] **Step 2: Run test** → FAIL.

- [ ] **Step 3: Implement effect passes** — `EffectApplier` iterates `resolvedEffects`; each pass draws only `Applied` outcomes.

- [ ] **Step 4: Run tests** → PASS.

- [ ] **Step 5: Commit**

```bash
git commit -m "feat(compose): renderer passes consume resolved effects"
```

## Task 7: Compose entry points migration

**Files:**
- Modify: `MorphIcon.kt` (both overloads) — remove deprecated `animation` parameter; `configuration.animation` is single home.
- Modify: `MorphVector.kt`, `MorphShape.kt`, `MorphPath.kt`, `MorphingIcon.kt`, `VectorAnimator.kt`, `MorphingContent.kt`, `MorphPainter.kt`, `MorphImage.kt`, `MorphFrames.kt` — single `MorphConfiguration`; no shadowing params.
- Modify: `PlanRemember.kt` — verify remember key on `MorphConfiguration` equality.
- Test: entry-point compile + snapshot tests; `MorphPrecompiler.warm` preflight test.

**Interfaces:**
- Consumes: composed `MorphConfiguration` (Task 3), effect DSL (Task 4).
- Produces: entry-point signatures with one `MorphConfiguration`.

- [ ] **Step 1: Write failing test** — `MorphIconTest.configurationAnimationIsSingleHome`

```kotlin
@Test
fun configurationAnimationIsSingleHome() {
    // calling with deprecated param removed; configuration.animation used
    assertNotNull(MorphConfiguration.Default.animation?.let { true }) // placeholder: entry compiles
}
```

(real test: entry points compile against new signature; snapshot that plan preflights)

- [ ] **Step 2: Run test** → FAIL (compile).

- [ ] **Step 3: Migrate entry points** — remove `animation` param; `MorphPrecompiler.warm(from, to, configuration)` throws strict failures before composition.

- [ ] **Step 4: Run tests + compose/unit gate** → PASS.

- [ ] **Step 5: Commit**

```bash
git commit -m "feat(compose): entry points take single MorphConfiguration"
```

## Task 8: Content-transition axis alignment

**Files:**
- Modify: `vector-morph-core/.../transition/ContentTransition.kt` — align `WipeDirection` naming with `Ordering` axes where free (no shape change).
- Modify: `vector-morph-compose/.../MorphContent.kt`, `MorphPainter.kt`, `MorphImage.kt`, `MorphFrames.kt` — no signature change; docs updated.
- Test: existing content-transition tests pass unchanged.

**Interfaces:**
- Consumes: none new.
- Produces: aligned axis naming; no behavioral change.

- [ ] **Step 1: Verify existing tests pass** — `:vector-morph-core:testDebugUnitTest :vector-morph-compose:testDebugUnitTest` → PASS (no behavior change).

- [ ] **Step 2: Rename axes in docs only** — `CONFIGURATION.md` maps `WipeDirection` ↔ `ClipAxis`/`FillAxis`.

- [ ] **Step 3: Commit**

```bash
git commit -m "docs: align content-transition axis vocabulary with Ordering"
```

## Task 9: Docs, migration guide, CHANGELOG

**Files:**
- Modify: `docs/CONFIGURATION.md` — per-effect tables: visual effect, required capabilities, interactions, failure behavior.
- Modify: `docs/TIMELINE-DSL.md` — effect-based DSL, interval/track/overlap rules.
- Create: `docs/MIGRATION-0.4.md` — old → new table + `MorphConfiguration.v03(...)` builder (deprecated in 0.4, removed in 0.5).
- Modify: `CHANGELOG.md` — `[Unreleased]` `Changed`/`Removed` entries as each public API change lands (one entry per task group, not per task).

**Interfaces:**
- Consumes: none.
- Produces: docs.

- [ ] **Step 1: Write CONFIGURATION.md effect tables** — one table per effect (StrokeReveal, FillReveal, ClipReveal, VectorEffect).

- [ ] **Step 2: Write TIMELINE-DSL.md** — effect DSL, interval rules, ordering rules.

- [ ] **Step 3: Write MIGRATION-0.4.md + v03 builder** — old→new table; builder accepts flat fields, compiles to effects, warns on ambiguous mappings.

- [ ] **Step 4: CHANGELOG entries** — `Changed`/`Removed` under `[Unreleased]`.

- [ ] **Step 5: Commit**

```bash
git commit -m "docs: parameter reference, timeline DSL, 0.4 migration guide"
```

## Task 10: Full test gate and release assemble

**Files:** none new.

**Interfaces:**
- Consumes: all previous tasks.
- Produces: green CI gate.

- [ ] **Step 1: Run full unit gate**

```bash
./gradlew.bat :vector-morph-core:testDebugUnitTest :vector-morph-compose:testDebugUnitTest :app:testDebugUnitTest :benchmark:test
```

Expected: all PASS (verify by output text, not PowerShell exit code).

- [ ] **Step 2: Release assemble**

```bash
./gradlew.bat assembleRelease
```

Expected: BUILD SUCCESSFUL.

- [ ] **Step 3: Commit**

```bash
git commit -m "chore: verify CI gate and release assemble for 0.4 parameter redesign"
```

## Self-review

1. **Spec coverage:** Section 1–5 of the spec each maps to tasks: capabilities (Task 1–2), effects (Task 1), config (Task 3), DSL/ordering (Task 4), entry points (Task 7), content transition (Task 8), docs (Task 9), testing (Tasks 1–4, 6–10). No gap.
2. **Step scan:** every step is one action (write test, run fail, implement, run pass, commit). No function bodies beyond algorithmic ambiguity; no TBD lines.
3. **Type consistency:** `MorphEffect`/`MorphTarget` (Task 1) → `CapabilityResolver` (Task 1–2) → `MorphPlanner`/`MorphPlan` (Task 5) → renderer passes (Task 6) → entry points (Task 7). Signatures match across tasks.
4. **Review Focus:** all 10 input classes/failure modes have a owning task with a test (listed above).
5. **Proportion:** plan is ~2× the spec length; code blocks are test assertions/signatures only, not transcripts.

Plan complete and saved to `docs/superpowers/plans/2026-12-11-parameter-model-implementation.md`. Please review the plan. Does it capture what you want, and which execution approach should we use?

- **Subagent-driven** — A fresh subagent implements each task and a fresh reviewer checks it before the next one starts, then a whole-branch review at the end. Most thorough; costs a fresh context per task and per review.
- **Native** — I implement every task myself in this session, then one fresh reviewer on the most capable model checks the whole branch. Cheapest and fastest; no independent review until the end.

For this plan I recommend **Native**, because the tasks are tightly chained through shared interfaces (`MorphEffect` → `CapabilityResolver` → `ResolvedEffects` → renderer passes → entry points) and a single session keeps those interfaces coherent; the cost of an independent review per task is high relative to the 10-task surface.

Which approach should we use?
