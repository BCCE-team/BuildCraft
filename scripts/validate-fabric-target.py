#!/usr/bin/env python3
"""Fail-closed static integration contract for the 26.3 Fabric production target.

Checks the native source tree, real CI/release wiring, and Fabric bootstrap.
Runtime success is proven only by Gradle/GameTests and installed-server IT16.
"""
from __future__ import annotations

import json
from pathlib import Path
import re
import sys
import tempfile

from source_layout import (ROOT, _materialize_text_file, effective_source_files, load_properties,
                           materialize_source_file, materialize_target, resolve_effective_source, target_ids, target_layout)
from transforms.gametest import transform_gametest_source
from target_matrix import load_targets, ci_matrix
from transforms.java_symbols import OPAQUE

TARGET = "26.3-fabric"


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ValueError(message)


def contains(path: str, *needles: str) -> None:
    data = (ROOT / path).read_text(encoding="utf-8")
    for needle in needles:
        require(needle in data, f"{path}: missing {needle!r}")


def validate_gametest_parity(fabric: Path, canonical: Path, *, legacy: bool = False,
                             old_forge: bool = False,
                             neo_only_tests: frozenset[tuple[str, str]] = frozenset()) -> None:
    """Keep the native Fabric registry in sync with its same-version gameplay suite."""
    loader = "Forge" if old_forge else "NeoForge"
    expected = {}
    canonical_sources = sorted((canonical / "java").rglob("*.java"))
    for path in canonical_sources:
        text = path.read_text(encoding="utf-8")
        if legacy or old_forge:
            # Extract metadata from the preprocessed legacy annotations.
            # This does not upgrade the actual test source or alter its bodies.
            text = transform_gametest_source(text, minecraft="1.21.11",
                relative="src/gametest/java/" + path.relative_to(canonical / "java").as_posix())
        for raw in re.findall(r"// bc-gametest-v2: (\{[^\n]+\})", text):
            marker = json.loads(raw)
            template = marker["template"]
            if template in ("PipeGameTestSupport.LARGE_EMPTY_TEMPLATE",
                            "buildcraft.gametest.PipeGameTestSupport.LARGE_EMPTY_TEMPLATE"):
                template = '"empty7x3x7"'
            require(template in ('"empty3x3x3"', '"empty7x3x7"'),
                    f"Unknown {loader} GameTest template: {template}")
            require(marker["template_namespace"] == "buildcraft.lib.BCLib.MODID",
                    f"Unknown {loader} GameTest namespace")
            key = (marker["owner"], marker["method"])
            require(key not in expected, f"Duplicate {loader} GameTest: {key}")
            expected[key] = ("buildcraftlib:" + template.strip('"'), marker["timeout"])
    require(expected, f"Canonical {loader} GameTest suite is missing")
    require(neo_only_tests <= expected.keys(), "Stale NeoForge-only GameTest exception")
    for test in neo_only_tests:
        del expected[test]
    registry = fabric / "java/buildcraft/gametest/FabricParityGameTests.java"
    source = registry.read_text(encoding="utf-8")
    actual = {}
    annotation = (r'@GameTest\(template = "([^"]+)", timeoutTicks = (\d+)\)\s+' if legacy or old_forge
                  else r'@GameTest\(structure = "([^"]+)", maxTicks = (\d+)\)\s+')
    pattern = (annotation + r'public void (\w+)\(GameTestHelper helper\) throws Exception \{\s+'
               r'([\w.]+)\.(\w+)\(helper\);\s+\}')
    for structure, timeout, wrapper, owner, method in re.findall(pattern, source):
        key = (owner, method)
        require(wrapper == method and key not in actual, f"Invalid/duplicate Fabric GameTest: {key}")
        body = (fabric / "java" / Path(*owner.split(".")).with_suffix(".java")).read_text(encoding="utf-8")
        require(re.search(r"public static void " + re.escape(method) + r"\(GameTestHelper ", body) is not None,
                f"Missing Fabric test implementation: {key}")
        actual[key] = (structure, int(timeout))
    require(source.count("@GameTest(") == len(actual), "Unrecognized Fabric GameTest registration")
    require(actual.keys() == expected.keys(),
            f"GameTest registration drift: missing={sorted(expected.keys() - actual.keys())}, "
            f"extra={sorted(actual.keys() - expected.keys())}")
    for key in expected:
        require(actual[key] == expected[key], f"GameTest structure/timeout drift: {key}")
    metadata = json.loads((fabric / "resources/fabric.mod.json").read_text(encoding="utf-8"))
    require("buildcraft.gametest.FabricParityGameTests" in metadata["entrypoints"]["fabric-gametest"],
            "Fabric parity registry is not a GameTest entrypoint")
    sources = sorted((fabric / "java").rglob("*.java"))
    for path in sources:
        text = path.read_text(encoding="utf-8")
        require(not re.search(r"(?:net\.neoforged|net\.minecraftforge)\.", text),
                f"Fabric GameTest contains a foreign loader reference: {path.name}")
    def traces(paths):
        return sorted(name for path in paths for name in re.findall(
            r'SystemTrace\.emit\("([^"\n]+)"', path.read_text(encoding="utf-8")))
    require(traces(sources) == traces(canonical_sources) and len(traces(sources)) == 4,
            f"Fabric SystemTrace scenarios diverge from {loader}")
    for template in {structure.split(":")[1] for structure, _ in expected.values()}:
        if old_forge:
            relative = f"resources/data/buildcraftlib/structures/{template}.nbt"
        elif legacy:
            relative = f"resources/data/buildcraftlib/structure/{template}.nbt"
        else:
            relative = f"resources/data/buildcraftlib/gametest/structure/{template}.snbt"
        require((fabric / relative).is_file(), f"Missing Fabric GameTest fixture: {template}")
    print(f"PASS: Fabric registers all {len(expected)} {loader} GameTests and all four SystemTrace scenarios")


def validate(target: str = "26.3-fabric") -> None:
    global TARGET
    TARGET = target
    props = load_properties()
    require(TARGET in target_ids(props), f"{TARGET} is not registered in the canonical matrix")
    layout = target_layout(TARGET, props)
    require(layout.family == "26.X" and layout.platform == "fabric", f"{TARGET} has the wrong source family/platform")
    for key in ("fabric_loader", "fabric_api", "fabric_installer", "energy", "jei", "jade"):
        require(props.get(f"target.{TARGET}.deps.{key}"), f"Missing pinned Fabric dependency {key}")
    require(props.get(f"target.{TARGET}.java.version") == "25", f"{TARGET} must use JDK 25")
    require(props.get(f"target.{TARGET}.network.protocol") == props.get(f"target.{TARGET.split('-')[0]}-neoforge.network.protocol"),
            f"Network protocol diverges between loaders for {TARGET}")

    # An unanchored 'config/' rule ignores Java packages named config at any
    # depth. This once left Fabric's native config adapters untracked while
    # local ZIP builds still contained them.
    ignore_rules = {
        line.strip() for line in (ROOT / ".gitignore").read_text(encoding="utf-8").splitlines()
        if line.strip() and not line.lstrip().startswith("#")
    }
    require("/config/" in ignore_rules and not any(
        rule in ignore_rules for rule in ("config/", "**/config/", "*/config/")
    ), "Do not ignore Java config source packages: use a root-anchored /config/ gitignore rule")
    fabric_config = ROOT / "source-family-platforms/26.X/fabric/src/main/java/buildcraft/lib/platform/config"
    for filename in ("ConfigScreenRegistration.java",):
        require((fabric_config / filename).is_file(),
                f"Missing tracked Fabric config adapter: {fabric_config.relative_to(ROOT) / filename}")

    manifest = ROOT / props[f"target.{TARGET}.source.exclusion_manifest"]
    require(manifest.is_file(), "Missing Fabric-only exclusion manifest")
    excludes = [line for line in manifest.read_text(encoding="utf-8").splitlines()
                if line.strip() and not line.startswith("#")]
    require(len(excludes) == len(set(excludes)) and len(excludes) > 0,
            "Fabric exclusion manifest is empty/duplicated")
    require(not any(".." in Path(line).parts or line.startswith("/") for line in excludes),
            "Fabric exclusion manifest contains a path escape")

    contains("builds/26.X/build.fabric.gradle", "net.fabricmc.fabric-loom", "loaders/fabric-target.gradle")
    fabric_build_script = (ROOT / "builds/26.X/build.fabric.gradle").read_text(encoding="utf-8")
    loom_plugin = re.search(r"id\s+['\"]net\.fabricmc\.fabric-loom['\"]\s+version\s+['\"]([^'\"]+)['\"]",
                            fabric_build_script)
    require(loom_plugin is not None and re.fullmatch(r"\d+\.\d+\.\d+", loom_plugin.group(1)) is not None,
            "Fabric Loom must use a published stable x.y.z version (not a SNAPSHOT) in build.fabric.gradle")
    # The published plugin has both a Gradle marker and a direct implementation
    # module. Resolve the latter explicitly to avoid marker lookup failures.
    settings = (ROOT / "builds/26.X/settings.gradle.kts").read_text(encoding="utf-8")
    for contract in ("https://maven.fabricmc.net/", "https://fabricmc.forgecdn.net/",
                     "https://maven.modmuss50.me/",
                     'requested.id.id == "net.fabricmc.fabric-loom"',
                     'useModule("net.fabricmc:fabric-loom:$version")'):
        require(contract in settings, f"Missing Fabric Loom plugin resolution contract: {contract}")
    require('val version = requested.version' in settings,
            "Fabric Loom implementation version must follow the plugin DSL request")
    # Plugin resolution must see the official publishing repository before
    # unrelated Gradle/NeoForge repositories. A later CDN/mirror is fallback.
    require(settings.index('maven("https://maven.fabricmc.net/")') < settings.index('mavenCentral()'),
            "Fabric Maven must precede generic plugin repositories")
    require(settings.index('maven("https://maven.fabricmc.net/")') < settings.index('maven("https://fabricmc.forgecdn.net/")')
            < settings.index('maven("https://maven.modmuss50.me/")'),
            "Fabric plugin repositories must prefer official Maven before CDN/mirror")
    contains("build-logic/common-target.gradle", "targetAccessWidener", "prepareEffectiveSource")
    contains("build-logic/loaders/fabric-target.gradle",
             "accessWidenerPath", "configureTests", "runGameTest", "fabricDistributionMods",
             "add(modRuntime, requiredProperty('deps.jei'))", "add(modRuntime, requiredProperty('deps.jade'))",
             "collectFabricServerMods", "prepareEffectiveSource", "buildAndCollect")
    # Shared JUnit tests contain Jupiter parameterized sources; Fabric must
    # carry the same test compile/runtime modules as Forge and NeoForge.
    contains("build-logic/loaders/fabric-target.gradle",
             "testImplementation \"org.junit.jupiter:junit-jupiter-api:${requiredProperty('deps.junit')}\"",
             "testImplementation \"org.junit.jupiter:junit-jupiter-params:${requiredProperty('deps.junit')}\"",
             "testRuntimeOnly \"org.junit.jupiter:junit-jupiter-engine:${requiredProperty('deps.junit')}\"",
             "testRuntimeOnly platform(\"org.junit:junit-bom:${requiredProperty('deps.junit')}\")",
             "testRuntimeOnly 'org.junit.platform:junit-platform-launcher'",
             "useJUnitPlatform()")
    # Plain JVM tests must run against the effective (materialized) source tree,
    # with resource metadata resolved from BCCE's shipped JAR and initialized
    # Minecraft registries for native Fabric fluid tests.
    contains("build-logic/loaders/fabric-target.gradle",
             "workingDir effectiveSourceDir",
             "systemProperty 'buildcraft.expectedPackFormat'",
             "classpath = files(packagedModJar.flatMap { it.archiveFile }) + classpath",
             "def zip = new java.util.zip.ZipFile(archive)")
    contains("source-family-platforms/26.X/fabric/src/test/java/buildcraft/lib/fluid/FabricTankStateTest.java",
             "@BeforeAll", "SharedConstants.tryDetectVersion();", "Bootstrap.bootStrap();")
    contains("scripts/ci-server-smoke.sh", "fabric-installer", "fabric-server-launch.jar", "collectFabricServerMods")
    validate_matrix_wiring(TARGET)

    lock = json.loads((ROOT / "build-config/modpack-world-join-lock.json").read_text(encoding="utf-8"))
    require(TARGET in lock.get("targets", {}), f"{TARGET} is absent from the locked client/server test")
    require(lock["targets"][TARGET]["generation"] == "26.X", "Invalid Fabric world-join generation")

    with tempfile.TemporaryDirectory(prefix=f"buildcraft-{TARGET}-") as tmp:
        dest = Path(tmp) / "target"
        materialize_target(TARGET, dest, props)
        resources = dest / "src/main/resources"
        java = dest / "src/main/java"
        classes = sorted(java.rglob("*.java"))
        require(len(classes) > 2000, f"Fabric materializer lost gameplay sources: {len(classes)}")
        for path in classes:
            content = path.read_text(encoding="utf-8")
            require("net.neoforged." not in content and "net.minecraftforge." not in content,
                    f"Fabric source has a forbidden loader dependency: {path.relative_to(dest)}")
        # Loader-free imports alone are insufficient: internal compatibility types
        # must also be selected by the materializer for the older Fabric target.
        source_roots = [java, dest / "src/test/java", dest / "src/gametest/java",
                        dest / "addon-fixture/src/main/java"]
        internal_import = re.compile(r"^import (buildcraft\.[\w.]+);", re.MULTILINE)
        for source_root in source_roots:
            for path in source_root.rglob("*.java"):
                content = path.read_text(encoding="utf-8")
                require("net.neoforged." not in content and "net.minecraftforge." not in content,
                        f"Fabric source has a forbidden loader dependency: {path.relative_to(dest)}")
                for name in internal_import.findall(content):
                    if (".compat.neoforge263." not in name
                            and not name.endswith(("Container263", ".FluidAction"))):
                        continue
                    parts = name.split(".")
                    require(any((java / Path(*parts[:end]).with_suffix(".java")).is_file()
                                for end in range(len(parts), 2, -1)),
                            f"Missing Fabric internal contract {name}: {path.relative_to(dest)}")
        for name in ("lib/internal/mj/IMjReceiver.java", "lib/internal/mj/MjBattery.java"):
            content = (java / "buildcraft" / name).read_text(encoding="utf-8")
            require("Enum<?> action" in content and
                    "buildcraft.lib.compat.neoforge263.fluids.IFluidHandler.FluidAction" in content,
                    f"Fabric MJ action bridge missing: {name}")
        if TARGET in ("26.1.2-fabric", "26.2-fabric"):
            for name, old, forbidden in (
                ("builders/client/render/pip/BlueprintPipRenderState.java",
                 "getBounds(x0, y0, x1, y1, scissorArea)", "getBounds(x0, y0, x1, y1, pose,"),
                ("robotics/client/render/preview/RobotPreviewSubmission.java",
                 "getBounds(x0, y0, x1, y1, null)", "getBounds(x0, y0, x1, y1, pose,"),
                ("transport/block/BlockPipeHolder.java",
                 "spawnDestroyParticles(world, player, pos, state)", "spawnDestroyParticles(world, pos, state)"),
                ("builders/snapshot/FakeWorld.java", "return superLevel.fuelValues();", ""),
            ):
                content = (java / "buildcraft" / name).read_text(encoding="utf-8")
                require(old in content and (not forbidden or forbidden not in content),
                        f"{TARGET} vanilla downport missing: {name}")
        if TARGET == "26.1.2-fabric":
            for name, required, forbidden in (
                ("builders/client/FabricBuildersClient.java", "context.bufferSource()", "new BlueprintPipRenderer()"),
                ("robotics/client/FabricRoboticsClient.java", "context.bufferSource()", "new RobotPreviewPipRenderer()"),
                ("core/client/CoreWorldGeometry.java", "LevelRenderEvents.END_EXTRACTION", "LevelExtractionEvents"),
                ("builders/client/render/pip/PreviewPipeModel.java", "MultiBufferSource buffers", "BCVertexBuffers"),
                ("builders/snapshot/SchematicEntityDefault.java", "level, EntitySpawnReason.LOAD", "EntitySpawnRequest"),
                ("robotics/SimpleRobotRegistryProvider.java", "SavedDataCompat.migrateLegacyFlatFile", "SavedDataStorage storage"),
            ):
                content = (java / "buildcraft" / name).read_text(encoding="utf-8")
                require(required in content and forbidden not in content,
                        f"26.1.2 Fabric API downport missing: {name}")
        # Dedicated-server class loading must not resolve client-only types from
        # the Builders item registry or entity schematic factory. This is a
        # verified runGameTest startup regression on Fabric 26.3.
        items = (java / "buildcraft/builders/BCBuildersItems.java").read_text(encoding="utf-8")
        model_properties = (java / "buildcraft/builders/client/FabricItemModelProperties.java").read_text(encoding="utf-8")
        builders_client = (java / "buildcraft/builders/client/FabricBuildersClient.java").read_text(encoding="utf-8")
        require("net.minecraft.client." not in items and "ClientModelProperties" not in items,
                "Builders item registry must not link Minecraft client rendering types")
        require('"used"' in model_properties and '"recording"' in model_properties,
                "Client-only Builders item model properties were lost")
        require("FabricItemModelProperties.register(" in builders_client,
                "Fabric client initializer must register Builders item model properties")
        for item_class in ("ItemSnapshot", "ItemSchematicSingle"):
            item_src = (java / f"buildcraft/builders/item/{item_class}.java").read_text(encoding="utf-8")
            require(re.search(r"@Environment\(EnvType\.CLIENT\)\s+public void appendHoverText\(", item_src),
                    f"{item_class}: client tooltip override must be stripped on dedicated servers")
        entity_schematic = (java / "buildcraft/builders/snapshot/SchematicEntityDefault.java").read_text(encoding="utf-8")
        preview_world = (java / "buildcraft/builders/snapshot/FakeWorld.java").read_text(encoding="utf-8")
        require("instanceof FakeWorld" not in entity_schematic
                and "instanceof BlueprintPreviewEntitySink" in entity_schematic,
                "Server-registered entity schematic must not load client-only FakeWorld")
        require("interface BlueprintPreviewEntitySink" in entity_schematic
                and "implements BlueprintPreviewEntitySink" in preview_world,
                "Blueprint preview world must implement the server-safe entity sink")
        # This class must be generated per target by Gradle rather than frozen in a port snapshot.
        require(not (java / "buildcraft/lib/net/BuildCraftTarget.java").exists(),
                "Baked-in BuildCraftTarget.java would conflict with generated metadata")
        metadata = json.loads((resources / "fabric.mod.json").read_text(encoding="utf-8"))
        require(metadata.get("id") == "buildcraftlib", "Fabric mod ID drift")
        require(metadata.get("version") == "${version}", "Fabric mod version is not tied to Gradle")
        require(metadata.get("accessWidener") == "buildcraft.accesswidener", "Fabric access widener drift")
        require(metadata.get("depends", {}).get("team_reborn_energy") == ">=5.0.0", "Missing required Fabric Energy dependency")
        require((resources / "buildcraft.accesswidener").is_file(), "Fabric access widener is not packaged")
        require((resources / "buildcraft.fabric263.mixins.json").is_file(), "Fabric mixin config is not packaged")
        require((resources / "pack.mcmeta").is_file(), "Fabric datapack metadata missing")
        for entrypoint in metadata["entrypoints"]["main"] + metadata["entrypoints"]["client"]:
            relative = Path(*entrypoint.split(".")).with_suffix(".java")
            require((java / relative).is_file(), f"Fabric entrypoint {entrypoint} missing")
        gt = dest / "src/gametest"
        tests = json.loads((gt / "resources/fabric.mod.json").read_text(encoding="utf-8"))
        require(tests.get("id") == "buildcraft-fabric-gametest", "Fabric server GameTest mod metadata missing")
        require(tests.get("entrypoints", {}).get("fabric-gametest"), "Fabric server GameTests not registered")
        test_source = gt / "java/buildcraft/gametest/FabricInfrastructureGameTests.java"
        require(test_source.is_file() and "@GameTest" in test_source.read_text(encoding="utf-8"),
                "No executable world-backed Fabric GameTest")
        # Fabric Transfer API's FluidVariantCache is added to Minecraft Fluid by a mixin.
        # Two native storage contracts MUST run under real Fabric Loader, not the
        # unmixed plain-JUnit JVM (which throws ClassCastException on FluidVariant.of).
        native_tests = gt / "java/buildcraft/gametest/FabricTankStorageGameTests.java"
        require("buildcraft.gametest.FabricTankStorageGameTests" in
                tests["entrypoints"]["fabric-gametest"],
                "Native Fabric tank GameTests must be registered with the loader")
        require(native_tests.is_file(), "Native Fabric tank GameTest source missing")
        native_source = native_tests.read_text(encoding="utf-8")
        for name in ("nativeSingleTankStorageUsesTheCallerTransactionAndDropletUnits",
                     "nativeManagerStorageKeepsDistinctFillAndDrainPriorities"):
            require(re.search(r"@GameTest\s+public void " + name + r"\(GameTestHelper helper\)",
                              native_source) is not None,
                    f"Native Fabric storage contract not runnable as GameTest: {name}")
            require(name not in (dest / "src/test/java/buildcraft/lib/fluid/FabricTankStateTest.java")
                    .read_text(encoding="utf-8"),
                    f"Native Fabric storage contract still runs without loader mixins: {name}")
        require(native_source.count("helper.succeed();") == 2,
                "Each native Fabric tank GameTest must explicitly report success")
        neoforge = Path(tmp) / "neoforge"
        neo_target = TARGET.replace("-fabric", "-neoforge")
        neo_layout = target_layout(neo_target, props)
        # Only GameTest sources are needed for registration parity, not another
        # full copy of the entire production tree.
        for relative, source in effective_source_files(neo_layout, props, "src/gametest/java").items():
            _materialize_text_file(source, neoforge / relative, logical_relative=relative,
                                   minecraft=props[f"target.{neo_target}.deps.minecraft"],
                                   family=neo_layout.family, platform=neo_layout.platform,
                                   preprocess=True)
        validate_gametest_parity(gt, neoforge / "src/gametest")
        print(f"{TARGET} source materialized: {len(classes)} Java classes, {len(excludes)} loader-only exclusions")

    print(f"PASS: {TARGET} is wired to Stonecutter, Loom, GameTests, installed server CI, IT16 and publication")


def validate_mixin_ownership(target: str) -> None:
    """The production mod and the separately loaded GameTest mod cannot share a mixin config name."""
    props = load_properties()
    layout = target_layout(target, props)
    with tempfile.TemporaryDirectory(prefix=f"buildcraft-{target}-mixin-metadata-") as tmp:
        names = {}
        for source_set in ("main", "gametest"):
            relative = f"src/{source_set}/resources/fabric.mod.json"
            source = resolve_effective_source(layout, props, relative)
            require(source is not None, f"{target}: missing {relative}")
            destination = Path(tmp) / relative
            materialize_source_file(layout, props, relative, source, destination)
            metadata = json.loads(destination.read_text(encoding="utf-8"))
            configs = [entry if isinstance(entry, str) else entry["config"]
                       for entry in metadata.get("mixins", [])]
            require(len(configs) == len(set(configs)), f"{target}: duplicate mixin config in {relative}")
            names[source_set] = set(configs)
        require("buildcraft.shard-drops.mixins.json" in names["main"],
                f"{target}: production shard-drop mixins are not registered")
        shared = names["main"] & names["gametest"]
        require(not shared, f"{target}: non-unique production/GameTest mixin configs: {sorted(shared)}")


def validate_matrix_wiring(target: str) -> None:
    validate_mixin_ownership(target)
    require(target in {row["target"] for row in ci_matrix(load_targets())["include"]},
            f"{target}: missing canonical CI matrix entry")
    contains(".github/workflows/ci.yml", "fromJSON(needs.validate.outputs.ci_matrix)",
             "Collect installed Fabric server dependencies")
    contains(".github/workflows/publish.yml", "fromJSON(needs.metadata.outputs.build_matrix)",
             "uses: ./build/generated-publish-action")
    contains("scripts/run-ci-local.py", "for target in load_targets()")
    contains("scripts/ci-modpack-world-join.py", "for target in load_targets()")


def validate_old_fabric(target: str) -> None:
    props = load_properties()
    layout = target_layout(target, props)
    require(layout.family == "old" and layout.platform == "fabric", f"Wrong old Fabric layout: {target}")
    require(props[f"target.{target}.java.version"] == "17", f"{target}: Java 17 is required")
    for key in ("fabric_loader", "fabric_api", "fabric_installer", "energy", "jei", "jade", "rei", "emi", "modmenu"):
        require(props.get(f"target.{target}.deps.{key}"), f"{target}: missing dependency {key}")
    contains("builds/old/build.fabric.gradle", "fabric-loom", "loaders/fabric-target.gradle")
    contains("build-logic/loaders/fabric-target.gradle", "officialMojangMappings()", "remapJar")
    validate_matrix_wiring(target)
    loader_script = (ROOT / "build-logic/loaders/fabric-target.gradle").read_text(encoding="utf-8")
    # The alias must be a dependency only. Configuring another task inside
    # its registration causes Gradle's IllegalMutationException on 1.20.1.
    alias = re.search(r"tasks\.register\('runGameTestServer'\) \{\n(.*?)\n\}", loader_script, re.DOTALL)
    require(alias is not None, "Missing Fabric GameTest alias")
    require("dependsOn tasks.named('runGameTest')" in alias.group(1)
            and ".configure" not in alias.group(1) and "doFirst" not in alias.group(1),
            "Fabric GameTest alias must not configure the Loom task")
    require("if (name == 'runGameTest')" in loader_script[:alias.start()]
            and "'eula.txt'" in loader_script[:alias.start()],
            "Legacy Fabric GameTest EULA must be prepared before the alias")
    # Fabric 1.20.1's XML reporter creates reportPath.getParent(). A bare
    # filename has no parent and causes an NPE even after successful tests.
    require("vmArg('-Dfabric-api.gametest.report-file=' + new File(repositoryRoot, \"run-gametest/${targetName}/gametest-results.xml\").absolutePath)" in loader_script,
            "Legacy Fabric GameTest XML report must have an absolute path inside its run directory")
    require("fabric-api.gametest.report-file=gametest-results.xml" not in loader_script,
            "Legacy Fabric GameTest report must not use a parentless filename")
    lock = json.loads((ROOT / "build-config/modpack-world-join-lock.json").read_text(encoding="utf-8"))
    require(lock["targets"][target]["generation"] == "old", "Invalid old Fabric world-join generation")
    # Compare against Forge on the same Minecraft version, not the modern
    # registry API: 1.20.1 still uses vanilla annotations and plural structures.
    # Materialize only the test source sets here; Java 17 parsing of the entire
    # project is covered by test_fabric_1_20_1_port.py.
    with tempfile.TemporaryDirectory(prefix=f"buildcraft-{target}-gametests-") as tmp:
        fabric = Path(tmp) / "fabric"
        forge = Path(tmp) / "forge"
        forge_layout = target_layout(target.replace("-fabric", "-forge"), props)
        for selected, destination in ((layout, fabric), (forge_layout, forge)):
            for source_set in ("src/gametest/java", "src/gametest/resources"):
                for relative, source in effective_source_files(selected, props, source_set).items():
                    materialize_source_file(selected, props, relative, source, destination / relative)
        validate_gametest_parity(fabric / "src/gametest", forge / "src/gametest", old_forge=True)
    print(f"PASS: {target}: old Fabric build, CI, IT16 and publication wiring")


def validate_121x(target: str):
    legacy = target == "1.21.1-fabric"
    minecraft = target.split("-")[0]
    props = load_properties()
    layout = target_layout(target, props)
    require(layout.family == "1.21.X" and layout.platform == "fabric", f"Wrong Fabric {minecraft} source layout")
    require(props[f"target.{target}.java.version"] == "21", f"{minecraft} requires Java 21")
    for key in ("fabric_loader", "fabric_api", "fabric_installer", "energy", "jei", "jade", "rei", "emi", "modmenu"):
        require(props.get(f"target.{target}.deps.{key}"), f"Missing dependency: {key}")
    contains("builds/1.21.X/build.fabric.gradle", "net.fabricmc.fabric-loom-remap")
    contains("build-logic/loaders/fabric-target.gradle", "officialMojangMappings()", "modImplementation", "remapJar")
    validate_matrix_wiring(target)
    with tempfile.TemporaryDirectory(prefix=f"buildcraft-{target}-") as tmp:
        dest = Path(tmp) / "fabric"
        materialize_target(target, dest, props)
        java = dest / "src/main/java"
        classes = list(java.rglob("*.java"))
        require(len(classes) > 2000, "Fabric gameplay sources missing")
        for path in [*classes, *(dest / "src/test/java").rglob("*.java"), *(dest / "src/gametest/java").rglob("*.java")]:
            content = path.read_text(encoding="utf-8")
            require(not re.search(r"(?:net\.neoforged|net\.minecraftforge)\.", content), f"Foreign loader reference: {path.name}")
            for name, wildcard in re.findall(r"^import (?:static )?(buildcraft\.[\w.]+)(\.\*)?;", content, re.M):
                if name.endswith("BuildCraftTarget"):
                    continue  # Generated by Gradle
                parts = name.split(".")
                if wildcard and any((root / Path(*parts)).is_dir() for root in (java, dest / "src/test/java", dest / "src/gametest/java")):
                    continue
                require(any((java / Path(*parts[:end]).with_suffix(".java")).is_file() or
                            (dest / "src/test/java" / Path(*parts[:end]).with_suffix(".java")).is_file() or
                            (dest / "src/gametest/java" / Path(*parts[:end]).with_suffix(".java")).is_file()
                            for end in range(len(parts), 2, -1)), f"Missing internal import {name}: {path.name}")
        metadata = json.loads((dest / "src/main/resources/fabric.mod.json").read_text(encoding="utf-8"))
        require(metadata.get("entrypoints"), "Fabric entrypoints missing")
        neo = Path(tmp) / "neoforge"
        neo_target = minecraft + "-neoforge"
        neo_layout = target_layout(neo_target, props)
        for relative, source in effective_source_files(neo_layout, props, "src/gametest/java").items():
            materialize_source_file(neo_layout, props, relative, source, neo / relative)
        # Create kinetics support exists on NeoForge 1.21.1, not Fabric 1.21.1.
        # Keep the test mandatory on NeoForge and exclude only its exact Fabric counterpart.
        neo_only_tests = frozenset({("buildcraft.gametest.CreateMotorGameTests",
                                     "mjMotorPowersRealShaftThenStopsWithoutRedstone")}) if legacy else frozenset()
        validate_gametest_parity(dest / "src/gametest", neo / "src/gametest", legacy=legacy,
                                 neo_only_tests=neo_only_tests)
        if legacy:
            for source_set in ("main", "test", "gametest"):
                for path in (dest / "src" / source_set / "java").rglob("*.java"):
                    code = OPAQUE.sub(" ", path.read_text(encoding="utf-8"))
                    require(not re.search(r"\bnet\.minecraft\.resources\.Identifier\b", code),
                            f"Newer Minecraft identifier in {source_set}: {path.name}")
            for path in (dest / "src/gametest/java").rglob("*.java"):
                code = OPAQUE.sub(" ", path.read_text(encoding="utf-8"))
                require(not re.search(
                    r"\b(?:GuideRecipeDisplayCache|MessageGuideRecipeDisplays|RecipeDisplayEntry)\b|"
                    r"\.getSelectedSlot\s*\(", code), f"Newer Minecraft GameTest API in {path.name}")
                require(not re.search(r"invokeTestMethod\s*\([^)]*\)\s*throws\b", code),
                    f"Incompatible FabricGameTest override: {path.name}")
        print(f"PASS: {target}: {len(classes)} production Java sources, Fabric remap wiring and static import checks")


if __name__ == "__main__":
    try:
        configured = {target.id: target for target in load_targets() if target.loader == "fabric"}
        for target in (sys.argv[1:] or list(configured)):
            generation = configured[target].generation
            if generation == "old":
                validate_old_fabric(target)
            elif generation == "1.21.X":
                validate_121x(target)
            else:
                validate(target)
    except (ValueError, FileNotFoundError, KeyError, OSError) as error:
        print(f"ERROR: {error}", file=sys.stderr)
        raise SystemExit(1)
