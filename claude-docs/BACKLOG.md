# Backlog — deferred, agreed-to work

Items consciously deferred, with the reason and enough context to pick them up cold. Newest section first.
Not a wish-list: everything here was looked at, judged worth doing, and postponed for a stated reason.
When an item lands, delete it here and record it in `REFACTOR-LOG.md`.

> **Numbering continues from the highest ID ever issued — it does not restart, and an ID is never reused.**
> A gap in this file means an item landed or was dropped, not that the counter reset; most IDs ever issued have
> no entry here any more, and some are still cited by name elsewhere in the repo, so reusing one silently
> repoints someone else's citation at the wrong item. `git log -S'B<n> —' -- claude-docs/BACKLOG.md` recovers
> what any past ID meant, and is also how to find the highest one rather than trusting a number written here.

Add the next item under a dated section, starting at **B70**.

> **FOUR IDS WERE REUSED, and they have been repaired — 2026-10-24.** The 2026-10-20 section issued B49, B50
> and B51, all three of which the 2026-10-16 and 2026-10-17 sections already held, and B38 named two unrelated
> items at once. The cause is structural and still present: **the sections are not in date order** — 2026-10-12,
> -16 and -17 sit *below* 2026-09-11 — so reading down the file for the highest ID finds 2026-10-11 and misses
> three later passes entirely. The three 2026-10-20 entries were renumbered (install4j → **B54**, the font-family
> picker → **B55**, the Java-executable path → **B56**), because they were the later issue and nothing outside
> this file cited them — checked across `claude-docs/`, `.claude/` and every module `CLAUDE.md`. Use
> `grep -n '^### B' claude-docs/BACKLOG.md` rather than reading down the file, and take the highest number it
> prints.

**B49 is issued and gone** — the homepage's Quasar toolchain capping below the `quasar` CVE fix, closed
2026-10-24 by the webpack → `@quasar/app-vite` migration; its one unresolved question (why `cardImage`,
`styleTop` and `hoverOver` did not resolve in the prototype's build) was `build.vueOptionsAPI` defaulting to
false. **B38 is issued and gone** — the homepage's eslint 8 island, closed 2026-10-24 in the same branch; note
the header below already listed a *different* B38, the Qodana work, which is the collision described above.
**B53 is issued and gone** — `quasar dev` dying on `process is not defined`, closed
2026-10-23 together with the production half of the same defect (`vueRouterMode` silently ignored); see
`REFACTOR-LOG.md`. **B47 is issued and gone** — `resolve-version`'s `branch` mode carrying a branch's slashes into the
version it outputs, closed 2026-10-16 in the same pass that found it; see `REFACTOR-LOG.md`. **B36 is issued and gone** — Sinytra Connector as a boot strategy, dropped 2026-09-12 when the
per-line axis made the shim cost a whole Minecraft line and the placeholder was redirected to Fabric instead;
see `REFACTOR-LOG.md`. **B39 and B40 are issued and gone** — the Qodana work, closed
2026-09-21; B40 deliberately *not* by the baseline it proposed, see `REFACTOR-LOG.md`. (That pass closed a
B38 as well; the B38 this file carried until 2026-10-24 was a second, unrelated item under the same number.)

## 2026-12-05 — from the dependency update (`claude-deps`)

### B60 — the i18n4k plugin will fail the build on Gradle 10: deferred until the first 10.0 RC, Griefed's option c

**What:** `./gradlew help --warning-mode all` reports two Gradle deprecations, both from plugins rather than our
build logic (`-Dorg.gradle.deprecation.trace=true` gives the frames):
- `Project.getProperties`, "will fail with an error in Gradle 10", from the i18n4k plugin
  (`I18n4kPlugin.addGeneratedSourcesDirectoryToSourceSets` and `addGeneratedLanguageFilesDirectoryToResources`),
  which `-api` and `-plugin-example` apply.
- `Configuration.setVisible(boolean)`, "scheduled to be removed in Gradle 11", from Kover (`PrepareKover`) and
  Dokka (`gradleUtils.kt`).

**Why it waited:** nothing here can fix it. i18n4k 0.11.2, Kover 0.9.11 and Dokka 2.3.0 are each the newest release,
and Gradle 9.9.3 is current, with no 10.x build published (2026-12-05). Both deprecations are on `develop` as well.

**Unblocks when:** an i18n4k release stops calling `Project.getProperties`. Check it before the Gradle 10 wrapper
bump: run that bump with `--warning-mode fail`, or read `--warning-mode all`, so the plugin is not first noticed
as a failed build.

**Analysed 2026-12-14 — deferred, with a deadline.** The evidence comes from the plugin's own sources jar
(`i18n4k-gradle-plugin-0.11.2-sources.jar`, already in the Gradle cache).
- **The call:** `I18n4kPlugin.addGeneratedSourcesDirectoryToSourceSets` and `addGeneratedLanguageFilesDirectoryToResources`
  each read `project.properties["sourceSets"] as SourceSetContainer`, and only in their `GenerationTargetPlatform.JVM`
  branch. The other branches find the source set through `KotlinProjectExtension`, which is not deprecated. Gradle's API
  documentation says `Project.getProperties` "will be removed in Gradle 10.0.0", so applying the plugin to a Kotlin/JVM
  project then fails.
- **No setting avoids it.** The plugin detects the platform and runs both methods inside `apply()`, before any
  `i18n4k {}` block in a build script is evaluated, and it detects JVM for every `kotlin("jvm")` project. Both modules
  take that branch: `-api`, which has no block, and `-plugin-example`, whose `generationTargetPlatform = JVM` therefore
  changes nothing about the wiring.
- **What it generates here:** one `build/generated/sources/i18n4k/Translations.kt` (5,306 lines) with the bundle and an
  embedded `MessagesProvider` per locale (`en_GB`, `pt_BR`, `zn_GB`). The generated resources directory stays empty.
- **Upstream:** 0.11.2 is still the newest release (Gradle Plugin Portal, klibs.io), and no issue about this was found.
  The fix is one line in each method: `project.extensions.getByType(SourceSetContainer::class.java)`.
- **Gradle:** 9.9.4 is current (2026-12-10; the wrapper's 9.9.3 is left for Renovate). No 10.0 release candidate exists,
  but a 10.0.0 nightly does (2026-12-13). Griefed declined a run against it, so the Gradle 10 failure is read from the
  source rather than observed.
- **Options weighed:**
  - Upgrade: no release carries a fix.
  - Upstream fix: the two-line change above, as an issue or a PR to `comahe-de/i18n4k`. Posting it is Griefed's call.
  - Replace the plugin with a `build-logic` convention that calls `i18n4k-generator` directly for the JVM target: generate,
    add the directory to `main`, make compilation depend on it. That is the plugin's whole job in this build; it is
    feasible, but it keeps a copy of upstream logic.
  - Fork: heavier than replacing, for the same result.
- **Recommendation: defer, report upstream now.** The failure will be loud, not silent: Gradle 10 removes the method, so
  the wrapper bump's own build fails at configuration, and nothing on 9.x is affected. Reporting it now gives an upstream
  release the most time.
- **Deadline:** the first Gradle 10.0 release candidate, when `https://services.gradle.org/versions/release-candidate`
  names a 10.x. By then either an i18n4k release carries the fix, or the `build-logic` replacement lands, before the
  wrapper moves.
- **The build test that goes with either fix:** a unit test in `-api` that resolves one message key through the
  generated `Translations` under `en_GB` and under `pt_BR` and gets the two different texts. That fails if generation
  stops, drops a locale or leaves the main source set. `-api` cannot compile without the generated object, so packaging
  follows from the main classes.

**Decided by Griefed, 2026-12-14 — option c: keep the plugin, report nothing, migrate at the trigger.**
- No upstream issue, pull request or contact with the i18n4k maintainers. No Gradle upgrade to experiment, and no
  replacement written before the trigger.
- **Trigger:** the first Gradle 10 release candidate, when `https://services.gradle.org/versions/release-candidate` names
  a 10.x, or a Renovate pull request moving the wrapper to 10.x, whichever comes first. Do this before that wrapper bump
  is merged.
- **Migration checklist, in order:**
  1. Look for an i18n4k release after 0.11.2. If its `I18n4kPlugin` (sources jar) no longer calls
     `Project.getProperties`, bump `i18n4k` in `gradle/libs.versions.toml`, run `./gradlew help --warning-mode all` to
     confirm the deprecation is gone, and go to step 8.
  2. Otherwise write the translation test first: in `-api`, one message key through the generated `Translations` under
     `en_GB` and under `pt_BR`, two different texts. Keep a copy of today's generated
     `build/generated/sources/i18n4k/Translations.kt` from both `-api` and `-plugin-example` for step 6.
  3. Add `de.comahe.i18n4k:i18n4k-generator` at the `i18n4k` catalog version to build-logic's dependencies.
  4. Write a `serverpackcreator.i18n4k-conventions` plugin in build-logic: a cacheable task that runs the generator over
     `src/main/i18n/*.properties` into `build/generated/sources/i18n4k`, that directory added to the `main` Kotlin source
     set, and `compileKotlin` (and Dokka's source collection) depending on the task.
  5. Carry over what the plugin is told today: `-api` uses its defaults, `-plugin-example` sets
     `generationTargetPlatform = JVM`. Read the generator's defaults (source-code locale, package name) from the 0.11.2
     sources jar rather than guessing them.
  6. Apply the convention in place of `alias(libs.plugins.i18n4k)` in both modules, and compare the newly generated
     `Translations.kt` with the copies from step 2. They must be identical.
  7. Remove the `i18n4k` plugin alias from the catalog's `[plugins]`; keep `i18n4kCore` and `i18n4kCoreJvm`, which are
     the runtime.
  8. Run `./gradlew help --warning-mode fail`, the translation test, and the full build, excluding the frontend, before
     moving the wrapper to 10.x in its own commit.
- **Do not** keep both the plugin and the convention: two generators would write the same `Translations` object.
