# serverpackcreator-app — module context

> Four applications in one module under `de.griefed.serverpackcreator.app`: `cli`, `gui` (Swing),
> `web` (Spring Boot 4 / Spring 7 backend serving the frontend), `updater`. Entry points
> `ServerPackCreator.kt` + `Mode.kt` decide which runs; args parsed in `CommandlineParser.kt`.

> **History:** `claude-docs/APP-HISTORY.md` holds the verbatim incident narratives, measurements and audit
> write-ups behind the rules below. Read it when a rule's reason is unclear, or before re-opening a recorded decision.

## Clientside-mod verification verbs (CLI wiring; engine in `serverpackcreator-clientside`)

The verification **engine** moved to its own standalone module —
`serverpackcreator-clientside`, package `de.griefed.serverpackcreator.clientside` (depends only on
`-api`). See **`serverpackcreator-clientside/CLAUDE.md`** for the metadata/boot signals, platform
layer, downloaders and list-editor. This module keeps only the **CLI verbs** that drive it and their
dispatch; it consumes the engine via `api(project(":serverpackcreator-clientside"))`.

Automates the `[Clientside-mod Addition Request]` issues: derive the clientside-list file-name
stem(s), assess server-safety, and — once accepted — open the PR. **All three phases done.**

- **Four CLI verbs**, wired the standard way (a picocli `Command` **and** a `Mode` +
  `CommandlineParser` parse + `ServerPackCreator.kt` dispatch — non-interactive runs go through
  `Mode`, *not* the picocli shell): `-scan <dir> --loader <L> --minecraft <V>` (declared-sideness of
  local jars → JSON), `-clientsidereport <url> [--output <f>]` (metadata-only report),
  `-verifyclientside <url> [--output <f>]` (metadata **+** server-boot, each pack on the JDK its Minecraft
  version requires — taken from `JAVA_HOME_<major>_<arch>` plus the running JVM, a missing one an `ERROR` row
  naming it; see `HostJavaSelection` in `serverpackcreator-clientside/CLAUDE.md`), and
  `-clientsideapply --report <json>` (insert accepted entries into the list files — pure editing, no
  staging). The commands in `cli/commands/` are thin wrappers; the first three build the engine with
  `apiWrapper.modScanner`.
  - **LANDMINE — a flag is a whole argument, never a substring.** `CommandlineParser.isFlag` matches **every**
    mode's flag, `-lang` and the clientside verbs included, as an entire argument with exactly one or two leading
    dashes (`--verifyclientside` and `-home` work, `---help` does not); `valueAfter` reads the word after it.
    Never compare an argument to `Mode.argument()` directly. Arguments beside a flag are links and paths, so a
    `contains` match selects the wrong mode (`…/inventory-helper` reads as `-help`, `…/pack-cgen/…` as `-cgen`).
    Never use `contains` for a new mode; `anArgumentThatOnlyContainsAFlagSelectsNothing` pins it.
- **Workflows** build **from source** (the verbs aren't in any release yet) and post/update a
  sticky comment (marker `<!-- serverpackcreator-clientside-report -->`, bot-authored comments only); the
  report embeds its data as a hidden `<!-- clientside-report-data … -->` JSON block the accept-workflow
  reads back. **A boot runs the requested mod's code, so it needs write access**: an issue
  opened or link-edited by an OWNER/MEMBER/COLLABORATOR, the `verify-boot` label (which `resolve` creates when
  the repository lacks it), or a manual dispatch — anyone else's request is told it waits for the label
  (`bootAuthorised`). `clientside-verify.yml` is a thin caller of the reusable
  `clientside-report-reusable.yml`, whose `resolve` job decides whether the event earns a boot and whose
  `report` job boots through the **grinder's** `--clientside-report` (`serverpackcreator-grinder`, README §3), so
  the mod runs in the grinder's network-less, capability-less container rather than on the runner, on a read-only
  token, with no persisted credentials, no cache writes and the CurseForge key handed over in a file the grinder
  deletes; a separate `post` job posts the report — each boot's console included — plus a link to every log. The
  report is rendered by the same `ClientsideReportRenderer`, so the accept-workflow reads it unchanged.
  **`-verifyclientside` is not what CI runs any more**; it stays for local use and still boots on the host.
  `.claude/rules/ci-workflows.md` has what the container contains, what it does not, and why the gate stays the
  control. The GitHub-side logic (that decision, the lookup, the evidence block) lives in
  `.github/scripts/clientside-verification.js`, tested by `node --test` in Forgejo's `test.yml`.
  - **LANDMINE — no workflow-level `concurrency` on an `issues:` workflow whose jobs filter by `if:`.** The
    issue form applies a label, so opening an issue fires `opened` *and* `labeled`; a workflow-level group is
    entered before any job's `if:` runs, so the `labeled` run cancels the `opened` boot and then skips itself —
    nothing is ever booted. The group belongs on the `report` job, behind the `resolve` gate.
  - `clientside-accept.yml` (the `accepted` label) runs `-clientsideapply` and opens a PR against `develop`
    via `peter-evans/create-pull-request` — it stays **standalone** (a reusable workflow is a separate job,
    so it cannot share the build job's working-tree edits with the PR step), with its own least-privilege
    `permissions` (verify needs only `issues:write`; accept needs `contents`/`pull-requests:write`).
  - The `report` job installs only the JDK 25 Gradle and the grinder run on; servers boot on the runtime image's
    JDKs (8, 16, 17, 21, 25). CurseForge links need the `CURSEFORGE_API_KEY` repo secret; without it CurseForge
    is not a registered platform at all. The job never puts the secret in the verification step's `env:` — it
    writes it to `CURSEFORGE_API_KEY_FILE`, which `CurseForgeApiKey` reads once and deletes.

## Web backend

- **Persistence is MongoDB** (`spring-boot-starter-data-mongodb`), **not JPA.** Full-context tests
  would need a live Mongo instance — don't assume JPA anywhere.
- **Do not reintroduce JPA/H2/JDBC settings** (`spring.jpa.*`, `spring.datasource.*`, `spring.jdbc.*`,
  `spring.transaction.default-timeout`, an H2 dependency) in either `application.properties`. Nothing uses them,
  and a non-`mongodb://` value in the Mongo URI is a hard startup failure that surfaces only in the first real
  `@SpringBootTest`, with a message pointing nowhere near the cause.
- **LANDMINE — the database-URI property is `spring.mongodb.uri`; `spring.data.mongodb.uri` silently does
  nothing.** Spring Boot 4 retired the old key (metadata `deprecation.level = "error"`; the property moved from
  `DataMongoProperties` to `MongoProperties`). A retired key does not warn — it is not bound, and Boot connects
  to its default `mongodb://localhost/test`, ignoring every configured host, credential and database. A log
  naming `localhost:27017` when something else is configured is the tell.
  - `WebserviceConfig` **reads** `LEGACY_DATABASE_URI_KEY` when the live key is absent and re-writes it under the
    live one; nothing writes the old key. The carry-over must stay in the getter, because migrations run
    release→release only and would miss dev, alpha and beta users.
  - `MigrationMethods.NinePointZeroPointZero` exists only to **tell the operator** (their own
    `overrides.properties`, container env or deploy scripts may still write the old key, which no code of ours
    can fix). It fires only when `hasLegacyDatabaseUri` is true; the negative case is pinned too.
  - The stale legacy line is **left in the file on purpose** — deleting it strands anyone downgrading to a
    pre-Boot-4 ServerPackCreator, and Spring ignores it.
  - URI query parameters reach the client (e.g. `?serverSelectionTimeoutMS=250` → `serverSelectionTimeout='250 ms'`),
    so a `@SpringBootTest` booting without a database can bound the ~30 s selection wait that way.
  - Pinned by `DatabaseUriPropertyTest`; its second guard reads Boot's own `spring-configuration-metadata.json`
    and fails on any key we write that Boot has retired, so the next rename is a build failure.
- **LANDMINE — the URI is used verbatim, with no validation and no fallback inside Spring.**
  `PropertiesMongoConnectionDetails.getConnectionString()` is
  `if (properties.getUri() != null) return new ConnectionString(properties.getUri())`, and `ConnectionString`
  accepts **only** `mongodb://` or `mongodb+srv://` (read with `javap` — the autoconfigure module publishes no
  sources jar; re-check after a Boot/driver bump). Consequences: a malformed URI is a hard startup failure, never a
  degraded connection; `host`/`port`/`username`/`password` are **silently ignored** whenever a `uri` is set (the
  `"localhost"` default lives only in the unreachable else-branch, as does `MongoProperties.DEFAULT_URI`); and a
  log naming `localhost:27017` means the property was **absent everywhere** (or written under the retired key),
  not wrong. `determineUri()` exists but the connection path never calls it — don't reason from it.
- **The docker override chain feeds that property, and it is long.** `WebService.springArguments`
  appends `--spring.config.location=` with eight locations, `overrides.properties` **last** (later
  locations win). The s6 script `init-spc-config/run` composes `SPC_DATABASE_*` into that file, under `spring.mongodb.uri`; it is
  pinned by `docker/tests/init-spc-config-test.sh`, which runs the real script in the production base
  image. `svc-spc/run`, which starts the JVM, passes `SPC_JVM_OPTIONS` before `-jar`, split into words and never
  globbed, and is pinned the same way by `docker/tests/svc-spc-run-test.sh`. See `claude-docs/DOCKER-MONGO-INVESTIGATION.md`.
- **LANDMINE — Spring Boot reads `overrides.properties` as ISO-8859-1 and expands `\` escapes**
  (`OriginTrackedPropertiesLoader`), so a value the s6 script copies in from the environment arrives altered
  unless it is plain ASCII without `\`: a UTF-8 `ß` becomes `Ã` + U+009F, and `\t` becomes a TAB. That is why
  `percent_encode` encodes the database username and password before they enter the URI; the MongoDB
  driver decodes them back as UTF-8. Raw, either one fails authentication with SASLprep's
  `Prohibited character at position N`, while the database logs only `AuthenticationAbandoned`.
- **LANDMINE — an `/api/` error must never be redirected.** `ErrorRedirect` answers the container's `/error`
  forward: page URLs go to the SPA's `/#/error`, `/api/` URLs keep their status with a `ProblemDetail` body. A
  redirect ends in `index.html` with a 200, and the SPA's tables bind that string as rows — an unreachable
  database showed as "1–25 of 1179" empty entries (1179 = the size of `index.html`). Pinned by `ErrorRedirectTest`.
- **`ErrorRedirect` replaces Boot's `BasicErrorController`, so Boot's error settings act only where it reads them.**
  It reads `spring.web.error.include-message` (shipped `always`: the message becomes the `ProblemDetail`'s `detail`)
  and never adds a stack trace; `spring.web.error.whitelabel.enabled=false` removes Boot's unused `error` view.
  Boot 4 binds only `spring.web.error.*`, never `server.error.*`. `WebServiceContextTest` asks the running context,
  and the shipped and test `application.properties` must set both alike.
- **Every list route pages through `Paging`, by key, and none reads a collection whole.** `size` from 1 to 100 (default
  100) and `after`, the opaque cursor a previous answer's `next` link named, each given at most once, are checked before
  a query runs; `page`, a cursor that does not name exactly the route's sort keys, and anything else are a 400 that
  `ErrorRedirect` answers as a `ProblemDetail`. "Once" counts the container's decoded names, so `Paging.request` takes
  the request, and a link compares decoded names too, or it would repeat a percent-encoded `%73ize`. `Paging.read` asks
  for the rows past the cursor's keys in each sort key's own direction, one row long to learn whether another follows,
  so a row added or deleted during a walk moves no other row. **It does not use Spring Data's keyset scrolling**, which
  forces the id ascending (`KeysetScrollDirector.getSortObject`), against every list's newest-first order and its
  index; `ListPagingIT` pins the order and `ListIndexIT` the index, and both were red under it. The id key stays a
  string because the query mapper converts it to an ObjectId inside `$lt`/`$gt`. The answer is a bare JSON array with
  `X-Total-Count` and an RFC 8288 `Link` naming `first` and, while rows remain, `next`, both listed in the controllers'
  `@CrossOrigin(exposedHeaders)`. The links are query-only (`<?after=…&size=…>`), so they hold behind a proxy that
  strips a path prefix; `java.net.URI.resolve` follows RFC 2396 and drops the last path segment for such a reference, so
  a Java client resolves it as `ListPagingIT.walk` does. Each list has a fixed order ending on the document's id
  (`ModPackService.ORDER` and its siblings; `DownloadRowMappingTest` holds every one to its document), so equal dates
  still order. Each route's filter and order is a `@CompoundIndex` on its entity, which `DeclaredIndexCreator` creates at
  startup: `ListOrderIndexTest` holds the declarations to the orders, and `ListIndexIT` profiles the query `Paging.read`
  sends after a cursor and asks for an index scan with no sort stage. A new list route declares its index the same way,
  takes the same parameters, answers through `Paging.answer` and carries `@PagedList`, which declares the parameters, headers
  and 400 to springdoc; its service offers a windowed method only, through `Paging.read`. Counts per day (`/stats/downloads/*`, `/stats/creation/*`)
  are counted in MongoDB by `DailyCounts`, a `$group` on each document's ISO date, newest day first; `DailyCountsIT`
  holds them equal to `AmountPerDate.perDay` over the same collection. Their `...paginated` twins page by
  downloads: the total counts downloads, and a day that straddles two pages appears on both, each with part of its
  count; each page is counted through `AmountPerDate.perDay`. Both count in the JVM's default zone, which `TZ` or
  `-Duser.timezone` sets; nothing in the image sets it.
- **Already MVC-layered:** controllers delegate to services (`ModPackService`, `ServerPackService`,
  `RunConfigurationService`, `EventService`, the stats services); no controller is bloated;
  scheduling isolated in `web/scheduling`. No restructuring warranted here.

## Maintenance: the gate, the reset and its countdown

- **One `MaintenanceGate` (`web/maintenance`) serialises maintenance against the work it must not overlap.** The
  reset closes it with `closeFor(drainTimeout)`; the file and database cleanups and the upload and generation write
  sections in `ModPackController` run inside `runUnlessClosed` and are refused while it is closed. Entry is counted
  *before* the closed flag is read, so a closer that sees nobody inside cannot miss work that slipped past the check.
  Do not replace it with the scheduler's single thread: the exclusion has to hold whatever the pool size.
- **`MaintenanceFilter` refuses an arriving upload or generation request before multipart parsing**, registered for
  `/*` at `MaintenanceFilter.ORDER`, ahead of Spring's own filters. It decides on the container's normalised servlet
  path, reads neither the body nor a parameter, writes 503 + `Retry-After` + a `ZipResponse` itself through
  `EarlyRefusal` and never calls `sendError` (whose `/error` forward `ErrorRedirect` would answer with a
  `ProblemDetail`), and passes everything else through unwrapped. `MaintenanceFilterTest`'s request fails on any body
  or parameter read. `AddressBanFilter` and then `UploadLimitFilter` run right behind it and keep all of those
  properties.
- **`CrossSiteWriteFilter` names the routes it guards**: a `POST` to the upload, the generation and the vote prefix.
  `CrossSiteCoverageIT` reads every non-safe `/api/` mapping from `RequestMappingHandlerMapping` and requires each to
  refuse a cross-site write, so a new write route fails the build until the filter names it.
- **A refusal written by a filter never reaches Spring's CORS handling**, so `EarlyRefusal` sets the
  `Access-Control-Allow-Origin` that `ModPackController`'s `@CrossOrigin` declares; `EarlyRefusalTest` reads the
  annotation. Without it a browser on another origin sees status 0 instead of the refusal.
- **The reset (`web/reset`, triggered by `web/scheduling/ResetSchedule`) wipes an allow-list, never "everything".**
  `ResetCollections.WIPE` and `.KEEP` must between them name every `@Document` class exactly once:
  `ResetCollectionsTest` scans the classpath and fails on an undecided one. Records that must survive a reset (the
  limiter's, the ban's) go on `KEEP`. `MongoResetStore` *removes* documents and never drops a collection, because
  `DeclaredIndexCreator` creates the declared indexes only at startup.
- **Database first, files second, and a database failure touches no file.** Files without rows are exactly what
  `FileCleanupSchedule`'s "no rows but files present" guard refuses to sweep, so the reset never relies on it to
  finish a job. `StorageWipe` empties a directory only when it is a real directory strictly inside SPC's home that
  neither is nor contains the user's home, and deletes links as links.
- **No step of a reset may end it unreported.** Inside the gate every step is attempted whatever an earlier one did,
  and a step that throws becomes part of `ResetOutcome` (`failures`, or a directory's `failures`), so the summary is
  always logged and the queue always resumed. Work still inside the gate when the drain runs out does not stop the
  reset; the summary is then a warning, because what that work stores afterwards stays until the next reset.
  `ResetServiceTest` pins a throwing file step, an unpausable queue and a gate that does not drain.
- **The nightly cleanup deletes an `ERROR` modpack only while it holds no server pack (Griefed's call, 2026-12-18).** A
  failed build writes `ERROR` onto the modpack all its builds share, and `/generate` is anonymous, so the old rule let one
  bad request delete another person's upload. A missing archive still deletes. `DatabaseCleanupScheduleTest` holds both.
  **The server packs of a modpack it deletes stay (Griefed's call, 2026-12-19):** they were linked and downloadable, and
  deleting them would be a retention rule, which stays with the operator. `deleteModpack` removes the row and the archive
  only; do not make it delete the packs.
- **Cancellation in the generation queue is cooperative, on purpose.** The worker runs plugin code, the servertest
  plugin boots a server, and the worker loop ends on an interrupt, so `cancelRunning()` only marks the task: it runs
  to its end, its writes (`record`, `save`, the next step's submission) are skipped, and it deletes what it built.
  Admission is decided under one lock that the worker also takes after `take()`, so a task taken just before
  `pause()` is dropped rather than started unseen.
- **A build, one modpack with one run configuration, is queued once.** `TaskExecutionServiceImpl.admit`, which only
  `/generate` calls, refuses it while it is in flight, from its admission until its last step ends, and the controller
  answers that with `409`. In flight is an identity set under the same lock: a `TaskDetail`'s `equals` covers fields its
  steps fill in, so an equality set or `blockingQueue.contains` loses the entry and refuses that build for good. Every
  way out of the queue must release the task: its last step's end, a drop at `take()`, a pause's drain, a failed or
  paused admission, and an admission whose `isBuilt` check finds the pack or fails. The controller's "already exists"
  check reads the modpack before `admit`, so `admit` asks again (`isBuilt`, a fresh read) once the build's place is
  reserved. A build that left the queue in between has left its pack by then, and the answer is the same 400.
- **`ResetTimer` must compute the next reset exactly as the scheduler does.** On Spring 7 `@Scheduled` builds a
  zone-less `CronTrigger`, which takes its zone from the clock it is asked with, and the scheduler's clock is
  `Clock.systemDefaultZone()`. A trigger with an explicit zone disagrees on the days the clocks change.
  `ResetScheduleWiringTest.theTimerAgreesWithTheSchedulersOwnTriggerAcrossDaylightSavingTime` asks the scheduler's
  real trigger, not a copy of it.
- **`ResetScheduleWiringTest` boots a minimal application over `WebService.configLocationArgument`**, which is how
  it shows that the `@ConditionalOnProperty` sees the shipped default and a user-home override exactly as the
  `@Scheduled` placeholder does. Copy it for any new conditional schedule.

## The upload limit (`web/upload`)

- **`UploadLimitFilter` refuses an upload over the hourly limit before multipart parsing**, registered for `/*` at
  `MaintenanceFilter.ORDER + 1`, so an upload refused for maintenance never uses a slot. `UploadLimitMultipartTest` is
  the guard that the check sits before `resolveMultipart`: a counting resolver in a plain MVC context with the real
  controller, and raw multipart requests, because **MockMvc's `multipart()` arrives already resolved and skips the
  resolver**, which would let the guard pass whatever the order. An upload the controller then turns down keeps its
  slot.
- **The key is the container's resolved remote address, never `X-Forwarded-For` read by hand**, which anyone can send.
  `ClientKey` reads an IPv4-mapped address as IPv4 and any other IPv6 address as its /64, and never resolves a name.
  Behind a reverse proxy the container's forwarded-header handling has to be on
  (`server.request.header.forwarded.strategy`). `ForwardedHeaderHandling` decides whether it is, as Boot 4.2 does
  (strategy, deprecated strategy, cloud platform), and only to warn once about a loopback or private peer. **Never
  exempt loopback**: behind a misconfigured proxy that switches the limit off for everyone.
- **The `framework` forwarded-header strategy stops the webservice starting** (`ForwardedHeaderHandling.refuseFramework`,
  called where the upload filter is built). Spring's `ForwardedHeaderFilter` takes the leftmost `Forwarded` or
  `X-Forwarded-For` value and checks no peer, so a client could choose its address behind the documented nginx block
  too. Only `web-server`, Tomcat's `RemoteIpValve`, which believes the header only from internal proxies, is safe.
  `UploadLimitWiringTest` starts the real configuration under both properties.
- **One `UploadAdmission` document per admitted upload, with a one-hour TTL from `@Indexed(expireAfter = "1h")`**, which
  `UploadAdmissionIndexTest` holds equal to `HourlyLimiter.WINDOW`. The TTL is housekeeping only: every count filters
  by time itself, strictly after `now - WINDOW`, so an upload exactly an hour old no longer counts. Admission times are
  truncated to the millisecond, the precision MongoDB keeps, or that boundary moves after a round trip.
- **Check and record run under one in-process lock per key (64 stripes).** Enough for one instance; a second instance
  sharing the database would need the check made atomic in MongoDB. Pinned with 32 concurrent uploads in memory and 16
  against the embedded `mongod`.
- **The settings are Spring's resolved values read through `WebserviceConfig`** (`UploadLimitConfiguration`), so the
  accessors and the limiter cannot disagree: only `false` disables, and an invalid hourly limit falls back to 5 with a
  WARN. The test properties carry `hourly-limit=1000`, high rather than off.
- **An unreachable database refuses the upload with 503** rather than admitting it unchecked. The collection is on the
  reset's `KEEP` list. `GET /api/v2/modpacks/upload/allowance` is read-only, feeds the upload page, and is where the
  scanner's ban state and the blacklist are added.

## The generation limit (`web/generation`)

- **`GenerationLimitFilter` sits at `UploadLimitFilter.ORDER + 1`**, so a request refused across sites, for maintenance,
  for its address or by the upload limit spends none of its budget. It decides on the normalised path, the method and the remote address
  only, writes through `EarlyRefusal`, and refuses a full queue (`QueueOccupancy.isFull`) *before* it counts the request.
  The controller asks again, atomically, through `TaskExecutionServiceImpl.admit`, and both answer `503` `QUEUE_FULL` with
  `Retry-After: 60`. `GenerationLimitFilterTest` holds the order, both budgets apart, and the cross-site refusal spending
  nothing.
- **The capacity counts builds in flight, the running one included, and only `admit` refuses for it.** An upload's
  build goes through `submitTaskInQueue`, is never refused for a full queue, and counts.
- **The generation limiter and its store are deliberately not beans.** `GenerationLimitConfiguration` builds them inside
  the filter's registration, because a second `HourlyLimiter` or `AdmissionStore` bean would make every by-type
  injection of the upload limit's ambiguous. `GenerationQueueCapacity` is the bean the queue takes its capacity from.
- **`GenerationAdmission` is on the reset's `KEEP` list** for the upload limit's reason: a reset must not hand out a fresh
  hour. The test properties carry `generation-ip-restriction.hourly-limit=1000`, high rather than off.

## The virus scan (`web/scan`) and bans

- **An upload is scanned in the background, never inside its request.** `ModPackController.uploadModPack` checks the
  form and hands the upload to `UploadIntake`, which lands it in `<home>/quarantine`, answers 202 with an
  `UploadProgress`, and runs `UploadScreening` and then `UploadCommit` on a worker. A scan of a large modpack takes
  minutes (214 MiB, 238 jars: 323 s on one core), so it holds neither the request nor the maintenance gate; only
  `UploadCommit` enters the gate. `UploadIntakeTest.theScanRunsOutsideTheMaintenanceGate` pins it.
  - **The quarantine is outside the modpacks root on purpose:** the 00:30 file sweep deletes every file there no row
    names, landing copies included. Each quarantined file belongs to its task, which deletes it in a `finally`
    whatever the outcome; startup empties the directory (`UploadQuarantine.prepare`), and the reset leaves in-flight
    files to their tasks. So a landing name is unique (`<millis>-<uuid>-orig-<name>`, the name cut to 150 bytes), a
    failed landing deletes what it wrote and is answered 500, and a task ends its upload whatever it throws, an
    `Error` included, before rethrowing: an upload left SCANNING is polled forever and never forgotten.
  - **The workers are as many as `max-concurrent-scans` (1 to `WebserviceConfig.MAX_SCAN_CONCURRENCY`, 64), with room
    for four times as many to wait** (`UploadIntakeConfiguration.WAITING_PER_WORKER`). A full queue refuses at once
    with 503 `SCANNER_UNAVAILABLE`, which bounds the disk waiting uploads hold. `QuarantineRoom` refuses one with 503
    `QUARANTINE_FULL` before it lands, scanning on or off, when it would pass `quarantine.budget-mb` or leave less than
    `quarantine.free-space-floor-mb` free. Arrivals at one moment are decided apart, so each can pass the budget by its
    own size; the floor protects the disk. The pool is an `Executor` bean, which alone makes Boot drop its
    `applicationTaskExecutor`; `spring.task.execution.mode=force` in `application.properties`
    keeps it, and `WebServiceContextTest` checks that both exist.
  - **What an upload came to lives in memory for an hour after it ended** (`UploadIntake.KEPT`) and is read through
    `GET /api/v2/modpacks/upload/{uploadId}`. A restart loses it and any scan in flight, so the page reports a 404 as
    an upload to send again. One instance, like the upload limit. The route's id pattern `[0-9a-f-]+` is what keeps
    `upload/allowance` from being read as an id; `ModPackUploadRouteTest` pins both.
- **`UploadScreening` decides from a scan whether an upload may be stored**, and its refusal is the upload's `answer`.
- **Six outcomes, and a signature is the only threat.** `ScanOutcome.of` reads clamd's reply:
  - a signature is `Threat`;
  - any `Heuristics.*` name, or clamd's size-limit `ERROR` even cut off after `INSTREAM size`, is `NotScannable`;
  - a reply that begins `stream:`, or is cut off within those letters, and is neither `stream: OK`, a whole `FOUND` line
    nor an `ERROR` line may be naming a threat: cut off it is `IncompleteVerdict`, whole `UnrecognisedVerdict`. An
    `ERROR` line that also says ` FOUND` counts as such a reply, since clamd's errors name no signature; only the size
    limit's answer, read first, stays `NotScannable`;
  - anything else is `Unavailable`.

  Only a threat bans. Fail-open lets only `Unavailable` through, never either verdict that may have been naming a threat;
  all three are refused as `SCANNER_UNAVAILABLE`. Never report a scanner that failed as a malicious file.
- **`ClamdClient` is in-house `INSTREAM` over TCP, with no dependency.** It sends chunks of at most 64 KiB as it reads
  them (`aLargeStreamIsSentWhileItIsReadNeverHeldWhole` withholds the last chunk until clamd has the first). It checks
  for an early reply before every chunk, because clamd answers and closes once a stream exceeds `StreamMaxLength`, and
  a reset after that close can lose the answer. A deadline closes the socket after `timeout-seconds`, since
  `SO_TIMEOUT` does not cover a write clamd stopped reading. A reply cut off before its NUL is read by its text, so it
  decides as before, and comes back with `ClamdReply.complete` false: the client logs a WARN with its length. A cut-off
  reply that reads as a recognised answer, a whole `FOUND` line or the size limit's words, decides as it would complete
  and is logged the same way, escaped and capped. Any other cut-off reply is `IncompleteVerdict` when it began a verdict
  and `Unavailable` otherwise, named by its length alone, so no log carries the bytes of a reply nothing recognised,
  which are whatever answered on that port. A complete unexpected reply is clamd's own diagnostic:
  it is logged escaped (control and non-ASCII characters as `\r`, `\n`, `\t`, `\uXXXX`), cut at 256 characters and
  followed by its length in bytes, so it can neither forge a log line nor drive a terminal. A signature, a heuristic's
  name and the size limit's words are escaped and cut the same way, since they reach the log too.
- **The first upload clamd answers waits for one `STATS` exchange** (`UploadScanner.checkCapacity`, which warns when
  `max-concurrent-scans` exceeds clamd's `MaxThreads`). That exchange has its own deadline, `ClamdClient.STATS_TIMEOUT`,
  never the scan's: a clamd whose threads are all busy may queue it, and the scan's `timeout-seconds` would hold that
  upload's answer for up to fifteen minutes.
- **LANDMINE — JUnit's `@Timeout` interrupts by default, and a blocked socket write ignores interrupts.** The client's
  two timeout tests carry `threadMode = SEPARATE_THREAD`; without it, a broken deadline hangs the run instead of failing.
- **`AddressBanFilter` refuses every `/api/` request from a blacklisted or banned address (Griefed's call,
  2026-12-14)**, writes and reads alike. It sits at `MaintenanceFilter.ORDER + 1`, ahead of both limits, so a refused
  address spends no budget and the generation queue is never asked about it. Three things stay open:
  - `GET .../upload/allowance`, which says until when the ban holds;
  - `GET .../upload/{uploadId}`, the poll that carries the threat answer which created the ban; refusing it would leave
    a newly banned uploader polling an upload the page then reports as unknown;
  - `OPTIONS` preflights.

  The page outside `/api/` loads. With bans on, an unreachable database refuses with 503, since the ban cannot be
  checked; the blacklist is in memory and still answers 403. One `UploadBan` per key (unique index), a TTL at its own
  `until` (`expireAfter = "0s"`), every check by time. `UploadBans` is the switch: off, it neither creates nor enforces a
  ban. On the reset's `KEEP` list.
- **`UploadBans` also holds the whitelist and the blacklist (`AddressLists`, read once at startup), and takes the
  client's remote address, deriving the `ClientKey` itself.** A whitelisted address is never banned nor held by a stored
  ban, but is still scanned and still limited. A blacklisted one is refused by `AddressBanFilter` before its ban is
  looked up, with 403 `BLACKLISTED` and no `Retry-After`, whatever the limit's and the bans' switches say. The narrower
  entry decides between the lists, and a tie blacklists. An entry is matched against the whole address, never widened
  to the /64, and only a full dotted quad is an IPv4 entry: `InetAddress.ofLiteral` reads `10.8` as `10.0.0.8`. Nothing
  carries the client key on the request; whatever needs it derives it from `request.remoteAddr`.
- **`ClamdIT` runs only against a real clamd named by `SPC_TEST_CLAMD=host:port`, and skips otherwise. Nobody supplies
  it in CI.** Start one with the dev compose profile, which publishes `127.0.0.1:3310` and needs about 1 GB:
  `docker compose -f docker/docker-compose-dev.yml --profile clamav up -d clamav`, then
  `SPC_TEST_CLAMD=127.0.0.1:3310 ./gradlew :serverpackcreator-app:test --tests '*ClamdIT'`. It builds the EICAR file
  from two halves at runtime: never commit the whole string, which trips antivirus on developer machines and CI hosts.
- **`ClamdCapacityIT` measures clamd's scan capacity on a host, through the webservice's own scanner, and runs only when
  `SPC_MEASURE_CLAMD` names a clamd.** `claude-docs/SCAN-CAPACITY.md` has the procedure and how to read it; size
  `max-concurrent-scans` from that, never from a laptop. Run it with `--rerun`: the environment is not a task input.
  The measured clamd needs `DisableCache yes`, or every repeat of a fixture is answered from clamd's clean-file cache;
  the runner stops at the first level that looks answered from it. `ScanCapacityMeasurementTest` pins the harness's own
  mechanics against `FakeClamd`.
- **A Mac that sleeps distorts clamd's time limits.** clamd's `MaxScanTime` runs on the Docker VM's wall clock, which
  jumps forward on wake, so a scan measured across a sleep reports `Heuristics.Limits.Exceeded.MaxScanTime` early.
  Measure under `caffeinate`, with a monotonic clock on the client side.

## Indexes are created after startup, never during it

- **LANDMINE — do not set `spring.data.mongodb.auto-index-creation=true`.** It makes `MongoTemplate`'s bean
  creation run `createIndexes` during context refresh, so an unreachable MongoDB kills startup
  (`MongoTimeoutException`, refresh cancelled). `docker/docker-compose.yml` starts the app alongside its `db`
  service, so losing that race is the normal first boot. The line sits commented out in `application.properties`
  with that reason; leave it so.
- `DeclaredIndexCreator` creates them on `ApplicationReadyEvent` instead — the same trade the migration
  runner makes, and for the same reason. Failures are logged and swallowed: a missing index makes a query
  slower, an exception there would take down an application already serving, and the next start retries
  because creating an existing identical index is a server-side no-op.
- **`@Indexed` stays the single declaration.** Definitions come from the mapping context via Spring Data's
  `MongoPersistentEntityIndexResolver`, so adding an index to an entity needs no change to the creator, and
  nothing is restated in two places. `IndexStore` is the seam, for the same reason `MigrationStore` is.
- **LANDMINE — `src/test/resources/application.properties` shadows the shipped one on the test classpath.**
  So *no* test runs with the shipped web configuration — `WebServiceContextTest` boots over the test copy, and a
  bad shipped setting stays green. When a shipped setting matters, read that file explicitly (enumerate
  `getResources("application.properties")` and discard the test copy — `DeclaredIndexStartupTest` does) *and*
  assert the behaviour in a booted context. A guard that reads a shipped file is not a test that runs with it.
- With no database reachable, each context boot pays a driver server-selection timeout per operation (the
  migration runner's read, the index creation). Keep new `@SpringBootTest` properties **identical** to
  `WebServiceContextTest`'s so Spring's context cache reuses one boot; a divergent set costs a whole extra boot.
- **The test URI carries `?serverSelectionTimeoutMS=250`; do not remove it** — it is what keeps the module suite
  fast (each unbounded boot waits out the 30 s default). The URI these tests bind is
  `src/test/resources/serverpackcreator.properties` via `application.properties`' own `spring.config.import` (and,
  for `DatabaseUriPropertyTest`, its `@DynamicPropertySource`); `processTestResources` does not touch it. Pinned by
  `TestDatabaseTimeoutTest`, which reads the *processed* file under `build/resources/test`.
- **H2 is not an option.** The driver speaks the MongoDB wire protocol and `ConnectionString` accepts only
  `mongodb://`/`mongodb+srv://`; there is no adapter and Spring Data MongoDB has no relational backend.

## A real MongoDB runs in the test JVM

- **`de.flapdoodle.embed.mongo.spring4x` starts a real `mongod` in-process — no Docker.** Docker's own
  MongoDB images refuse to start on Linux kernels 6.19+
  ([SERVER-121912](https://jira.mongodb.org/browse/SERVER-121912)). Use the `spring4x` artifact (the Boot 4 line);
  `spring3x` against Boot 4 is flapdoodle issue #77 and fails on the changed Mongo autoconfiguration.
- **LANDMINE — the dependency is not inert. `EmbeddedMongoAutoConfiguration` activates for EVERY Spring
  context on the test classpath** and throws *"Set the de.flapdoodle.mongodb.embedded.version property"*
  when it is absent. Every `@SpringBootTest` therefore opts **in** (`EmbeddedMongoAvailable.VERSION_PROPERTY`; MongoDB 8.3, the newest line flapdoodle can download, while compose deploys 9.0 — see `MONGOD_VERSION`)
  or **out** (`spring.autoconfigure.exclude=de.flapdoodle.embed.mongo.spring.autoconfigure.EmbeddedMongoAutoConfiguration`).
- **Two classes must stay opted out.** `DatabaseUriPropertyTest` asserts that the *configured* URI reaches the
  driver, and an embedded server overrides it (mongod binds its own port, the write goes there), which would
  quietly defeat the guard. `DeclaredIndexStartupTest` asserts the context starts without a database.
- **`WebPersistenceIT` is where questions about the database itself belong** — an index that exists, a
  migration that rewrites a document, an upload round-tripping GridFS *and* the filesystem, a row written
  before a schema change that still reads back. Everything else in this module pins persistence against
  Spring Data's own machinery (`MongoMappingContext`, `QueryMapper`, `PartTree`), which is the right
  substitute for "does this declaration mean what I think" and no substitute for "does the database do it".
- **`EmbeddedMongoAvailable` skips rather than fails where `mongod` cannot start**, because CI runs on
  `ubuntu-latest` and the kernel is not ours to pin. **A skipped guard proves nothing** — a CI run that skips
  these has no database coverage at all and still goes green; the skip message is the only thing that says so.
  After a red CI run, check whether the green one actually *ran* these.
- **LANDMINE — the start budget is 180 s, set by `EmbeddedMongoAvailable.START_TIMEOUT_PROPERTY`; flapdoodle's
  30 s default is not survivable on a loaded CI runner.** The probe and the contexts must carry the **same**
  budget: a probe more patient than what it vouches for approves a start the context then fails on, and a less
  patient one turns a database failure into a green skip. The property is verifiably consumed (set it to `1` and
  every test in both classes fails with `no failure or success message after 1ms`) — re-check that if you touch
  it, because a silently ignored key is this module's recurring failure mode.

## The download route streams, and four things keep it that way

`ModPackController.downloadModpack` / `ServerPackController.downloadServerPack` return
`ResponseEntity<Resource>` over a `FileSystemResource`. Spring writes that with `StreamUtils.copy`, so
nothing buffers — and `ArchiveStreamingTest` pins it by asserting the body is **not** a `ByteArrayResource`.
Keep the return type.

- **Spring handles `Range` itself for a `Resource` return value — do not add `ResourceRegion` code.**
  `AbstractMessageConverterMethodProcessor` sets `Accept-Ranges: bytes`, converts to regions on a `Range`
  header, answers 206 with `Content-Range` and 416 when unsatisfiable (read out of `spring-webmvc` with `javap`).
  Pinned by `ServerPackControllerTest.aRangeRequestIsAnsweredWithThatRangeSoADownloadCanResume` and, for both
  routes, the suffix, multi-range, unsatisfiable and `HEAD` cases in `DownloadRangeTest`. **A grep of this
  repo finds none of it**, because it is the framework's — don't conclude Range support is absent. It is what
  lets a multi-gigabyte download resume.
- **A download is counted once, not once per request.** Both routes ask `DownloadCount.isNewDownload`: a `GET`
  without `Range`, or whose first range starts at byte 0, counts; a resume, a further segment, `HEAD`, a
  malformed or unsatisfiable range, and a `bytes=0-0` size probe do not (unless that byte is the whole archive).
  Pinned in `DownloadRangeTest`.
- **A count is one atomic `$inc` that never inserts: never `findById`, change, `save`.** Downloads go through
  `findAndModify` (which hands back the pack to record), votes through `updateFirst`. Saving a whole document read
  earlier loses concurrent counts, and since neither entity has `@Version`, re-inserts a pack a reset deleted in
  between. `CountingIT` casts a hundred concurrent votes and downloads against a real MongoDB.
- **After its creation a modpack is written field by field, never saved whole.** The generation queue holds a copy read
  when the build was requested, and the cleanup one read a moment earlier. So `ModPackService.recordProgress` and
  `removeServerPack` update only their fields, with `updateFirst`, which never inserts:
  - `recordProgress` does a `$set` of the status, a `$set` of the project fields only when a check found a project, and an
    `$addToSet` of a generated server pack. It answers whether the modpack was still there. A generation whose last write
    is not made deletes the server pack it stored, which nothing would refer to, and ends; that happens when its modpack
    was deleted, or when its task was cancelled before that write. A cancel after the write keeps the linked pack;
  - `removeServerPack` does a `$pull`.

  The status stays the last build's. A whole-document save of such a copy dropped another build's
  server pack and the downloads counted meanwhile, and brought back a modpack the nightly cleanup had deleted. `ModPackFieldUpdatesIT`
  pins all three against a real MongoDB; there is no `saveModpack` to reach for.
- **Nothing may wrap the response stream.** There is no `ShallowEtagHeaderFilter` (it buffers the whole
  body in memory to hash it), no `server.compression.*`, and no `WebMvcConfigurer` anywhere in the module.
  Adding any of the three silently undoes the streaming the test above thinks it is guarding — the body
  would still not be a `ByteArrayResource`, so the guard would stay green.
- **`FileSystemStorageService.load` resolves `$id.zip`; never match by substring.** `ConfigurationHandler.isZip`
  extracts an archive into a sibling directory named after it, so the root holds `anId.zip` **and** `anId/`, and a
  path-contains-id scan serves whichever the listing yields first. The remaining legacy fallback is restricted to
  regular files and matches the entry's own name, not its path.
- **`cache(GridFSFile, GridFsResource)` deliberately does not hash.** It is the GridFS fallback on the download
  route, inside the request, and `StorageSystem.cacheFile` discards the hash anyway. Pinned by
  `recoveringAnArchiveFromGridFsDoesNotHashItOnTheWayOut`, which also asserts the bytes still arrive, so "never
  hashes" cannot be met by never working.

**LANDMINE — `ServerPack.fileName` is a name, never a path, and its getter enforces that.** The write site stores
`.name`, and the getter reports `File(it).name` so legacy rows holding an absolute path stop exposing the server's
filesystem layout without rewriting stored documents. The field is serialised under `/api/v2/serverpacks/{id}`
and used for the `Content-Disposition` header. `zipBuilder` already suffixes `_server_pack.zip`, so the controller
must **not** re-append a suffix. The SPA names nothing itself (a bare `download` attribute) and shows this same
`fileName`, so a wrong name here reaches users directly — **never add a client-side rename that would hide it: a
guard rail in one adapter is a reason a bug stays unreported.** Keep the
test fixture production-shaped (a real path with suffix): a fixture that cannot occur in production is not a pin.

## The web module's mod-lists are embedded, not referenced

- `RunConfiguration.startArgs` / `clientMods` / `whitelistedMods` are `MutableList<String>` **embedded in the
  document**. **Do not reintroduce** `@DBRef` collections (`StartArgument` / `ClientMod` / `WhitelistedMod`) for
  them: a document whose only field is its id stores nothing, and the eager join costs a round-trip per entry and
  fans every read out across collections. Building a configuration costs two repository calls, pinned by
  `RunConfigurationServiceTest.buildingAConfigurationCostsTwoRepositoryCalls`.
- **LANDMINE — `In` in a derived query name means "contains any of", not "equals".** The duplicate lookup is
  `…AndStartArgsAndClientModsAndWhitelistedMods`, an exact array match; an `…In` variant reuses a configuration
  that shares a *single* mod with the one being created.
- **The JSON shape is part of this contract, and the SPA is not its only consumer.**
  `RunConfigurationController` returns the entity itself under `/api/v2/runconfigs` — a *versioned* path — so the
  entity's fields are the response body. Changing it means changing all of these in the same commit:
  `serverpackcreator-web-frontend/src/types/api.ts` (declares `string[]`), `RunConfigurationCard.vue` and
  `SubmitModPackForm.vue` (two sites), **and the published description in `serverpackcreator-help`** —
  `Writerside/api-docs.yaml` plus the response samples in `Run-Configs.md`, `Server-Packs.md` and `Modpacks.md`,
  which embed a run-configuration too. **Nothing in the build catches the last group** — `serverpackcreator-help`
  is not a Gradle module. `springdoc` is `developmentOnly`, with the `bootRun` + `curl` command beside it in
  `serverpackcreator-app/build.gradle.kts`, so **regenerate rather than hand-edit**. Only the `info:` block is
  applied by hand afterwards, and says so: springdoc cannot be configured from an annotation on a production
  class, and its defaults are "OpenAPI definition", version `v0` and a `servers` entry for `http://localhost:8080`.
  (Known older drift: `id` typed `integer` where the entities use `@MongoId(FieldType.STRING)`.)
- **`web/migration/` is the pattern to copy if another stored shape changes.**
  - `RunConfigurationListMigration` is the per-document rewrite — join-free (a DBRef's `$id` is the value, so it
    works even after the referenced collections are dropped), tested without a database. It uses `MongoTemplate`
    rather than the repository, necessarily: the mapped type cannot read the old shape.
  - `RunConfigurationListMigrationRunner` applies it on `ApplicationReadyEvent`, not during context startup, so an
    unreachable database delays the migration instead of blocking the boot. Idempotent and element-wise, so an
    interrupted run is *completed* on the next start; orphaned collections are dropped only after a fully
    successful pass. Failures are logged and swallowed on purpose.
  - **Its safety decisions are behind `MigrationStore`, and that is the point.** The ordering (every rewrite
    before any drop), the skip (never drop when nothing was rewritten) and the swallow (an unreachable database
    must not fail the boot) are what can lose data if wrong. `RunConfigurationListMigrationRunnerTest` asserts
    them against a recording double. Copy this seam for the next migration.
  - `MongoMigrationStore.findAll` materialises the collection rather than streaming the cursor, deliberately:
    writing while iterating a live cursor can return a moved document twice, harmless only while every rewrite
    is idempotent.
  - **The retry promise is half true:** the rewrite retries on the next start, the *drop* does not — a pass that
    rewrote everything then failed to drop leaves those collections for good. Harmless, not self-healing.
  - Against an unreachable *localhost* Mongo the listener fails fast (connection refused); a black-holing remote
    host would wait out the selection timeout instead.

## Testing patterns

- **Standalone MockMvc per controller** (not `@SpringBootTest` full-context) is the established
  pattern: real API beans (cached version manifests make `VersionMeta` work offline), `springmockk`
  available for mocking Mongo repositories. **`VersionsControllerTest` is the template.** All seven
  web controllers are covered (versions, settings, modpack, serverpack, runconfiguration, events,
  stats).
- **Web-entity IDs are `private set`** (Spring Data `PersistenceCreator`); tests assign them via the
  `assignEntityId` reflection helper.
- **The controller tests `mockk()` their service, so a green controller test says nothing about the
  service.** `EventServiceTest` and `RunConfigurationServiceTest` test the services directly with mocked
  repositories. They pin the *outcome* — which entries the built object holds and which reach `save` —
  deliberately **not** the number of repository lookups, which is an implementation detail.
- `WebServiceArgumentsTest` covers `WebService.springArguments` **and** `configLocationArgument` — pure
  composition, no context, extracted from `start()` because it hands them straight to Spring Boot. The
  config-location tests pin the **order** of the eight property-file locations, because later locations win and
  the two `overrides.properties` entries must stay last — that is where a container's `spring.mongodb.uri`
  arrives from (see the Mongo landmines above).
- **`WebServiceContextTest` boots the real application context, and needs no database.** The MongoDB driver
  connects lazily, so every bean is constructed and every injection point resolved without a server; it catches
  wiring breaks (a new constructor parameter, a misplaced annotation — removing `@Service` from `EventService`
  fails it). **Landmine:** every schedule is disabled in it via Spring's `CRON_DISABLED` (`-`) —
  `FileCleanupSchedule` deletes modpack files whose IDs are absent from the database, and a suite running at
  midnight against an unreachable database must not find out what that does. Keep them disabled if you add cases.
- **`web/storage` and `web/scheduling` have their own tests; copy their patterns.** `StorageSystemTest` drives the
  real `FileSystemStorageService` against a `@TempDir` with only the GridFS collaborators mocked;
  `DatabaseStorageServiceTest` asks Spring Data's own `QueryMapper` whether an id `String` maps to an `ObjectId`,
  pinning the GridFS lookup **without a database**; `DownloadRowMappingTest` asks the `MongoMappingContext` which
  property is the id and whether a `Sort` names a field the document actually has — a sort on an absent field is
  not an error in MongoDB, it simply does not order. Remember `ModPackControllerTest` mocks the service, so
  nothing below `ModPackService` is covered by controller tests.
- **`cleanFiles` and `cleanDatabase` are `private`.** Spring invokes them reflectively through
  `@Scheduled`, and so do their tests. Do not widen them to make testing easier.
- **LANDMINE — do not edit `-api` or `-app` sources while a test task is running.** The test JVM loads classes
  lazily, so a recompile underneath it surfaces as `NoClassDefFoundError` in unrelated tests — indistinguishable
  from a real regression. Wait for the run.
- GUI: view-model unit tests; Swing views stay dumb. CLI/entry-point logic pinned by
  `CommandlineParserTest` (headless-independent branches only) and `MigrationManagerTest`
  (mockk-mocked `ApiProperties`, version ranges chosen to never hit a real migration method, plus a
  pin on `LAMBDA_SUFFIX` — the regex stripping the compiler's `$0lambda$1` off a migration method's
  name, which both discovery and version parsing run every declared name through).
- **`VersionCheckerTest`** covers the update-check comparison offline: the class is abstract and `allVersions()`
  is its only data source, so a canned subclass exercises the whole alpha/beta path. **The fake's
  `latestVersion()` computes the newest rather than taking the list head, deliberately:** the real
  `allVersions()` comes from a repository API whose ordering nothing guarantees, and a newest-first fixture
  cannot catch code that depends on ordering.
- **Pre-release ordering is channel-first.** `preReleaseChannel` (alpha < beta < release) with the number as
  tie-break, and `isVersionNewer` (semantic version first) for latest-of-channel — never compare only the number
  after the dot, and never require a candidate to be both newer *and* higher-numbered. **Landmine:**
  `isNewAlphaAvailable` has no explicit "a beta is never offered an alpha" guard because the channel ordering
  subsumes it — weaken that ordering and the rule disappears, and only
  `VersionCheckerTest.aBetaIsNotOfferedAnAlphaOfTheSameVersion` will say so.

## Landmines & verified quirks (durable)

- **A migration edits a home's `log4j2.xml` only where it recognises what a release wrote, and edits it in place.** A
  home keeps the file it was first given, so `MigrationMethods.OneZeroPointZeroPointZero` is the only way 10.0.0's
  `PluginsLogger` entry and rolling reach it. `LogRollingMigration` touches `ApplicationLogger` and `PluginsLogger` alone,
  and only when their rolling is exactly one shipped shape. It compares with whitespace between and inside tags reduced,
  and skips anything inside a comment. A hand-changed rolling, or a file that does not parse (a DOCTYPE is refused), is
  left byte for byte and reported. If the rolling step throws, `rollingOrNull` logs it, and the `PluginsLogger` change is
  still written and reported beside the failure. The step is a constructor parameter, so a test can make it throw. Its fixtures under `src/test/resources/migration/log4j2/` are the files 6.0.0, 9.1.0
  and the 10.0.0 development line shipped. The 10.0.0 one must migrate to the shipped file byte for byte, so a change to
  the shipped rolling has to change the migration too.

- **Every launcher enables native access; a new one must too.** FlatLaf (GUI) and JLine (`-cli`) load native
  libraries, and Java 24+ prints a JEP 472 restricted-method warning for that, which a future release turns into
  a failure. The boot jar's manifest carries `Enable-Native-Access: ALL-UNNAMED` for every `java -jar` launch;
  anything that starts a main class instead passes `--enable-native-access=ALL-UNNAMED` (install4j's
  `vmParameters`, the jpackage image's `$JavaOptions`, `bootRun`, the test JVMs, the grinder's start script).
- **An empty path is the working directory on Java 25** (the landmine is in `serverpackcreator-api/CLAUDE.md`).
  The CLI's directory prompt, `-scan`, `-cgen`, the interactive generator, the GUI's "open modpack" item and the
  modpack chooser test emptiness before they ask `File`; keep that order in any new path check. The chooser's start
  folder is `ConfigEditor.modpackChooserStart`, pinned by `ModpackChooserStartTest`.
- **LANDMINE — never construct a `Scanner` over `System.in`; prompt through `cli/ConsolePrompt`.**
  `Scanner.close()` closes its source, `System.in` cannot be reopened, and JLine's POSIX terminal holds that
  *same* descriptor as its pty slave (`OsXNativePty`/`LinuxNativePty.current()` pass fd 0; `getSize()` calls
  `ioctl(slave, TIOCGWINSZ)`). Closing it kills the calling shell: the next `readLine` raises
  `Error calling ioctl(TIOCGWINSZ)` inside a `java.io.IOError` — an **Error**, which escapes the shell's per-line
  `catch (e: Exception)` and ends the session. `ConsolePromptTest.noCommandReachesSystemInOnItsOwn` greps the main
  source for `Scanner(System.` and expects nothing.
- **All prompting goes through one `ConsolePrompt`; do not copy prompt loops.** Copied loops drift (wrong
  validation for the thing asked, offered values the matcher rejects). **`readChoice` takes one map**: its keys are
  both what is listed and what is matched, so "offers a choice it will not accept" is unrepresentable.
- **A path argument names itself when it is wrong.** `CommandlineParser.pathAfter` records the path as given and
  returns `null` only when the flag is absent or is the last word; it does **not** decide whether the path is
  usable. That belongs to whoever runs the thing, which is the only place that can name it. Never `get()` an
  Optional path in `ServerPackCreator.run`; when fixing one verb's argument handling, fix every verb's (SCAN,
  CLIENTSIDE_REPORT, VERIFY_CLIENTSIDE, CLIENTSIDE_APPLY, `-config`) — fix the class, not the reported instance.
- **A one-shot run's exit code means something, and `main` must not exit on success.** `run()` returns
  `EXIT_SUCCESS`/`EXIT_FAILURE`, and `main` calls `exitProcess` **only** for a failure. **LANDMINE —
  never `exitProcess(0)` there:** GUI and WEB return from `run()` the moment they hand off to the Swing
  EDT and the embedded server respectively, and both keep the JVM alive on non-daemon threads, so
  exiting on success kills the window or the server as it finishes starting. Bad/missing `-config`, bad `-cgen`,
  bad `-scan`/`-clientsidereport` exit `1`; good `-cgen` and `-help` exit `0`.
  `-withallinconfigdir` fails if **any** config failed, but an empty configs-directory is success —
  nothing to do is not a failure, an unreadable directory is.

- **LANDMINE — FlatLaf's `SystemFileChooser` has no per-file `accept` callback; do not write a `FileFilter`
  subclass expecting one.** `SystemFileChooser.FileFilter` declares **only** `getDescription()` (verified with
  `javap`), because the chooser drives a *native* OS dialog that cannot call back into Java per file. Its only real
  filters, `FileNameExtensionFilter` and `PatternFilter`, are `final` and purely declarative. A subclass adding
  `accept(File)` overrides nothing, compiles **without** `override` — the tell — and is never invoked. Directory
  validation lives *after* the dialog returns, via `File.testFileWrite()` plus a `settings_directory_error` dialog
  (`GlobalSettings`, `WebserviceSettings`) — keep it there. If a restriction is ever needed *inside* the dialog,
  the mechanism is `setApproveCallback`, not a filter.
- **`@get:JsonProperty` on Boolean settings fields:** Jackson drops the `is` prefix otherwise, so
  the frontend (`setting-store.js`) reads `undefined`. Keep the annotation on Boolean web-entity
  getters.
- **Responses go through Boot's Jackson 3 mapper, which finds the Kotlin module on the classpath**
  (`runtimeOnly(libs.jackson3ModuleKotlin)`, versioned by Boot's BOM). springdoc learns Kotlin's nullability through
  it, which is where `api-docs.yaml` takes its `required` lists from. `ResponseShapesTest` pins the JSON of every
  response type through that same mapper, so a module or mapper change that moves a field fails there, by name. The
  filters' early refusals are written with the API's Jackson 2 mapper instead (`BeanConfiguration.objectMapper`).
- Stats download-history routes: server packs are `/downloads/serverpacks/{id}` (must not collide
  with the modpack-history route `/downloads/modpacks/{id}`).
- **Settings dirty-check normalizes on store/read, so the GUI must reload after save.** Several
  `ApiProperties` settings are normalized when written or read — `WebserviceConfig` migrates the
  database URI, the locale is parsed, and `PathsConfig.tomcatBaseDirectory`'s **getter has a
  side-effect** (a value deviating from the home-directory is reset to it on read). The settings
  panels' `hasUnsavedChanges()` compares the raw widget value against the (normalized) getter, so
  saving without reloading leaves the unsaved-changes icon stuck on. `SettingsHandling.save()` must
  call each editor's `loadSettings()` after persisting and before `checkAll()` (as `load()` does) so
  the widgets hold exactly what the dirty-check reads back. Don't remove that reload.

## Coroutine ownership (no `GlobalScope`)

- Every GUI coroutine launches on a `gui.utilities.ComponentCoroutineScope` — never `GlobalScope.launch`. It is
  a `SupervisorJob` scope, lazily re-created after a cancel, with synchronized access (launches may start off the
  EDT). Components cancel it from `removeNotify()`; non-components anchor it to their backing component via an
  `AncestorListener` (`ancestorRemoved`) or to the frame via a `WindowListener` (`windowClosed`).
- **`CoroutineStart.ATOMIC` is independently `@DelicateCoroutinesApi`** (unrelated to GlobalScope) —
  the three ATOMIC sites (`ConfigEditor.loadConfiguration`, `IconPreview`, `ControlPanel.generate`)
  keep a narrow `@OptIn(DelicateCoroutinesApi)` for ATOMIC alone, with the start preserved (a
  started generation/load must not be cancellable before its first suspension).
- **`ControlPanel.generate` is anchored to the always-visible bottom-bar panel**, so a running
  generation is cancelled only on window close, never by a tab-switch. Don't re-anchor it to a
  switchable container.
- The check timers register their `ActionListener` in `init` (not the `Timer` super-constructor,
  where `this` is unavailable) so they can launch on an instance scope.

## The config-check timer is on the typing path — keep it cheap

`ConfigCheckTimer` is a **500 ms debounce restarted by a document change in *any* field**
(`ConfigEditor.validationChangeListener` → `checkAll()` → `TabbedConfigsTab.timer.restart()`), and it runs its
whole validation pass for **every open tab** — a user pays for anything it does each time they pause while typing,
multiplied by open configs. Two expensive inputs are memoized in `ConfigEditorViewModel`:

- **`isServerDownloadable`** — an HTTP request to the modloader's maven, existing only to drive a warning label.
  Cached per `(minecraftVersion, modloader, modloaderVersion)`. **Successes are cached, failures are not**,
  deliberately: a published installer does not vanish, but a `false` may only mean the network blinked, and
  remembering it would leave the editor insisting "server unavailable" until restart. Pinned both ways in
  `ConfigEditorViewModelTest`.
- **`packName`** — `checkManifests` parses the launcher manifest (multi-MB) into a Jackson tree; it is re-read
  only when the fingerprint (existence/size/mtime) of the candidates changes. **The fingerprint must read
  `ConfigurationHandler.manifestCandidates`**, never its own copy of the paths — a drifted list makes the memo miss
  real edits. `ManifestCandidatesTest` in `-api` guards it.

Do not build a `PackConfig` per tick. **The concurrency inside is illusory:** the `launch { }` blocks sit inside
`runBlocking { }`, whose dispatcher is the single blocked thread's event loop, so they run sequentially — the only
reason the shared `errors` `ArrayList` is safe. Making them genuinely concurrent introduces a data race.

## SuggestionProvider runs on every keystroke, on the EDT

- The autocomplete set is parsed once and reused until the property changes, keyed on the **raw
  property value** rather than a change-listener — saving suggestions writes it back via
  `storeGuiProperty`, so comparing the string cannot miss an update. The property *read* stays
  per-call on purpose (a map lookup); rebuilding a ~550-entry sorted set was the cost.
- **`allSuggestions()` must keep returning a fresh `TreeSet`.** Every caller mutates it and persists
  the result (`ConfigEditor.saveSuggestions` adds the field value, `InclusionsEditor.saveSuggestions`
  adds and `removeIf`s), so caching the *instance* would corrupt the source and accumulate across
  calls. Cache the parse, copy on the way out. Pinned by `eachCallerGetsItsOwnMutableSet`.
- **LANDMINE — do not "optimise" the prefix filter into `TreeSet.tailSet(prefix)`.** The match is
  case-**in**sensitive while the set's ordering is case-sensitive, so matches are not contiguous:
  `tailSet("op")` skips `OptiFine`. Making the set case-insensitive instead silently deduplicates
  entries differing only in case. A linear `startsWith` over a few hundred parsed strings is
  microseconds.
- `showPopup` uses `revalidate`/`pack`/`repaint`, **not `updateUI()`** — that re-installs the
  look-and-feel delegate and is for a LAF *change*, never per keystroke.

**GUI-verifying a Swing popup without Accessibility permission (`osascript` cannot send synthetic input on this
machine):** write a throwaway JUnit test that drives Swing from *inside* the test JVM (`-app` tests are not
headless) — a real component on a real `JFrame`, characters inserted into the document on the EDT, logging each
visible `JList`'s row count and `preferredSize` while `screencapture` takes stills. Re-assert focus before each
burst (the popup shows only while the component `isFocusOwner`). Delete the harness afterwards.

## ConfigEditor status

Extraction is essentially done: the two genuinely-pure pieces — `hasUnsavedChanges` (15-field
PackConfig dirty-check) and `requiredJavaVersion(minecraftVersion)` — live in
`ConfigEditorViewModel` (which takes `VersionMeta`); the Swing methods are one-line facades. The
remaining ~1,330 lines are legitimate view code (MigLayout wiring, combo-box models, status-icon
updates, event handlers) whose domain logic already lives in the tested API. Don't mechanically
extract thin Swing getters.

GUI hot paths are pinned by *call counts* and set identity, never wall-clock; the web module's persistence
declarations are pinned against Spring Data's own machinery (`PartTree`, `MongoMappingContext`,
`MongoPersistentEntityIndexResolver`) so none of them needs a database.
