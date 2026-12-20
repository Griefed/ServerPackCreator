---
description: Where build declarations live and the landmines that protect them — repositories, the version catalog, plugin markers, Boot's BOM, publishing scope
paths:
  - "**/build.gradle.kts"
  - "settings.gradle.kts"
  - "build-logic/**"
  - "gradle/*.toml"
  - "gradle/wrapper/**"
---

# Build layout (durable — where things are declared)

Moved out of the root `CLAUDE.md` on 2026-08-21: this only matters when editing a build file, and it
was ~3.2k tokens of every session. Contributor-facing companion: `BUILD.md` (the "what"); this file is
the "do not tidy that away, here is what it cost last time".

> **VERIFIED 2026-08-21: `paths:` scoping works — this file loads only when you touch a matching file.**
> Proven by reading `gradle/libs.versions.toml` (matching the `gradle/*.toml` glob below) mid-session and
> watching this file's full contents get injected into context at that moment, having demonstrably not
> been there before. That rules out both known failure modes at once: it does **not** load globally
> ([claude-code#16299](https://github.com/anthropics/claude-code/issues/16299), which is open but either
> fixed or inapplicable on 2.1.239), and it does **not** silently fail to load
> ([#22170](https://github.com/anthropics/claude-code/issues/22170) affects `~/.claude/rules/` only —
> these are project-level, that issue's own workaround).
>
> **The test that proves nothing is a bare `/memory` in a clean session.** A correctly-scoped rule is
> *supposed* to be absent there, so absence looks identical to broken — we ran exactly that test first
> and misread it. Touch a file matching the globs, *then* look.

- **One module has a source set beyond `main`/`test`, and it did not come for free.**
  `serverpackcreator-grinder` declares `benchmark` (`src/benchmark/kotlin`, task
  `:serverpackcreator-grinder:benchmark`) so `StoreWriteBenchmark` — which measures and cannot fail on what
  it measures — stops being collected by `build` and counted as three skipped *tests*. Declared in the
  **module's own build script**, not a convention plugin: a real script can use the version catalog and
  reaches no other module. Three traps if you add a second one:
  - **LANDMINE — every task of type `Test` is pulled into `check` here.** By type: not by name, not by
    group, and with nothing in any build file declaring it — verified by renaming the task, by moving it
    out of the `verification` group, and by removing the Kover block, none of which changed it. So
    "register a `Test` task and simply do not wire it into `check`" **does not work**: the first attempt
    at this did exactly that and `./gradlew build` ran the benchmark anyway. Anything that must stay out
    of `build` has to not be a `Test` task. `StoreWriteBenchmark` is a plain `main` run by a `JavaExec`,
    which is also why it needs no environment-variable gate.
  - **`java-conventions` configures `tasks.test` by name, not `tasks.withType<Test>().configureEach`.** Any
    *other* `Test` task therefore inherits none of `useJUnitPlatform()`, the mockk/ByteBuddy agent `jvmArgs`,
    `TestHome.prepare`, the isolated Preferences node and home, or `testLogging` — and the last is silent:
    a JUnit benchmark ran 3 tests in 10.2 s and printed *nothing*, its output captured to XML and never
    shown. Broadening the convention is the tidier fix and reaches all seven modules plus `-app`, so it is
    a decision to take deliberately rather than as a side effect.
  - **Kover instruments every Kotlin compilation**, so a new source set counts as production code and moves
    the coverage number until it is named in `excludedSourceSets`. Dokka, checked, does *not* adopt it. A
    non-test source set wants its configurations extending `implementation`/`runtimeOnly`, not the test
    ones — otherwise it compiles without the module's own dependencies.
- **build-logic is an included build with a test source set, and the root `check` runs it.**
  `build-logic/src/test/kotlin` (JUnit 5, `libs.kotlinTestJunit5`) holds pins for its **pure functions**.
  `settings.gradle.kts` includes it through `pluginManagement { includeBuild("build-logic") }`, and the root
  `build.gradle.kts` makes `check` depend on `gradle.includedBuild("build-logic").task(":check")`, so `./gradlew build`
  runs them and `./gradlew :build-logic:check` runs them alone. What belongs there, and what still belongs in a
  commit-message measurement, is in *Verifying build logic* at the end of this file — stated once, there.
  - **LANDMINE — never `./gradlew -p build-logic ...`.** `-p` makes build-logic the root, and Gradle reads the daemon's
    JDK criteria from the root's `gradle/gradle-daemon-jvm.properties`, which build-logic has none of; the daemon then
    starts on whatever `JAVA_HOME` says, and on a JDK below the catalog's `java` it fails with *"compiled by a more recent
    version of the Java Runtime (class file version 69.0)"*. An UP-TO-DATE run hides it. `:build-logic:check` from the
    root keeps the root's criteria.
  - **LANDMINE — an included build's plugins put nothing on the root script's classpath but their own.** build-logic put
    every plugin it depended on onto every build script, so the root's versionless `kotlin("jvm")` and
    `id("com.github.jk1.dependency-license-report")` resolved by accident; under `includeBuild` they fail with
    *"Plugin [id: 'org.jetbrains.kotlin.jvm'] was not found"*, even beside a build-logic plugin in the same block. The
    root applies them by `alias(libs.plugins.x)`, and `id("serverpackcreator.java-conventions") apply false` puts
    build-logic's own classes (`BuildVersion`, the licence renderer) on its classpath.
  - **LANDMINE — a test that reads a file outside its own project is UP-TO-DATE when that file changes.**
    `BuildVersionTest` reads `.forgejo/actions/resolve-version/action.yml` to check the action still
    normalises a version the way `BuildVersion` does. Gradle knows nothing about that path, so mutating the
    action left the suite **green** — the guard could never have fired on the one edit it exists to catch.
    `tasks.test { inputs.file(...) }` in `build-logic/build.gradle.kts` is what makes it re-run, and the
    mutation turns it red with the line present. Any guard that reaches across a project boundary needs the
    same declaration; ask what makes its task re-run, not only what it asserts.
  - **LANDMINE — a per-build value in a jar manifest re-runs every downstream test, and hides the landmine
    above.** Every jar's manifest carries `Build-Timestamp` (`java-conventions`, and the four plugin build
    scripts), so until 2026-11-11 `-api`'s jar differed on every invocation — one entry of 931,
    `META-INF/MANIFEST.MF` — and no test task downstream of it was ever UP-TO-DATE or served from the build
    cache. `normalization { runtimeClasspath { metaInf { ignoreAttribute("Build-Timestamp") } } }` in
    `java-conventions` ignores it. It also made the landmine above invisible: `ClientsideReportRendererTest`'s
    guard over `.github/scripts/clientside-verification.js` re-ran on every build *by accident*, and went
    stale-green the moment tests could be UP-TO-DATE — measured, before its `inputs.file` was declared. A new
    attribute that changes per build **or per machine** needs the same `ignoreAttribute`: `Built-By`,
    `Build-Jdk` and `Build-OS` are ignored too, because they differ between a developer's checkout and CI, so a
    cache one filled was useless to the other. Measured by re-running `:serverpackcreator-clientside:test`
    with `-Duser.name=somebody-else` (a different `Built-By` in `-api`'s jar): it re-executed before, and is
    UP-TO-DATE with the four attributes ignored.

- **A plugin module's jar name is decided in `serverpackcreator.plugin-conventions`, and nowhere else.**
  Every plugin jar is `<module>-<version>_experimental.jar`; the convention plugin also owns the
  `pluginArtifact` consumable configuration and its `artifacts { add }`, which stood verbatim in all four
  module build scripts before it existed. The per-plugin **manifest** deliberately stays in each module —
  a plugin's id, class and description are data, not a shared choice, and pulling them in would mean
  passing four properties into a convention plugin to get nothing back.
  - **The name is computed eagerly, not through a provider.** `val experimentalJarName = "${project.name}-${project.version}_experimental.jar"`
    is evaluated at configuration time on purpose: a provider that reads `project` at execution time
    captures a `Project`, which the configuration cache cannot serialize — the same trap the
    `processResources` expansions in each plugin module already carry a comment about. `version` comes
    from `gradle.properties` (`dev`) or `-Pversion=<release>`, so it is never blank and the name never
    degenerates to a bare module name.
  - **Do not move the `_experimental` decision into a workflow.** `release-build.yml` and `devbuild.yml`
    glob `*_experimental.jar` precisely so the artifact has ONE name everywhere — plain in a developer's
    `build/libs` and flagged in the release is the drift this file exists to prevent. Same arrangement,
    same reason, as `misc/build-appimage.sh` owning the AppImages' `_experimental`.
  - **Nothing reads a plugin jar by name.** `ApiPluginsTest` loads whatever jar is in its fixture
    directory and `copyPluginsToApp` copies a configuration, so the rename reached no test and no runtime
    lookup — checked by grepping the repository for the module names before it landed.
- **Repositories are declared once**, in `settings.gradle.kts` under `dependencyResolutionManagement`,
  with `RepositoriesMode.FAIL_ON_PROJECT_REPOS` — a project-level `repositories { }` is a build
  failure, not a silent override. They were previously in 13 places. `build-logic/build.gradle.kts` keeps
  its own because it is a **separate build** and cannot read the root settings; it deliberately does
  **not** list `mavenLocal()`, which used to be first there and let a stale `~/.m2` artifact shadow the
  real one.
- **The foojay toolchain resolver is declared TWICE, with the same version, and both are required.**
  `settings.gradle.kts` and `build-logic/settings.gradle.kts` each name it; the number is not repeated here because it
  goes stale on every bump. build-logic does **not** inherit the root's toolchain repositories (verified as build-logic —
  it fails with *"Toolchain download repositories have not been configured"*), and as an included build its settings
  are evaluated before the root's resolver is on any classpath, so it names the version itself. Bump both together.
- **The daemon's JDK is `gradle/gradle-daemon-jvm.properties`, generated by `./gradlew updateDaemonJvm
  --jvm-version=<java>`; regenerate it in the same commit as a `java` bump.** build-logic compiles to the
  catalog's `java`, so a daemon on an older JDK cannot load it (*"Dependency requires at least JVM runtime
  version 25. This build uses a Java 21 JVM."*). With the file, Gradle starts the daemon on a matching JDK
  whatever `JAVA_HOME` points at, and downloads one through the foojay resolver above when none is
  installed (its `toolchainUrl.*` entries). `JavaReferencesTest` fails while its `toolchainVersion`
  disagrees with the catalog. The Docker build passes `org.gradle.java.installations.auto-download=false`,
  so there the builder image's own JDK has to match instead.
- **Versions live in `gradle/libs.versions.toml`** — `[versions]`, `[libraries]` and `[plugins]`. Do not
  re-add a hardcoded coordinate to a module build file.
- **A build-time-only advisory is fixed where the vulnerable copy resolves, and that is one of three places.**
  Dependabot sees GitHub's resolution of the whole Gradle build, build-logic included, so it alerts on libraries
  that never ship. Find the configuration first: an init script that resolves every configuration of every
  project and every buildscript classpath, reaching build-logic by finalizing its `jar` (the edge described under
  *Verifying build logic*), prints where a coordinate resolves and at which version. Then:
  - **build-logic's plugin classpath** (`runtimeClasspath` and the configurations built from it): a constraint or
    a `platform` on `implementation` in `build-logic/build.gradle.kts`, from a catalog entry under *build-time
    constraints*, which no module depends on;
  - **Dokka's generator classpaths**: a `platform` on `dokkaPlugin`, the declarable root both generator
    resolvers extend (`serverpackcreator.dokka-conventions`);
  - **the Kotlin plugin's `kotlinBouncyCastleConfiguration`**: constraints in `serverpackcreator.kotlin-conventions`,
    which fail the configuration of a module that signs when they no longer reach it (a matcher on a name
    constrains nothing, silently, after a rename). The other two places fail loudly on a rename already.

  Each carries a `because` naming its advisory. Remove one only after resolving without it: on Kotlin 2.5.0 the
  Kotlin plugin's configuration still resolves bcprov 1.84 unconstrained.
  **Plugins are consumed by two different routes, and only one of them works everywhere:**
  - a *real* build script (`build.gradle.kts`, a module's own) uses `plugins { alias(libs.plugins.x) }`;
  - a **precompiled script plugin** (`build-logic/src/main/kotlin/*.gradle.kts`) **cannot** — `alias(...)`
    there fails at `:build-logic:compilePluginsBlocks` with `Unresolved reference: libs`. Verified by
    trying it, not assumed. Those apply a versionless `id("...")`, and the version arrives from the
    plugin **marker** (`<id>:<id>.gradle.plugin:<version>`) that `build-logic/build.gradle.kts` puts on
    its own compile classpath via `libs.plugins.x.marker()`.

    **LANDMINE — the marker route drags the plugin's jar onto build-logic's *compile* classpath, so a
    plugin built with a newer Kotlin than Gradle embeds breaks every task in the build.** `Bump
    install4j to 13` moved `install4j-gradle` to 13.1, whose jar carries Kotlin **2.3.0** metadata.
    Precompiled script plugins compile with **Gradle's embedded** Kotlin — 2.0.x on the wrapper's
    8.14.4 — and `:build-logic:compilePluginsBlocks` refuses to read it: *"binary version of its metadata
    is 2.3.0, expected version is 2.0.0"*. `./gradlew help` fails, so nothing in the build runs at all.
    The catalog's `kotlin` version cannot rescue this: it governs how the **modules** compile, never
    how build logic does.

    **That specific collision is dead as of the Gradle 9.7.1 upgrade — the mechanism is not.** 9.7.1
    embeds Kotlin **2.4.0**, which reads 2.3.0 metadata without complaint; tested by putting the marker
    back and running `:build-logic:compilePluginsBlocks`, which succeeded in 20 s where 8.14.4 failed in 3.
    So do not read the paragraph above as a live failure — read it as what happens whenever a plugin's
    metadata outruns whatever Kotlin the *wrapper's* Gradle embeds, which is a moving target on both
    sides. Check `./gradlew --version` for the embedded figure before assuming a plugin bump is safe.
    The `alias` route stays regardless: it is still correct on its own terms, keeping a jar build-logic
    never needed off build-logic's compile classpath. It is simply no longer load-bearing.

    The fix was neither downgrading the plugin nor upgrading Gradle. install4j is applied by the
    **root build script**, which is a real one and therefore takes `alias(...)` — so the marker came
    off build-logic's classpath and the incompatible jar is never compiled against. Measured: `./gradlew
    help` failed in 3 s before and succeeded in 5 s after, with `install4j` and `media` both still
    registered.

    So the rule is narrower than "markers everywhere", but be careful how it is narrowed: **a plugin
    needs the marker when build-logic needs it at compile time**, which happens two ways — a *precompiled
    script plugin* applies it by versionless `id(...)`, **or** build-logic's own Kotlin source compiles
    against its API. install4j was neither, which is why `alias` works there.

    Both routes are in use. Applied by a precompiled script plugin: `kotlin("jvm")` in
    `kotlin-conventions`, `kotlin("plugin.spring"/"allopen"/"jpa")` in `spring-conventions`, plus
    dokka, dokka-javadoc, kover and the siouan frontend plugin. Needed by *source*:
    `licenseReport` — `build-logic/src/main/kotlin/de/griefed/common/gradle/LicenseAgreementRenderer.kt`
    implements jk1's `ReportRenderer` against `ProjectData`/`ModuleData`.

    **Do not drop `licenseReport`'s marker from build-logic — it was tried and it fails.** The root script
    applies the plugin by `alias`, and a grep of every `id(...)` and `kotlin(...)` call in the precompiled
    script plugins suggests build-logic no longer needs it. It does: dropping the marker fails
    `:build-logic:compileKotlin` with ~10 `Unresolved reference: jk1` / `ReportRenderer` / `ProjectData` errors,
    because the renderer is ordinary build-logic source, not a plugin application. Checking applications alone
    under-reports what build-logic's classpath is for.

    Either route reads this one file, so a plugin's id and version are declared exactly once. Before
    2026-08-16 build-logic depended on plugin *implementation* artifacts under `[libraries]`
    (`kotlinGradlePlugin`, `dokka`, …) while the convention plugins named the plugin *id* — two
    unlinked strings per plugin. Converting to markers is behaviour-preserving; measured, the
    flattened build-logic compile classpath gained only the marker POMs and **lost
    `org.jetbrains.dokka:javadoc-plugin`**, which the `org.jetbrains.dokka-javadoc` marker does not
    depend on. That artifact turned out to be unnecessary: a from-scratch `dokkaJavadocJar` still
    produces 467 files / 356 HTML pages. Check that jar if you touch dokka wiring — `-api`'s javadoc
    is **published to Maven Central**, and the task reports success either way.
  - `settings.gradle.kts` cannot use the catalog in its own `plugins { }` block (it is evaluated
    before the catalog exists), which is why the foojay resolver keeps a literal version there. `build-logic/settings.gradle.kts` points at the same file
  explicitly: build-logic does **not** inherit the root catalog (verified on Gradle 8.14.4 — removing the
  block fails with `Unresolved reference: libs`).
  **Everything Kotlin is ONE `kotlin` entry — keep it that way.** The compiler plugin, the
  allopen/jpa/spring compiler plugins and the stdlib/reflect/test libraries all read `version.ref =
  "kotlin"`. JetBrains versions these together, so a split only ever produces skew: until 2026-08-16
  this was four entries (`kotlin`, `kotlinAllOpen`, `kotlinJpa` on 2.3.20; `kotlinLibs` on 2.4.10),
  which meant `-api` compiled with a 2.3.20 compiler against a 2.4.10 stdlib. That combination did
  work — but it is the same *shape* as the coroutines failure below: a compiler reading metadata from
  a newer library fails hard with *"binary version of its metadata is X, expected Y"*, and nothing
  warns you as the gap widens. Do not re-split it to bump libraries without the compiler.
  Unifying was measured, not assumed: compiler warnings **243 before, 243 after**, the only delta
  being one warning the newer compiler rewords in place (`ServerPackCreator.kt:164:95`, elvis
  operator); 741 tests green; `bootJar`, `dokkaJavadocJar` (356 HTML pages), `sourcesJar` and
  `generateLicenseReport` all still succeed. Note the compiler version binds **Gradle** only —
  IntelliJ analyses with its own bundled Kotlin plugin, so an IDE older than the catalog can report
  metadata errors the command line does not.
- **Only `-api` publishes.** `serverpackcreator.publishing-conventions` is applied by that module
  alone, matching CI (`.forgejo/workflows/release-build.yml`'s `maven` job runs four
  `:serverpackcreator-api:publish...` invocations and nothing else). Non-api modules produce no sources/javadoc jar and run no `signing`. Do not move this
  back into `java-conventions`.
- **Convention plugin graph:** `java-conventions` (toolchain, test isolation, jar manifest) ←
  `kotlin-conventions` (Kotlin + Kover) ← `application-conventions` (= kotlin + spring);
  `spring-conventions`, `dokka-conventions`, `quasar-conventions` and `publishing-conventions` are
  applied on top as needed.
- **No cross-project configuration in the root build.** `allprojects { }`,
  `evaluationDependsOnChildren()` and `project("x").tasks.y.get()` are gone. A module that needs to run
  after another declares it itself, by task **path** (`-app`'s
  `mustRunAfter(":generateLicenseReport", ":serverpackcreator-web-frontend:build")`) — a string path
  resolves lazily, reaching into another project's task container forces it to be evaluated. The
  example-plugin jar is consumed as an artifact (`pluginArtifact`, a consumable configuration on
  `-plugin-example`) rather than dug out of `childProjects[...]`, which is what removed the build's last
  `!!`. Do not re-introduce any of the four.
- **Configuration cache is NOT enabled, and step 5 above is not what is blocking it** — measured, because
  this was claimed and was wrong: `build --dry-run --configuration-cache` reported the *same* 20 problems
  (13 unique) before and after the cross-project work, and configuration time was ~4.95 s either way.
  Those constructs block project **isolation**, a different feature.

  **Measured 2026-11-22 on Gradle 9.9.1: `./gradlew :serverpackcreator-app:processResources
  --configuration-cache --dry-run` reports 10 problems, 2 of which seem unique, both `:generateLicenseReport`
  holding a `Project`** (jk1 gradle-license-report — not fixable here). Nothing of ours is on the list.
  `-app`'s `processResources.doFirst` licence-notice check resolves its file and display path at
  configuration time for exactly this reason: reading `rootDir` inside the action captured the `Project`
  and was the third unique problem. Any new task action must do the same — close over a `File` or a
  `String`, never over a script property.

  It used to be 20 problems, 13 unique, and the entry above used to name ours: the `filter { }` in
  `processTestResources` and a `doFirst { cleanup() }` in `test`, both capturing the enclosing script,
  plus `-app`'s own `test.doFirst` capturing `projectDir`. All three are gone — `cleanup()` became
  `TestHome.prepare(File)`, a **compiled build-logic class** that closes over nothing but the `File` handed
  to it, and `-app`'s duplicate `doFirst` was deleted once it was shown to be redundant.

  So the ceiling is `generateLicenseReport`, which is third-party. Re-run the command above before believing this
  paragraph — it is the kind of fact that goes stale the moment a task action captures a script again.
- **LANDMINE — Boot's BOM is a `platform()`, never `io.spring.dependency-management`. Do not "restore"
  that plugin.** Boot's BOM manages far more than Spring — verified in 4.0.2's BOM: `kotlin.version`
  2.2.21, `kotlin-coroutines.version` 1.10.2, `log4j2.version` 2.25.3, `jackson-2-bom.version` 2.20.2,
  `jackson-bom.version` 3.0.4, `junit-jupiter.version` 6.0.2, `mongodb.version` 5.6.2, i.e. most of what
  this project pins for itself. `io.spring.dependency-management` applies those as **forced** versions
  that beat every transitive request, so each catalog bump upgraded the other modules and was silently
  reverted in `-app`. That is not a warning and not a build failure — it surfaces as a
  `NoSuchMethodError` the first time the newer API is *called*. It cost 16 app tests on the coroutines
  1.11.0 bump (`BuildersKt.runBlockingK`, renamed in 1.11.0, absent from the 1.10.2 the BOM forced),
  while `./gradlew compileKotlin` was green in every module.
  Since 2026-08-16 `serverpackcreator.spring-conventions` imports the BOM as a Gradle `platform()`,
  whose versions are ordinary constraints that lose to a higher request — the catalog wins, Boot still
  versions everything we do not pin. Measured `-api` vs `-app` on shared coordinates:

  | Configuration | Differing before | Differing after |
  |---|---|---|
  | `runtimeClasspath` | 13 of 79 | **0 of 79** |
  | `testRuntimeClasspath` | 31 of 101 | **3 of 102** |

  The three survivors are `-app` resolving *higher* (byte-buddy 1.18.10, asm 9.7.1) from test
  dependencies `-api` lacks — correct conflict resolution, not drift. **Two related traps:**
  - The BOM coordinate comes from the catalog's `springBoot`, **not** `SpringBootPlugin.BOM_COORDINATES`,
    which is the *Gradle plugin's* version (`springGradle`). Those had drifted to 4.0.2 vs 4.1.0, leaving
    Boot internally inconsistent — `spring-boot` at 4.0.2 while `spring-boot-starter-web` was 4.1.0.
  - A platform only out-ranks what the module actually *requests*. `-app` got mockk only transitively
    from springmockk (1.14.6), so the catalog's 1.14.11 never applied and `-api`'s comment claiming the
    build is mockk-single-versioned was false. `-app` now declares `libs.mockk` explicitly. Bumping a
    library that reaches a module **only transitively** still needs an explicit declaration there.
- **LANDMINE — a bare `"group:artifact"` in a convention plugin publishes a POM with no version, and
  Sonatype rejects it.** `serverpackcreator.kotlin-conventions` declared
  `implementation(platform("org.jetbrains.kotlin:kotlin-bom"))` and
  `implementation("org.jetbrains.kotlin:kotlin-stdlib")` with no versions — precompiled script plugins
  cannot read the catalog (see above), so bare coordinates are the only thing that compiles there, and
  the version was left to the BOM. Gradle published exactly that: a `<dependencyManagement>` BOM import
  with no `<version>`, and a runtime `kotlin-stdlib` with no `<version>`. **That failed the 9.0.0-beta.2
  release** — every other job succeeded, `signMavenJavaPublication` and both repository publishes ran,
  and `:closeSonatypeStagingRepository` then returned HTTP 400 from
  `ossrh-staging-api.central.sonatype.com`:

  ```
  pkg:maven/de.griefed.serverpackcreator/serverpackcreator-api@9.0.0-beta.2
    - Dependency version information is missing for dependency: org.jetbrains.kotlin:kotlin-stdlib
    - Dependency management dependency version information is missing for dependency: org.jetbrains.kotlin:kotlin-bom
  ```

  Both lines were redundant: `kotlin("jvm")` adds a stdlib at the plugin's own version because
  `kotlin.stdlib.default.dependency` is unset, and a module wanting it explicitly uses
  `libs.kotlinStdlib`. Measured on the generated POM
  (`:serverpackcreator-api:generatePomFileForMavenJavaPublication`): **2 dependencies without a version
  before, 0 after**; `<dependencyManagement>` disappears entirely and `kotlin-stdlib` survives at
  the catalog's `kotlin` of the day (**2.4.10** then), so consumers are unaffected. Total `<dependency>` entries 20 → 17.

  **The rule this leaves behind:** a dependency declared in a precompiled script plugin reaches the POM
  of every module that applies it, so a bare coordinate there is only safe while no such module is
  published. `serverpackcreator.spring-conventions` still declares several versionless dependencies that
  resolve through Boot's BOM — deliberate, and harmless **only because `-app` is unpublished**. Publishing
  another module means auditing that file first. The cheap check is
  `generatePomFileForMavenJavaPublication` plus a grep for `<dependency>` blocks with no `<version>`; it
  costs seconds and is the thing that turns a failed release into a caught mistake.

- **LANDMINE — never do filesystem work in a task's configuration block.** `-api` shipped its
  root-level documents with fifteen bare `copy { }` calls inside `tasks.processResources { }`, so they
  ran when the task was *configured* — including on runs where `processResources` was UP-TO-DATE and did
  nothing — with no inputs, no outputs and no caching, writing into two source trees. They are now the
  `shipRootDocuments` / `shipWritersideDocuments` / `shipWritersideImages` Copy tasks. Making them
  visible immediately surfaced a real undeclared dependency (`sourcesJar` packages what
  `shipRootDocuments` writes), which had been ordering by luck.

## Verifying build logic — moved from the root `CLAUDE.md`

- **Build logic is verified by measurement where it cannot be unit-tested, and `build-logic` now has a test source
  set for the part that can be — Griefed's call, 2026-10-16.** `build-logic/src/test/kotlin` holds JUnit 5 via
  `libs.kotlinTestJunit5`, and it exists for **pure functions**: `BuildVersionTest` pins
  `BuildVersion.sanitize`, the predicate that keeps a `/` in `-Pversion` from being read as a path. Task
  wiring, a `Copy`'s inputs and a one-line filter are still NOT worth a TestKit harness, so for those — and
  for the real-world consequence of a pure function too — the standard is unchanged: **measure the behaviour
  before and after, and record both numbers in the commit message.**
  - **LANDMINE — the build logic's tests run only because the root `check` asks for them.** Gradle runs no lifecycle
    task of an included build by itself ([gradle#25439](https://github.com/gradle/gradle/issues/25439) is the build-logic
    form of the same decision), so the `tasks.check` edge in the root `build.gradle.kts` is what makes `build` run
    them. A mutated assertion in `BuildVersionTest` fails both `./gradlew :check` and `./gradlew :build-logic:check`.
  - The named *Verify the build logic* step in both `test.yml`s runs `./gradlew :build-logic:check` before the long
    build, so a broken convention plugin fails in seconds rather than after the frontend.
  Historic measurements, from before the source set existed: `8b87057cf` did this (a planted marker plus a cached
  manifest; the cache went 643 → 0 before the change and survived after), as did the `updateManifests` retarget (app
  home 643 files vs api home 659, the difference being exactly the 16 releases that could never have been copied).
  Two audits flagged these as missing pins; this is the deliberate ceiling, so state it rather than re-flag it. Where
  a *consequence* is reachable from a normal suite, pin that instead — `ShippedManifestSnapshotTest` guards the
  outcome of the manifest work even though nothing can guard `TestHome.prepare` itself, because `ApiWrapper.setup()`
  re-seeds from the jar and makes a wiped cache indistinguishable from a preserved one at test time.
