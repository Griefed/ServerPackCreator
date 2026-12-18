# Backlog — deferred, agreed-to work

Items consciously deferred, with the reason and enough context to pick them up cold. Newest section first.
Not a wish-list: everything here was looked at, judged worth doing, and postponed for a stated reason.
When an item lands, delete it here and record it in `REFACTOR-LOG.md`.

> **Numbering continues from the highest ID ever issued — it does not restart, and an ID is never reused.**
> A gap in this file means an item landed or was dropped, not that the counter reset; most IDs ever issued have
> no entry here any more, and some are still cited by name elsewhere in the repo, so reusing one silently
> repoints someone else's citation at the wrong item. `git log -S'B<n> —' -- claude-docs/BACKLOG.md` recovers
> what any past ID meant, and is also how to find the highest one rather than trusting a number written here.

Add the next item under a dated section, starting at **B64**.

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

## 2026-12-18 — from the analyze/audit loop on develop

### B67 — `api-docs.yaml` declares neither the paging headers nor the paging 400s: deferred, it needs a dependency

**State:** the generated API description lists every list route's `page` and `size`, and not what `Paging` answers
besides the rows: `X-Total-Count`, `Link`, and the 400 for a page or size out of range, malformed or given twice. A1-31
in the pass-1 audit of 2026-12-14.

**Why it waits:** springdoc generates `api-docs.yaml` and is `developmentOnly` in `serverpackcreator-app/build.gradle.kts`.
Declaring a response header or a status takes `@ApiResponse(headers = ...)` from `io.swagger.core.v3:swagger-annotations`
on the main classpath, which is a new dependency of the shipped jar. The brief this was found under allowed no new
dependency or download, so it waits for Griefed to allow one.

**To pick it up:**
1. Add `swagger-annotations` to the catalog and as `compileOnly` to `-app`. The annotations are only read at
   generation time, so `compileOnly` keeps the shipped jar unchanged; check that against springdoc's documentation first.
2. Declare the two headers and the 400 once, as a shared annotation, and apply it to every list route. An
   `OperationCustomizer` beside `Paging` would do the same, but it is springdoc's own class, so it would need springdoc
   at compile time as well.
3. Regenerate `api-docs.yaml` with the command beside springdoc in `serverpackcreator-app/build.gradle.kts`.

### B68 — the cleanup leaves a deleted modpack's server packs standing: Griefed's decision

**State:** when a modpack's archive is gone, `DatabaseCleanupSchedule` deletes the modpack through
`ModPackService.deleteModpack`, which removes the row and the archive and nothing else. The modpack's server packs stay,
listed by `/api/v2/serverpacks/all` and downloadable, with no modpack naming them. A2-28 in the pass-2 audit.

**Why it is a decision:** a generation that loses its modpack, or is cancelled before it links its pack, deletes the
pack, because that pack was never visible (`fix(web): a server pack whose modpack was deleted while it was generated is
deleted too`, `fix(web): a generation cancelled before it links its server pack deletes the pack`). The packs here
were linked and downloadable, and someone may still be using one, so deleting them would be a new retention rule,
exactly what B42c-1 keeps with the operator.

**To pick it up:** decide whether the cleanup should delete them too. If yes, iterate `modpack.serverPacks` before
`deleteModpack` and call `ServerPackService.deleteServerPack(id)` for each, with a pin in `DatabaseCleanupScheduleTest`
and a behaviour row.

### B69 — the page walk misses a row deleted from the pages it has read: Griefed's decision

**State:** `everyPage` in `serverpackcreator-web-frontend/src/utils/pages.ts` pages by offset, as every list route has
since `breaking(web): every list route answers one page of at most 100 rows, with its total and links`.
- A row deleted from the pages a walk has already read moves one row of the next page onto them. That walk misses the
  row until the next load.
- Rows leave a list only through the nightly database cleanup, a reset, and a generation that ends without linking its
  server pack, so a walk meets this only while one of those runs.
- Insertions are handled. A row pushed onto the next page is kept once, by its id. Only two one-page bursts back to back
  end a walk early (A3-1).
- The pass-4 review found the gap. `everyPage`'s doc and the frontend notes state it.

**Why it is a decision:** closing it means paging by key rather than by offset. The client would pass the last row's
sort key and id, and the route would answer the rows after it. That changes the parameters of the list routes under
`/api/v2`, which clients other than the SPA may call. B67's `api-docs.yaml` work would then describe the new parameters
too.

**To pick it up:**
- **Server:** start from `Paging`, in
  `serverpackcreator-app/src/main/kotlin/de/griefed/serverpackcreator/app/web/Paging.kt`, and each list route's service. Every `ORDER` constant (`ModPackService.ORDER` and its siblings) already ends on the
  document's id, which makes the sort key plus id unique. Each order's `@CompoundIndex` (D3) can serve the range query.
- **Client:** `everyPage` would send the last row's key in place of a page number.

## 2026-12-13 — from the 10.0.0 batch's audit (M10-1 to M10-24)

### B64 — a clamd reply cut off before its NUL: resolved 2026-12-14, logged by its length; Griefed's three calls applied

**Decision:** a reply cut off before its NUL is still read by its text, so the outcome is whatever `ScanOutcome.of` makes
of that text, as before: `stream: OK` is clean, a `FOUND` line a threat (not scannable for `Heuristics.*`), clamd's
size-limit `ERROR` not scannable, and anything else Unavailable, which follows the fail-open setting. What changed is
what reaches the log. `ClamdClient.scan` returns a `ClamdReply` whose `complete` says whether the NUL arrived; a cut-off
reply is logged once as a WARN naming the exchange, clamd's address and the byte count; and an unexpected cut-off reply
becomes Unavailable named by its length (`a reply cut off after N bytes, before its NUL`), so `UploadScreening`'s WARN no
longer quotes it. No log message carries a cut-off reply's bytes. Reading the cut as a protocol error (an `IOException`)
was rejected: it would also have turned a cut-off `stream: OK` or `FOUND` line into Unavailable, which changes the verdict.

**Evidence:**
- The cut is detected in one place, `ClamdClient.readReply`, when the stream ends after at least one byte and before the
  NUL. Before this change nothing told it apart from a complete reply.
- The bytes are capped at 4096 (`MAX_REPLY_BYTES`; a longer reply is an `IOException` whose message carries none of them)
  and decoded as US-ASCII, so CR, LF and ESC pass through. They come from whatever answers on the configured port.
  clamd's `INSTREAM` replies name a signature or an error, not the stream's content, so an uploader does not choose them.
- Where they went: `ScanOutcome.of` put an unexpected reply verbatim into `Unavailable.reason`
  (`unexpected reply: '<text>'`), and `UploadScreening` logs that reason at WARN in both the fail-open and the fail-closed
  branch. `ScanRefusal.unavailable()` takes no reason, so the reason reaches the log and never the client. The first
  version of this change missed that path: its own WARN carried no bytes while the screening's next line quoted them.

**Implemented:** `improv(web): a clamd reply cut off before its NUL is logged, by its length only`.
- An `UploadScreeningTest` case drove `FakeClamd` through the real `ClamdClient`, `UploadScanner` and `UploadScreening`,
  fail-closed (503 `SCANNER_UNAVAILABLE`) and fail-open (stored), and captured every message of both loggers. It was
  observed red with the screening's WARN quoting `unexpected reply: 'stream: Win.Test.EICAR_HDB-1 FOU'`. Since B64-1 its
  cases are `aVerdictCutOffBeforeItsEndIsRefusedWhetherOrNotFailOpenIsOn` and
  `aCutOffReplyThatIsNoVerdictFollowsTheFailOpenSetting`.
- `ClamdClientTest.aReplyCutOffBeforeItsNulIsReportedWithoutItsContent`, observed red with no warning at all, and
  `aCompleteReplyIsNotReported`.
- `ScanOutcomeTest` pins that a cut-off reply that reads as a recognised answer decides as it would complete, and that a
  complete unexpected reply keeps clamd's words. Since B64-1 the cases are:
  - `aCutOffReplyHoldingAWholeVerdictDecidesAsItWouldComplete`;
  - `aVerdictCutOffBeforeItsEndIsIncompleteAndAnyOtherCutOffReplyIsNoAnswer`;
  - `aCompleteUnexpectedReplyKeepsItsWordsAndItsLength`.

**Decided by Griefed, 2026-12-14:**
- **B64-1, a verdict cut off before it ended, is refused even under fail-open.** A cut-off reply that had begun a verdict
  about the stream (`stream:`) and holds neither the clean verdict nor a whole `FOUND` or `ERROR` line is
  `ScanOutcome.IncompleteVerdict`, which `UploadScreening` refuses as `SCANNER_UNAVAILABLE` whatever `clamav.fail-open`
  says, because it may have been naming a threat. The screening's refusal is the existing one, a 503 with
  `Retry-After: 60`; the upload is scanned in the background, so a client sees the upload's 202 and then, on polling,
  `state` `REFUSED` with `rejection` `SCANNER_UNAVAILABLE` and `retryAfterSeconds` 60. Whole verdicts, a cut-off `stream: OK`, a
  cut-off whole error line and a cut-off reply that is no verdict about the stream decide as before.
  `fix(web): a clamd verdict cut off before its end is refused, even under fail-open`.
  - `UploadScreeningTest.aVerdictCutOffBeforeItsEndIsRefusedWhetherOrNotFailOpenIsOn` was observed red with "the upload
    was admitted" under fail-open.
  - `aCutOffReplyThatIsNoVerdictFollowsTheFailOpenSetting`, `aCutOffCleanVerdictIsClean` and
    `completeVerdictsDecideAsTheyAlwaysHave` pin what stays.
  - `ScanOutcomeTest` pins the classification.
- **A size-limit answer cut off by a reset is still not scannable.** This is a call made while applying B64-1, not one
  of Griefed's three, so it is its own commit:
  `fix(web): a size-limit answer cut off by a reset still refuses the upload as not scannable`.
  - The case: clamd answers a stream past `StreamMaxLength` with `INSTREAM size limit exceeded. ERROR` and closes, and a
    reset can cut that answer off. Cut off, it read as no answer, so fail-closed refused it as scanner trouble, and
    fail-open would store an unscanned file of over 2 GB.
  - Now: cut off after at least `INSTREAM size`, it can only be that answer, so it is `NotScannable` (422
    `NOT_SCANNABLE`, no ban) whatever the fail-open setting. A shorter fragment stays no answer.
  - `ScanOutcomeTest.aSizeLimitAnswerCutOffIsStillNotScannable` and
    `UploadScreeningTest.aSizeLimitAnswerCutOffIsRefusedAsNotScannableWhetherOrNotFailOpenIsOn` were observed red (no
    answer, 503).
- **B64-2, a cut-off `stream: OK` stays clean.** The clean verdict is all there is to it, and requiring the NUL would not
  stop a forged answer, which would carry a NUL too. Pinned by `aCutOffCleanVerdictIsClean`.
- **B64-3, a complete unexpected reply is logged escaped and capped:**
  `improv(web): an unexpected clamd reply is logged escaped and capped, with its length`.
  - `ScanOutcome.of` puts it into the reason quoted and made safe: printable ASCII as it is, a backslash doubled, CR, LF
    and tab as `\r`, `\n` and `\t`, and every other character as `\uXXXX`.
  - It is cut between two escapes at 256 characters, the figure the decision write-up proposed (no audit names one), and
    is always followed by its length in bytes: `unexpected reply: 'stream: Can't allocate memory ERROR' (35 bytes)`.
  - `ScanOutcomeTest` pins the escaping, the cap, the cut between escapes, the length and a normal clamd reply, all
    observed red against the raw text first. `UploadScreeningTest.anUnexpectedReplyCannotForgeALogLine` pins that a
    forged line reaches the log as one escaped line.
  - A recognised reply is logged too, a threat's signature or a heuristic's name, and the size limit's words, so those
    are escaped and cut the same way, without the quotes and the length; clamd's own names and words come through
    unchanged. `aRecognisedReplyIsEscapedForTheLogToo` and `aRecognisedReplyCannotForgeALogLine` were observed red with a
    raw escape character in a signature.

- **Since the pass-1 audit (2026-12-18), fail-open stores no reply that may be a verdict.**
  `fix(web): fail-open no longer stores an upload whose clamd reply may be a verdict`.
  - A1-6, B64-1's intent: a reply cut off within the letters of `stream:` (`stre`) is an `IncompleteVerdict` too. An
    empty cut-off reply, or any other, stays no answer.
  - A1-7, Griefed's call D2: a whole reply that begins `stream:` and is neither `stream: OK`, a whole `FOUND` line nor an
    `ERROR` line is `ScanOutcome.UnrecognisedVerdict`, refused whatever `clamav.fail-open` says. clamd adds no newline
    or space to a reply, so only something between it and SPC can produce one, `stream: Eicar FOUND\n` say. It is
    logged with its words escaped, as a complete reply is. Since pass 2's A2-7, a reply ending in ` ERROR` that also
    says ` FOUND` is such a reply too.
  - `ScanOutcomeTest` and `UploadScreeningTest` pin both, observed red first ("the upload was admitted" under fail-open).

### B65 — an error while reporting a stored upload: resolved 2026-12-14, caught and reported

**Finding:** the pin found a defect, not only a gap. `SubmitModPackForm.followUpload` handles a poll with
`.then(ok, fail)`, so an exception thrown while reporting an ended upload (`uploadStored`, or `uploadRefused`) did not
reach the refusal path, but it reached nothing else either: it was an unhandled rejection, nothing told the user, and
when it came before `resetForm()` the form kept waiting at 100 % for an upload that had long ended.

**Decision:** catch it around the report, free the form first (progress cleared, allowance asked again, as every other
end of an upload does), then tell the user that the upload has ended but its result could not be shown, naming the
error and pointing at the modpack list, without calling the upload failed, since the server stored it. The form is freed
before that notification so that it is freed even when no notification can be shown at all; the console then says so.

**Implemented:** `fix(frontend): a stored upload whose report fails is still reported, and the form is freed`.
`SubmitModPackForm.test.ts`'s "reports a stored upload whose own report fails, and frees the form instead of waiting on
it" makes the success notification throw once, standing in for any error in that report, and was observed red with
"the failed report was not told to the user: expected [] to deeply equal [StringContaining]" and an unhandled rejection;
it also asserts that the ended upload is not polled again. "frees the form when no notification can be shown at all"
makes every notification throw, and was observed red with the form still waiting and an unhandled rejection: the first
version of the fix notified before freeing the form, which only survived a notification that failed once. The refusal,
404, unknown-status and unmount tests pass unchanged.

### B66 — size `max-concurrent-scans` from a production-like host: measurement built 2026-12-14; Griefed chose to leave the default unmeasured

**State:** the measurement exists and has been checked against a fake clamd and, locally, against a real one. It has not
yet run on a production-like host, so nothing is sized. `claude-docs/SCAN-CAPACITY.md` describes what runs, which host facts to record,
the procedure and how to read the results.

**Built:** `test(web): measure clamd's scan capacity on a host, through the webservice's own scanner`.
- `ScanCapacityMeasurement`, run by `ClamdCapacityIT`, which is gated by `SPC_MEASURE_CLAMD`.
- `ScanCapacityMeasurementTest` pins:
  - that a level really has that many scans in flight (a barrier);
  - that a failure ends the level and the fixture's climb, and each fixture climbs on its own;
  - the webservice's scanner against `FakeClamd`;
  - that a repeat far faster than the fixture's first scan reads as answered from clamd's cache;
  - the summary's arithmetic.
- Three mutations each turned a test red: one worker per level, no stop after a failure, no end to the climb.
- End to end against a throwaway fake clamd, the gated runner made 24 scans over two fixtures and three levels, wrote
  every output file, and recorded digests matching `shasum`.

**Found on the way:**
- The scanner's semaphore cannot bind. It is the pool's size, and the pool is its only caller, so overload means the
  executor's full queue and a 503, never "all N scans are busy".
- At the defaults the quarantine can hold 250 GB (10 workers × 5 uploads × 5000 MB), and ten addresses reach that under
  the hourly limit. If the measured host's disk is smaller, the proposal is a byte budget for the quarantine.
- On one core, two concurrent scans of the 214 MiB stand-in would pass `MaxScanTime` (2 × 323 s). So a concurrency above
  the cores clamd has refuses clean packs as not scannable under load, which is why the criterion is p95 at or below half
  of `MaxScanTime` rather than throughput.
- Nothing checks `max-concurrent-scans` against clamd's `MaxThreads`, although clamd's `STATS` reports it; reading it at
  startup and warning is a small, separate proposal.

**Recommendation:** no change to the default (10), the upper bound (64) or `WAITING_PER_WORKER` (4) until the host has
been measured. Then set them by `SCAN-CAPACITY.md` §4: half of `MaxScanTime` as the margin, and the shipped default taken
from a modest reference host.

**Checked against a real clamd, 2026-12-14** (Griefed approved: the dev compose's clamd, at most two levels, one small
fixture, under `caffeinate`). The machine was Docker Desktop with 1 CPU and 1.9 GiB, beside pihole; the fixture was
`small-real-jars.zip`, 10.0 MiB of twelve real Maven Central jars. These numbers validate the harness and size nothing.
- **The first run measured clamd's cache.** The first scan took 25.7 s, and every repeat of the identical fixture
  0.1–0.2 s: clamd answers a file it has found clean from its clean-file cache. The runner now stops at a level that
  looks answered from the cache (`answeredFromCache`, pinned in `ScanCapacityMeasurementTest` and observed red before it
  existed). Against a freshly restarted clamd with its cache on, it stopped as designed: 22.6 s, then 0.1 s.
  `SCAN-CAPACITY.md` §3 now requires `DisableCache yes` through a compose override. The override needs
  `--force-recreate`, because compose kept the old container when only the inline config changed.
- **With the cache off,** level 1 ran two scans of 26.3 s each, at 0.38 MiB/s. Level 2 ran four scans, p50 52.6 s and
  maximum 55.6 s, at 0.37 MiB/s: two scans on one core take twice as long each, for the same throughput.
- **Memory:** clamd idled at 960 MiB (its `STATS` put the signatures at 964 MiB) and peaked at 1012 MiB with two
  scans; its heap went from 16 to 35 MiB.
- **clamd's `/tmp`:** 1 MiB idle, 11–12 MiB with one scan, 21–24 MiB with two. So `INSTREAM` spools each stream there
  while it is scanned.
- **The image's health check** answered in 0.1 s throughout. With 2 of 10 threads busy, saturation was not tested.
- **clamd's `STATS`:** `QUEUE` stayed at 0 items, and `THREADS: live` counted the scans plus the `STATS` request itself.
- **Afterwards:** the container was recreated with the dev compose's own configuration and left stopped. Its
  `clamav-db` volume and the pinned image stay.

**Decided by Griefed, 2026-12-14 — option c: document the risk, measure nothing more.**
- No production host facts are collected and no production-like run is made. The default stays at 10, the upper bound at
  64 and `WAITING_PER_WORKER` at 4. Nothing about the scanner is weakened, and no bound is set from the local measurement,
  which sized nothing.
- **The risk, now in HELP.md's "Scans take minutes":** `MaxScanTime` is wall-clock time and a scan holds one core, so
  scans beyond clamd's cores slow each other. On one core, two at once took twice as long each, so two 214 MiB packs would
  each pass the ten minutes and be refused as not scannable though clean. An operator on few cores is told to set
  `max-concurrent-scans` near the cores the clamav container has.
- `SCAN-CAPACITY.md` and `ClamdCapacityIT` stay as they are, the procedure for whoever measures a host later.
- **Pick it up when** an operator reports clean packs refused with `Heuristics.Limits.Exceeded.MaxScanTime`, or a host
  is available to measure. The two smaller proposals above (a byte budget for the quarantine, a startup check of
  `max-concurrent-scans` against clamd's `MaxThreads`) wait with it.

## 2026-12-05 — from the dependency update (`claude-deps`)

### B59 — TypeScript 7 in both npm projects, blocked on the type-checking toolchain

**What:** move `serverpackcreator-web-frontend` and `serverpackcreator-homepage` from TypeScript 6.0.3, the newest
release their toolchain accepts, to 7.x.

**Why it waited:** measured against 7.0.2 on 2026-12-05, in both projects:
- typescript-eslint peers on `typescript >=4.8.4 <6.1.0` (8.74.0, and the 8.74.1 canary). With 7.0.2 in the tree
  npm refuses every later install with `ERESOLVE` unless forced, and the forced tree fails `npm run lint` with
  "typescript-eslint does not support TS 7.0.".
- vue-tsc 3.4.0 loads `typescript/lib/tsc`, and 7.0's package exports only `.` and `./unstable/*`, so
  `npm run type-check` dies with `ERR_PACKAGE_PATH_NOT_EXPORTED`.
- `quasar build` runs both through vite-plugin-checker (`vueTsc`, `eslint`), so it fails on both.

Vitest passes on 7.0.2, since nothing it runs needs the compiler API. Microsoft's dual install (6.0 under the
`typescript` name for tools, 7 under an alias for `tsc`) buys nothing here: neither build runs `tsc` itself.

**Unblocks when** all three exist:
1. **TypeScript 7.1 stable**, the release that ships the new API (`typescript/sync`, `typescript/async`,
   `typescript/fs`, `typescript/ast`) and content mappers. `7.1.1-rc` was on npm on 2026-12-04.
2. **A typescript-eslint release whose `typescript` peer range admits 7.1**
   (`npm view typescript-eslint peerDependencies.typescript`).
3. **Vue type-checking on 7.1** that vite-plugin-checker can drive, because its `vueTsc` checker is the build's
   gate: a vue-tsc built on 7.1's API, or `tsc` with Vue's content mapper (`@vue/content-mapper`, see
   https://github.com/vuejs/language-tools/pull/6170; content mappers need `--runExternalCode`).

**Renovate will not raise it again by itself.** Its 7.x PR (https://git.griefed.de/Griefed/ServerPackCreator/pulls/788)
was closed unmerged on 2026-11-29, and Renovate treats a closed PR's title, `… typescript to v7`, as "do not
propose this major". Re-create it from the Dependency Dashboard
(https://git.griefed.de/Griefed/ServerPackCreator/issues/709), or bump by hand.

**How to verify:** the gates the 6.0.3 move passed. In each project run `npm run type-check`, `npm run lint`,
Vitest and `quasar build`. Then plant a type error in a `.ts` file, one in a `.vue` script block, and a lint
error, and check that each fails `quasar build`. A checker that silently checks nothing passes the first four.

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
  - Replace the plugin with a `buildSrc` convention that calls `i18n4k-generator` directly for the JVM target: generate,
    add the directory to `main`, make compilation depend on it. That is the plugin's whole job in this build; it is
    feasible, but it keeps a copy of upstream logic.
  - Fork: heavier than replacing, for the same result.
- **Recommendation: defer, report upstream now.** The failure will be loud, not silent: Gradle 10 removes the method, so
  the wrapper bump's own build fails at configuration, and nothing on 9.x is affected. Reporting it now gives an upstream
  release the most time.
- **Deadline:** the first Gradle 10.0 release candidate, when `https://services.gradle.org/versions/release-candidate`
  names a 10.x. By then either an i18n4k release carries the fix, or the `buildSrc` replacement lands, before the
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
  3. Add `de.comahe.i18n4k:i18n4k-generator` at the `i18n4k` catalog version to buildSrc's dependencies.
  4. Write a `serverpackcreator.i18n4k-conventions` plugin in buildSrc: a cacheable task that runs the generator over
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

## 2026-11-11 — from making every clientside-mod request boot (`claude-clientside-always-boot`)

### B58 — a project whose every Minecraft line is dropped gets an empty report with no reason

**What:** `BootCandidateSelector.pickGrindTargets` silently drops a line with no file that is a stable
release, under a loader in `LOADER_PRIORITY`, with a loader build for that Minecraft. If every line drops, the
report is an empty table and "_None could be derived_", and nothing says why.

**Why it waited:** the renderer cannot say why — the report model records no dropped lines — so the fix is in
the engine (record each dropped line and its reason, and render them), which is wider than the workflow work
it was found during. Unmeasured how often it happens.

## 2026-10-21 — from the seven-round audit

### B52 — `start.fish` swallows every stop request, and the obvious fix breaks the exit code

`serverpackcreator-api/src/main/resources/de/griefed/resources/server_files/default_template.fish`

The bash template traps `TERM` and forwards it to the server; **fish has no handler at all** and runs
the server in the foreground, so there is nothing to forward from. `stopServer` is the only function in
`default_template.sh` that is absent from `default_template.fish`. The consequence is the one bash's own
comment spells out: under docker or systemd the script is PID 1, the kernel discards an unhandled signal
aimed at PID 1, the stop window expires, and **the server is SIGKILLed with its world unsaved**.

**Reproduced** with fish as PID 1 in `alpine:latest`, the template's own `runJavaCommand` verbatim and a
stand-in server that traps `TERM`: after `docker kill -s TERM`, the child never heard it and the
container was still running. The recorded bash figures for the same shape are *5096 ms, exit 137*
against *72 ms, exit 0* once forwarding works.

**Why it waited:** four shapes were executed against a real fish and **each satisfies one half of the
contract and breaks the other**:

| shape | forwards SIGTERM | preserves the server's exit code |
|---|---|---|
| foreground (today) | no | yes (42) |
| background + `wait` | no — the handler does not run while fish is blocked in `wait` | untested |
| background + poll loop | **yes** (`CHILD-GOT-TERM`, ~1 s) | **no** — `$status` is `0`, not `42` |
| background + poll + status file | handler did not fire | yes (42) |

The exit code is not optional: `runJavaCommand`'s `$status` becomes `server_exit_code`, and
`serverpackcreator-api/CLAUDE.md` records why — systemd, Docker restart policies, CI and the grinder's
boot classifier all read it. A fix that forwards the signal and zeroes the exit code swaps one silent
defect for another, which is exactly what the shell-template convention exists to prevent.

**To pick it up cold**, two facts are already established and need not be rediscovered:

- **fish does not dispatch an `--on-signal` handler while blocked in `wait`.** A poll loop between
  commands does let it fire. This is why bash's trap-plus-`wait` shape does not translate.
- **fish does not redirect a background job's stdin to `/dev/null`**, unlike bash — so the fish fix
  needs no equivalent of bash's `0<&0`, and the console survives backgrounding (verified in every
  backgrounded shape).

The open question is a shape that forwards the signal *and* returns the child's real status. Candidates
not yet executed: `$last_pid` semantics for a `begin ... end &` block (the status-file shape's handler
did not fire, and whether that is a wrong pid or a dispatch problem was not isolated); fish's
`--on-process-exit`; or capturing the status inside the handler rather than after the loop.

The harness is reproducible in about a minute:
`docker run -d -i -v <dir>:/t alpine:latest sh -c 'apk add --no-cache fish && exec fish /t/harness.fish'`,
then `docker kill -s TERM <id>` and read `docker logs`. Run the container **without** `--rm` or the exit
evidence is removed with it. `ScriptTemplateContentTest.theBashTemplateForwardsATerminationSignalToTheServerAndKeepsItsConsole`
is the executed guard to mirror; `TemplateInterpreterRunner` is how this repository reaches fish when it
is not installed locally.

**`start.bat` and `start.ps1` have no handler either**, and are deliberately out of this item's scope:
Windows does not deliver SIGTERM, so the equivalent question there is a different one.

## 2026-10-20 — from the documentation-policy pass

Three dormant GUI features were kept alive as commented-out code — 21 blocks, 270 lines across three
files — which the root `CLAUDE.md` has always forbidden and which the new documentation policy forbids
again. The code is **deleted**; what it was and how to revive it is recorded here, per *the history is
not lost, it moves to where it is looked up*. Recover any of it with
`git log -S'<symbol>' -- <path>` on the commit that removed it.

### B54 — the install4j in-app updater in `UpdateDialogs`

`serverpackcreator-app/.../gui/window/UpdateDialogs.kt` carried **10 commented blocks, 200 lines**:
three `i4J*` state flags and six private functions — `checkForUpdateI4J`, `isI4JUpdatable`,
`checkForUpdateWithApi`, `downloadAndUpdate`, `setProgressText`, `executeUpdate` — plus the three live
call sites that would have branched on them (the dialog's button label, the `0 ->` action, and the
`checkForUpdate` entry point). What ships instead is the one surviving branch:
`webUtilities.openLinkInBrowser(update.get().url().toURI())`.

It launched install4j's *Standalone update downloader* (`ApplicationLauncher.launchApplication("442", …)`)
and its updater application (`"380"`), read `sys.updatesUrl` through `Variables.getCompilerVariable`, and
gated itself on `Files.getFileStore(installationDir).isReadOnly` plus `Util.isWindows()/isMacOS()/isLinux()
&& !isArchive()`.

**Why it waited:** it only ever works for users who installed from install4j **media**, which is one of
four distribution shapes this project ships — the AppImages, the Windows app-image and the plain jar
cannot use it, and the AppImage is explicitly excluded by that `!Util.isArchive()` check. Reviving it
means deciding what the other three do, and the fallback it would replace (open the release page in a
browser) already works for all four.

**To pick it up cold:** `media` needs install4j installed locally and is not part of the dev loop, so
there is no way to rehearse this without a licensed build — which is also why the code sat commented
rather than behind a feature flag. The two application ids above are the install4j *Installer → Screens
& Actions* ids, found with the IDE's "Show IDs" toggle; they are the only part not re-derivable from
install4j's own documentation.

### B55 — the font-family picker in `GuiSettings`

`serverpackcreator-app/.../gui/window/settings/GuiSettings.kt` carried **7 blocks, 39 lines**: the
`fontIcon`/`fontLabel`/`fontSetting`/`fontRevert`/`fontReset` widget row over
`GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames`, its `loadFontProperties()`
loader, its `panel.add(…)` layout rows, its `saveSettings` write of
`FontUIResource(fontSetting.selectedItem.toString(), font.size, font.style)`, and its clause in the
dirty-check.

**Why it waited:** the setting is half-present in the shipped product. `guiProps.fontSize` is live and
adjustable; only the *family* is not, and the reset button hard-coded `"JetBrains Mono"` as the default
rather than reading it from `GuiProps`. The translation keys `settings_gui_font_family_label` and
`settings_gui_font_family_tooltip` still exist, so the UI strings are already written.

**To pick it up cold:** the open question is whether changing font family needs the restart warning the
neighbouring `manualEditSetting` shows (`settings_gui_restart_manualedit`), since Swing's `FontUIResource`
is applied through the look-and-feel defaults and existing components do not all re-read it.

### B56 — the Java-executable path setting in `GlobalSettings`

`serverpackcreator-app/.../gui/window/settings/GlobalSettings.kt` carried **4 blocks, 31 lines**: the
`javaIcon`/`javaLabel`/`javaSetting`/`javaRevert`/`javaReset`/`javaChoose` row over
`ScrollTextFileField` and `JavaChooser`, its layout rows, its validation (file exists, readable,
executable → `settings_check_java`), and its clause in the dirty-check.

**Why it waited:** `ApiProperties.javaPath` and `acquireJavaPath()` are live and still back the setting;
only the GUI for overriding it is absent, and the server packs resolve Java through the start scripts'
own `install_java` path at runtime, which is the mechanism that made the override less load-bearing than
it looks. `JavaChooser` and the `settings_global_java_*` translation keys all still exist.

**To pick it up cold:** decide whether this setting is global at all — the start-script templates track
Mojang's per-Minecraft `requiredJavaVersion` (see `misc/Java-References.md`), so one global Java path can
be wrong for a given pack, which is the reason to prefer the scripts' own resolution over an override.

## 2026-10-03 — from the AppImage portability pass

### B45 — bundle glibc so the AppImage runs on musl and non-FHS systems

The AppImages were reported as not self-contained, "references glibc 2.15". Measured against the JDK
the build bundles (Temurin `jdk-21.0.12.1+1`, every ELF scanned): the highest symbol version really is
**`GLIBC_2.15`**, raised by `lib/libjava.so` and `lib/server/libjvm.so`. The AppImage runtime
contributes none — it is `type2-runtime`, static-pie — and the JDK ships no libc, libstdc++ or libgcc
of its own, so the bundled JDK alone sets the floor.

A maintained toolchain for closing it exists: **`sharun` + `uruntime`** (pkgforge-dev's
*Anylinux-AppImages*), which bundles the loader, glibc, NSS, gconv and the dlopened libraries, and
packs with DwarFS rather than squashfs — plausibly *shrinking* the current 256 MB artifact.

**Why it waited** (Griefed's call, 2026-10-03, with the measurement in hand): the floor is already
March 2012, so what it buys is musl systems (Alpine, Void-musl), non-FHS ones (NixOS, GUIX) and
pre-2012 glibc, not the mainstream. Three things argue against doing it now:

- **glibc alone would not make the artifact self-contained.** `libawt_xawt.so` needs host
  `libX11.so.6`, `libXext.so.6`, `libXi.so.6`, `libXrender.so.1` and `libXtst.so.6`; `libjsound.so`
  needs `libasound.so.2`. Bundling the C library moves the floor without removing the dependency class.
- **`libnet.so` calls `getaddrinfo`**, and NSS is where bundled-glibc builds characteristically break:
  glibc dlopens `libnss_*.so.2` matching the *running* glibc, and a host `/etc/nsswitch.conf` can name
  modules the bundle does not carry. ServerPackCreator's whole job is downloading modpacks.
- The cheap half landed instead and removes the way this failed silently: the JDK is pinned, the floor
  is asserted at build time, and the launcher now errors instead of quietly using the system's Java.

**To pick it up cold:** the measurement, the method to re-run it and the full host-library list are in
`misc/AppImage-Portability.md`. The decision to revisit is a report from an actual musl or NixOS user,
or a wish to drop the artifact's size — not the glibc number on its own, which is already as low as a
prebuilt Temurin goes.

## 2026-09-25 — from the server-test plugin branch

> Both defects this branch found were **fixed** on it, so they are not listed here. The residue the
> logging fix deliberately left behind, B43, landed for 10.0.0. **B44 was then fixed too**, on the same branch, and is
> kept below as a closed entry rather than deleted — the reason the fix went wider than the entry
> proposed is worth more than the entry was.

### B44 — `ApiPlugins.addTabExtensionTabs` calls `getTab` outside its own try-block — **ISSUED AND GONE**

Closed 2026-09-25 on the same branch that filed it, at Griefed's request. The fix went wider than the
entry proposed: `name`, `title`, `icon` and `tooltip` are third-party code on that path too, and were
outside the guard alongside `getTab`. The whole registration is now inside it, the body lives in an
**internal** `addTabExtensionTab` so the containment could be pinned without a fixture jar, and the
failure message reads the extension's `name` through a guard of its own — building it eagerly is what
put a `name` call outside the try in the first place. See `TabExtensionFailureContainmentTest` and the
row in `API-BEHAVIOUR-CHANGES.md`.

## 2026-09-23 — from the modpack upload/check/storage pass

### B41 — the web service's extracted modpacks share a parent, and `checkManifests` reads it

**What:** `ModpackManifestParser.manifestCandidates` consults three files in the modpack's **parent**
directory — `instance.json`, `mmc-pack.json`, `instance.cfg` — because a MultiMC/Prism instance keeps
them beside its `.minecraft` folder. The web service extracts every upload to
`<modpacksDirectory>/<fileID>`, so that parent is `<modpacksDirectory>`, shared by every upload. Any of
those three names landing there would be read by every later upload carrying no manifest of its own,
silently overwriting its Minecraft version, modloader and loader version with another pack's.

**Why it waited.** Latent, not live: nothing in the upload path writes a file with one of those names
into `modpacksDirectory`. The landing copy is `<millis>-orig-<name>`, the committed archive is
`<objectId>.zip`, the extraction is a directory, and the one route that could have produced an
arbitrary name — the unsanitised upload filename — is now closed and never wrote outside the root
anyway. Meanwhile both cheap fixes cost something real: refusing parent-directory manifests outright
breaks MultiMC/Prism detection for the GUI and CLI users those three entries exist for, and a
heuristic ("only look at the parent when the modpack directory is named `.minecraft`") is a guess with
no evidence behind it.

**Pick it up when** the web service gains a path that writes a user- or operator-named file into
`modpacksDirectory`, or someone reports a modpack detected with another pack's Minecraft version. The
shape that generalises is to make the **caller** state whether a parent lookup is meaningful:
`checkManifests` cannot currently distinguish "this directory is an instance folder" from "this
directory is one of many extraction targets", and that distinction is the fix. Note `manifestCandidates`
is published API with an `API-BEHAVIOUR-CHANGES.md` row and the GUI keys a memo on it, so changing its
shape is not free.

### B42 — the web API's public surface is unauthenticated by policy, not by oversight

**What:** every API controller carries `@CrossOrigin(origins = ["*"])`, Spring Security is not on the
classpath at all, there is no CSRF token, and nothing is rate-limited except modpack uploads.
`/api/v2/modpacks/all`, `/serverpacks/all`, `/runconfigs/all` and `/events/all` return
whole collections, and `queueEvent`, `modPackDownload`, `serverPackDownload` and `runConfiguration` grow
without a TTL — `queueEvent` gains several rows per upload, with no index on the fields it is queried
by — until an operator's opt-in scheduled reset wipes them along with everything else.

**Why it waited.** None of it is a defect in the sense the rest of this pass dealt with; each is a
deliberate-looking product decision that only Griefed can make. Adding authentication changes who can
use a public instance at all. Deleting old packs on a
schedule is a data-retention promise to the people who uploaded them. Limiting anything beyond uploads
needs a number nobody has measured. Writing any of these in without that call would be choosing a product direction
under cover of a bug fix.

**Pick it up when** there is a decision on each. What *was* fixed in the meantime is the part that is
unambiguously a defect regardless of the policy: an anonymous caller no longer receives stack traces or
absolute server paths, no longer costs the server three writes and a GridFS document for an upload that
is then rejected, and can no longer steer the path an upload is written to. Three of the calls have since
been made for part of the surface: uploads are limited per address, with bans, a whitelist, a blacklist
and a virus scan (`UploadLimitFilter`, `UploadScreening`), an operator can opt into a reset that wipes
the web service's data on a schedule (`ResetSchedule`), and a vote is a POST from 10.0.0 on, so a page
can no longer cast one with an `<img>` tag.

**2026-12-14 — the remaining three decisions, analysed separately.** Nothing was implemented; each proposal says what it
would change for an embedder, and every behaviour change it names gets its row in `API-BEHAVIOUR-CHANGES.md` when built.

#### B42a — authentication and the trust boundary

**Findings:**
- Every route the controllers map under `/api/v2` is anonymous. Three change state:
  - `POST /modpacks/upload`: limited per address, banned, black- and whitelisted, scanned, refused during maintenance;
  - `POST /modpacks/generate`: refused during maintenance, otherwise unlimited;
  - `POST /serverpacks/vote/{id}&{vote}`: unlimited.

  The download routes count a download as a side effect. No route administers anything, with no delete, settings write
  or reset trigger over HTTP, so nothing that exists today needs an administrator's identity.
- Spring Security is a dependency of no module. There is no session and no cookie, so classic CSRF, which rides ambient
  credentials, has nothing to ride.
- `@CrossOrigin(origins = ["*"])` on every controller, and the same header from `EarlyRefusal`, lets any page read the
  responses. It is no access control, and it does not decide whether a write happens. A multipart upload, the body-less
  vote and the query-string generate request are CORS simple requests, sent without a preflight, so any page can make
  its visitors' browsers send them.
- That matters because the limit, the bans and the blacklist key on the client's address. A third-party page can spend
  its visitors' addresses: their upload allowance and the instance's scan capacity, and, with an EICAR upload, a day's
  ban on each visitor's address. The address itself is read correctly (Tomcat's `RemoteIpValve` through the `web-server`
  strategy, `framework` refused); what is missing is any check on who asked.
- No network location stands in for authentication: nothing exempts loopback or private addresses, and the whitelist
  exempts from bans only.

**Proposal, smallest first:**
1. **Refuse cross-site writes.** This is not authentication. Refuse a `POST` whose `Sec-Fetch-Site` is `cross-site`, or
   whose `Origin` is neither the instance's own nor on an operator's allowlist, and leave reads and `CORS *` as they are.
   Who is affected:
   - the SPA (same origin) and non-browser clients (which send neither header): nothing changes;
   - third-party pages: they lose writes, which is the abuse.

   Tests: MockMvc requests per header value (`cross-site` refused with 403; `same-origin`, `none` and absent admitted),
   a preflight unaffected, and the refusal written as `EarlyRefusal` writes the others, `Access-Control-Allow-Origin`
   included.
2. **Authentication for a private instance, at the reverse proxy.** Document it in HELP.md beside the existing proxy
   section (nginx `auth_basic`, or an OIDC proxy such as oauth2-proxy). It needs no code and changes nothing for a public
   instance.
3. **In-app authentication only with the first route that administers something.** Use Spring Security with standard
   OIDC (a resource server for the API, a login for the SPA). Make it opt-in, `permitAll` by default, and keep it in
   `-app`, so the module boundary keeps Spring out of `-api`. Tests:
   - the filter chain in both modes;
   - CORS preflights;
   - `/api/` errors still answered as a `ProblemDetail`, never redirected (the `ErrorRedirect` landmine).

**Decided by Griefed, 2026-12-14:**
- **B42a-1, cross-site writes are refused (option 1):** `fix(web): a browser's write from another website is refused`.
  `CrossSiteWriteFilter` refuses a `POST` to the upload, generation or vote route whose `Sec-Fetch-Site` is `cross-site`
  with 403 and `rejection` `CROSS_SITE`, through `EarlyRefusal` and before the maintenance gate and the upload limit, so
  a refused write uses no slot. Unchanged:
  - `same-origin`, `same-site`, `none` and a missing header pass, as does a value that is none of the four tokens;
  - reads stay open to every site;
  - no forwarded header, origin or address enters the decision.

  `CrossSiteWriteFilterTest` was observed red against a pass-through stub, and `WebServiceContextTest` pins the
  registration ahead of the maintenance filter, red with the registration's `@Configuration` removed.
- **B42a-2, no private-instance mode in the application:** ServerPackCreator gains no authentication, Spring Security,
  OIDC or proxy-authentication setting. Restricting who can reach an installation is the business of the operator's
  firewall, reverse proxy, VPN or deployment environment, and HELP.md's "Writes From Other Websites" says so in one
  sentence, without advertising a mechanism. Options 2 and 3 above are therefore not pursued; the first route that
  administers something would reopen the question.

#### B42b — the unbounded list routes

**Superseded at the tip.** The findings and the proposal below describe the list routes before Griefed's decision of
2026-12-14. Every list route pages since `breaking(web): every list route answers one page of at most 100 rows, with its
total and links`; what was decided and what shipped follow under **Decided by Griefed, 2026-12-14**.

**Findings:**
- **Unbounded:** `/modpacks/all`, `/serverpacks/all`, `/runconfigs/all` and `/events/all`, the event filters
  (`/events/modpack/{id}`, `/events/serverpack/{id}`, `/events/status/{status}`), the two download histories
  (`/stats/downloads/modpacks/history`, `/stats/downloads/serverpacks/history`) and the per-pack download lists. The
  download totals are aggregates per date, which grow by a row a day.
- **Callers:**
  - The SPA reads `/modpacks/all` (the modpack table and the upload form's selector), `/runconfigs/all` (the upload
    form's selector) and `/events/all` (the history table).
  - `/serverpacks/all` serves only readers of the published API.
- **Cost:** every call reads the whole collection, uncached, and resolves `@DBRef`s row by row:
  - a modpack resolves its server packs, and each of those its run configuration;
  - a download record resolves its whole modpack, with all of that;
  - an event resolves its error entries.

  A run configuration embeds the clientside list it was made with, and the upload page pre-fills the shipped one: 572
  entries, about 8.6 KB. So `/modpacks/all` costs about 9 KB and two lookups per server pack, and a download history
  costs that again per download record. Nothing bounds any of it but the opt-in reset, and reads are not limited, so
  the cost is the caller's to choose.
- **The paginated twins do not bound it either.** `/allpaginated` exists for modpacks, server packs, events and the
  download histories, and not for run configurations. Each takes `size` from the caller uncapped
  (`PageRequest.of(page, size)`) and returns a bare list with no total, and the SPA uses none of them.

**Proposal, compatible first:**
1. Give the paginated routes a total without changing their body: `X-Total-Count`, and an RFC 8288 `Link` header with
   `next` and `prev`. Existing callers read the same list.
2. Cap `size` on the paginated routes (proposal: 500) and answer a larger or non-positive one with 400. A caller that
   asked for 10,000 now gets an error instead of a large page, so this is a behaviour change. Add
   `/runconfigs/allpaginated` for parity.
3. Move the SPA to the paginated routes: QTable's server-side pagination, with the total taken from the header, and the
   upload form's run-configuration selector as a paginated, searchable fetch.
4. Leave `/all` in place, mark it deprecated in the published description (its code already says "prefer the paginated
   route"), and remove it only in a major. Never cap it silently: a truncated list that still claims to be all of them
   is exactly the contract break the policy forbids.
5. Meanwhile, without code: HELP.md's proxy section can rate-limit `GET /api/v2/` per address (nginx `limit_req`). That
   is the operator's lever until 1–3 exist.

**Decided by Griefed, 2026-12-14:** every list route is paged with a cap of 100, and `/all` keeps its name but is paged
too, never deprecated and never cut silently.
`breaking(web): every list route answers one page of at most 100 rows, with its total and links`.
- **The contract** (`Paging`):
  - `page` counts from 0; `size` holds 1 to 100 and is 100 when absent.
  - Anything else is answered 400 before a query runs: 0, negative, malformed or over 100.
  - The body stays a bare JSON array of the page's rows, so a collection of 100 rows or fewer reads exactly as before.
  - `X-Total-Count` names the whole collection's size, and an RFC 8288 `Link` names the first, previous, next and last
    pages, relative to the request. Both are exposed to other origins.
- **The routes:** `/all` and `/allpaginated` of modpacks, server packs, run configurations (whose `/allpaginated` is
  new) and events; the event filters by modpack, server pack and status; both download histories (`/history` and
  `/historypaginated`) and the per-pack download lists; and the per-day `*paginated` download counts, whose page and
  links are those of the downloads they count.
- **Order:** each list has a fixed order ending on the document's id (`ModPackService.ORDER` and its siblings), so rows
  with equal dates cannot fall on both sides of a page boundary.
- **No unbounded read from a route:** the services' unpaged list methods that only routes used are deleted.
  `getModpacks()` and `getServerPacks()` remain for the per-day creation counts.
- **Still reading whole collections, and why:** `/stats/downloads/modpacks`, `/stats/downloads/serverpacks` and
  `/stats/creation/*` count per day. Their answers are a row per day, but they load every download or pack to count
  them. Paging their output would falsify the counts without bounding the read; bounding it means counting in MongoDB
  (`$group`), which is a change of its own and is not made here.
- **The SPA,** which read three `/all` routes whole, walks their pages through `utils/pages.everyPage`, 100 rows a
  request. The tables and the upload form's selectors therefore show, sort and search everything as before. Server-side
  pagination for the tables is documented in the frontend `CLAUDE.md` rather than built: it would confine sorting and
  the search box to one page unless the API also learns server-side sort and search.
- **Pins:**
  - `PagingTest`, observed red against a stub, for the contract;
  - the five controller tests' list-route checks (`assertListRoute`), observed red with "no answer found" from strict
    service doubles while the routes still asked for whole collections;
  - `DownloadRowMappingTest.everyListOrderNamesFieldsTheDocumentHasAndEndsOnItsId`, red with the tie-breaker removed;
  - `ListPagingIT`, against the embedded MongoDB over real HTTP: 250 modpacks and 250 events with one shared date
    walked through `Link` with every row once, and the 400s as `ProblemDetail`s through the container's error forward.
    It is red with the `next` link removed. Since A1-12 it also walks:
    - the server packs and the run configurations;
    - both packs' download histories, a `@DBRef` query, and both whole histories;
    - one list route per controller, asked with a cross-site `Origin`, which must name both headers in
      `Access-Control-Expose-Headers`.

    Each is red when the tie-breaker of its order is removed, or the controller's `exposedHeaders` are.
- **Paging's edge cases, Griefed's call D4 (2026-12-18):** a `page` or `size` given twice, however its name is
  encoded, is a 400. A page past the last holds no rows and links `prev` to the last page:
  `fix(web): a page or size given twice is refused, and a page past the end links back to the last`. `PagingTest` and
  `ListPagingIT` pin it.
- **Every list is read through an index since A1-9 (Griefed's call D3, 2026-12-18):** `perf(web): every list route
  reads its page through an index instead of sorting the collection`. Each route's filter and order is a
  `@CompoundIndex` on its entity, created at startup by `DeclaredIndexCreator`. `ListOrderIndexTest` and `ListIndexIT`
  pin it. A large `page` still skips that many index entries, which B42b's paging accepts.
- **Not done, not required by this change:** the nginx example for rate-limiting `GET` requests.

#### B42c — retention

**Findings — what is kept, and for how long:**

| Data | Where | Lifetime today |
|---|---|---|
| Uploaded modpacks | `ModPack` row, its archive and the directory it is extracted into, GridFS | Until the opt-in reset. A row in status `ERROR`, or whose archive is gone, is deleted nightly at 00:00 (`DatabaseCleanupSchedule`). |
| Server packs | `ServerPack` row, file under the server-packs directory | Until the reset. A file no row names goes at 00:30 (`FileCleanupSchedule`). |
| Run configurations | `RunConfiguration` rows | Until the reset. Nothing removes one that no server pack references, as refused uploads and `/generate` leave them. |
| Queue history | `QueueEvent` rows with their `ErrorEntry`s | Until the reset. Several per upload or generation, with no index on the fields they are queried by. |
| Download records | one `ModPackDownload` or `ServerPackDownload` per counted download | Until the reset. The download statistics are computed from them. |
| Quarantine | `<home>/quarantine` | Each file deleted by its task, and the directory emptied at startup. Bounded by workers × 5 × `max-file-size` (B66). |
| Upload outcomes | memory | An hour after the upload ended; lost on restart. |
| Upload limit, bans | `UploadAdmission` (TTL one hour), `UploadBan` (TTL at its end) | Bounded, and kept across a reset. |
| Logs | `logs/serverpackcreator.log`, `logs/plugins.log`, archives in `logs/archive` | The live file grows until the next start, because `OnStartupTriggeringPolicy` is the only trigger. Archives are never pruned: `DefaultRolloverStrategy max="5"` counts an `%i` index, and the date-only pattern has none. Checked with the catalog's Log4j 2.26.1: ten rollovers under `max="5"` and a date-only pattern kept all ten archives. |

**Proposal — every deletion opt-in, dry-run first:**
- **A retention pass per kind of data,** off by default, run in the nightly window inside the `MaintenanceGate` as the
  cleanups are. Each pass has a dry-run mode that only logs what it would delete (count, bytes, oldest, newest), and
  operators run that for at least one cycle before switching to deletion.
- **Durations to decide, proposed:**
  - queue history: 90 days;
  - orphaned run configurations: 30 days;
  - download records: 365 days, after folding them into daily counts so the statistics keep their history;
  - packs: off by default. When on, measured from the last download rather than the upload, which needs a
    `lastDownloadedAt` that the existing atomic `findAndModify` can set alongside its `$inc`.
- **Active files:** never a pack with a generation queued or running, never one downloaded within the window, never a
  file a quarantine task owns.
- **Failures:** each item on its own, as the reset handles them (`ResetOutcome`). A failure is reported and retried on
  the next pass, and never ends the pass.
- **Observability:** one summary line per pass (deleted, kept, failed, bytes reclaimed), and the counts in `/stats`.
- **Logs:** a size trigger beside the startup one, and a `Delete` action with `IfAccumulatedFileCount` (5, the evident
  intent of `max="5"`) or `IfLastModified`. It deletes operators' archives, so it waits for the same approval.
- **TTL indexes** are the cheapest mechanism for the queue history and the download records, as `UploadAdmission`
  shows. But a TTL deletes without a dry run or a summary, so it comes only after the dry-run pass has shown what it
  would take.

**Decided by Griefed, 2026-12-14:**
- **B42c-1, retention of data: left to the operator, deferred (Griefed, 2026-12-14, second round).**
  - Nothing deletes queue history, orphaned run configurations, download records or packs by age. No existing data is
    deleted, and ServerPackCreator makes no retention promise.
  - HELP.md's "How Long Data Is Kept" says that data stays until someone deletes it, and names the only three things
    that remove any: the two nightly cleanups and the optional reset.
  - The analysis, the proposal with its durations, and its risks above stay as they are, for a deliberate revisit.
  - **Pick it up when** an operator asks for automatic retention, or storage growth outpaces the reset as a remedy.
- **The cleanup's `ERROR` rule, decided by Griefed on 2026-12-18 (A1-3a, D1).** An `ERROR` modpack is deleted only while
  it holds no server pack: `fix(web): a failed regeneration no longer gets an upload with server packs deleted
  overnight`. The status itself stays the last build's. Leaving it alone after a failed regeneration was the
  alternative offered and not chosen.
- **B42c-2, the logs roll by size and their archives are deleted by age (option c):**
  `fix(api): the logs roll at 50 MB as well as at a start, and archives older than 30 days are deleted`.
  - Both appenders in the shipped `log4j2.xml` roll at every start (as before) and at **50 MB**, into archives named
    `<log>.MM-dd-yyyy-HH-mm-<index>.log` (`%i`, `fileIndex="nomax"`).
  - Each rollover runs a `Delete` scoped to `logs/archive`, depth 1, and its own log's name
    (`serverpackcreator.*.log` or `plugins.*.log`) for files older than **30 days**. The values are the decision
    write-up's examples, recorded here as the shipped ones.
  - The configuration is shared by the GUI, the CLI and the webservice.
  - Where the new file is in use, its first rollover also deletes the archives older than 30 days that earlier versions
    left, since their date-only names match too.
  - It reaches a home only where none exists yet, or on a development or pre-release build: `ApiProperties` writes it
    then. An installation of an earlier release keeps its own `log4j2.xml`.
  - **Decided by Griefed, 2026-12-14: the upgrade to 10.0.0 edits that file in place:** `fix(app): the upgrade to
    10.0.0 moves a home's log4j2.xml to rolling by size and age, editing only its rolling`.
    - `LogRollingMigration` moves `ApplicationLogger` and `PluginsLogger` only where their rolling is exactly what
      6.0.0 to 7.2.7 or 7.2.8 to 9.x shipped. Anything else in the file is left byte for byte.
    - A hand-changed rolling or a file that is no well-formed XML is left alone and reported.
    - Numbered archives of 6.0.0 to 7.2.7 are not deleted; the date-named ones 7.2.8 to 9.x left go at the first
      rollover once older than 30 days.
    - No new retention was chosen: the target is the shipped file's, 50 MB and 30 days.
  - `ShippedLogRollingTest` runs the shipped file in a context of its own, with only the log directory moved and, for
    the size, a 16 KB trigger. It covers a size rollover into an indexed archive, deletion of only that log's archives
    older than 30 days (a young one, the other log's, an older naming and an unrelated file stay), all four kinds of
    logger landing where they did, and no status errors. It was observed red against the previous file (no rollover,
    no deletion).

#### Bans and the blacklist across the whole API

**Decided by Griefed, 2026-12-14:** a ban, or the blacklist, holds every API request from its address, not only its
uploads: `feat(web): a ban or the blacklist refuses every API request from its address, not only its uploads`.
- `AddressBanFilter` guards every `/api/` path, writes and reads alike, ahead of both limits. Griefed chose this scope
  over "every write" and "writes and downloads".
- Open stay the allowance, an upload's progress and `OPTIONS` preflights.
  - The progress poll is a deliberate addition to the allowance Griefed named. The scan that bans an address answers
    through that poll, so refusing it would leave the uploader unable to read why it was banned. The brief asked for
    upload behaviour to stay intact.
- **Not done, with the reason:** the web app shows no page-wide notice for a banned address. Its upload form already
  says until when the ban holds, and its tables report each refusal, which the decision accepted. A page-wide notice
  from the allowance route is the follow-up, if wanted.

#### Found on the way: B42-gen, the generation route

- **`POST /modpacks/generate` was unlimited, and its queue unbounded.** The single generation worker drains a
  `LinkedBlockingDeque` with no capacity. Each request with a new client-mod list or new start arguments stores a new run
  configuration and a queue event.
- **Decided by Griefed, 2026-12-14 — option c, both a budget and a capacity, configurable:**
  - `fix(web): a build already queued or being generated is not queued again`. Identical requests queued the same
    build twice, because only a stored server pack counted as existing. A build in flight is now refused with `409`.
    `TaskExecutionServiceImpl` keeps every task in flight in an identity set from admission to the end of its last
    step.
  - `refactor(web): the per-address limit's parts are named and shaped for more than uploads`, so the budget reuses
    them: `HourlyLimiter`, `AdmissionStore`, `SharedAddressWarning`.
  - `feat(web): generation requests are limited per address, and the generation queue holds at most fifty builds`.
    - `GenerationLimitFilter`, right behind the upload limit, refuses a request finding fifty builds queued or running
      with `503` `QUEUE_FULL` before it spends any budget. It then counts the request against its address, ten an hour,
      with `429` `HOURLY_LIMIT` beyond that.
    - The address is the container's resolved remote address through `ClientKey`, as for uploads, behind the same
      refusal of the `framework` forwarded-header strategy.
    - The controller checks the capacity again, atomically, when it queues the build.
    - An upload's build is never refused for a full queue, but counts.
    - Bans and the blacklist were upload-only here; they now refuse every API request, generation included
      (`feat(web): a ban or the blacklist refuses every API request from its address, not only its uploads`).
    - Settings: `generation-ip-restriction.enabled`/`.hourly-limit` and `generation-queue.capacity`, in
      `WebserviceConfig`, every properties copy, both compose files and the s6 mapping, with `init-spc-config-test.sh`
      Case 7b run against the local base image.

## 2026-09-11 — from the UNVERIFIABLE pass

### B37 — search-then-confirm for a mod id no registry resolves

**What:** when a required manifest id resolves nowhere, search Modrinth's `/v2/search` faceted by loader and
game version, download the best candidate, read its **own** mod id, and accept it only if it matches —
feeding `LearnedModIds` so the cost amortises across candidates.

**Why it waited.** Three cheaper routes landed first and cover the measured rows: the fork table
(`create` → `create-fabric`, `tacz` → `timeless-and-classics-guns`), the cross-platform fallback, and
`askLinkedProjects`, which already does "probe, learn, re-plan" for an id the *page* links. What is left for
a search is an id that is declared by a jar, linked by nobody, absent from the registry and absent from both
platforms' slug namespaces — a set this pass produced no instance of. Building the machinery for it now
would be a guess at demand, and a name-only match that skipped the confirm step would stage the wrong mod.

**Pick it up when** a refusal names an id that none of the four routes above reach. The confirm step is not
optional: `askLinkedProjects` is the template — never trust a name, download and read the id.

## 2026-10-16 — from the slashed-`-Pversion` fix

### B48 — move `buildSrc/` to a `build-logic` included build

**What:** convert `buildSrc/` into an ordinary included build (`pluginManagement { includeBuild("build-logic") }`)
so the root `check` can depend on `gradle.includedBuild("build-logic").task(":check")` and the build logic's
tests become part of one honest gate.

**Why it waited.** The present wiring works and is pinned — `buildSrc/build.gradle.kts` finalizes `jar` with
`test`, and `./gradlew help` runs the suite in ~3 s — but it is a *workaround* for Gradle 8.0 having stopped
running buildSrc's lifecycle tasks ([gradle#25439](https://github.com/gradle/gradle/issues/25439), closed as
intended). Hanging a test off a jar is not what either edge is for, and the obvious alternatives are all dead
ends on 9.8.1: `:buildSrc:check` is inert, `gradle.includedBuild("buildSrc")` does not resolve, and
`-p buildSrc check` fails in buildSrc's own settings, which declare the foojay resolver with no version
because only the root build puts it on the classpath. The conversion touches `settings.gradle.kts`, both
settings files' catalog and toolchain wiring, and anything that reaches buildSrc classes directly — far
beyond the one-goal commit that introduced the sanitiser.

**Pick it up when** buildSrc grows a second kind of verification (a TestKit harness, or a check that must run
on its own in CI), at which point the workaround stops carrying its weight. Note the foojay asymmetry is the
first thing to re-solve: an included build evaluates its settings standalone, so the resolver needs a version
there, which is exactly what fails today under the root build.

## 2026-10-17 — from merging the open renovate PRs

### B50 — the container has no seam for a remote debugger

**What:** `docker/root/etc/s6-overlay/s6-rc.d/svc-spc/run` launches the jar with exactly one JVM
flag (`-Djava.io.tmpdir`) and no passthrough for any other. There is no way to attach IntelliJ to
the application running inside the image, because there is nowhere to put
`-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005`. Adding a
`JAVA_TOOL_OPTIONS`-style passthrough plus an opt-in `5005` publication on
`docker-compose-dev.yml`'s `app` profile would close it.

**Why it waited.** The dev loop that landed on 2026-10-17 debugs the application **in IntelliJ**
against a containerised MongoDB, so the common case needs no container debugger at all. The
remaining case is narrow but real: a defect that only reproduces under the image — the s6 init
script, `overrides.properties` composition, the LSIO `PUID`/`PGID` remapping, the
`server.tomcat.basedir` the script appends. Today the only tool for those is log statements.

The change is also not free. `svc-spc/run` is one of the two files behind
`docker/tests/init-spc-config-test.sh`'s sibling contract, and its argument order is already
fragile: it is `java -jar -Djava.io.tmpdir=… <jar> -web --home …`, which works only because HotSpot
keeps parsing VM options until the first non-option. Inserting a variable expansion into that line
without a test is how the next silent container defect gets written, and shell templates are
exactly the category the root `CLAUDE.md` requires to be pinned first.

**Pick it up when** something has to be debugged inside the image. Write the guard into
`docker/tests/` first — it already runs the real script in the production base image, so the
pattern exists — and assert both that the flag appears when the variable is set and that the
command is unchanged when it is not.

### B51 — the image build needs more than 3.9 GB, and `:generateLicenseReport` is where it peaks

**What:** `docker compose -f docker/docker-compose-dev.yml --profile app build`, and any plain
`docker build -f docker/Dockerfile .`, cannot complete on a Docker Desktop given 4 GB. The builder
stage's Gradle run exhausts the VM and BuildKit reports `cannot allocate memory`.

**Measured 2026-10-17**, sampling `/proc/meminfo` from a privileged container every 5 s across a
full attempt (79 samples): `MemTotal` 3917 MB, `MemAvailable` **3444 MB at the start and 10 MB at
the trough** — a peak of 3907 MB of 3917 MB, with 10 MB of headroom left. It does not merely exceed
the budget, it saturates it.

**The task is consistent.** Three separate attempts after the `.forgejo` context fix all died at
`:generateLicenseReport`, immediately after `:serverpackcreator-api:compileKotlin`. (A fourth,
earlier attempt died at `:buildSrc:test`, for the unrelated `.dockerignore` reason that commit
`fix(docker): excluding `.forgejo/` from the build context broke the image build` repaired.)

**Capping the heap does NOT help — this was tested, and it is the useful part of this entry.** The
obvious theory is `gradle.properties`' `org.gradle.jvmargs=-Xms128m -Xmx4096m`: a 4 GB heap request
inside a 3.83 GB container, which cannot fit by construction. It is the wrong theory. A build with
`-Dorg.gradle.jvmargs="-Xms128m -Xmx1280m" -Dkotlin.daemon.jvmargs="-Xmx768m"` failed at the
**identical task** with the identical error, simply taking longer to get there (417 s against
293 s) from the added GC pressure. So the consumption is not the Gradle JVM's Java heap, and a
`docker/Dockerfile` heap flag buys nothing. Do not re-derive this; it costs seven minutes a run.

`org.gradle.parallel` is not set and `org.gradle.daemon=false`, so this is not worker concurrency
either. The remaining candidates, untested: the license-report plugin resolving every configuration
in every module at once, the Node toolchain the frontend build downloads and runs, and BuildKit's
own resident set — plausibly all three alive at the same moment.

**Why it waited.** It is a *host configuration* problem as far as anyone can currently tell — CI
builds this image on every push — and the local loop that matters does not need it: `./gradlew
build` on the host completes in about two minutes, and `docker-compose-dev.yml` defaults to
dependencies-only precisely so the image is never on the fast path. Raising Docker Desktop's memory
again also restarts the daemon, which on this machine bounces the containers serving DNS.

**Pick it up when** the image must be built locally. Start by giving Docker Desktop 8 GB and
re-running the measurement above — the trough value tells you immediately whether the requirement
is merely above 3.9 GB or far above it, which is the number this entry cannot supply. Only if 8 GB
also fails is it worth attacking `:generateLicenseReport` itself, and in that case measure which of
the three candidates above actually holds the memory before changing anything: two theories have
already been wrong here.
