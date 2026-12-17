# IMorpher 0.5.0 Tutorials

Authoritative walkthroughs for **IMorpher 0.5.0** — every example compiles against the
0.5.0 public API. There are no migration shims, no `v03` builder, no `DrawOrderStrategy`,
no `MorphDebugOptions`, and no legacy reveal knobs anywhere here.

| Tutorial | What it covers |
| --- | --- |
| [animation.md](animation.md) | State-driven icons, manual progress, keyframed timelines, staggered reveals, fill/clip reveals, tween vs spring vs custom easings. |
| [performance.md](performance.md) | Caching, precompilation, segment budgets, trim, `remember`-stable definitions, what to measure and what to avoid. |
| [stability.md](stability.md) | Strict vs Permissive diagnostics, validation categories, fallback selection, custom-order hygiene, debug overlays, crash-proof custom callbacks. |

Each tutorial has copy-pasteable, compilable snippets plus a "best results" checklist. Pair them with
[docs/CONFIGURATION.md](../docs/CONFIGURATION.md) (parameter reference),
[docs/TIMELINE-DSL.md](../docs/TIMELINE-DSL.md) (the `VectorAnimation { … }` DSL), and
[docs/DIAGNOSTICS.md](../docs/DIAGNOSTICS.md) (reports and validation).

## Assumed setup

```toml
# gradle/libs.versions.toml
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

All snippets assume an enabled Kotlin Compose compiler plugin and stable `ImageVector`
values (top-level or `remember`d) so plan caching works.
