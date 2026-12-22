# BuildCraft Community Edition

## About the project

BuildCraft Community Edition (BCCE) combines the newer foundation of **BuildCraft 8.0.0** with mechanics that were present in **BuildCraft 7.1.27** but were not completed or carried over into BC8, including robotics and building-related features.

The goal of the project is to preserve and continue the classic BuildCraft experience on newer Minecraft versions, restoring missing content, completing unfinished ideas and developing new automation mechanics, integrations and configuration options without changing its core identity.

## Downloads

[CurseForge](https://www.curseforge.com/minecraft/mc-mods/buildcraft-community-edition) | [Modrinth](https://modrinth.com/mod/buildcraft-community-edition) | [GitHub Releases](https://github.com/BCCE-team/BuildCraft/releases)

Make sure to download the version matching your Minecraft version and mod loader.

## Supported versions

<!-- BCCE TARGETS BEGIN -->
| Minecraft | Forge | NeoForge | Fabric |
| --------- | ----- | -------- | ------ |
| 1.19.2    | Core  | —        | —      |
| 1.20.1    | Core  | —        | Medium |
| 1.21.1    | —     | Core     | Medium |
| 1.21.11   | —     | Low      | High   |
| 26.1.2    | —     | Medium   | Low    |
| 26.2      | —     | Low      | Low    |
| 26.3      | —     | Medium   | High   |
| 26.4      | —     | Dropped*  | Dropped* |
| 26.4.1    | —     | Medium | Medium |

Support for 1.21.11 and 26.2 NeoForge may be dropped in a future release.
*26.4 support stops after 8.0.35

The table is generated from `build-config/targets.properties`. After changing the registry, run
`python scripts/target_matrix.py write-readme` and commit the refreshed table.
<!-- BCCE TARGETS END -->
## Roadmap

See the project [roadmap website](https://roadmap.bcce-team.tech/) for plans and future development priorities.

## For Modpack Creators

Read the [Modpack Creator Guide](FOR_MODPACK_CREATORS.md) for instructions on configuration, machine and robot balance, energy compatibility, recipe datapacks, troubleshooting, logging, recovery and bug reporting.

If you're a modpack creator using BCCE, please don't hesitate to reach out to me, no matter how small your modpack is. I'm always happy to hear from modpack authors and receive feedback about how BuildCraft fits into their projects.

Whether you're experiencing compatibility issues, need integrations with other mods, or would benefit from additional configuration options, I'm more than willing to discuss your needs and work on improvements to make BCCE a better fit for your modpack.

You can contact me through [GitHub Issues](https://github.com/BCCE-team/BuildCraft/issues), Discord DMs (`@shipovskijkorp`), or the [Discord server](https://discord.gg/PTy9m4wxj3).

## Localizations

Starting with **BCCE 8.0.24**, translations are included directly in the main mod. The separate BCCE Localizations addon is no longer required or supported.

English originals are maintained in this repository; external translations are maintained in the [BCCE Localizations repository](https://github.com/BCCE-team/Localizations) and embedded during builds. If you want to improve existing translations or add a new language, please contribute there.

## API v2

BCCE provides a modern **API v2** designed to offer a stable, loader-neutral interface for addons and integrations.

The current API version is **2.2.0**, exposed through the `buildcraft.api.v2` namespace. The implementation is discovered through Java's `ServiceLoader`.

Loader-specific implementation details remain outside the public API, while common concepts such as energy, fluids, pipes, robotics, machines, schematics, statements, automation, registration and debugging are exposed through shared contracts.

API v2.1 expanded addon capabilities, including custom pipe behaviours and flows, robot programs, machine integrations and interactions with BuildCraft's internal systems through supported public interfaces. API v2.2 adds typed and versioned addon configuration, runtime capability negotiation based on installed services and registries, independent fuel heat output, and new machine recipe definitions.

The production build requires public API binary-compatibility checks against the published API 2.1 baseline (BCCE 8.0.30), plus independent addon compilation and a precompiled binary-consumer check. Targets published in BCCE 8.0.30 use their own historical JAR as the baseline. Targets introduced later use an explicitly pinned reference from an existing target, including the additional Fabric ports and Minecraft 26.4/26.4.1 NeoForge. These checks do not establish that an addon JAR compiled for one Minecraft version or loader can run unchanged on another.

BCCE uses MJ internally. Forge Energy compatibility is integrated through loader-specific adapters, including the bundled TeamReborn Energy API on Fabric. The default `MJ_ONLY` power mode preserves ordinary MJ-only machinery while allowing dedicated FE conversion blocks and FE pipes. `MJ_AUTOCONVERT_FE` and `DISPLAY_FE` enable automatic conversion. The public API does not depend on native loader energy classes.

Addons should use the public `buildcraft.api.v2` contracts rather than relying on internal implementation packages such as `buildcraft.lib`, `buildcraft.transport` or `buildcraft.factory`, which are not covered by the public API compatibility guarantees. Optional features should be negotiated through the runtime rather than assumed to be available on every installation.

The long-term goal is to make addons easier to develop and maintain across BCCE's supported Minecraft versions and future loader ports.

Documentation: [BCCE API Documentation](https://bcce-team.github.io/BuildCraft/) | [Runtime contracts](docs/api-v2-runtime-contracts.md) | [API compatibility gates](docs/api-v2-abi-gates.md)

## Configuration and datapacks

All configured targets use the BCCE configuration editor and storage rather than native loader configuration specs. Modpack creators can configure client preferences, world rules and balance, including addon settings; dedicated-server settings are server-authoritative.

Machine and robot balance is stored in `config/buildcraft/bcce-machine-balance.ini` and `config/buildcraft/bcce-robotics-balance.ini`. Since BCCE 8.0.33, each group has its own **Use Custom Balance** switch (`[meta] use_config`) under **Balance > Machines/Robots > General**. Newly generated files are disabled by default; disabling a group restores built-in balance without deleting custom values. Changes take effect after reopening the world or restarting the server.

Singleplayer uses an installation-wide gameplay profile, while existing dedicated-server worlds keep their own authoritative world settings; the two balance INIs are installation-wide on both sides. Older releases may have different configuration layouts or migration rules.

Datapacks can define or override supported machine recipes and apply absolute, machine-specific recipe blacklists. Supported recipe conditions can also check whether optional mod fluids are present or absent. The blacklist is enforced by the server, not just by recipe viewers.

See the [Modpack Creator Guide](FOR_MODPACK_CREATORS.md), [configuration and migration](docs/configuration-v2.2.md), [machine recipe datapacks and blacklists](docs/recipe_docs.md) and [logging and diagnostics](docs/LOGGING.md).

## Multi-version build and source architecture

BCCE has three active Stonecutter/Gradle build generations:

- **old** — Minecraft 1.19.2 Forge, and 1.20.1 Forge and Fabric;
- **1.21.X** — Minecraft 1.21.1 and 1.21.11 (NeoForge and Fabric);
- **26.X** — Minecraft 26.1.2, 26.2, 26.3, 26.4 and 26.4.1 (NeoForge and Fabric).

Each generation has its own Gradle Wrapper and Stonecutter controller under `builds/<generation>`.

Every target is assembled from five primary source ownership layers, with each later layer able to override an earlier one:

```text
source-shared
+ source-families/<family>
+ source-platforms/<loader>
+ source-family-platforms/<family>/<loader>
+ version-src/<target>
```

Small Minecraft-version differences may use localized Stonecutter conditions inside family/family-platform files. Larger version-specific adaptations may use explicit `source-downports`, inserted after the corresponding family, family-platform or target-overlay layer, while some source families can inherit implementations from earlier generations. For example, Minecraft 26.4 and 26.4.1 share the 26.4.1 target overlay for each loader; Fabric 26.4 adds its own overlay downport.

Loader-wide code belongs in `source-platforms`; loader code tied to one source family belongs in `source-family-platforms`. `version-src` is reserved for irreducible target-specific files and resources. Per-target metadata is centralized in `build-config/targets.properties`.

The 1.19.2 implementation is the gameplay reference, but source code is allowed to differ when newer Minecraft APIs require another implementation.

The compatibility target is player-visible behaviour: **different implementation, indistinguishable BuildCraft**.

CI derives its per-target build and test matrix from the canonical registry and tests all configured targets independently. Each target has production-JAR API compatibility checks, GameTests, a real client/server world-join and restart/rejoin check, and an installed dedicated-server smoke test with an independent API test addon. The combined runtime gate also runs extended chunk-cycle checks on 1.20.1 Forge and 1.21.1 NeoForge. EMI and REI client startup tests run as separate steps within the same target job wherever their runtime profiles are enabled. Compatibility server smoke tests also cover the configured Forestry and IC2 profiles. Repository-wide checks validate source ownership, loader-neutral boundaries and gameplay regressions.

The aggregate job compares four semantic gameplay traces across all configured targets. Release publication independently rebuilds all configured targets from the release tag with a freshly pinned external localization revision, verifies the resulting JARs and their ABI reports, and does not consume CI artifacts. Configured targets and checks are not a claim that every runtime behavior has been tested.

See [`SOURCE_FAMILIES.md`](SOURCE_FAMILIES.md) for layout rules, parity policy and build commands.

## Issue reports

Please use the repository [issue forms](https://github.com/BCCE-team/BuildCraft/issues/new/choose) when reporting problems or suggesting changes. Search existing issues first.

For bug reports, include:

- the Minecraft version;
- the mod loader and its version;
- the BuildCraft Community Edition version (`latest` is accepted when testing the newest release);
- clear reproduction steps;
- relevant logs when available.

Crash reports require a crash log in addition to the information above.

## Addons developed by the BCCE team

### IronTanks Community Edition

[CurseForge](https://www.curseforge.com/minecraft/mc-mods/iron-tanks-community-edition) | [Modrinth](https://modrinth.com/mod/irontanks-community-edition) | [GitHub](https://github.com/BCCE-team/IronTanks)

### Additional Pipes for BuildCraft Community Edition

[CurseForge](https://www.curseforge.com/minecraft/mc-mods/additional-pipes-for-buildcraft-community-edition) | [Modrinth](https://modrinth.com/mod/additional-pipes-for-buildcraft-community-edition) | [GitHub](https://github.com/BCCE-team/AdditionalPipes)

## Credits

### Original BuildCraft

[CurseForge](https://www.curseforge.com/minecraft/mc-mods/buildcraft) | [Modrinth](https://modrinth.com/mod/buildcraft) | [GitHub](https://github.com/BuildCraft/BuildCraft)

Special thanks to the original BuildCraft team and all contributors who made BuildCraft one of the most iconic technical Minecraft mods.

BuildCraft Community Edition is an unofficial community port based on BuildCraft 8.0.0 and BuildCraft 7.1.27. All original BuildCraft work belongs to its respective authors and contributors.

### Community Edition port

Developed and ported by:

- CurativeTree
- ShipovskijKorp
- Memesis414
- Smail

Thanks for helping with development:

- nightovl
- pietruszka
- Jimmy
- Louazgre
- RainBat

See [CONTRIBUTORS.md](CONTRIBUTORS.md) for additional credits and individual contributions.
