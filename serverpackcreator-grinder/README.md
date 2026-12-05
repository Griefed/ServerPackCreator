# serverpackcreator-grinder

A **fire-and-forget service** that boot-verifies Minecraft mods at scale to find clientside-only ones, and
serves the results as a sortable web table with CSV export.

For each candidate mod it generates a server pack, boots it in an **isolated, network-less Docker
container**, and records a verdict. It reuses [`serverpackcreator-clientside`](../serverpackcreator-clientside/README.md)
for the actual verification — the grinder adds containers, parallelism, persistence and a report.

Why containers: a candidate mod is untrusted code. Every mod-boot runs with `--network none`, a read-only
root filesystem, all capabilities dropped, no-new-privileges, as non-root, under memory/CPU/PID caps.

---

## Quickstart

From an empty directory to a browsable result table. Each step is expanded in the numbered sections below.

```bash
# 1. Clone. The grinder lives on `develop` — it is not in the `main` release branch.
git clone -b develop https://github.com/Griefed/ServerPackCreator.git
cd ServerPackCreator

# 2. Check the two prerequisites: a Docker daemon you can talk to, and JDK 21+.
docker info > /dev/null && java -version

# 3. Build the image the packs boot in. Once only, ~2 GB, several minutes.
docker build -t spc-grinder-runtime:latest serverpackcreator-grinder/docker

# 4. Grind one known mod. This proves the whole chain end-to-end in a few minutes.
./gradlew :serverpackcreator-grinder:run --args="https://modrinth.com/mod/modmenu"
```

**5. Read the results** while it is still running — step 4 keeps the report server up until you `Ctrl-C`:

| | |
|---|---|
| Result table | <http://localhost:8757/> — sortable, findings first: `CONFIRMED`, `INCONCLUSIVE`, `ERROR`, `LOCKED`, `UNVERIFIABLE`, `CLEAR` |
| CSV export | <http://localhost:8757/export.csv> |
| JSON feed | <http://localhost:8757/verdicts.json> — the same rows, each field keeping its own type |
| What it is doing right now | `http://localhost:8757/dashboard` in a browser, or `curl -s localhost:8757/status` |

**6. Run it continuously.** Once step 4 works, drop the `--args` and the grinder crawls the catalogue on
its own, keeping the same report live at `localhost:8757`:

```bash
./gradlew :serverpackcreator-grinder:run
```

Two things worth knowing before you act on the table. **Only `CONFIRMED` is decisive** — it means a rule
matched the console of a server that actually died with the mod in place, and the row names the rule that
said so; `CLEAR` only means the server booted, which proves that build fine rather than the mod
server-safe (§6). And **everything the grinder writes lives under `~/.spc-grinder`** —
`verdicts.json` (results), `cache/` (loader installs), `work/` (staging), plus SPC's own home directory
(`logs/`, `server_files/`, `serverpackcreator.properties`). Move the lot with `SPC_GRINDER_HOME`. Nothing else
on the host is touched, and no mod ever gets network access.

---

## 1. Prerequisites

| Requirement          | Notes                                                                        |
|----------------------|------------------------------------------------------------------------------|
| Docker               | A running daemon the current user can talk to. Verified against Docker 29.x  |
| JDK 21+              | To build and run the service                                                 |
| Disk                 | The runtime image is ~2 GB; each cached loader install adds a few hundred MB |
| RAM                  | ~3 GB **per parallel worker** (each worker holds a booting Minecraft server) |
| ~~Playwright + Chromium~~ | **No longer needed** (removed 2026-09-02). Distribution-locked CurseForge files (`allowModDistribution=false`) publish no download URL and are reported as unverifiable; the headless-browser workaround that used to fetch them is gone. Non-locked CurseForge files and all of Modrinth never needed it. |
| `CURSEFORGE_API_KEY` | Optional. Without it the grinder uses Modrinth only. Complementary to the browser above: the key reveals that a file is locked, the browser fetches it |

---

## 2. Build the runtime image (once)

The container that boots the packs. It carries the shell tooling SPC's `start.sh` needs plus Temurin JDK
**8, 17, 21 and 25** and Azul Zulu JDK **16** (Minecraft 1.17 and 1.17.1), so a pack always boots on the Java its Minecraft version actually requires — with no
Java download, which is what keeps mod-boots runnable offline.

```bash
docker build -t spc-grinder-runtime:latest serverpackcreator-grinder/docker
```

Rebuild it whenever you update the grinder, and whenever a new Minecraft release needs a newer JDK: a grinder
newer than its image expects JDKs the image lacks (an image built before Java 16 was added fails every 1.17 and
1.17.1 boot; rebuilt, the daemon grinds the 1.17 lines its line policy selects instead of skipping them). See [`docker/README.md`](docker/README.md); the
bundled JDK set must stay in step with `ImageJavaRuntimes.IMAGE_BUNDLED_MAJORS`.

---

## 3. Grind a specific mod (one-shot)

Best first run: it proves your Docker setup end-to-end in a few minutes.

```bash
./gradlew :serverpackcreator-grinder:run --args="https://modrinth.com/mod/modmenu"
```

Pass any number of project URLs. The grinder resolves each, boots it once per Minecraft version-line (see
§5, *What gets ground*), records verdicts, then
**keeps the report server up** until you Ctrl-C.

### Write one mod's clientside report and exit

```bash
./gradlew :serverpackcreator-grinder:installDist
SPC_GRINDER_HOME=/tmp/spc-clientside-report \
  serverpackcreator-grinder/build/install/serverpackcreator-grinder/bin/serverpackcreator-grinder \
  --clientside-report https://modrinth.com/mod/modmenu --output clientside-report.md
```

Verifies one project exactly as a grind does — downloads on the host, the loader installed once per tuple from a
vanilla pack, the mod booted in the hardened `--network none` container — and writes the Markdown report the CLI's
`-verifyclientside` writes: the same marker, table, per-boot consoles and hidden data block. It records nothing:
no verdict store, no crawl cursor, no report server. The GitHub clientside workflow runs it.

- **Exit code:** `0` when the project was verified (a report with ERROR rows included), `1` when only a failure
  note could be written (the runtime image is missing, the link is not a Modrinth or CurseForge project, or the
  verification threw), `2` when the arguments are not exactly `--clientside-report <link> --output <file>`. A
  failure note is still written to `--output`, so there is always something to post.
- **A Minecraft line the image has no JDK for is an ERROR row** naming the Java it needs, where the daemon skips
  the line; a reader of one report should see what went unverified.
- **CurseForge links need a key**: `CURSEFORGE_API_KEY_FILE` (a file holding the key, read once and deleted) or
  `CURSEFORGE_API_KEY`.
- **Give it its own `SPC_GRINDER_HOME`** on a machine that also runs the daemon. It reads the same configuration
  (§5), and its work, loader cache and boot logs land under that home. It never reaps other containers, so it
  cannot disturb a running daemon's boots.

---

## 4. Run it as a service (continuous)

**Deploy it on a server in one command.** This fetches the module's deploy script and runs it: it
creates the build and service accounts, clones `develop`, builds the runtime image and the
distribution, installs to `/opt/spc-grinder`, installs the systemd unit and enables it.

```bash
f=$(mktemp) && curl -fsSL https://git.griefed.de/griefed/serverpackcreator/raw/branch/develop/serverpackcreator-grinder/deploy/install-grinder.sh -o "$f" && sudo bash "$f" --bootstrap
```

**Every run after that is the same command without `--bootstrap`** — that is the upgrade path, and
re-fetching each time means the deploy logic is updated along with the code it deploys. Add
`--skip-image` once the runtime image exists; it is the difference between a two-minute update and a
ten-minute one. Leave it off for an update that changes `docker/Dockerfile` (the bundled JDKs, for one), or the
grinder runs against an image that lacks what it expects.

Docker and JDK 21+ must already be present. The script checks both and names the command to fix
them, but it deliberately installs no packages — on Ubuntu 22.04+ or Debian 13+ the one-time step is
`apt install -y docker.io git openjdk-21-jdk && systemctl enable --now docker`. Debian 12 has no OpenJDK 21
package; take `temurin-21-jdk` from [Adoptium's repository](https://adoptium.net/installation/linux/). §8 covers the rest,
and `--help` lists every flag.

> Deliberately **not** `curl … | sudo bash`. A pipe hands the shell a script it may have only half
> received, and root running half a script fails worse than a download that fails cleanly.
> Downloading first also leaves you a file you can read before running it as root.

To watch a pass in the foreground instead — during development, or the first time — run it with **no
arguments**:

```bash
./gradlew :serverpackcreator-grinder:run
```

Each pass takes the **next slice** of every platform's catalog — most-downloaded first — and grinds the
projects that need it. The crawl position is saved per platform (`SPC_GRINDER_CURSORS`), so passes keep
working *forward* through the catalog and a restart resumes mid-catalog instead of starting over at the
popular mods. When a platform runs out, the crawl wraps to the top and starts a new sweep.

A project is **skipped while its verdict is fresh** and **re-verified once stale**
(`SPC_GRINDER_REVERIFY_TTL_DAYS`), so a completed sweep keeps the catalog current — evolving mods, new loader
versions and newly supported Minecraft releases get picked up — while an unfinished one keeps extending
coverage. Verdicts are written after every result, so a restart never redoes finished work.

**The loop waits only when there is nothing to get on with:** it moves straight to the next slice while
projects keep needing verification, pauses `SPC_GRINDER_SCAN_DELAY` while merely scanning past fresh ones,
and idles `SPC_GRINDER_INTERVAL` once a full sweep found nothing due. So the service goes as fast as your
host allows and settles down once it is caught up. Leave it running and check the report whenever.

### How long is "eventually"?

Sweep time is `catalog ÷ batch × pass duration`, and a pass is dominated by real container boots (minutes
each, `SPC_GRINDER_WORKERS` in parallel). Modrinth carries ~71 000 mod projects, so with `SPC_GRINDER_BATCH`
at the default 25 that is ~2 850 passes for one sweep — plan on raising the batch, the workers, or both if
you want a full sweep in weeks rather than months, and give it a `SPC_GRINDER_REVERIFY_TTL_DAYS` longer than
a sweep takes (otherwise verdicts go stale faster than the crawl advances and it never reaches the tail).

**CurseForge is crawled in partitions**, because its `/mods/search` refuses an `index` beyond 10 000 — one
query can only ever show you the 10 000 most-downloaded mods. So a sweep walks a sequence of bounded queries:

1. the unfiltered catalog (its top 10 000 by downloads);
2. then every Minecraft version, newest first — **135 of them** (the API's version list also carries 7 200
   modloader and non-Minecraft version strings, which are filtered out). A version reporting fewer than
   10 000 mods is done in one slice;
3. a version at the cap is re-crawled **per modloader** and **per category** — both, because CurseForge tags a
   mod with a loader only if it has one, and its own submission docs disagree on whether a category is
   mandatory, so running both axes means a mod is reachable if it has *either*;
4. any slice still at the cap is crawled from both ends (`sortOrder` desc *and* asc, reaching 20 000), and a
   category slice still capped after both is narrowed by modloader as a last resort.

A CurseForge sweep is therefore much longer than a Modrinth one — 135 versions, plus ~58 more requests for
each version big enough to need splitting, plus paging. Mods supporting many versions turn up in several
partitions, which costs nothing but a store lookup because fresh verdicts are skipped.

One residual gap remains, and it is **logged with a count** rather than left to look like completeness: a
single (version, category, modloader) slice holding more than 20 000 mods loses its middle. That is the
narrowest slice this API can express, so covering it would need a filter CurseForge does not offer. A mod
carrying *neither* a loader tag nor a category is likewise only reachable while its version fits under
10 000 — that one cannot be detected from outside, so it cannot be logged.

> **Verified against the live API on 2026-07-30**, which is worth knowing because the design was originally
> built from CurseForge's documentation alone and the documentation was not enough. The real API showed that
> `pagination.totalCount` **saturates at 10 000** (a version holding 200 000 mods reports the same number as one
> holding exactly 10 000), so the split conditions had to key off saturation rather than a size comparison —
> as written from the docs they could never have fired, and the crawl would silently have covered only the top
> 10 000 of each version. The version list, the modloader filter (Forge 1 … NeoForge 6), the category list, the
> paging cap and the crawl's own advance-and-resume behaviour are all now pinned by a gated live test.
>
> Still unproven: a *full* sweep has never run — that is weeks of work and a large slice of an API key's quota.

Modrinth needs no partitioning: its offset is usable to 99 999, comfortably past today's ~71 000 mod projects.

For a real deployment, build a start script instead of using Gradle:

```bash
./gradlew :serverpackcreator-grinder:installDist
./serverpackcreator-grinder/build/install/serverpackcreator-grinder/bin/serverpackcreator-grinder
```

`Ctrl-C` / `SIGTERM` stops cleanly: it stops taking new candidates and removes any container still
mid-boot, so no Minecraft server is left running.

**Disk:** each cached loader install — one per `(Minecraft, loader, loader-version)` — is ~150 MB, and loaders
keep shipping builds, so the cache would grow without limit over a long sweep. After every pass the grinder
deletes cached installs nothing has booted for `SPC_GRINDER_CACHE_TTL_DAYS` (default 7). Retention is measured
from **last use**, not from install time: a tuple the sweep still boots is stamped fresh on every cache hit and
never evicted, and a re-install costs one networked setup boot if it comes back. Set `0` to keep everything.

---

## 5. Configuration (environment variables)

| Variable                        | Default                        | Meaning                                                                      |
|---------------------------------|--------------------------------|------------------------------------------------------------------------------|
| `SPC_GRINDER_HOME`              | `~/.spc-grinder`               | Everything below lives here, and it is SPC's home directory too              |
| `SPC_GRINDER_IMAGE`             | `spc-grinder-runtime:latest`   | Image used for the boots                                                     |
| `SPC_GRINDER_WORK`              | `~/.spc-grinder/work`          | Scratch space for generated packs                                            |
| `SPC_GRINDER_CACHE`             | `~/.spc-grinder/cache`         | Cached loader installs, one per loader/version/Minecraft                     |
| `SPC_GRINDER_STORE`             | `~/.spc-grinder/verdicts.json` | Verdict store — delete to start fresh                                        |
| `SPC_GRINDER_CURSORS`           | `~/.spc-grinder/cursors.json`  | Crawl position per platform — delete to re-sweep from the most-downloaded    |
| `SPC_GRINDER_LEARNED_IDS`       | `~/.spc-grinder/learned-mod-ids.json` | Mod-id-to-project map learned from staged jars; pure cache, deleting it costs downloads only |
| `SPC_GRINDER_REQUEUE`           | `~/.spc-grinder/requeue.json`  | Immediate re-grind queue — see *Re-grinding verdicts you no longer trust*    |
| `SPC_GRINDER_BOOT_LOGS`         | `~/.spc-grinder/boot-logs`     | Console, server logs and crash reports of every boot that did not survive    |
| `SPC_GRINDER_BOOT_RULES`        | `~/.spc-grinder/boot-rules.json` | Operator console rules; absent = built-in classification only. Hot-reloaded |
| `SPC_GRINDER_RULE_FALLBACK`     | `grinder`                      | What a rule stating no verdict means: `grinder` (the ladder decides) or `inconclusive` |
| `SPC_GRINDER_BOOT_LOG_BUDGET_MIB` | `2048`                       | Ceiling for that store; oldest attempts are dropped first once it is passed  |
| `SPC_GRINDER_PORT`              | `8757`                         | Report server port                                                           |
| `SPC_GRINDER_HOST`              | `127.0.0.1`                    | Report server bind address. Loopback by default — see *Exposing the report*  |
| `SPC_GRINDER_HTTP_THREADS`      | `4`                            | Threads the report answers on. A request that blocks costs one — see *Report responsiveness* |
| `SPC_GRINDER_CONTAINER_USER`    | owner of `SPC_GRINDER_WORK`    | `uid:gid` the containers run as. Must own the staging — see *Container identity* |
| `SPC_GRINDER_WORKERS`           | `2`                            | Parallel boots. **Budget 3 GiB RAM each** — see *Sizing the worker count*    |
| `SPC_GRINDER_CPUS`              | `2`                            | Cores **per container**. `0` = uncapped — see *Capping CPU*                  |
| `SPC_GRINDER_MEMORY_GIB`        | `3`                            | GiB **per container**. ⚠ Only change this if you know what you are doing     |
| `SPC_GRINDER_BATCH`             | `25`                           | Projects taken from **each** platform per pass — the sweep-speed lever       |
| `SPC_GRINDER_MINECRAFT_LINES_NEWEST` | `2`                       | Newest Minecraft version-lines of a project always ground — see *What gets ground* |
| `SPC_GRINDER_MINECRAFT_LINE_ANCHORS` | `1.21,1.20,1.12`          | Older lines also ground when the project publishes for them. Blank = none    |
| `SPC_GRINDER_INTERVAL`          | `21600` (6 h)                  | Seconds to idle after a full sweep found nothing due                         |
| `SPC_GRINDER_SCAN_DELAY`        | `15`                           | Seconds between passes that only scanned past fresh verdicts                 |
| `SPC_GRINDER_STORE_FLUSH_SECONDS` | `30`                         | Seconds between verdict-store writes. `0` writes through on every verdict    |
| `SPC_GRINDER_REPORT_CACHE_SECONDS` | `5`                         | Seconds the report may reuse a whole-store derivation. `0` = strictly live   |
| `SPC_GRINDER_REVERIFY_TTL_DAYS` | `30`                           | How long a verdict stays fresh before re-verification                        |
| `SPC_GRINDER_CACHE_TTL_DAYS`    | `7`                            | Delete cached loader installs unused this long (~150 MB each). `0` = never   |
| `SPC_GRINDER_SPC_PROPERTIES`    | *(unset)*                      | Point SPC at a specific `serverpackcreator.properties` for reproducible runs |
| `CURSEFORGE_API_KEY`            | *(unset)*                      | Enables the CurseForge candidate source                                      |

```bash
export SPC_GRINDER_WORKERS=4
export SPC_GRINDER_BATCH=100
export SPC_GRINDER_PORT=8757
./gradlew :serverpackcreator-grinder:run
```

### What gets ground

**One verdict per Minecraft version-line, each under a single modloader.** Sideness is a property of a
*build*, and builds differ far more across Minecraft eras than across loaders of one era: a mod rewritten for
1.20 shares almost nothing with its 1.12.2 ancestor, while its Forge and NeoForge builds of the same era are
usually the same source compiled twice. So a project is ground once per line, under the first of
**NeoForge → Forge → Fabric → Quilt → LegacyFabric** that the line actually publishes a build for.

`CurseForge/aether` makes the difference concrete. Under the old per-loader axis it cost three boots — Fabric
and NeoForge both on Minecraft 1.21.1, Forge on 1.20.1 — and its 1.12.2 build, a wholly separate codebase,
was never booted at all. Now it is `1.21 / NeoForge`, `1.20 / NeoForge` and `1.12 / Forge`: three boots
asking three questions.

Which lines those are is the two knobs above, and they cover each other's blind spot:

- `SPC_GRINDER_MINECRAFT_LINES_NEWEST` grinds however many of the project's **own** newest lines you ask for,
  so a new Minecraft release is picked up with no edit here.
- `SPC_GRINDER_MINECRAFT_LINE_ANCHORS` names older eras to grind **as well**, when the project publishes for
  them. A bare count never reaches 1.12.2 for a project publishing for sixteen lines (JEI does), and a bare
  list goes stale in silence.

**It is the biggest lever on what a sweep costs**, because it multiplies the boots per project. Measured over
the 200 most-downloaded Modrinth mods on 2026-09-11:

| Setting                            | Boots per project | vs. the old per-loader axis |
|------------------------------------|-------------------|------------------------------|
| newest 2, no anchors               | 2.00              | 0.65x                        |
| newest 2 + `1.21,1.20,1.12` *(default)* | 3.83         | 1.25x                        |
| newest 2 + `1.21,1.20,1.16,1.12`   | 4.35              | 1.42x                        |
| every line the project publishes   | 7.38              | 2.41x                        |

Whatever you pick, keep `SPC_GRINDER_REVERIFY_TTL_DAYS` longer than a full sweep takes — otherwise verdicts
go stale faster than the crawl advances and the tail is never reached.

**A project always gets at least its newest line**, whatever the knobs say. A candidate that records no
verdict at all is indistinguishable from one the engine failed on: nothing is stored, so the freshness check
keeps answering "never seen" and the project is re-selected every sweep for ever.

### Report responsiveness

> **Start here: prove the request reaches the report at all.** Run this **on the grinder host**, where the
> report binds:
>
> ```bash
> curl -m 5 -o /dev/null -w '%{http_code} %{time_total}\n' http://127.0.0.1:${SPC_GRINDER_PORT:-8757}/dashboard
> ```
>
> `/dashboard` is a compile-time constant that touches neither the store nor the disk, so a `200` here means
> the report is healthy whatever the public URL is doing — and everything below this box is then the wrong
> place to look. Go to *Exposing the report*: the problem is between the proxy and the port.
>
> This is not hypothetical. On 2026-09-21 the public instance returned 502 for every path, the report
> answered `200` in **0.368 s** over loopback, and the cause was a host firewall dropping the proxy's
> packets. See *When the proxy cannot reach a healthy report*.

The report is served by the JDK's built-in HTTP server on a small fixed thread pool
(`SPC_GRINDER_HTTP_THREADS`, default `4`). Every request is handed to that pool, so **a request that blocks
costs a whole thread**, and a pool with nothing free would stop answering *everything* — including `/status`
and `/dashboard`, which do no work at all.

**No outage has ever been traced to that**, and it is worth knowing why the distinction is easy to get
wrong: pool exhaustion and an unreachable port look identical from outside — every path hangs, then 502.
They are trivial to tell apart from *inside*, with the one-line check above. A thread dump settles it beyond
doubt: `Executors.newFixedThreadPool` creates its workers lazily and never retires them, so **no
`pool-*` thread in `jcmd <pid> Thread.print` means no request has ever reached a handler**, and
`HTTP-Dispatcher` parked in `EPoll.wait` means the server is idle rather than swamped.

The derivation cost below was real and the caching is worth having, but it was never an outage — it made the
report *slower*, not unreachable. Selecting rows
sorts every verdict and gathers every filter column across all of them, which does **not** shrink with
pagination — the page size only bounds what is rendered. Measured against synthetic stores:

| verdicts | selecting | rendering the 250-row page |
|---------:|----------:|---------------------------:|
| 10,000   | 63 ms     | 8 ms                       |
| 38,258   | 251 ms    | 3 ms                       |
| 100,000  | 434 ms    | 1 ms                       |

At the middle row — roughly a real deployed store — 98% of the work was thrown away. Those derivations are
computed once per *change* to the store rather than once per request, so a report whose grinder is **idle**
costs effectively nothing to serve however large the store is.

**"Idle" was doing a lot of work in that sentence, and a busy grinder is the normal case.** Recording a
verdict moves the store version, which is what invalidates the derivation — so with several workers
recording continuously there is a new version between almost any two requests, and the cache degraded to
nearly nothing precisely when the daemon was busiest. `SPC_GRINDER_REPORT_CACHE_SECONDS` (default `5`) bounds
that: a derivation is reused for up to that long after the store has moved on, so the whole-store cost is
paid at most once per window however fast verdicts land. The report may lag by up to one window in exchange
— the same bargain `SPC_GRINDER_STORE_FLUSH_SECONDS` makes for writes. Set it to `0` for a strictly live
report, and raise it if the store is large and the page still feels slow.

Two endpoints used to sit outside all of this and no longer do. `/status` read the count by copying every
verdict to look at one integer, and it is what the dashboard polls on a timer. `/as-properties` called the
store directly — the one endpoint the caching never covered, and the one **polled unattended by every SPC
instance in the wild**. Both now go through the same snapshot as the table.

If the report is genuinely slow — answering, but late — check in this order: whether the grind workers are
saturating the host (they are uncapped on the host side; only the containers are bounded), and whether the
boot-log directory has grown enough that listing it per request is the remaining cost.

#### When the proxy cannot reach a healthy report

If loopback answers and the public URL does not, **read the proxy's error log before changing anything
here** — it names the upstream address it tried and why the attempt failed, which is the whole diagnosis:

```
connect() failed (110: Operation timed out) while connecting to upstream,
  upstream: "http://172.19.0.1:9090/", host: "grinder.serverpackcreator.de"
```

The errno is what distinguishes the two causes, and they need opposite fixes:

| Proxy log says | TCP behaviour | Cause | Fix |
|---|---|---|---|
| `111: Connection refused` | instant RST | Nothing listens on that address — the report is bound to loopback while the proxy dials the bridge gateway | Change the **bind**: `SPC_GRINDER_HOST` |
| `110: Operation timed out` | SYN dropped, ~127 s | Something *is* listening, but a **host firewall** is dropping the packet | Change the **firewall** |

The timeout case is the one nothing else here warns about, and it is easy to misread as a hung daemon
because the delay is so long. The ~127 s is not the report and not the proxy: it is Linux's default
`tcp_syn_retries=6`, six SYN retransmissions with exponential backoff before `connect()` gives up. A number
close to it in a proxy log means *the packets are being discarded*, full stop.

**Why a correct bind is not enough, and how this actually presented.** A proxy running in a container
reaches the host over the bridge gateway, and that traffic arrives on the host's **`INPUT` chain** — where
Docker's own rules do not apply. Container-to-*container* traffic goes through `FORWARD` and is unaffected,
which is why every other service on the same bridge kept working and only the report broke: the grinder is
the unusual case, a **host** service behind a **containerised** proxy.

The confirmed cause on the public instance, 2026-09-21:

```
Chain INPUT (policy DROP 1072 packets, 387K bytes)
```

**The policy was the whole rule.** ufw was active, no rule permitted the bridge, and the default policy
discarded it — so `ufw status` listed nothing about port 9090 and nothing looked wrong. That is the trap:
*"the firewall has no rule for this"* and *"the firewall is not filtering this"* are opposite statements, and
only the chain policy tells them apart. `DROP` rather than `REJECT` is what turns it into a 127 s timeout
instead of an instant refusal.

**Localise it with three requests before touching any rule.** They differ only in which chain they traverse,
so the pattern names the layer outright:

```bash
curl -m 5 -o /dev/null -w 'host->bridge %{http_code} %{time_total}\n' http://172.19.0.1:9090/status
docker exec <proxy> curl -m 5 -o /dev/null -w 'proxy->bridge %{http_code} %{time_total}\n' http://172.19.0.1:9090/status
docker exec <proxy> curl -m 5 -o /dev/null -w 'proxy->peer   %{http_code} %{time_total}\n' http://<some-container-ip>:<port>/
```

| host→bridge | proxy→bridge | proxy→peer | Verdict |
|---|---|---|---|
| 200 | timeout | 200 | `INPUT` is dropping container→host. **This is the case below.** |
| timeout | timeout | 200 | Not the firewall — the report is not listening on that address. Check `SPC_GRINDER_HOST`. |
| 200 | 200 | 200 | The path is fine; the problem is the proxy's own configuration. |

Measured on the public instance: **200 in 0.077 s / timeout / 200 in 0.003 s** — the first row. A closed port
from the proxy (`http://172.19.0.1:1/`) also timed out rather than being refused, which is what proves the
drop is blanket rather than aimed at 9090.

**Before adding a rule, check that the rule you already have is loaded — `ufw status` cannot tell you.**
It reads `/etc/ufw/user.rules`; the kernel may hold something else. On 2026-11-09 this outage recurred with
the 2026-09-21 rule present and correct in `ufw status numbered` and **absent from the running ruleset**:

```bash
sudo iptables -S ufw-user-input | grep 9090     # the question `ufw status` does not answer
```

All five 9090 rules were listed by ufw and none were in the chain, which held a stale snapshot that stopped
part-way through the file. The ufw chains existed and `INPUT` jumped to all six of them, so nothing read as
unloaded, and the proxy's errno was `110` exactly as it is for a genuinely missing rule — **the chain dump is
the only thing that separates the two.** `sudo ufw reload` re-applied the file and the proxy reached the
report immediately. What replaced the ruleset after ufw had loaded it is **not established**: `ufw.service`
is `active (exited)` and applies rules once at boot, and that host also has fail2ban, libvirt and AMP writing
iptables, so suspect anything restoring a saved snapshot.

**Check the interface name too.** A `ufw deny in on eth0 to any port 9090` matches nothing on a host whose
public NIC is `eno1` — protection that reads as present and is not. `ip -br addr` names it, and a `[UFW
AUDIT]` line's `IN=` field confirms which one real traffic arrives on.

Allow the bridge, scoped to source **and** destination:

```bash
sudo ufw allow from 172.19.0.0/16 to 172.19.0.1 port 9090 proto tcp \
  comment 'grinder report: bridge only'
```

Scoped by subnet rather than by `in on br-…`, because the bridge interface name is a Docker-generated id
that changes when the network is recreated, while the subnet is the thing the proxy is actually configured
against.

> **Never `sudo ufw allow 9090`.** The report has no authentication, so an unscoped rule publishes the
> verdict table and the full CSV export to the internet — and with `SPC_GRINDER_HOST=0.0.0.0` the report is
> already listening on the public interface, which means the `INPUT` policy is the *only* thing keeping it
> private. Verified on the public instance: port 9090 times out from the internet, and the rule above keeps
> it that way.

Verify all three, and do not skip the last one:

```bash
docker exec <proxy> curl -m 5 -o /dev/null -w 'proxy  %{http_code} %{time_total}\n' http://172.19.0.1:9090/status
curl -m 20 -o /dev/null -w 'public %{http_code} %{time_total}\n' https://<your-report-host>/dashboard
curl -m 20 -o /dev/null -w 'direct %{http_code}\n' http://<your-public-ip>:9090/status   # MUST still time out
```

### Exposing the report

The report binds **loopback** by default, because it has no authentication of any kind: everything it serves —
the verdict table, `/status`, the full CSV export — goes to whoever reaches the port. Left at the default it is
reachable over an SSH tunnel and from nothing else, which is the right posture for most installs:

```bash
ssh -L 8757:127.0.0.1:8757 grinder-box     # then browse http://127.0.0.1:8757/
```

**A reverse proxy needs a different bind, not a different proxy config.** A proxy in a container reaches the host
over the Docker bridge gateway (`172.19.0.1` and friends), never over `127.0.0.1` — that address inside the
container is the container itself. A loopback-bound report refuses that connection at the TCP layer, so the proxy
reports a 502 (`111: Connection refused`, instantly) while the report answers perfectly well over the tunnel
above. Point it at the gateway:

```ini
Environment=SPC_GRINDER_HOST=172.19.0.1
```

Prefer the gateway address over `0.0.0.0`: it is reachable from containers on that bridge and from the host, and
from nowhere else, so an unauthenticated report does not end up published on a public interface. Check what you
actually got — `ss -ltnp | grep 8757` must show the address you asked for, and the daemon logs it as `bind=` at
startup. If the bridge is ever recreated on a different subnet the bind fails loudly at startup rather than
silently falling back — verified against the JDK's `HttpServer`: an address this host does not own gives
`BindException: Can't assign requested address`, and a name that does not resolve gives `SocketException:
Unresolved address`. Pinning the subnet on a user-defined network avoids the situation entirely.

**The bind is half of it — the host firewall is the other half, and it fails differently.** A correct bind
only means a socket is listening on that address; the packet still has to survive the host's `INPUT` chain to
reach it. Container-to-gateway traffic is not covered by Docker's own rules, so a default-deny firewall
discards it — and `ufw` does that by `DROP` rather than `REJECT`, so the proxy waits out Linux's full
`tcp_syn_retries` budget (~127 s) and reports `110: Operation timed out` rather than a refusal. **That is the
case this section had no answer for:** it looks like a hung daemon and reads as "the report is broken", while
the report is idle and healthy.

**It does not need a rule that mentions your port — a chain policy of `DROP` is enough**, which is what makes
it invisible: `ufw status` lists nothing about the report, nothing looks misconfigured, and the packets go
nowhere anyway. This is what actually took the public instance down. Allow the bridge scoped to its subnet,
never the port globally — the report is unauthenticated, so with `SPC_GRINDER_HOST=0.0.0.0` that policy is
the *only* thing keeping it off the public internet, and opening the port undoes the outage and the
protection in one command. *Report responsiveness* → *When the proxy cannot reach a healthy report* has the
rule, the three-request bisect that localises the drop, and the errno table that tells a firewall from a
wrong bind.

### Publishing the fallback list (`/as-properties`)

The report server serves a `serverpackcreator.properties` fragment at `/as-properties`, carrying the
clientside-mod list this daemon holds **plus every mod the grinder has proven clientside by crashing a real
server with it**. Point an SPC instance at it and its fallback list stops depending on a maintainer editing
the repository by hand:

```properties
de.griefed.serverpackcreator.configuration.fallback.updateurl=https://grinder.example.com/as-properties
```

The instance polls that URL on startup (`UpdateConfig.updateFallback`) and replaces its stored lists when the
served ones differ. The mod-whitelist is passed through untouched, so the endpoint is a **drop-in replacement**
for the GitHub raw URL rather than a partial one that would quietly freeze a client's whitelist.

Only `CONFIRMED` is ever published — a mod whose crash a rule recognised. A mod that booted cleanly has
proven nothing about any other build, and a wrong entry silently strips a mod out of every server pack built
against the list, so the gate is a floor rather than a threshold to tune. It is one condition rather than two
because `CONFIRMED` is now reachable only from a decisive rung: when a bare non-zero exit could also reach the
top of the old scale, 27 of 43 published `HIGH`s on the live daemon rested on no decisive evidence.

**The base list is only as fresh as this daemon's own SPC instance.** `UpdateConfig` *replaces* a client's
lists with what it is served, so whatever this grinder holds becomes what every client holds. That is the
shipped list of the SPC version the grinder was built from, refreshed from the repository at *its* startup — so
a grinder that could not reach the repository when it started, or that is running an old build, will hand its
clients an older base list than they had. Keep it current and let it reach the repository on boot.

> **Do not point the grinder's own SPC instance at this endpoint.** Its findings would be folded back into
> what it publishes as "the shipped list", and an entry could then never leave the list even after a later
> verdict disagrees. Leave `SPC_GRINDER_SPC_PROPERTIES`' update-URL on the repository.

Serving it publicly means serving it to other people's build tooling. Read *Exposing the report* first: the
same port also serves the unauthenticated verdict table and the full CSV export.

### Stopping it

`systemctl stop spc-grinder` sends SIGTERM to the JVM, which is the unit's main process — the Gradle launcher
`exec`s it, so nothing swallows the signal. The shutdown hook then, in this order:

1. stops the pass loop and tells workers to take no further candidates;
2. marks the container engine closed, so no worker can start another container behind the cleanup;
3. asks every in-flight container to exit — `docker stop` with a **15-second** window, i.e. SIGTERM and then
   the daemon's own SIGKILL — all of them at once, so the window is shared rather than paid per container;
4. gives the workers what is left of that window, interrupting them so a worker parked in a boot wakes now
   rather than after its 15-minute budget, and abandons any that will not quit;
5. exits.

**Workers are threads, not processes**, so there is nothing for systemd to kill separately. **Containers are
not in the unit's control group** — they belong to the docker daemon — so systemd never touches them either,
and step 3 is the only thing that stops them. That is why `TimeoutStopSec` has to stay above the window: a
SIGKILL landing mid-cleanup leaves Minecraft servers running with nothing to tidy them.

If that happens anyway, the next start recovers. Every container carries the label
`de.griefed.serverpackcreator.grinder`, and startup removes whatever wears it:

```bash
docker ps -a --filter label=de.griefed.serverpackcreator.grinder=1   # what a killed run left behind
```

> **One grinder per Docker daemon.** The label identifies *a* grinder, not *this* grinder, so a second
> instance sharing a daemon would have its running boots reaped by the first one's startup.

### Container identity

Every boot and every loader install bind-mounts a directory **this process created** and then runs as
`SPC_GRINDER_CONTAINER_USER`. If that identity does not own the directory, the container can read the pack
and write nothing — and the failure does not look like a permissions problem. The install script carries on
past its refused writes and dies twenty lines later on the JVM's `Error: could not open 'user_jvm_args.txt'`,
which reads as a broken start-script template.

The default is the owner of `SPC_GRINDER_WORK`, which is the right answer almost always. It is *not* the
runtime image's own `USER 1000:1000`: that only matches while the daemon itself runs as uid 1000, which
stopped being true the moment it became a systemd service under its own account. Check it on the startup
line:

```
Grinder starting — home=… work=… bind=127.0.0.1 port=8757 workers=2 containerUser=1001:1001
```

Set the variable only when the owner is not what the container needs — a work directory on a share owned by
somebody else, or a userns-remapped daemon.

### Sizing the worker count

Each in-flight grind holds a booting Minecraft server, capped at **3 GiB** (`SPC_GRINDER_MEMORY_GIB`, and see the
warning below before touching it), so the worker count is a memory question first — for the CPU side see *Capping
CPU* below:

```
SPC_GRINDER_WORKERS  ≈  (memory available to Docker − ~2 GiB overhead) / 3 GiB
```

| Host | Memory available to Docker | Sensible `SPC_GRINDER_WORKERS` |
|---|---|---|
| Dedicated grinder box, ~80 GB free | 64 GiB assigned | ~20 |
| Workstation, 16 GiB assigned to Docker | 16 GiB | 4 |
| Laptop with Docker Desktop at its default | ~2 GiB | **1** |

**The memory available to Docker must exceed `workers × 3 GiB`, not the host's total.** On Docker Desktop the VM gets a
fixed slice (Settings → Resources), and it is easy for that slice to be far smaller than the machine: measured on a
48 GB laptop whose Docker VM held **1.93 GiB**, less than a single boot's cap. When the cap cannot be honoured the
container is OOM-killed rather than throttled, and a killed boot teaches nothing — it is scored INCONCLUSIVE, so
over-subscribing does not corrupt results, it just wastes the boot.

Throughput is roughly linear in workers until memory runs out: at one worker a candidate takes 60–90 s including its
boot, so ~50/hour; Modrinth's ~71 000 mod projects alone are then about two months of wall-clock, and both platforms
interleaved considerably more. Raising the worker count is the single biggest lever on how long a full sweep takes.

#### ⚠ `SPC_GRINDER_MEMORY_GIB` — only change this if you know what you are doing

The per-container memory cap is configurable, and it is the one knob here where the default is load-bearing in
three directions at once:

- **It is what every boot's heap is.** The packs the grinder builds leave `javaArgs` empty, so nothing passes
  `-Xmx` and the JVM sizes its own heap from the container's cgroup limit — measured on Temurin 21 at 25%, so a
  3 GiB cap gives a **768 MiB heap** (`--memory=3g` → `MaxHeapSize 805306368`; at `--memory=1g` it is
  `268435456`). Lower the cap and modded servers stop reaching their ready-line for want of heap.
- **It is the divisor in the formula above.** Raise it without lowering `SPC_GRINDER_WORKERS` and the host is
  over-subscribed by exactly the factor you raised it by.
- **Either failure is scored `INCONCLUSIVE`, which looks like a mod that hangs.** A boot killed for memory
  teaches nothing, costs its full budget, and does not announce that the *host* was the problem.

`0` removes the limit entirely. That is sharper here than for CPU: an uncapped boot can take the host's memory
with it, rather than merely hogging cores. Values below the daemon's own floor are raised to it (6 MB).

If the intent is "grind faster", the lever is `SPC_GRINDER_WORKERS` or `SPC_GRINDER_CPUS`, not this.

**Keep the host awake.** A suspend freezes a boot mid-flight; the grinder adds detected suspends back to the boot's
budget, but a machine asleep for eight hours simply is not grinding. Run it under `caffeinate -ims` on macOS (or the
equivalent inhibitor elsewhere) for an unattended sweep.

### Capping CPU

Every container the grinder starts — each mod boot, and each loader install — runs under a CFS quota, set from
`SPC_GRINDER_CPUS` in cores exactly like docker's own `--cpus`. Fractions are allowed (`1.5`), and `0` removes the
cap. The default is **2 cores per container**, so what the grinder can occupy is:

```
cores occupied  ≈  SPC_GRINDER_WORKERS × SPC_GRINDER_CPUS      (2 × 2 = 4 by default)
```

plus the daemon's own host-side work, which is *not* container-bound: resolving and downloading mods, generating
each server pack, and the headless Chromium a distribution-locked CurseForge file needs. That share is a normal
process on the host, so cap it the normal way — `CPUQuota=`/`AllowedCPUs=` in the unit, or `nice`.

**`CPUQuota=` in the unit does not reach the boots.** Containers are children of the Docker daemon, not of the
service's control group (the same reason `systemctl stop` cannot stop them), so a unit-level quota constrains the
JVM and nothing else. `SPC_GRINDER_CPUS` is the only lever on the containers.

**Do not go below ~1 core.** A Minecraft server's startup is largely single-thread-bound, and a throttled boot
still has to reach its ready-line inside the 15-minute budget — one that does not is scored INCONCLUSIVE, which
looks exactly like a mod that hangs. Below one core, verdicts get slower *and* less trustworthy. Prefer fewer
workers over starving each of them.

---

## 6. Read the results

While the service runs:

- **Table:** `http://localhost:8757/` — sortable by any column, including **Logs**
- **CSV:** `http://localhost:8757/export.csv`
- **JSON:** `http://localhost:8757/verdicts.json`

Table columns are `Name, Project, Name-pattern, Filename, Verdict, Declared, Loader, Platform, Project
sideness, Jar sideness, Detail, Decision, Rule, Dependencies, Scanned (UTC), Logs`, findings first. The CSV
carries the same set except **Logs**, spelling its headers `NamePattern`, `ProjectSideness`, `JarSideness`
and `Scanned`. Re-derive the exact list from `VerdictField` rather than trusting this sentence — that enum is
the single declaration behind the header, the CSV header, the query key, the filter and the sort, and this
sentence has already been wrong once by omitting `Filename`.

**`Name-pattern` and `Filename` are not two spellings of one thing.** `Name-pattern` is the common prefix
over the project's *whole* published history and is the only one `/as-properties` serves, because the
fallback list matches it with `startsWith` and has to cover every build ever released. `Filename` is the
**published name of the one artifact this verdict sampled**, verbatim — what to look up on the project page
to check the finding. On a Quilt row it names a Fabric build, because Quilt boots those and the column
describes the file rather than the row.

**JSON (`/verdicts.json`)** serves the same selection as the table and the CSV — same `q`, `f.<field>`,
`sort`, `dir`, `page` and `size` parameters, and like `/export.csv` a bare call returns everything rather
than one page. Both are written to the socket as they are produced rather than built in memory first, so a
bare call is bounded by the client's patience rather than by the daemon's heap — but at a large store it is
still a large document, so a consumer polling on a timer should ask for a `size` and page through. It differs from the CSV in keeping each field's own type: `stagedDependencies` arrives as an
array instead of a comma-joined string, and `verifiedAt` as an ISO-8601 timestamp. The document wraps the
rows in the paging metadata, so a consumer can tell "nothing matched" from "nothing recorded":

```json
{ "total": 1483, "matched": 91, "page": 1, "pages": 1, "version": 1763890000123, "verdicts": [ … ] }
```

`version` names the snapshot the page was cut from. It is opaque — compare it, never do arithmetic on it. A
consumer paging through the feed should send page 1's `version` back with every later page
(`?size=2000&page=2&version=…`): the daemon then cuts that page from the same snapshot, whatever has been
recorded since, so the read is exact. It keeps the eight snapshots served most recently, each for 60 seconds
after it was last served, so a read in progress keeps its own. A page asking for a version no longer kept is
answered `410 Gone` with `{"error": …, "version": …}` — start over from page 1. A `version` that is not a number
is ignored. Without `version=` a page is cut from the current snapshot, and a consumer should still check that
every page carries page 1's `version`: if one does not, the store changed between the requests, and a row may
have slid past the cursor without `matched` changing.

This is the endpoint the ServerPackCreator grinder plugin reads. Use `/export.csv` for a spreadsheet and
`/verdicts.json` for anything that parses the result.

**Logs is sortable but not filterable**, because it is the one column not derived from the verdict — it is a
listing of the artifacts kept on disk. Not every entry has any: artifacts are kept only for boots that did
not survive, and the reaper drops the oldest once `SPC_GRINDER_BOOT_LOG_BUDGET_MIB` is passed. Sorting it
descending (`?sort=logs&dir=desc`) is how you find the rows with something to read. `sort=logs` on
`/export.csv` is accepted but does nothing, since that export has no Logs column.

**Interpreting the verdict.** Six values, and only one of them publishes anything:

| Verdict | What it means | What to do with it |
|---|---|---|
| `CONFIRMED` | A rule matched a boot's console and named this mod exclusion-worthy. The **only** verdict `/as-properties` publishes. | Read the `Rule` and `Logs` columns; a confirmation you disagree with is revoked by editing the rules file. |
| `CLEAR` | The server reached its ready-line and nothing matched — proven server-safe. | Nothing. This is the good outcome. |
| `INCONCLUSIVE` | A boot **ran** and did something unexpected with nothing explaining why. | Read the console; this is the raw material the next rule is written from. |
| `ERROR` | The grind could not be performed **and it is ours or the host's**: a failed download, a pack that would not generate, a missing runtime image. | Fix it. This is the only bucket that is actionable, which is why the other two exist. |
| `LOCKED` | A CurseForge `allowModDistribution=false` opt-out stands between the grinder and a jar — the mod's own file, or a required dependency's. | Nothing, unless the mod is also on Modrinth, where files carry a URL. Retrying never helps. |
| `UNVERIFIABLE` | The grind was never possible: a dependency nothing upstream published for that loader and Minecraft, a loader with no build, or a jar carrying only another loader's descriptor. | Nothing. QSL is the clearest case — its last release is Minecraft 1.21 and the project is discontinued, so a Quilt mod needing a `quilt_*` module on 1.21.1+ can never be verified. |

A clean boot does **not** prove a mod is server-safe in general — only that this build, with these
dependencies, on this Minecraft, reached a ready-line. `CONFIRMED` is the direction the evidence is strong
in, which is why it is the only one published.

**Read the `Detail` column on a crash.** A crash that *contradicts* the mod's own metadata — it claims to
support servers, yet the server died — is re-checked on up to two other versions of the mod before it may
stand, because one crashing build is not a clientside mod. The detail says which way that went: `also crashed
on <file>` means other versions crashed too, `but <file> booted cleanly` means the verdict was cleared and is
no longer a crash, and `no other version … to re-check against` means the mod publishes only the one version,
so the sample behind the verdict is a single build.

**A crash is also weighed against the project's other rows.** What this list publishes is a file-name stem
matched with `startsWith`, and that stem is loader-agnostic — so if one loader crashed while another booted a
server under the *same* stem, publishing the crash would strip a build that demonstrably works. Such a verdict
keeps its boot result and its crash excerpt — the server did crash, and that is worth diagnosing — but falls
back to the verdict its metadata alone supports, and its detail ends in `booted a server with the same entry`.
A crash whose stem is unique to its row is unaffected: sideness can genuinely differ per loader. And because
a project is ground once per Minecraft version-line, "another row" is usually another **era** — a clean boot
on 1.20 disproves a 1.21 crash publishing the same stem, for exactly the same reason a clean NeoForge boot
disproves a Forge one.

The store is plain JSON (`SPC_GRINDER_STORE`), keyed by platform + project + Minecraft version-line — the
loader is recorded but is not the row's identity, since one loader routinely holds several of a project's
rows. The same slug on
Modrinth and CurseForge stays two separate projects. How far the crawl has got is in `SPC_GRINDER_CURSORS`:
one entry per platform with the next `offset`, the number of completed `sweeps`, and — for CurseForge — the
`partition` being walked (`gameVersion|modLoaderType|direction`, `*` meaning "no filter"). Read it to tell
"still on the first pass over this platform" from "covered it, now keeping it current".

### Re-grinding verdicts you no longer trust

The crawl plus the re-verify TTL answer *when does a project come round again?* with **eventually, at the
TTL** — right when a mod changes, wrong when the bug is in the grinder. When that happens the affected
verdicts are already published, and waiting out a 30-day TTL means serving a known-wrong clientside entry for
a month.

So there is a queue that jumps the crawl. Entries in it are ground **first, in the next pass, and past the
freshness check** — the last part matters, because a verdict is queued precisely *because* it is wrong, and a
wrong verdict is usually a recent one.

```bash
# A named handful — a report someone disputed, a verdict that looks wrong.
spc-grinder --requeue https://modrinth.com/mod/creativecore https://www.curseforge.com/minecraft/mc-mods/jei

# Everything verified before a fix landed. This is the one you want after an engine bug:
# a defect invalidates a *population*, not a list you assemble by hand.
spc-grinder --requeue-before 2026-08-23T18:00:00Z

# Everything verified since a moment. This is the one you want after an OUTAGE — the daemon or its
# host was broken from then until you noticed, so everything ground in that window is suspect.
spc-grinder --requeue-since 2026-09-03T18:00:00Z
```

The last two are mirrors, and picking the wrong one queues exactly the verdicts you did not mean: `-before`
is "the past is suspect, we have just fixed it", `-since` is "this window is suspect, it has just ended".
`-since` includes a verdict stamped at the instant itself, so the two never overlap.

All three commands **queue and exit**, so run them against a service that is already up — the daemon takes the
queue at the start of its next pass (a stopped one, on its next start). They are additive and idempotent:
queueing something already waiting changes nothing, and the same slug on the two platforms queues twice
because it is two projects. Run them **as the same user as the service**, or it will not be able to read the
queue back.

Watch the backlog drain on `/status` → `requeued`, and in the log: a queued grind logs
`Grinding <platform>/<slug> (re-grind requested)`, which is how you tell "the crawl reached this" from
"somebody decided the old verdict was wrong".

The queue lives in `SPC_GRINDER_REQUEUE` (`~/.spc-grinder/requeue.json`) and survives restarts. Deleting the
file cancels whatever is still waiting.

---

## 7. Watch what it is doing (logs and live status)

The report table answers *what the grinder has found*. These answer *what it is doing right now* — which is what
you want when a boot has been quiet for eight minutes.

| Question | Where to look |
|---|---|
| What is each worker on, and for how long? | `curl -s localhost:8757/status` |
| What did it just decide about a mod? | daemon log — `Grinding …` / `Done … →` lines |
| What is the Minecraft server printing *right now*? | that attempt's `boot.log` (live) |
| Why is a cold tuple taking minutes? | that tuple's `.spc-install.log` (live) |
| Where has the crawl got to? | `/status` → `crawl`, or `SPC_GRINDER_CURSORS` |

### `/dashboard` — live activity, for a human

`http://localhost:8757/dashboard` is `/status` rendered as a page that polls itself: the current pass, what
each worker is holding and for how long, the crawl position per platform, the loader-cache size, and any
boot-rule errors — with durations as `2d 3h 2m` rather than `183742`. The poll interval is selectable
(2/5/15/60s) and pausable, and it says so when the daemon stops answering rather than freezing on stale
numbers.

No framework and nothing fetched off the network, so it works over an SSH tunnel or behind a reverse proxy
on a host with no route to a CDN. It is **read-only**, like every other endpoint here, and carries the same
absence of authentication — see *Exposing the report* above.

`/status` itself is unchanged and stays JSON: it is a second route, not content negotiation, so anything
scripted against `/status` is unaffected.

### `/status` — live activity, as JSON

```bash
curl -s http://localhost:8757/status
```

```json
{
  "verdicts" : 454,
  "requeued" : 0,
  "bootRules" : { "source" : "none", "ruleCount" : 0, "undecidedVerdict" : "grinder decides", "errors" : [ ] },
  "activity" : {
    "uptimeSeconds" : 22, "pass" : 1, "passCandidates" : 100,
    "passRunningSeconds" : 20, "verified" : 2, "failed" : 0, "skippedFresh" : 0,
    "workers" : [ {
      "worker" : "grind-worker-1", "platform" : "Modrinth", "slug" : "deeperdarker",
      "projectUrl" : "https://modrinth.com/mod/deeperdarker", "busySeconds" : 19
    } ]
  },
  "crawl" : {
    "Modrinth"   : { "offset" : 200, "sweeps" : 0, "partition" : null },
    "CurseForge" : { "offset" : 200, "sweeps" : 0, "partition" : "*|*|*|desc" }
  },
  "loaderCache" : { "installedTuples" : 43, "path" : "/…/.spc-grinder/cache" }
}
```

**`bootRules.errors` is the one nobody thinks to check.** A broken rule file keeps the *last good* rules
rather than dropping them, which is what stops a mid-edit save from disabling everything you wrote — but it
also means a typo is invisible from the outside. Anything non-empty there is a rule that is not running.
`undecidedVerdict` shows which mode `SPC_GRINDER_RULE_FALLBACK` put the daemon in: `grinder decides` (the
default) or `INCONCLUSIVE`.

**`busySeconds` is the one to watch.** A worker past a few minutes on one candidate is either installing a cold
loader tuple or stuck; the boot budget is 12 minutes, so anything approaching that will end as `INCONCLUSIVE`.
A worker between candidates is simply absent from `workers`, so a shorter list than `SPC_GRINDER_WORKERS` means
the rest are idle. `verified`/`failed`/`skippedFresh` count since the process started, not per pass.

Handy one-liners:

```bash
curl -s localhost:8757/status | jq '.activity.workers'                  # who is on what
curl -s localhost:8757/status | jq '.crawl'                             # crawl position per platform
curl -s localhost:8757/status | jq '.bootRules'                         # rules loaded, and any that failed
watch -n5 'curl -s localhost:8757/status | jq -c .activity'             # a poor man's dashboard
```

### The daemon log

```bash
tail -f ~/.spc-grinder/logs/serverpackcreator.log
```

Every line carries the worker thread, and each candidate produces a pair:

```
[grind-worker-1] Grinding CurseForge/chameleon — https://www.curseforge.com/minecraft/mc-mods/chameleon
[grind-worker-1] Done CurseForge/chameleon → 1.21/NeoForge=CLEAR(boot:SURVIVED), 1.20/Forge=CONFIRMED(boot:CRASHED) after 47s
```

Projects skipped because their verdict is still fresh are logged at DEBUG, not INFO — a pass can skip dozens in
microseconds, and they would bury the line you care about.

Lines worth grepping for:

| Pattern | Means |
|---|---|
| `Grinding ` / `Done .*→` | candidate started / finished, with one verdict per Minecraft line (`1.21/NeoForge=CLEAR`) |
| `Reusing cached` | an installed loader build was reused instead of installing a newer one |
| `not the newest build` | a crash is being re-checked on the newest loader before it counts |
| `although the metadata declares` | a crash contradicts the mod's claimed server support; other versions of the mod are being booted to settle it |
| `booted the same` | a crash was set aside because another loader of the same project booted a server under the same list-entry |
| `has more files than` | a CurseForge project's file history was longer than the paging cap; its oldest builds were not read |
| `were not reached` | a pass was cut short; the crawl cursor was held back so nothing is skipped |
| `Evicted` | idle loader installs reclaimed (`SPC_GRINDER_CACHE_TTL_DAYS`) |
| `holds .* mods but only` | a CurseForge slice is too big to page through; its middle is unreachable |
| `trends upwards` | CurseForge stopped honouring the download sort — the fetched subset is no longer the intended one |
| `list unavailable` | a CurseForge axis list (versions/categories) could not be fetched; coverage reduced this sweep |
| `Killed` | a boot was OOM-killed — lower `SPC_GRINDER_WORKERS` or give Docker more memory |

### The live per-boot console

Each boot streams the server's console into its attempt directory **as it happens**, so a boot in progress can be
followed:

```bash
tail -f ~/.spc-grinder/work/verify/boot/<Platform>-<slug>-<Loader>-<MinecraftLine>/boot.log
```

The loader install — the slow part on a cold cache, minutes of library downloads — streams the same way into the
tuple's cache directory:

```bash
tail -f ~/.spc-grinder/cache/<minecraft>/<loader>/<version>/.spc-install.log
```

Both survive a killed boot, which is the point: output is written as it arrives rather than at the end. Once a
boot finishes, `boot.log` is rewritten with the authoritative console. The attempt directory is reused per
`(platform, slug, loader, Minecraft line)` and wiped at the start of each new attempt, so copy anything you
want to keep.

As an alternative you can attach to the container directly:

```bash
docker ps --format '{{.Names}}'   # the in-flight boot
docker logs -f <name>
```

### Log files and rotation

| Path | What | Rotates |
|---|---|---|
| `~/.spc-grinder/logs/serverpackcreator.log` | the daemon log (log4j) | yes, automatically |
| `~/.spc-grinder/logs/plugins.log` | SPC plugin log — normally empty here | yes |
| `<work>/verify/boot/<Platform>-<slug>-<Loader>-<MinecraftLine>/boot.log` | one boot's console | no; replaced per attempt |
| `<cache>/<mc>/<loader>/<ver>/.spc-install.log` | one loader install's console | no; removed with the tuple |

Those first two paths are `~/.spc-grinder` because the daemon **tells SPC that its home directory is
`SPC_GRINDER_HOME`** — SPC's own `logs/`, `work/`, `server_files/` and `serverpackcreator.properties` all land
there, next to the grinder's `cache/` and `verdicts.json`. Override it for SPC alone with
`JAVA_OPTS=-Dde.griefed.serverpackcreator.home=<dir>`, which wins over everything else.

A `grinder.log` in `~/.spc-grinder` exists only if *you* redirected the process's stdout there. The log4j file
above is written regardless. Under systemd, console output goes to the journal instead:

```bash
journalctl -fu spc-grinder
```

---

## 8. Running as a systemd service

```ini
[Unit]
Description=ServerPackCreator Grinder
After=docker.service
Requires=docker.service

[Service]
User=grinder
WorkingDirectory=/home/grinder
Environment=SPC_GRINDER_HOME=/home/grinder/.spc-grinder
Environment=SPC_GRINDER_WORKERS=4
# Only if a reverse proxy must reach it — see §5, *Exposing the report*
# Environment=SPC_GRINDER_HOST=172.19.0.1
Environment=SPC_GRINDER_BATCH=100
Environment=SPC_GRINDER_REVERIFY_TTL_DAYS=180
# Environment=CURSEFORGE_API_KEY=...
ExecStart=/opt/spc-grinder/bin/serverpackcreator-grinder
Restart=on-failure
TimeoutStopSec=120

[Install]
WantedBy=multi-user.target
```

**A ready-made unit and an installer ship with the module**, so the block above is a summary rather than
something to retype:

- [`deploy/spc-grinder.service`](deploy/spc-grinder.service) — every variable §5 documents, commented out, with
  its default. Pinned against `GrinderApplication` by `SystemdUnitConfigurationTest`, so a knob added to the
  service and forgotten here fails the build.
- [`deploy/install-grinder.sh`](deploy/install-grinder.sh) — **one script, two modes, and the mode is
  your uid rather than a flag.** Run as a normal user it builds *this* checkout and installs it; run as
  root it clones a branch and hands off to the first mode inside that clone. There is no `--mode`,
  because there is no choice: a Gradle build must not run as root or it leaves root-owned files in
  `build/` that your next ordinary build cannot overwrite, and dropping to an unprivileged build account
  requires being root to begin with. Re-running either way is the upgrade path. `--help` prints
  everything.

  ```bash
  ./install-grinder.sh                  # build this checkout, install it, restart the service
  sudo ./install-grinder.sh --bootstrap # first install on a host that never ran the grinder
  sudo ./install-grinder.sh             # update an installed service from a fresh clone
  ```

  **Build mode** (not root) builds the runtime image, runs `installDist`, installs to
  `/opt/spc-grinder`, and creates the service account with its home and `docker` group membership. It
  calls `sudo` for the privileged steps itself. Flags worth knowing: `--grant-docker`, without which it
  refuses to put an *already-existing* account into the root-equivalent `docker` group; `--no-pull` for
  an offline image rebuild; `--skip-image`; and `--install-unit` to install the unit file (never enabled
  or started for you).

  **`--clear` is the fresh-start flag, and the only thing in the script that destroys data.** It removes
  `SPC_GRINDER_HOME` — `/home/grinder/.spc-grinder` in the shipped unit — which holds the verdict store,
  the crawl cursors, the re-grind queue, the kept boot logs *and* the loader cache. The daemon then starts
  with no verdicts, at the head of the crawl, and re-downloads every loader install it needs at roughly
  150 MB per loader/Minecraft tuple, which is the expensive part rather than the verdicts. Binaries are
  untouched: this is about state, not code. It runs **after** the service is stopped, which is
  load-bearing — the daemon coalesces verdict writes and flushes on shutdown, so clearing a running
  service would only get the store written back out of memory as it stops. The path is guarded on its
  shape before anything is built, and refused outright if it resolves to the account's whole home or to
  the install prefix. Do not confuse it with the checkout deploy mode wipes on every run: that is build
  input and costs a clone to replace, while the data directory costs weeks of boots.

  **Deploy mode** (root) exists to drop privileges. On a host that has never run the grinder, use
  `--bootstrap`: without it, deploy mode presumes what a first install leaves behind and stops at the
  first thing it cannot satisfy — and the first thing is a chicken-and-egg, because it needs the build
  account to exist while the account is created by build mode's step 4, which it never reaches.
  `--bootstrap` creates the account, adds it to the `docker` group, implies `--install-unit`, and
  `systemctl enable --now`s the service at the end. `--branch` picks what to deploy.

  It **does not install packages**. Docker and a JDK must already be present; both are checked up front
  and named with the command to fix them, but `apt`/`dnf`/`pacman` differ and silently installing a
  container runtime is a bigger step than a deploy script should take unattended. The build JDK is worth
  calling out because nothing used to check it: build mode's JVM step asks whether *systemd* will find a
  java for the **service**, which is a different question answered much later, so a host with no JDK
  failed inside Gradle with a message about `JAVA_HOME` and nothing about how it got there.

  **`--bootstrap` grants the `docker` group only to an account it created itself.** That group is
  root-equivalent, build mode refuses to grant it to an account it did not create, and bootstrapping is
  not a reason to be less careful — a pre-existing account is refused with the `usermod` line to run
  deliberately.

  **It builds as a *build* account, not as `grinder`.** The service account is created nologin and
  without sudo, which is what a service account should be, and the build needs both — it calls `sudo`
  about thirty times. So `sudo -u grinder -i ./install-grinder.sh` cannot work twice over: `-i` runs the
  account's login shell, which is `/usr/sbin/nologin`, and the account could not `sudo` even if it had
  one.

  The account needs `docker` membership, which is checked before anything is cloned (otherwise it
  surfaces inside the build as a stopped Docker daemon). It does **not** need permanent `sudo`: if it
  cannot already sudo without a password, the script grants that for the run and removes the grant on
  exit — on `EXIT`, so a build that dies at Gradle or is Ctrl-C'd leaves nothing behind — which it can do
  because it is root already. A drop-in written by a run that got killed is refused rather than reused,
  so a leaked grant is loud instead of silent.

  **A password prompt is not the alternative.** Root running `sudo -u <account>` needs no password — the
  one that does is build mode's own sudo, the account going back to root. An account created by `useradd
  --system` has no password at all, so that prompt cannot be answered by anyone, TTY or not.
  `--no-temp-sudo` leaves `/etc/sudoers.d` alone and lets it prompt, which is only useful for an account
  that has a password.

  **Deploy mode runs the *clone's* copy of the script, not the one you launched.** That is the point of
  cloning: the branch carries its own installer, and re-running the launched copy would install the
  branch's jars under whatever logic happened to be on your disk. The child runs unprivileged, so it
  lands in build mode; only root reaches the hand-off, so there is no recursion.

  **It refuses to run from a copy of itself inside `/opt/spc-grinder-src`**, which is where the previous
  run left a checkout and therefore the copy nearest to hand. Deploy mode wipes that directory before it
  clones, so running the copy inside it means deleting the file bash is still reading — and bash reads a
  script incrementally, by offset, so the symptom is a syntax error somewhere in the middle rather than
  anything naming the cause. Re-fetch it instead, which is what the one-liner in §4 does.

  It keeps the checkout **outside** `/opt/spc-grinder` and refuses to do otherwise: build mode finishes
  with `chown -R root:root` on the prefix, which would take the build tree with it and break the *next*
  build. And deploy mode never stops or starts the service — build mode does, and its `EXIT` trap
  restarts it if the install dies halfway, which only works if it was the one that stopped it.

**The service needs a JVM systemd can find.** The launcher wants `JAVA_HOME` or a `java` on `PATH`, and systemd
gives a unit neither — its `PATH` is `/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin` and nothing
else. A distro-packaged JDK lands in `/usr/bin/java` and works; a Temurin tarball under `/opt`, SDKMAN or asdf
does not, and the first `systemctl start` fails with `JAVA_HOME is not set and no 'java' command could be found
in your PATH`. The JDK you *build* with is irrelevant — it comes from your profile, which the service never
reads. `install-grinder.sh` checks this against systemd's own `PATH` and tells you; set `JAVA_HOME` in the unit
if it warns.

Give `TimeoutStopSec` room: on stop the grinder removes in-flight containers before exiting.

**`WorkingDirectory=` is not decoration.** A unit without it runs in `/`, and anything that resolves a relative
path there fails — log4j's own `logs/` among them, which is why the journal used to open with
`java.io.IOException: Could not create directory /logs`. Point it at a directory the service user owns.

Two more things the unit file decides, both worth stating explicitly:

- **`SPC_GRINDER_HOME` is where everything lives**, the grinder's own state *and* SPC's home directory. It
  defaults to `~/.spc-grinder`, and under systemd `~` is the home of `User=`, so set it explicitly rather than
  relying on the account.
- **`User=` must be in the `docker` group**, or every boot fails at the daemon socket.

---

## 9. Troubleshooting

| Symptom                                  | Cause & fix                                                                                                                   |
|------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------|
| `Cannot connect to the Docker daemon`    | Daemon not running, or your user isn't in the `docker` group                                                                  |
| `FileNotFoundException: /log4j2.xml`, `Could not create directory /logs` | The service ran in `/` and SPC took it for its home. Fixed in the daemon, which now names its home itself; on an older build set `WorkingDirectory=` in the unit (§8) |
| `home directory is not usable: <path>` | SPC resolved a home it cannot write to. Point it somewhere writable with `JAVA_OPTS=-Dde.griefed.serverpackcreator.home=<dir>`, or fix that directory's ownership |
| `Loader install for … failed, so the pack could not be completed` | The one-off install boot failed for **this** candidate — it is the only boot allowed network. Read the `Cause:` on the `Install produced no library layer` warning, or the `Loader install threw` line, and the `install.log` under `<work>/install/<mc>-<loader>-<version>/` |
| `Loader install for … was not retried` (on cooldown) | An **echo**, not a cause: that tuple failed within the last 60 minutes and is not being re-attempted, so this appears once per candidate wanting it while the real failure was logged once. Find the cause with `journalctl -u spc-grinder \| grep -E 'Install produced no library layer\|Loader install threw'` |
| `Runtime image '…' is not available on the container daemon` | The daemon refuses to start, deliberately: nothing could be booted, so every candidate would be scored INCONCLUSIVE about a boot that never happened. Either the image was removed (a `docker system prune -a` does it — it is only in use *during* a boot) or Docker is unreachable. Rebuild it (§2) and start the service again |
| Installs fail instantly with `Permission denied` inside the pack | The container's `uid:gid` does not own the staging directory, so it can read the pack and write nothing. §5, *Container identity* — check the `containerUser=` value on the startup line |
| Every locked CurseForge file fails | **Expected, and not a fault.** `allowModDistribution=false` means the author opted out of third-party distribution, so no download URL exists and the mod cannot be boot-verified from CurseForge. The verdict says so and names Modrinth, where the same project is verified from instead. |
| Mods on the newest Minecraft are skipped | The image lacks that version's required JDK. Add it to the Dockerfile **and** `ImageJavaRuntimes.bundledMajors`, then rebuild |
| Boots die with `Killed` mid-startup      | Host out of memory — lower `SPC_GRINDER_WORKERS`                                                                              |
| Everything is `INCONCLUSIVE`             | Often the loader genuinely has no build for the selected Minecraft version; check the `Detail` column                         |
| Nothing gets ground on a second run      | Working as intended: verdicts are still fresh. Lower `SPC_GRINDER_REVERIFY_TTL_DAYS` or delete the store                      |
| Passes run but verify nothing for a while | Also expected: the crawl is scanning past projects whose verdicts are fresh, one batch per `SPC_GRINDER_SCAN_DELAY`          |
| It re-grinds popular mods, never the tail | The crawl position was lost (deleted/unwritable `SPC_GRINDER_CURSORS`) or the TTL is shorter than a sweep takes — raise it    |
| `game-version list unavailable`          | CurseForge's `/games/432/versions` failed, so that sweep covers only the unfiltered top 10 000. Check the key and connectivity |
| `category list unavailable`               | CurseForge's `/categories` failed, so an over-cap version is covered by its modloader slices only that sweep                   |
| `holds N mods but only 20000 are reachable` | Even a version × category × modloader slice is too big to page through; its middle is skipped. No further filter exists      |
| Reverse proxy 502s, but the report works over an SSH tunnel | The report is bound to loopback, which a containerised proxy cannot reach. Set `SPC_GRINDER_HOST` to the bridge gateway — §5, *Exposing the report* |
| Reverse proxy still cannot reach it *after* widening the bind | Distinguish by **timeout vs. connection-refused**: a loopback bind refuses instantly, a firewall drop hangs. On a dropped connection the proxy's own bridge subnet is usually missing from the host firewall — find it with `docker inspect -f '{{range $n,$c := .NetworkSettings.Networks}}{{$n}} gw={{$c.Gateway}}{{end}}' <proxy>` and allow that subnet to the port |
| A container outlived the process         | Should not happen — shutdown drains them. If it does, `docker ps` and remove it, and please report it                         |

---

## 10. Testing the start-script templates (maintainers)

The module also hosts the harness that boots SPC's generated `start.sh` / `start.fish` across Minecraft
versions and loaders, plus a PowerShell parse/behaviour check. It needs a second image:

```bash
docker build -t spc-grinder-templates:latest \
  -f serverpackcreator-grinder/docker/Dockerfile.templates serverpackcreator-grinder/docker

GRINDER_TEMPLATE_IT=1 ./gradlew :serverpackcreator-grinder:test --tests "*ScriptTemplateMatrixIT"
```

It is slow and network-heavy, and gated behind `GRINDER_TEMPLATE_IT=1` so normal runs skip it. Keep
`SPC_GRINDER_TEMPLATE_WORKERS` at **1** — parallel cells starve the host and produce false failures. The
docker-glue integration test is gated separately behind `GRINDER_DOCKER_IT=1`.

The catalog crawl has its own live-API check — no containers, a handful of search calls — which pins that
Modrinth really serves the offsets the crawl walks (including a deep one) and that the position survives a
restart. Run it after touching paging or the cursor:

```bash
GRINDER_LIVE_IT=1 ./gradlew :serverpackcreator-grinder:test --tests "*CatalogCrawlLiveIT"

# Audit a LIVE grinder's published verdicts against their own evidence. Fails if any verdict published as
# CONFIRMED rests on a crash that is not decisive evidence of client-only-ness -- a mixin that would not apply, a
# dependency solver that gave up, a jar staged for the wrong loader, or a bare non-zero exit nobody
# recognised. Prints the distribution by decision either way, so a new failure shape shows up as a bucket.
#
#   SPC_GRINDER_AUDIT_URL     which grinder to grade (default https://grinder.serverpackcreator.de)
#   SPC_GRINDER_AUDIT_SAMPLE  how many consoles to fetch (default 200)
#   SPC_GRINDER_BOOT_RULES    honoured, so the audit classifies with the same rules the daemon uses
GRINDER_AUDIT_IT=1 ./gradlew :serverpackcreator-grinder:test --tests "*GrinderAuditIT"
```

Internals, design decisions and landmines live in [`CLAUDE.md`](CLAUDE.md) and [`module.md`](module.md).
