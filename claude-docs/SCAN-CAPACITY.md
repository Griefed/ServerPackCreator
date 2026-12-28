# Sizing the upload scan: measuring clamd on a host

> **What this is for:** choosing `de.griefed.serverpackcreator.spring.security.clamav.max-concurrent-scans`, clamd's
> `MaxThreads` and `UploadIntakeConfiguration.WAITING_PER_WORKER` from measurements on the host that runs the webservice.
> `ClamdCapacityIT` is the measurement. §5 lists the runs made so far, and `claude-docs/scan-capacity/` holds their
> result files.

## 1. What runs, and where it runs out

- **The pipeline.** `UploadIntake` lands an accepted upload in `<home>/quarantine` and queues it on `uploadScanExecutor`,
  a `ThreadPoolExecutor` with `max-concurrent-scans` workers and four waiting places per worker. Each task runs
  `UploadScreening`, which asks `UploadScanner` (a fair semaphore of `max-concurrent-scans` permits, a five-second wait).
  `UploadScanner` streams the file to clamd through `ClamdClient`: one TCP connection per scan, 64 KiB chunks, and the
  whole exchange bounded by `timeout-seconds` (900).
- **Overload is the executor's full queue, never the semaphore.** The pool and the semaphore have the same size, and the
  pool is the scanner's only caller, so no scan waits on the semaphore and its "all N scans are busy" outcome cannot
  occur in production. Once every worker is busy and every waiting place taken, the next upload is refused at once with
  503 `SCANNER_UNAVAILABLE` and `Retry-After`, and the log says "Every scan is taken or queued".
- **clamd's `MaxScanTime` (600 s, wall clock) bounds a scan, and concurrency spends it.** A scan runs on one thread and
  is CPU-bound, so running more scans than clamd has cores stretches every one of them. A scan that passes 600 s comes
  back `Heuristics.Limits.Exceeded.MaxScanTime`, which is NotScannable: a 422 for a pack that may well be clean. The one
  data point so far: a 214 MiB stand-in of 238 real jars took 323 s on one Docker Desktop core (2026-12-06), so two at
  once on that core would take about 646 s.
- **Disk on the webservice's side.** Every running and waiting upload keeps its quarantined file until its task ends:
  `max-concurrent-scans × 5 × max-file-size`, which at the defaults is 10 × 5 × 5000 MB = 250 GB. The hourly limit is
  per address (per /64 for IPv6), so ten addresses reach that. `QuarantineRoom` refuses an upload that would push the
  waiting files over `quarantine.budget-mb` (no budget by default) or leave less than `quarantine.free-space-floor-mb`
  (5120 MiB) free, so the floor, not that product, bounds the disk. An upload still arriving also holds its multipart
  temporary file, refused or not, until its request ends.
- **Disk on clamd's side.** The shipped `clamd.conf` leaves `TemporaryDirectory` unset, so clamd's temporary files go to
  `/tmp` inside its container. `INSTREAM` spools each stream there while it is scanned, about the stream's size per scan
  in flight, and `StreamMaxLength` caps a stream at 2000M. What archive extraction adds at the peak, with real packs,
  is what §3 measures.
- **clamd's clean-file cache.** clamd remembers the hash of every file it found clean, at every level of an archive,
  and answers a repeat from memory. In production that makes packs sharing popular jars cheaper to scan, until a
  signature reload empties the cache, which happens several times a day. A measurement that repeats a fixture would
  therefore measure the cache, so the measured clamd runs with `DisableCache yes` (§3), and its numbers are the cold,
  conservative bound.
- **Memory.** clamd held 1015 MiB with its signatures loaded (2026-12-06); what each concurrent scan adds is unmeasured.
  `ConcurrentDatabaseReload no` halves a reload's memory, at the price of blocking new scans while it runs.
- **clamd's own limits.** `MaxThreads 10` caps concurrent scans, and `max-concurrent-scans` must not exceed it.
  `UploadScanner.checkCapacity` asks clamd's `STATS` for that `max` once, after the first scan clamd answered, and warns
  when `max-concurrent-scans` is higher. `MaxQueue` is left at clamd's default and cannot bind while
  the webservice opens at most `max-concurrent-scans` connections. The `clamd.conf` man page sets a file-descriptor rule,
  `MaxThreads × MaxRecursion + MaxQueue − MaxThreads + 6 < RLIMIT_NOFILE`, so raising `MaxThreads` far means checking
  `ulimit -n` inside the container.

## 2. A production-like host, and what to record about it

The host the public webservice runs on, or one like it. Record these in the results directory as `host.txt`, because the
numbers mean nothing without them:

- the CPU model, and the cores the clamav container may use (`docker exec <clamav> nproc`, its CPU quota in
  `docker inspect`);
- the RAM, and the container's memory limit;
- the disk type, and the free space under Docker's root directory and under ServerPackCreator's home (`df -h`);
- that Docker runs natively on Linux: a VM's clock jumps forward after the host sleeps, which distorts `MaxScanTime`
  (`serverpackcreator-app/CLAUDE.md`);
- the image digest the compose file pins, and its inline `clamd.conf` unchanged;
- `ulimit -n` inside the container, and the signature version (`docker exec <clamav> clamdscan --version`).

## 3. The measurement

A run is bounded by construction. A level runs as many workers as its number, `SPC_MEASURE_ROUNDS` scans each; it starts
no further scan once one comes back other than clean, and that fixture climbs no higher. Before it starts, the runner
prints the worst case: fixtures × levels × rounds × timeout. A level still running after rounds × (timeout + the
scanner's five-second slot wait) plus a minute, which the client's own timeout should never allow, ends the run with its
scans interrupted. That level writes no rows, and the levels before it keep theirs.

1. **Fixtures**, each recorded with its size and SHA-256 in `fixtures.tsv`:
   - a small harmless archive;
   - the 214 MiB stand-in, or a comparable archive of real jars;
   - a real modpack's server files of about 500 MiB;
   - one of about 1.9 GiB;
   - one over 2000M, which should come back NotScannable ("INSTREAM size limit exceeded") at its first level and so
     confirms the limit rather than measuring capacity.
2. **clamd:** the dev compose's `clamav` service. It publishes `127.0.0.1:3310`, pins the same image digest, and carries
   a `clamd.conf` identical to the production compose's, which the measurement changes in one line, `DisableCache yes`.
   Write an override file that repeats the dev compose's `configs.clamd-conf.content` with that line appended, and
   start the service with both files:

   ```
   docker compose -f docker/docker-compose-dev.yml -f measure.yml --profile clamav up -d --force-recreate clamav
   ```

   `--force-recreate` matters when the container already exists: compose does not count a changed inline config as a
   change to the service, and keeps the old one. `docker exec <clamav> grep DisableCache /etc/clamav/clamd.conf` shows
   that the override took. Wait until clamd answers `PING`; a fresh
   `clamav-db` volume downloads the full signature set first. The runner stops at the first level clamd answered from
   its cache, but it can tell only by a repeat far faster than the fixture's first scan, which a cache still warm from an
   earlier run hides. So restart clamd between runs.
3. **Run**, from a checkout with JDK 25:

   ```
   SPC_MEASURE_CLAMD=127.0.0.1:3310 \
   SPC_MEASURE_FIXTURES=/srv/fixtures/small.zip,/srv/fixtures/standin-214MiB.zip,/srv/fixtures/pack-500MiB.zip,/srv/fixtures/pack-1900MiB.zip,/srv/fixtures/over-2000MiB.zip \
   SPC_MEASURE_LEVELS=1,2,<half the cores>,<the cores>,10 \
   SPC_MEASURE_ROUNDS=2 \
   SPC_MEASURE_OUT=/srv/capacity/$(date +%F) \
   ./gradlew :serverpackcreator-app:test --tests '*ClamdCapacityIT' --rerun
   ```

   The levels must climb, each once, and `SPC_MEASURE_ROUNDS` must be at least 1, or the run refuses to start. A
   fixture's first scan, at its lowest level, is the uncontended baseline the cache check compares with. So list the
   example's levels in climbing order and drop any that repeat: four cores give `1,2,4,10`, sixteen `1,2,8,10,16`.

   `--rerun` matters. The environment is not an input of the test task, so without it Gradle can call the task up to date
   and measure nothing. The results are `levels.csv` (per fixture and level: scans, p50, p95, maximum, MiB/s of the
   clean scans, outcomes),
   `scans.csv` (every scan), `fixtures.tsv` and `stats.txt` (clamd's own `STATS` every ten seconds, as clamd wrote it).
4. **Beside it,** every ten seconds, append `docker stats --no-stream --format '{{.CPUPerc}} {{.MemUsage}}' <clamav>`
   and `docker exec <clamav> du -sm /tmp` to the results directory. During the highest level, run the image's health
   check once (`docker exec <clamav> clamdcheck.sh; echo $?`) and note whether it answered within its ten-second
   timeout. During one level, ask for a signature reload (`docker exec <clamav> clamdscan --reload`) and note what it did
   to the scans in flight.
5. **The queue**, through the upload route, on a throwaway home and database. Set `max-concurrent-scans=1`, raise the
   hourly limit (five uploads an hour per address by default), and upload the stand-in six times in quick succession.
   Expected: one scanning, four waiting, and the sixth refused at once with 503 `SCANNER_UNAVAILABLE`. Record when each
   answer arrives.

## 4. Reading the results

- **`max-concurrent-scans`** is the highest level at which the p95 of the largest pack the webservice should accept stays
  at or below half of `MaxScanTime`, 300 s. It must also stay within each of these:
  - the cores the container may use;
  - the memory left beside the signatures, divided by one scan's share (peak minus idle);
  - the room in clamd's `/tmp`, divided by one scan's peak;
  - `MaxThreads`, or one less if the health check went unanswered at saturation.
- **`WAITING_PER_WORKER`** sets how long the last waiting upload waits: about `(1 + WAITING_PER_WORKER) × p95` until its
  answer. Pick it from the longest wait the upload page should show, then check its disk cost from §1 against the
  quarantine's free space.
- **The shipped default reaches every operator, so it is sized from a modest reference host.** The measured host's own
  value belongs in that host's configuration.
- **Everything below moves together** when the concurrency default changes:
  - `serverpackcreator-api/src/main/resources/serverpackcreator.properties`;
  - `WebserviceConfig.fallbackScanMaxConcurrent`;
  - `docker/root/defaults/serverpackcreator.properties`;
  - `SPC_SECURITY_CLAMAV_MAX_CONCURRENT_SCANS` in both compose files;
  - `MaxThreads` in both inline `clamd.conf`s;
  - HELP.md's setting rows and its "Scanning Uploads" section;
  - the test `serverpackcreator.properties`.

  A change to `WAITING_PER_WORKER` moves with HELP.md's "four times as many".

## 5. Runs so far

**2026-12-19, a laptop baseline — it sizes nothing.** `scan-capacity/2026-12-19-laptop-baseline/` holds `host.txt`,
`fixtures.tsv`, `levels.csv`, `scans.csv` and the side sampler's `docker-stats.txt`. Docker Desktop's VM with **one CPU**
and 8 GB, aarch64, so neither native Linux (§2) nor more than one core: a production host's numbers will differ. The
dev compose's clamd with `DisableCache yes`, ClamAV 1.5.5 with daily 28216, restarted before the run. The fixtures were
zips of real jars from the Gradle cache and a 2100 MiB file of zeros. Levels 1 and 2, under `caffeinate`, 2037 s in
all; each row is one to four scans (`levels.csv`: two rounds for the fast fixtures, one for the slow ones).

| Fixture | Level | Outcome | Slowest scan |
|---|---|---|---|
| 9.6 MiB, 14 jars | 1 | Clean | 19.6 s (0.49 MiB/s) |
| 9.6 MiB, 14 jars | 2 | Clean | 38.0 s |
| 205 MiB, 80 jars | 1 | Clean | 353.6 s (0.59 MiB/s) |
| 205 MiB, 80 jars | 2 | **NotScannable** (`MaxScanTime`) | 602.2 s |
| 464 MiB, 183 jars | 1 | **NotScannable** (`MaxScanTime`) | 602.8 s |
| 2100 MiB | 1 | **NotScannable** (`StreamMaxLength`) | 11.8 s |

- **One core scans about 0.5–0.6 MiB/s with the full signatures, and a second scan halves that for both.** So on one
  core no pack above roughly 360 MiB (`600 s × 0.6 MiB/s`) can be scanned within `MaxScanTime`, even alone, and two at
  once fail at about 180 MiB each. HELP.md's "Scans take minutes" states the rule.
- **Memory:** clamd idled at 959 MiB with the signatures loaded and peaked at 1.78 GiB with two scans of the 205 MiB
  pack in flight. **`/tmp`** peaked at 585 MiB.
- **The stream limit answers fast:** the 2100 MiB file was refused in 11.8 s, so an oversized upload costs the stream,
  not a scan.
- Nothing was changed from it: the default stays 10 and the bound 64, per §4's rule that the shipped default comes from
  a modest reference host, which this is not.
