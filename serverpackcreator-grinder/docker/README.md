# Grinder runtime image

The container image the grinder boots SPC-generated server packs in. One container per candidate mod,
isolated and resource-capped (see `ContainerServerRunner` / `ContainerSpec`).

## What it is (and isn't)

SPC's generated `start.sh` is **self-contained**: at first boot it installs the modloader server and
the Minecraft server itself. So this image is loader-agnostic — it only ships the **shell tooling**
(`bash`, `curl`/`wget`, `gawk`, `tar`/`gzip`, `ca-certificates`) and **JDKs**. No loader logic lives
here.

How each loader installs (all driven by `start.sh`, not by this image):

| Loader | Installer used by `start.sh` |
|---|---|
| Forge / NeoForge (1.17+) | **neoforged ServerStarterJar** (`server.jar`) |
| Forge (older) | `forge-installer.jar --installServer` |
| Fabric | `fabric-installer` / `fabric-server-launch(er).jar` |
| Quilt | `quilt-installer.jar` |
| LegacyFabric | LegacyFabric installer |

So the **ServerStarterJar is Forge/NeoForge only** — the other loaders never touch it.

## Java per Minecraft version

A single JDK can't boot every Minecraft version. The image bundles Temurin **8, 17, 21, 25** and Azul Zulu
**16** at stable paths (`/opt/java-8|16|17|21|25`) and the grinder sets `$JAVA` (via the pack's `variables.txt`) to the right
one — resolved from SPC's own declared required-Java (`MinecraftMeta.requiredJavaVersion`), so **no Java
is ever downloaded**, which is what lets the actual mod-boots run under `--network none`:

| Minecraft | Java |
|---|---|
| ≤ 1.16.5 | 8 |
| 1.17 – 1.17.1 | 16 |
| 1.18 – 1.20.4 | 17 |
| 1.20.5 – 1.21.x | 21 |
| 26.2 (current release) | 25 |

The bundled set **must mirror `ImageJavaRuntimes.IMAGE_BUNDLED_MAJORS`** (`RuntimeImageJdkSetTest` compares it
with the Dockerfile's `/opt/java-<major>` links) — a Minecraft version whose required Java isn't bundled is
skipped, never booted on the wrong JDK. Java 26 (snapshots only) is not bundled; the release-gate skips
snapshots. Java 16 comes from Azul because Adoptium publishes no Temurin 16 package for bookworm. Both
repository keys are checked against their vendors' published fingerprints during the build.

**Upgrading a running grinder:** an image built before Java 16 was added has no `/opt/java-16`, while a
grinder built from a newer checkout believes it does, so every 1.17/1.17.1 boot fails on a missing `java`.
Rebuild the image (below) whenever you update the grinder; once rebuilt, the daemon starts grinding the
1.17 lines its line policy selects instead of skipping them.

## Build

```sh
docker build -t spc-grinder-runtime:latest serverpackcreator-grinder/docker
```

## Template-test image (`Dockerfile.templates`)

A **separate derived image** for the script-template matrix IT (`ScriptTemplateMatrixIT`), which boots
the generated `start.sh` / `start.fish` / `start.ps1` to prove the templates install + boot. It extends
the runtime image with `fish` (the new `.fish` templates) and PowerShell `pwsh` (the `.ps1` templates,
installed from the GitHub release tarball so it works on amd64 **and** arm64). Kept separate so the
production grind image stays bash-only and lean; the grinder never uses it.

**`.ps1` cannot be *booted* here** (verified, not assumed): the PowerShell template calls Windows
`CMD /C` for Java detection, the server launch and the bit check, so on Linux it fails at
`The term 'CMD' is not recognized` and aborts. `pwsh` is therefore present only as part of this image's
toolchain: both PowerShell checks moved to `-api` on 2026-09-26 — `ShellTemplateSyntaxTest` (parse) and
`PowerShellInstallerJavaTest` (executes the lifted `RunInstallerJavaCommand`) — where they run on every
push against a stock `mcr.microsoft.com/powershell` image rather than behind this image's gate. Booting
`.ps1` needs a Windows host either way.

```sh
docker build -t spc-grinder-runtime:latest serverpackcreator-grinder/docker            # base first
docker build -t spc-grinder-templates:latest -f serverpackcreator-grinder/docker/Dockerfile.templates serverpackcreator-grinder/docker
```

Verified on arm64, 2026-12-26: `fish 3.6.0`, `pwsh 7.6.11` on .NET 10.0.16 with ICU loaded, both shipped `.ps1` templates parsing with no error, JDK 8/16/17/21/25 + bash 5.2 intact, non-root uid 1000, ~2.90 GB.

## Network: the `--network none` relationship

`start.sh` downloads the loader + Minecraft server + libraries **on first boot** (needs network). That
download happens **once per `(loader, loaderVersion, minecraftVersion)`** during the `LoaderCache`
pre-bake (a setup boot run *with* network), whose result is snapshotted. Every subsequent mod-boot
mounts the cached base and runs offline (`--network none`). Do **not** wire the candidate-mod boot to
run with network — that defeats the isolation (see `serverpackcreator-grinder/CLAUDE.md`).

## Known limitations (draft)

- **Size:** 5 bundled JDKs make this a large image (~2.08 GB measured with four; Zulu 16 headless adds
  roughly 290 MB installed, per its packages' `Installed-Size`). A leaner variant could ship only JDK 21
  and let the pack's `install_java.sh` fetch others during pre-bake (more pre-bake network, larger
  cache) — a deliberate tradeoff, not done here.
- **uid alignment:** runs as `1000:1000`; the host-side bind-mounted pack dir must be writable by that
  uid (matches `ContainerServerRunner`'s `--user` default).
- **arch:** the Temurin and Zulu install paths are resolved by glob, so amd64/arm64 both work; the bundled JDK
  set assumes one of those two.
