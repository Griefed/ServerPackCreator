# Building ServerPackCreator

A map of the build for people who did not write it. If you only want to compile and run the tests,
[Quick start](#quick-start) is enough; the rest explains why the build looks the way it does, so you
can change it without guessing.

---

## Quick start

```bash
git clone -b develop https://github.com/Griefed/ServerPackCreator.git
cd ServerPackCreator
chmod +x gradlew          # Linux/macOS, first time only

./gradlew build           # compile, test and assemble everything
```

That is the whole story for a normal contribution. `build` compiles all six modules, runs every JVM
suite **and** the frontend's Vitest suite, generates the license report and assembles the jars.

Expect the first run to take a few minutes: it downloads dependencies, and the frontend plugin
downloads its own Node.js into `serverpackcreator-web-frontend/node/`.

### The commands you will actually use

| Command | What it does |
|---|---|
| `./gradlew build` | Everything. What CI runs. |
| `./gradlew test` | Every JVM test suite, no assembly. |
| `./gradlew :serverpackcreator-api:test` | One module's suite — much faster while iterating. |
| `./gradlew :serverpackcreator-app:bootRun` | Run the app. GUI by default; pass `--args="-cli"` etc. **Not `run`** — `-app` is a Spring Boot module, not an `application` one. (`:serverpackcreator-grinder:run` *does* exist; the grinder applies `application`.) |
| `./gradlew :serverpackcreator-api:koverHtmlReport` | Coverage, written to `<module>/build/reports/kover/`. |
| `./gradlew test --configuration-cache` | Same tests, ~2× faster configuration. See [below](#configuration-cache). |
| `./gradlew buildPlugins` | Builds every plugin module **with its tests**, then refreshes the jars in `serverpackcreator-app/tests/plugins` so the next `bootRun` picks them up. |

`copyPluginsToApp` exists alongside `buildPlugins` and stages the same jars — one per plugin module,
four of them today — but it builds only what it copies: measured, it runs **zero** of the plugins'
tests. Reach for it when you want the jars refreshed quickly and for `buildPlugins` when you want them
verified.

Every plugin jar is named `<module>-<version>_experimental.jar`. That is decided once, in
`buildSrc/src/main/kotlin/serverpackcreator.plugin-conventions.gradle.kts`, for the same reason
`misc/build-appimage.sh` owns the AppImages' `_experimental`: a user picking a download should be able
to see from the filename alone that these are newer and less travelled than the application they plug
into. The workflows glob the suffix rather than repeating it, so the name stays a single decision.

Two tasks exist that you almost certainly do not want:

- **`media`** builds the native installers and needs a local install4j installation. Not part of any
  normal loop. It packages the application jar already in `serverpackcreator-app/build/libs` and builds
  none, so run `./gradlew -Pversion=<v> :serverpackcreator-app:bootJar` first.
- **`updateManifests`** refreshes the Minecraft version-manifest snapshot shipped inside `-api`. Run it
  deliberately, never casually — see [the test home](#the-test-home).

---

## Prerequisites

**A JDK 17 or newer to start Gradle, and nothing else.** Every module targets Java 25 through a Gradle
toolchain, and the version itself is the `java` entry in `gradle/libs.versions.toml` — see
`misc/Java-References.md` before changing it. The Gradle daemon runs on that same JDK whatever `JAVA_HOME`
points at, because `gradle/gradle-daemon-jvm.properties` asks for it; regenerate that file with
`./gradlew updateDaemonJvm --jvm-version=<java>` whenever the catalog entry moves.

Gradle downloads a JDK 25 for you if you have none: the
[foojay toolchain resolver](https://github.com/gradle/foojay-toolchains) is registered in
`settings.gradle.kts` **and** in `buildSrc/settings.gradle.kts`, and the daemon criteria carry a download
URL per platform from it.

> Both are needed and they are declared differently — the root with an explicit version, buildSrc
> **without** one. buildSrc is a separate build that does not inherit the root's toolchain
> repositories (verified: it fails with *"Toolchain download repositories have not been configured"*),
> but by the time its settings are evaluated the plugin is already on the classpath, so asking for a
> version there fails with *"already on the classpath with an unknown version"*. If you touch either,
> check both.

**Nothing else.** Node.js is downloaded and managed by the build. Docker is needed only outside the
build itself: for the grinder's gated integration tests, and for the webservice's MongoDB (see
[Developing the webservice](#developing-the-webservice)).

---

## The modules

Six modules, and dependencies point **inward** — toward `serverpackcreator-api`. Nothing depends on
the app.

```
                       serverpackcreator-api          ← the domain core, published to Maven Central
                        ↑        ↑         ↑
     serverpackcreator-clientside │   serverpackcreator-plugin-example
                        ↑         │
     serverpackcreator-grinder    │
                                  │
                       serverpackcreator-app          ← CLI + Swing GUI + Spring web + updater
                                  ↑
                    serverpackcreator-web-frontend    ← Quasar/Vue SPA, bundled into -app
```

| Module | What it is | Published? |
|---|---|---|
| `serverpackcreator-api` | The domain core: config validation, server-pack generation, mod scanning, version metadata, the pf4j plugin API. | **Yes** — Maven Central. Its public surface is a compatibility constraint. |
| `serverpackcreator-clientside` | The clientside-mod verification engine (platform lookups, metadata + boot signals, downloaders). | No |
| `serverpackcreator-grinder` | Standalone service that boot-verifies mods at scale in isolated Docker containers. | No |
| `serverpackcreator-app` | Four applications in one: `cli`, `gui`, `web`, `updater`. | No |
| `serverpackcreator-web-frontend` | The SPA the web backend serves. | No |
| `serverpackcreator-plugin-example` | Example pf4j plugin exercising every extension point. | No |

Each module has its own `CLAUDE.md` with the details and the landmines specific to it. They are worth
reading before changing that module — several document incidents that cost real debugging time.

---

## How the build is assembled

There is very little logic in the module build files. Almost everything lives in **convention
plugins** under `buildSrc/src/main/kotlin/`, applied by name:

```
serverpackcreator.java-conventions          Java toolchain, test setup, jar manifest, test-home isolation
        ↑
serverpackcreator.kotlin-conventions        Kotlin + Kover coverage       ← most modules use this
        ↑
serverpackcreator.application-conventions   = kotlin + spring

serverpackcreator.spring-conventions        Spring Boot plugins and starters
serverpackcreator.dokka-conventions         API documentation
serverpackcreator.quasar-conventions        Node.js + the frontend build
serverpackcreator.publishing-conventions    Maven publishing + signing  ← -api only
```

So `serverpackcreator-clientside/build.gradle.kts` is 25 lines, and what it does not say is inherited
from `kotlin-conventions` → `java-conventions`.

`buildSrc` also holds a little compiled Kotlin under `de/griefed/common/gradle/` —
`LicenseAgreementRenderer`, `SubprojectLicenseFilter`, `TestHome`. Code lands there rather than in a
convention script when a *task action* needs to call it; see [configuration cache](#configuration-cache).

---

## Single sources of truth

These are declared in exactly one place each. Re-declaring them locally is the most common way to
break this build subtly, so each is enforced or documented:

| What | Where | Enforcement |
|---|---|---|
| **Repositories** | `settings.gradle.kts` | `RepositoriesMode.FAIL_ON_PROJECT_REPOS` — a project-level `repositories { }` fails the build. |
| **Dependency versions** | `gradle/libs.versions.toml` | Convention. Use `libs.someLibrary`, never a hardcoded `"group:artifact:version"`. |
| **Java version** | `gradle/libs.versions.toml`, the `java` entry | Convention. The toolchain, the Kotlin `jvmTarget`, Dokka's JDK and the IDEA language level all read it; the only other copy in the build is the generated `gradle/gradle-daemon-jvm.properties`. Everything OUTSIDE Gradle is mapped in `misc/Java-References.md` and checked by buildSrc's `JavaReferencesTest`. |
| **Publishing** | `publishing-conventions`, applied by `-api` alone | CI publishes only `:serverpackcreator-api`. |

`buildSrc` is a **separate build** and cannot see the root settings, so it declares its own
repositories and points at the same version catalog explicitly. That duplication is deliberate and
commented; removing it fails with `Unresolved reference: libs`.

---

## Things that will surprise you

### The test home

Every module's tests run against an isolated ServerPackCreator home at `<module>/tests`, injected as
`-Dde.griefed.serverpackcreator.home`. It is wiped before each run — **except `manifests/`**, which is
a cache of Minecraft version metadata. Preserving it is what keeps the suites offline; wiping it makes
every run re-download and quietly discards newly-fetched versions.

Tests also run under a **per-module `Preferences` node**. Without that, a test run relocates the home
directory of your own GUI — and of any running grinder daemon — into the repository, because SPC
resolves its home through a machine-wide per-user preference. This has happened; it is not theoretical.

Both live in `TestHome.kt` and `java-conventions`, with the incidents documented in place.

### Some generated files live in the source tree

`-api`'s `processResources` copies the root `README.md`, `LICENSE`, `CHANGELOG.md` and friends into
`serverpackcreator-api/src/main/resources/` and into the Writerside help sources, because SPC ships
them inside its own jar and writes them into the user's home at runtime. They are **generated** — edit
the copies at the repository root, never the ones under `src/main/resources`.

The same applies to `serverpackcreator-plugin-example/src/main/resources/`.

### The frontend is part of the JVM build

`:serverpackcreator-app:build` depends on the frontend being built. The
[org.siouan frontend plugin](https://siouan.github.io/frontend-gradle-plugin/) downloads Node,
installs npm dependencies, runs `npm run build` and — since 2026-08 — `npm run test`. If you are only
touching Kotlin you will still pay for this on a clean build.

For frontend work, skip Gradle: `cd serverpackcreator-web-frontend && npm install && npx quasar dev`.

---

## Developing the webservice

The webservice needs a MongoDB. `docker/docker-compose-dev.yml` supplies one — and nothing else, by
default — so the application itself runs from your IDE, with the debugger and hot-swap intact:

```
docker compose -f docker/docker-compose-dev.yml up -d
```

That starts MongoDB and [Mongoku](http://127.0.0.1:8081), a database browser with no login. Open it at
`127.0.0.1`, not `localhost`: Mongoku enables writes only for the exact origin in `MONGOKU_SERVER_ORIGIN`.
Every port the stack publishes is bound to `127.0.0.1`, so only this machine can reach it, and the
database's `27017` is among them so both the IDE-run application and IntelliJ Ultimate's Database tool window can reach the database directly. Then run the **WebService (dev stack)** configuration from `.run/`, which carries the
database URI as a command-line argument:

```
--spring.mongodb.uri=mongodb://root:1234567890@localhost:27017/serverpackcreatordb
```

It has to, because the dev home `serverpackcreator-app/tests/serverpackcreator.properties` is
generated and untracked, and the copy the application writes for itself carries no credentials. The
key is `spring.mongodb.uri`; `spring.data.mongodb.uri` is retired in Spring Boot 4 and binds nothing
(see `WebserviceConfig.DATABASE_URI_KEY`).

The frontend's dev server proxies `/api` to `localhost:8080`, so `npx quasar dev` works against the
IDE-run backend with no further configuration.

To run the **real image** instead — the only way to exercise the s6 init script and the
`overrides.properties` it composes from the `SPC_*` variables — opt into the `app` profile:

```
docker compose -f docker/docker-compose-dev.yml --profile app up -d --build
```

Its builder stage runs a full Gradle build inside the container, so this is for testing the artifact,
not for iterating. Give Docker 8 GB of memory: the build used up to about 5.8 GB above what was already running, and
4 GB fails with `cannot allocate memory`. To attach a debugger to the application inside it, see `SPC_JVM_OPTIONS` in
the compose file. The **Dev stack (with app)** run configuration in `.run/` is the same thing from
the IDE; plain **Dev stack** is the dependencies-only path above, which is why it does not build the
application image.

**Resetting the database** is `down -v`: the compose file's `init-mongo` script runs only against an empty `/data/db`, so
changing the credentials has no effect until the volume is gone.

**If MongoDB will not start**, read its log. On a host kernel between 6.19.0 and 7.0.13 the image
refuses to start, by design, over [SERVER-121912](https://jira.mongodb.org/browse/SERVER-121912).
Docker Desktop's linuxkit kernel crosses that range — 29.7.2 shipped 7.0.12 and is affected, 29.8.2
ships 7.0.14 and is not — so the fix is usually to update Docker Desktop. If you need another image,
the compose file tracks the same version as the deployment one on purpose; override it per machine from
an untracked `docker/.env` rather than editing the file:

```
SPC_DEV_MONGO_IMAGE=mongodb/mongodb-community-server:<another 9.0.x tag>-ubuntu2204
```

Stay on 9.x for an existing dev volume: a volume initialised by 9.0 has featureCompatibilityVersion
`"9.0"`, which an 8.0 binary refuses to open. An 8.0 image needs a fresh volume (`down -v`, which deletes
the dev database).

### Never do filesystem work in a task's configuration block

A bare `copy { }` inside `tasks.someTask { }` executes when that task is *configured*, not when it
runs — including on builds where the task is `UP-TO-DATE` and does nothing. It has no inputs, no
outputs, no caching, and it breaks the configuration cache. Register a real `Copy` task instead. Both
`-api` and `-plugin-example` used to get this wrong; `shipRootDocuments` and `shipPluginDocuments` are
what they became.

---

## Configuration cache

Not enabled by default, but it works for most entry points:

```bash
./gradlew test --configuration-cache     # entry stored; ~4.75s → ~2.02s configuration time
```

`build` cannot use it, because `:generateLicenseReport` (a third-party plugin) holds a reference to
the Gradle `Project`, which cannot be serialized. That is the only remaining blocker and it is not
fixable from this repository.

If you add build logic, two rules keep it compatible:

1. **A task action must not capture the build script.** Calling *any* function declared in a
   `.gradle.kts` file from inside `doFirst { }`, `doLast { }` or a `filter { }` captures the whole
   script. Put the function in `buildSrc/src/main/kotlin/de/griefed/common/gradle/` and call it there.
2. **A task action must not touch `project`.** No `projectDir`, no `project.mkdir(...)`. Capture what
   you need into a local `File` at configuration time and close over that.

---

## Troubleshooting

**"Cannot find a Java installation on your machine … matching: {languageVersion=25, …}. Toolchain
auto-provisioning is not enabled."** — Gradle found no JDK 25 for its daemon and was not allowed to download
one (offline, or `org.gradle.java.installations.auto-download=false`, which the Docker build sets on
purpose). See [prerequisites](#prerequisites).

**A test suite deleted files in my repository / my GUI's home moved** — you are running a build from
before the test-home isolation, or you have re-introduced a `Preferences` write. See
[the test home](#the-test-home).

**The frontend build fails on a corporate network** — it downloads Node from nodejs.org, and Corepack and
npm from the npm registry. There is no
offline mode; you need to let it through or pre-populate
`serverpackcreator-web-frontend/node/`.

**`./gradlew build` fails only in `:serverpackcreator-app:test`** — the app's tests need `-api`'s test
resources, which is wired as a task dependency. Run `./gradlew :serverpackcreator-api:processTestResources`
first if you are invoking tests in an unusual way.

**`java.io.EOFException` from a test task, failing in seconds** — you changed the Gradle version
without cleaning. Build output from the previous Gradle is not readable by the new one, and the failure
surfaces as a bare `EOFException` on the *test* task with no result files written and nothing naming
the real cause. `./gradlew clean` fixes it. Seen going 8.14.4 → 9.7.1: identical trees passed from a
fresh checkout and failed in 6 s from a used one.

**Changes to a `buildSrc` convention plugin seem to have no effect** — `buildSrc` is compiled before
the main build; if it fails to compile, Gradle reports that failure and never reaches your module.
Read the *first* error, not the last.

---

## Where to look next

- `CONTRIBUTING.md` — branch and PR workflow, commit-message conventions.
- `CLAUDE.md` (root) — the engineering conventions this project holds itself to, and the current
  refactor state.
- `<module>/CLAUDE.md` — per-module architecture notes and landmines.
- `claude-docs/REFACTOR-LOG.md` — why things are the way they are, in narrative form.
- `.forgejo/workflows/` — **where CI actually lives.** Forgejo (`git.griefed.de`) is the canonical CI
  and the origin of every release; `.github/workflows` keeps only a smoke test and the four
  `clientside-*` workflows — three driven by GitHub issues, plus a reusable helper they call — so looking there for the build or release pipeline will
  mislead you.
- `claude-docs/CI-SECRETS.md` — every secret those workflows need, the exact scopes each one requires,
  and which job stops working without it. Relevant if you run a fork that builds releases, or are
  debugging a red pipeline; you do not need any of it to build locally.
