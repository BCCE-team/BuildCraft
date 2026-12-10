# Minecraft 26.4 port — work in progress

This is a partial, experimental source port, **not a buildable release**. The baseline is the supplied BuildCraft-main (70).zip. Both Fabric and NeoForge targets have been added to the existing 26.X family. The 26.3 Java sources remain canonical; 26.4-specific forward transformations and version overlays are used instead of replacing that baseline. The shared Loom version was updated, so the existing 26.X Fabric builds should also be re-tested.

## Implemented groundwork

- Loader-qualified targets, dependency coordinates, Java 25, Minecraft range, resource/data pack metadata, network protocol and IDEA run configurations; existing targets retained.
- CI target matrix and smoke-test routing, API v2 ABI and modpack lock entries. Optional integrations without verified 26.4 artifacts are not pinned. No Quilt compatibility claim for 26.4.
- Forward-only transforms for several GUI signatures, GUI pipelines, slot sections, fluid identity/bucket API and ordinary block sound properties.
- 26.4 fluid overlays for both loaders: single registered fluid per fuel/heat tier, adaptation of source/flowing state, and BuildCraft-owned fluid physics metadata on NeoForge. Initial client fluid rendering and fluid call-site migration; legacy flowing entries removed from generated fluid tags.
- Four focused regression tests for target coverage and transformations.

## Validation

- `python scripts/target_matrix.py check`: PASS (15 targets).
- `python scripts/idea_client_configs.py --check`: PASS (15 client configurations).
- `python -m unittest discover -s scripts/tests -p test_minecraft264_port.py -v`: PASS (4 tests).
- `python -m unittest discover -s scripts/tests -p test_target_matrix.py -q`: PASS (10 tests).
- Python syntax checks for the new transforms: PASS.
- Initial materialization of both new targets succeeded. Fabric rematerialization after the fluid changes succeeded; the later NeoForge materialization attempt was interrupted by a timeout. The final Java sources have not been compiled.
- Gradle Wrapper attempted to download Gradle 9.8.1 but failed with `java.net.UnknownHostException: services.gradle.org`. Java 25 and the Minecraft/loader dependency cache are unavailable in this environment. No client or dedicated server was launched and no JAR has been verified.

## Known remaining blockers (not exhaustive)

- NeoForge removed old client registry events and FluidType rendering extensions; migrate client registration, fluid model/fog registration and check lifecycle against 26.4.
- Custom rising gas tessellation still uses the previous fluid output API. The new output/BakedQuad and dynamic texture APIs need a complete migration; check render pipelines, mixins, GUI widget/tooltips and slot update semantics.
- BlockWaterGel stage-specific sounds and SoundUtil still require the new BlockSoundSet registry API, preserving sound pitch/volume; other changed vanilla API calls need compiler-driven migration.
- Third-party fluid physics no longer has the old NeoForge FluidType contract; validate fallback semantics. Verify fuel/gas behavior, fluid transfer, pumping, tags, bucketing, all recipes, client fluid visuals, and fluid GameTests.
- Legacy `*_flowing` fluid registry IDs are not migrated to their single-fluid replacements in old saves. **Do not open an existing valuable world with this experimental port.** Save migration and registry remapping must be tested before release.
- Verify Jade/JEI compatibility, optional integrations, API v2 ABI, datapacks, generated resources, GameTests and full client/server smoke tests on both targets. Run regression tests for older targets. CI currently includes both experimental targets; do not publish or merge as a finished port until both compile and pass smoke tests.

## Build and verification on a machine with dependency access

From `builds/26.X` with JDK 25:

```powershell
.\gradlew.bat :26.4-fabric:compileJava :26.4-neoforge:compileJava --no-daemon
.\gradlew.bat :26.4-fabric:build :26.4-neoforge:build --no-daemon
```

Start with compile errors, then run GameTests, client/server smoke tests and world migration checks. Passing the Python checks is not equivalent to a Java compile or runtime test.

Reference: https://github.com/neoforged/.github/tree/main/primers/26.4 and NeoForge 26.4.x / Fabric API 26.4 source APIs.
