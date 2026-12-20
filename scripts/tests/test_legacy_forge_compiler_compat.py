#!/usr/bin/env python3
"""Regression tests for 1.19.2/1.20.1 Forge compiler compatibility.

Read the effective materialized classes, not just their maintained source owner,
so source-family overlays and target-specific preprocessing remain covered.
"""
from __future__ import annotations

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))

from source_config import load_properties, target_ids, target_layout
from source_layout import resolve_effective_source, materialize_source_file, _materialize_text_file

TARGETS = (
    "1.19.2-forge", "1.20.1-forge", "1.21.1-neoforge",
    "1.21.11-neoforge", "26.1.2-neoforge", "26.2-neoforge", "26.3-neoforge",
)
SOURCES = (
    "builders/internal/schematic/api2/Api2SchematicEntity.java",
    "lib/recipe/MachineRecipeApiBridge.java",
    "robotics/internal/api2/RobotServiceImpl.java",
    "robotics/SimpleRobotRegistryProvider.java",
    "transport/pipe/flow/PipeFlowFluids.java",
    "transport/wire/MessageWireSystems.java",
    "lib/recipe/AssemblyRecipeBasic.java",
    "robotics/internal/RobotWorldAccess.java",
)


class LegacyForgeCompilerCompatibilityTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory(prefix="bcce-old-compiler-")
        cls.effective = {}
        props = load_properties()
        for target in TARGETS:
            layout = target_layout(target, props)
            downports = tuple(p for p in (
                layout.family_downport_root, layout.family_platform_downport_root
            ) if p is not None)
            for name in SOURCES:
                relative = "src/main/java/buildcraft/" + name
                source = resolve_effective_source(layout, props, relative)
                if source is None:
                    continue
                dest = Path(cls.temp.name) / target / relative
                _materialize_text_file(
                    source, dest, logical_relative=relative,
                    minecraft=props[f"target.{target}.deps.minecraft"],
                    family=layout.family, platform=layout.platform, preprocess=True,
                    native_source=any(source.is_relative_to(root) for root in downports),
                )
                cls.effective[(target, name)] = dest.read_text(encoding="utf-8")

    @classmethod
    def tearDownClass(cls):
        cls.temp.cleanup()

    def source(self, target, name):
        self.assertIn((target, name), self.effective)
        return self.effective[(target, name)]

    def test_legacy_gametest_compat_resolves_from_old_family(self):
        relative = "src/gametest/java/buildcraft/gametest/GameTestCompat.java"
        canonical = ROOT / "source-families/old" / relative
        self.assertTrue(canonical.is_file(), "legacy GameTestCompat must belong to old family")
        self.assertFalse((ROOT / "source-platforms/forge" / relative).exists())
        props = load_properties()
        for target in TARGETS[:2]:
            with self.subTest(target=target):
                layout = target_layout(target, props)
                source = resolve_effective_source(layout, props, relative)
                self.assertEqual(source, canonical)
                text = source.read_text(encoding="utf-8")
                self.assertIn("helper.absolutePos(relativePos)", text)
                self.assertIn("return tag.getInt(key);", text)
                self.assertNotIn("net.minecraftforge", text)

    def test_ground_shard_mixin_selects_forge_native_drop_signature(self):
        relative = "src/main/java/buildcraft/lib/mixin/BlockShardDropsMixin.java"
        config_relative = "src/main/resources/buildcraft.shard-drops.mixins.json"
        shared = ROOT / "source-shared" / relative
        forge_native = ROOT / "source-family-platforms/old/forge" / relative
        self.assertFalse((ROOT / "source-platforms/forge" / relative).exists())
        props = load_properties()
        for target in target_ids(props):
            with self.subTest(target=target):
                layout = target_layout(target, props)
                source = resolve_effective_source(layout, props, relative)
                native = target == "1.20.1-forge"
                self.assertEqual(source, forge_native if native else shared)
                dest = Path(self.temp.name) / target / relative
                materialize_source_file(layout, props, relative, source, dest)
                text = dest.read_text(encoding="utf-8")
                self.assertNotIn("//? source", text)
                self.assertEqual(text.count("@Redirect("), 2 if native else 1)
                self.assertEqual('Lnet/minecraft/world/item/ItemStack;Z)V' in text, native)
                self.assertEqual('Lnet/minecraft/world/item/ItemStack;)V' in text, not native)
                self.assertEqual(text.count("GroundShardDrops.pack(drops, false).forEach(spawn)"),
                                 2 if native else 1)
                self.assertEqual("require = 1, remap = false" in text, native)
                config_source = resolve_effective_source(layout, props, config_relative)
                self.assertIsNotNone(config_source)
                config_dest = Path(self.temp.name) / target / config_relative
                materialize_source_file(layout, props, config_relative, config_source, config_dest)
                config = json.loads(config_dest.read_text(encoding="utf-8"))
                self.assertIn("BlockShardDropsMixin", config["mixins"])
                if layout.platform == "forge":
                    self.assertEqual(config.get("refmap"), "buildcraft.shard-drops.refmap.json")

    def test_1192_terrain_particle_coordinates_use_compatible_blockpos(self):
        from source_lookup import read_materialized_java
        target = "1.19.2-forge"
        base = "src/main/java/buildcraft/"
        helper = read_materialized_java(target, base + "transport/client/model/PipeParticleSprites.java")
        self.assertIn("new BlockPos(Mth.floor(x), Mth.floor(y), Mth.floor(z))", helper)
        self.assertIn("if (pos == null) pos = floorPos(x, y, z);", helper)
        self.assertIn("BlockPos foot = floorPos(x, y - 0.05, z);", helper)
        self.assertNotIn("BlockPos.containing(", helper)
        for name in ("PipeTerrainParticleMixin", "PipeTerrainParticleLoaderMixin"):
            with self.subTest(mixin=name):
                source = read_materialized_java(target, base + "lib/mixin/" + name + ".java")
                self.assertIn("PipeParticleSprites.at(level, pos, x, y, z)", source)
                self.assertNotIn("BlockPos.containing(", source)

    def test_forge_oil_final_spread_boundary_protects_water(self):
        from java_fixture_support import extract_java_member, run_java_probe
        from source_lookup import read_materialized_java
        for target in TARGETS[:2]:
            with self.subTest(target=target):
                source = read_materialized_java(target, "src/main/java/buildcraft/lib/fluid/BCFluid.java")
                self.assertIn("import net.minecraft.world.level.LevelAccessor;", source)
                methods = "\n".join(extract_java_member(source, signature) for signature in (
                    "private static boolean isWater(FluidState state)",
                    "protected void spreadTo(LevelAccessor level,"))
                # Invoke the actual final-placement override directly, bypassing
                # canSpreadTo just as the native fluid path may do.
                fixture = '''public class OilPlacementProbe {
    enum Direction { DOWN }
    static class BlockPos {}
    static class BlockState {}
    static class Fluid {}
    static class Fluids {
        static final Fluid WATER = new Fluid(), FLOWING_WATER = new Fluid(), EMPTY = new Fluid();
    }
    static class FluidTags { static final Object WATER = new Object(); }
    record FluidState(Fluid type, boolean waterTag) {
        Fluid getType() { return type; }
        boolean is(Object tag) { return tag == FluidTags.WATER && waterTag; }
    }
    static class LevelAccessor {
        FluidState actual;
        boolean withinLimit = true;
        int placements;
        FluidState getFluidState(BlockPos pos) { return actual; }
    }
    static class NativeFluid {
        protected void spreadTo(LevelAccessor level, BlockPos pos, BlockState state,
                                Direction direction, FluidState incoming) {
            level.placements++;
            level.actual = incoming;
        }
    }
    static class BCFluid extends NativeFluid {
        boolean isWithinSourceSpreadLimit(LevelAccessor level, BlockPos pos) { return level.withinLimit; }
        @Override public String toString() { return "oil"; }
''' + methods + '''
    }
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) {
        BCFluid oil = new BCFluid();
        FluidState incoming = new FluidState(new Fluid(), false);
        LevelAccessor level = new LevelAccessor();
        for (FluidState water : new FluidState[] {
                new FluidState(Fluids.WATER, false), new FluidState(Fluids.FLOWING_WATER, false),
                new FluidState(new Fluid(), true)}) {
            level.actual = water;
            oil.spreadTo(level, new BlockPos(), new BlockState(), Direction.DOWN, incoming);
            check(level.actual == water && level.placements == 0);
        }
        FluidState empty = new FluidState(Fluids.EMPTY, false);
        level.actual = empty;
        level.withinLimit = false;
        oil.spreadTo(level, new BlockPos(), new BlockState(), Direction.DOWN, incoming);
        check(level.actual == empty && level.placements == 0);
        level.withinLimit = true;
        oil.spreadTo(level, new BlockPos(), new BlockState(), Direction.DOWN, incoming);
        check(level.actual == incoming && level.placements == 1);
        System.out.println("Oil placement boundary PASS");
    }
}
'''
                self.assertIn("Oil placement boundary PASS", run_java_probe(
                    {"OilPlacementProbe.java": fixture}, "OilPlacementProbe"))

    def test_1192_compatible_schematic_positions(self):
        source = self.source("1.19.2-forge", SOURCES[0])
        self.assertNotIn("BlockPos.containing(getPos())", source)
        self.assertIn("new BlockPos(Mth.floor(pos.x), Mth.floor(pos.y), Mth.floor(pos.z))", source)
        self.assertEqual(source.count("relativeBlockPos()"), 4)  # declaration + 3 usages

    def test_forge_registry_works_before_built_in_registries(self):
        for target in TARGETS[:2]:
            source = self.source(target, SOURCES[1])
            with self.subTest(target=target):
                self.assertIn("ForgeRegistries.FLUIDS.getValues()", source)
                self.assertIn("ForgeRegistries.FLUIDS.getKey(fluid)", source)
                self.assertNotIn("BuiltInRegistries.FLUID", source)

    def test_robot_world_accessor_is_preprocessed_for_1192(self):
        for target in TARGETS[:2]:
            source = self.source(target, SOURCES[2])
            with self.subTest(target=target):
                self.assertIn("level(robot) instanceof ServerLevel serverLevel", source)
                self.assertNotIn("robot.level() instanceof ServerLevel", source)
        for target in TARGETS[:2]:
            self.assertIn("return RobotWorldAccess.robotLevel(robot);", self.source(target, SOURCES[2]))
        self.assertIn("return robot.level;", self.source("1.19.2-forge", SOURCES[-1]))
        self.assertIn("return robot.level();", self.source("1.20.1-forge", SOURCES[-1]))

    def test_private_robot_lease_cleanup_has_no_override(self):
        for target in TARGETS:
            source = self.source(target, SOURCES[3])
            with self.subTest(target=target):
                self.assertNotIn("@Override\n        private boolean expireOrphanedRestoredLease", source)
                self.assertIn("private boolean expireOrphanedRestoredLease", source)

    def test_forge_fluid_clones_keep_stack_tags(self):
        for target in TARGETS[:2]:
            source = self.source(target, SOURCES[4])
            with self.subTest(target=target):
                self.assertNotIn("toAdd.copyWithAmount(", source)
                self.assertIn("FluidStack copied = original.copy();", source)
                self.assertIn("copied.setAmount(Math.max(0, millibuckets));", source)
                self.assertIn("restoreUnexpectedFluid(fluidHandler, copyWithAmount(toAdd,", source)

    def test_forge_1_20_1_fragile_shard_holiday_name(self):
        from java_fixture_support import extract_java_member, run_java_probe
        from source_lookup import read_materialized_java
        source = read_materialized_java(
            "1.20.1-forge", "src/main/java/buildcraft/core/item/ItemFragileFluidContainer.java"
        )
        member = extract_java_member(source, "public Component getName(ItemStack stack)")
        # Model only the 47.4.10 FluidStack naming API: getTranslationKey is
        # stack-aware; getDescriptionId() is not a Forge FluidStack method.
        probe = """package buildcraft.energy.event;
import buildcraft.energy.OilIndustry;
import net.minecraft.network.chat.Component;
public class ForgeShardProbe {
    static class BCFluid {
        boolean isHeatable() { return true; }
        int getHeatValue() { return 2; }
        Component getBareLocalizedName(FluidStack stack) { return Component.literal("bare name"); }
    }
    record FluidStack(Object raw, String key) {
        boolean isEmpty() { return raw == null; }
        Object getRawFluid() { return raw; }
        String getTranslationKey() { return OilIndustry.fluidDescriptionId(key); }
        Component getDisplayName() { return Component.literal("standard display name"); }
    }
    record ItemStack(FluidStack fluid) {}
    static FluidStack getFluid(ItemStack stack) { return stack.fluid(); }
    String getDescriptionId() { return "shard"; }
    /*NAME*/
    static void expect(String value, FluidStack fluid) {
        var actual = new ForgeShardProbe().getName(new ItemStack(fluid)).toString();
        if (!value.equals(actual)) throw new AssertionError(actual + " != " + value);
    }
    public static void main(String[] args) {
        var heat = new FluidStack(new BCFluid(), "fluid_type.buildcraftenergy.oil_heat_2");
        var classic = new FluidStack(new BCFluid(), "fluid_type.buildcraftenergy.fuel_dense");
        var foreign = new FluidStack(new Object(), "fluid_type.other.oil");
        ChristmasMode.apply("always");
        expect("shard[buildcraft.christmas.buildcraft.fluid.heat_2[buildcraft.christmas.fluid.oil]]", heat);
        OilIndustry.setServerMode(OilIndustry.Mode.CLASSIC);
        expect("shard[buildcraft.christmas.buildcraft.fluid.heat_0[buildcraft.christmas.fluid.fuel]]", classic);
        expect("shard[standard display name]", foreign);
        expect("shard[ERROR! EMPTY FLUID!]", new FluidStack(null, ""));
        ChristmasMode.apply("disabled");
        expect("shard[bare name]buildcraft.fluid.heat_2", heat);
        expect("shard[standard display name]", foreign);
    }
}
""".replace("/*NAME*/", member)
        shared = ROOT / "source-shared/src/main/java"
        input_files = {rel: (shared / rel).read_text(encoding="utf-8") for rel in (
            "buildcraft/energy/event/ChristmasNames.java",
            "buildcraft/energy/event/ChristmasMode.java",
            "buildcraft/energy/OilIndustry.java",
        )}
        input_files["ForgeShardProbe.java"] = probe
        input_files["net/minecraft/network/chat/Component.java"] = """package net.minecraft.network.chat;
import java.util.Arrays;
import net.minecraft.network.chat.contents.TranslatableContents;
public class Component {
    protected String text;
    protected Component(String text) { this.text = text; }
    public static MutableComponent translatable(String key, Object... args) {
        return new MutableComponent(args.length == 0 ? key : key + Arrays.toString(args));
    }
    public static MutableComponent literal(String text) { return new MutableComponent(text); }
    public Object getContents() { return new TranslatableContents(text); }
    public Object getStyle() { return null; }
    public MutableComponent copy() { return new MutableComponent(text); }
    @Override public String toString() { return text; }
}
"""
        input_files["net/minecraft/network/chat/MutableComponent.java"] = """package net.minecraft.network.chat;
public class MutableComponent extends Component {
    MutableComponent(String text) { super(text); }
    public MutableComponent withStyle(Object style) { return this; }
    public MutableComponent append(Component other) { text += other; return this; }
}
"""
        input_files["net/minecraft/network/chat/contents/TranslatableContents.java"] = """package net.minecraft.network.chat.contents;
public record TranslatableContents(String key) {
    public String getKey() { return key; }
}
"""
        run_java_probe(input_files, "buildcraft.energy.event.ForgeShardProbe")

    def test_forge_assembly_equality_handles_facade_jei_wrappers(self):
        # Execute the actual materialized equals implementation with the same
        # subclass hierarchy used by facades and JEI. List.equals exercises
        # the recipe reconciliation path that crashed clients on 8.0.24.
        for target in TARGETS[:2]:
            source = self.source(target, SOURCES[6])
            start = source.index("public boolean equals(Object o)")
            opening = source.index("{", start)
            depth = 1
            end = opening + 1
            while depth:
                depth += (source[end] == "{") - (source[end] == "}")
                end += 1
            equals_method = source[start:end]
            fixture = """import java.util.List;
public class AssemblyEqualsProbe {
    static abstract class AssemblyRecipeBasic {
        protected final String name;
        AssemblyRecipeBasic(String name) { this.name = name; }
        /* EQUALS_METHOD */
    }
    static final class AssemblyRecipe extends AssemblyRecipeBasic {
        AssemblyRecipe(String name) { super(name); }
    }
    static class FacadeAssemblyRecipes extends AssemblyRecipeBasic {
        FacadeAssemblyRecipes(String name) { super(name); }
    }
    static final class FacadeAssemblyJeiRecipe extends FacadeAssemblyRecipes {
        FacadeAssemblyJeiRecipe(String name) { super(name); }
    }
    public static void main(String[] args) {
        List<AssemblyRecipeBasic> oldRecipes = List.of(new FacadeAssemblyJeiRecipe("facades"));
        List<AssemblyRecipeBasic> refreshedRecipes = List.of(new FacadeAssemblyJeiRecipe("facades"));
        if (!oldRecipes.equals(refreshedRecipes)) throw new AssertionError("same facade recipe not equal");
        if (oldRecipes.equals(List.of(new FacadeAssemblyJeiRecipe("other"))))
            throw new AssertionError("different facade ids compared equal");
        if (oldRecipes.equals(List.of(new AssemblyRecipe("facades"))))
            throw new AssertionError("different recipe subclasses compared equal");
    }
}
""".replace("/* EQUALS_METHOD */", equals_method)
            with tempfile.TemporaryDirectory(prefix="bcce-facade-equals-") as temp_dir:
                src = Path(temp_dir) / "AssemblyEqualsProbe.java"
                src.write_text(fixture, encoding="utf-8")
                subprocess.run(["javac", str(src)], check=True, capture_output=True, text=True)
                subprocess.run(["java", "-cp", temp_dir, "AssemblyEqualsProbe"],
                               check=True, capture_output=True, text=True)

    def test_wire_snapshots_only_send_to_server_players(self):
        for target in TARGETS:
            source = self.source(target, SOURCES[5])
            with self.subTest(target=target):
                self.assertIn("player instanceof ServerPlayer serverPlayer", source)
                self.assertIn("new MessageWireSystems(page, continuing, first, false), serverPlayer)", source)
                self.assertIn("new MessageWireSystems(page, continuing, first, true), serverPlayer)", source)
                self.assertNotIn("new MessageWireSystems(page, continuing, first, true), player)", source)


    def test_pipe_event_handlers_do_not_reflect_client_only_descriptors(self):
        bus = (ROOT / "source-shared/src/main/java/buildcraft/transport/pipe/PipeEventBus.java").read_text(encoding="utf-8")
        scanner = bus.split("private static List<Handler> getHandlers", 1)[1].split("public void registerHandler", 1)[0]
        self.assertNotIn("cls.getDeclaredMethods()", scanner)
        self.assertIn("new ClassReader(input).accept(", scanner)
        self.assertIn("Type.getDescriptor(PipeEventHandler.class)", scanner)
        self.assertIn("MethodType.fromMethodDescriptorString(declaration.descriptor", scanner)
        self.assertIn("findVirtual(cls, declaration.name, signature)", scanner)
        self.assertIn("findStatic(cls, declaration.name, signature)", scanner)
        self.assertIn('"receiveCancelled".equals(key)', scanner)
        self.assertIn('"priority".equals(key)', scanner)
        self.assertIn("list.addAll(getHandlers(superCls))", scanner)

    def test_builder_wooden_pipe_fixture_delivers_all_materials(self):
        # The first receivePower pulse is allowed to extract only part of the
        # chest stack. A second pulse and an empty-warehouse assertion keep the
        # real-world Builder scenario independent of partial item extraction.
        for loader in ("forge", "neoforge"):
            path = ROOT / f"source-platforms/{loader}/src/gametest/java/buildcraft/gametest/SystemBuilderLifecycleGameTests.java"
            source = path.read_text(encoding="utf-8")
            method = source.split(
                "void starvedTemplateBuilderResumesFromRealWoodenPipeMaterialDelivery(", 1
            )[1].split("private static Template template(", 1)[0]
            with self.subTest(loader=loader):
                self.assertEqual(2, method.count("wood.receivePower("))
                self.assertIn("helper.runAfterDelay(225, () -> {", method)
                self.assertIn("int remaining = chest.getItem(0).getCount();", method)
                self.assertIn("wood.receivePower(retryOffer, FluidAction.EXECUTE)", method)
                self.assertIn("require(helper, chest.getItem(0).isEmpty(),", method)
                self.assertIn('"; placed=" + placed + ", warehouse="', method)
                self.assertIn('", builderInventory="', method)
                self.assertIn('", pipeInFlight="', method)

    def test_quarry_fixture_scans_after_world_blocks_are_placed(self):
        # Adding another Quarry scenario must not invalidate the fixture guard.
        # Check setup order for each named scenario rather than a global call count.
        scenarios = (
            "liveQuarryMinesInsideAreaExportsDropsAndSkipsUnbreakables",
            "liveQuarryRevisitsReplacedStoneAndKeepsExportLedgerConservative",
            "unpoweredQuarryPausesThenMinesAfterRefuelWithoutDuplicateDrops",
            "enchantedQuarryUsesSilkTouchAndKeepsEnchantmentsOnBreak",
        )
        for loader in ("forge", "neoforge"):
            text = (ROOT / f"source-platforms/{loader}/src/gametest/java/buildcraft/gametest/SystemQuarryMiningGameTests.java").read_text(encoding="utf-8")
            with self.subTest(loader=loader):
                self.assertIn('void activate(GameTestHelper helper)', text)
                self.assertIn('invoke(quarry, "updatePoses");', text)
                self.assertIn('Quarry did not recognise its populated mining area', text)
                for name in scenarios:
                    with self.subTest(scenario=name):
                        marker = f"void {name}(GameTestHelper helper)"
                        self.assertIn(marker, text)
                        body = text.split(marker, 1)[1].split("@GameTest", 1)[0]
                        self.assertEqual(body.count("rig.activate(helper);"), 1)
                        self.assertIn("helper.setBlock(", body)
                        self.assertLess(body.index("helper.setBlock("), body.index("rig.activate(helper);"))

    def test_farm_game_tests_use_independent_actor_profiles(self):
        for loader in ("forge", "neoforge"):
            text = (ROOT / f"source-platforms/{loader}/src/gametest/java/buildcraft/gametest/SystemRobotFarmWarehouseGameTests.java").read_text(encoding="utf-8")
            self.assertIn('EntityRobot authorized = rig.robot(helper, AUTHORIZED_AFTER_DENIAL);', text)
            self.assertIn('rig.plant(helper, authorized);', text)
            self.assertIn('\"BCTestBlocked\"', text)
            self.assertIn('EntityRobot robot = rig.robot(helper, WORKER);', text)
            self.assertIn('UUID.fromString("7d298587-30f1-4350-8909-a9adf4f6645e")', text)
            self.assertEqual(text.count('helper.runAfterDelay(8, () -> {'), 2)
            self.assertIn('helper.setBlock(SOIL.above().north(), Blocks.GLOWSTONE.defaultBlockState());', text)
            self.assertIn('Blocks.WHEAT.defaultBlockState().canSurvive(helper.getLevel(), cropPos)', text)
            self.assertIn('helper.getLevel().getRawBrightness(cropPos, 0)', text)
            # Real harvest ItemEntities must not fall out of the Obsidian pipe's
            # pickup range before the first scheduled power offer.
            self.assertIn('for (int x = FARM_ROBOT.getX() - 1; x <= FARM_ROBOT.getX() + 1; x++)', text)
            self.assertIn('for (int z = FARM_ROBOT.getZ() - 1; z <= FARM_ROBOT.getZ() + 1; z++)', text)
            self.assertIn('new BlockPos(x, FARM_ROBOT.getY() - 1, z)', text)
            self.assertIn('"; warehouse wheat=" + wheatDelivered + ", seeds=" + seedsDelivered', text)
            self.assertIn('"; obsidian inFlight="', text)
            self.assertIn('"; remaining world wheat="', text)

    def test_robot_blueprint_parity_guard_requires_canonical_payment(self):
        # This guard must not revert to task.requirements(): those are restored
        # from untrusted robot-task NBT, not calculated from the current blueprint.
        guard = (ROOT / "scripts/validate-behavior-parity.py").read_text(encoding="utf-8")
        self.assertIn('"consumeRobotRequirements(robot, canonicalRequirements);",', guard)
        self.assertNotIn('"consumeRobotRequirements(robot, task.requirements());",', guard)
        for loader in ("forge", "neoforge"):
            path = ROOT / f"source-platforms/{loader}/src/main/java/buildcraft/builders/snapshot/BlueprintBuilder.java"
            source = path.read_text(encoding="utf-8")
            start = source.index("public RobotBuildResult buildRobotTaskResult(")
            end = source.index("private boolean hasRobotRequirements(", start)
            placement = source[start:end]
            with self.subTest(loader=loader):
                self.assertIn("getBuildingInfo().toPlaceRequiredItems[index]", placement)
                self.assertIn("List<ItemStack> canonicalRequirements = StackUtil.mergeSameItems(", placement)
                self.assertIn("!exactRobotRequirements(task.requirements(), canonicalRequirements)", placement)
                self.assertIn("!hasRobotRequirements(robot, canonicalRequirements)", placement)
                self.assertIn("consumeRobotRequirements(robot, canonicalRequirements);", placement)
                self.assertNotIn("consumeRobotRequirements(robot, task.requirements());", placement)
                self.assertLess(
                    placement.index("committed = isBlockCorrect(blockPos);"),
                    placement.index("consumeRobotRequirements(robot, canonicalRequirements);"),
                )

    def test_blueprint_sync_failure_is_verified_only_on_windows(self):
        for loader in ("forge", "neoforge"):
            path = ROOT / f"source-platforms/{loader}/src/main/java/buildcraft/builders/snapshot/GlobalSavedDataSnapshots.java"
            caller = path.read_text(encoding="utf-8")
            text = (ROOT / 'source-shared/src/main/java/buildcraft/builders/snapshot/SnapshotFileOperations.java').read_text(encoding="utf-8")
            with self.subTest(loader=loader):
                self.assertIn('import static buildcraft.builders.snapshot.SnapshotFileOperations.writeSnapshotFile;', caller)
                self.assertIn('writeSnapshotFile(snapshotFile, checked);', caller)
                self.assertIn("catch (java.io.SyncFailedException syncFailure)", text)
                self.assertIn('System.getProperty("os.name", "")', text)
                self.assertIn("throw syncFailure;", text)
                self.assertIn("output.getChannel().force(true)", text)
                self.assertIn("validatedCopy(Snapshot.readFromNBT(NbtSquisher.expand(input)))", text)
                self.assertIn("sameContentKey(restored.key, snapshot.key)", text)
                self.assertIn("StandardCopyOption.ATOMIC_MOVE", text)

    def test_long_running_fixtures_are_refueled_with_a_conservation_ledger(self):
        for loader in ("forge", "neoforge"):
            quarry = (ROOT / f"source-platforms/{loader}/src/gametest/java/buildcraft/gametest/SystemQuarryMiningGameTests.java").read_text(encoding="utf-8")
            energy = (ROOT / f"source-platforms/{loader}/src/gametest/java/buildcraft/gametest/SystemEnergyGridGameTests.java").read_text(encoding="utf-8")
            with self.subTest(loader=loader):
                self.assertIn("rig.keepPowered(helper, 320, 2420);", quarry)
                self.assertIn("totalInjected += missing;", quarry)
                self.assertIn("rig.maintainFuel(helper)", energy)
                self.assertIn("totalInputFe += inserted;", energy)

    def test_fe_energy_recovery_has_real_io_and_conservation_budget(self):
        for loader in ("forge", "neoforge"):
            text = (ROOT / f"source-platforms/{loader}/src/gametest/java/buildcraft/gametest/SystemEnergyGridGameTests.java").read_text(encoding="utf-8")
            self.assertIn("rig.drainFe(rig.first)", text)
            self.assertIn("rig.drainFe(rig.second)", text)
            self.assertIn("long inserted = engine.externalEnergyPort(Direction.NORTH)", text)
            self.assertIn("totalInputFe += inserted", text)
            self.assertIn("dynamoFe + exportedFe <= totalInputFe", text)

# Old Forge block preview compatibility; this compiles and runs the actual
# preview-connection mask helper for all six directions.
import builders_migration_fixture as _builders_probes
import shutil as _builders_shutil

@unittest.skipUnless(_builders_shutil.which("javac") and _builders_shutil.which("java"), "JDK required")
class LegacyBuilderPreviewTests(unittest.TestCase):
    def test_pipe_preview_connection_mask_packs_six_directions(self):
        _builders_probes.run_old_pipe_connection_mask(self)


if __name__ == "__main__":
    unittest.main()


class Ic2FluidCellStackingTests(unittest.TestCase):
    """IC2 Classic cells stack to 64, without a destructive Forge fluid drain.

    The IC2 integration is compiled only on Forge 1.19.2; use a real Java
    method probe to exercise the actual IFluidHandlerItem drain implementation
    independently of the optional IC2 runtime.
    """

    def test_stack_limit_registration_and_safe_fluid_handling(self):
        source = (ROOT / "version-src/1.19.2-forge/src/main/java/buildcraft/compat/ic2/Ic2FluidCellItem.java").read_text(
            encoding="utf-8"
        )
        self.assertIn(".stacksTo(64)", source)
        self.assertNotIn(".stacksTo(1)", source)
        self.assertIn(".craftRemainder(IC2Items.CELL_EMPTY)", source)
        self.assertIn("CellItem.registerFluidFilling(fluid, this, false);", source)
        self.assertIn("container.getCount() != 1", source)

        # Compile the exact real drain(int, FluidAction) method, not a Python
        # approximation. A stacked input cannot be replaced by one empty item:
        # the leftover filled items would otherwise disappear.
        signature = "public @Nonnull FluidStack drain(int maxDrain, FluidAction action) {"
        start = source.index(signature)
        opening = source.index("{", start)
        end, depth = opening + 1, 1
        while depth:
            depth += (source[end] == "{") - (source[end] == "}")
            end += 1
        method = source[start:end]

        probe = r"""public class Ic2FluidCellStackProbe {
    @interface Nonnull {}
    static final int CAPACITY = 1_000;
    static class Fluid {}
    static class Item {}
    static class Cell extends Item {
        final Fluid fluid;
        Cell(Fluid fluid) { this.fluid = fluid; }
    }
    static final class IC2Items { static final Item CELL_EMPTY = new Item(); }
    static class ItemStack {
        private final Item item;
        private final int count;
        ItemStack(Item item) { this(item, 1); }
        ItemStack(Item item, int count) { this.item = item; this.count = count; }
        Item getItem() { return item; }
        int getCount() { return count; }
    }
    static class FluidStack {
        static final FluidStack EMPTY = new FluidStack(null, 0);
        final Fluid fluid;
        final int amount;
        FluidStack(Fluid fluid, int amount) { this.fluid = fluid; this.amount = amount; }
    }
    enum FluidAction {
        SIMULATE, EXECUTE;
        boolean execute() { return this == EXECUTE; }
    }
    static class Handler {
        private ItemStack container;
        private final Cell cell;
        Handler(ItemStack input, Cell cell) { this.container = input; this.cell = cell; }
        /* REAL_DRAIN_METHOD */
        ItemStack getContainer() { return container; }
    }
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        Fluid oil = new Fluid();
        Cell cell = new Cell(oil);
        Handler fullStack = new Handler(new ItemStack(cell, 64), cell);
        check(fullStack.drain(1000, FluidAction.SIMULATE) == FluidStack.EMPTY,
            "a full stack must not simulate a destructive drain");
        check(fullStack.drain(1000, FluidAction.EXECUTE) == FluidStack.EMPTY,
            "a full stack must not execute a destructive drain");
        check(fullStack.getContainer().getItem() == cell && fullStack.getContainer().getCount() == 64,
            "stacked filled cells must be preserved exactly");

        Handler twoCells = new Handler(new ItemStack(cell, 2), cell);
        check(twoCells.drain(1000, FluidAction.EXECUTE) == FluidStack.EMPTY,
            "two filled cells must not lose one empty shell or the remaining cell");
        check(twoCells.getContainer().getCount() == 2,
            "two-cell input must be unchanged");

        Handler single = new Handler(new ItemStack(cell), cell);
        check(single.drain(999, FluidAction.EXECUTE) == FluidStack.EMPTY,
            "partial-bucket requests must not consume the cell");
        FluidStack simulated = single.drain(1000, FluidAction.SIMULATE);
        check(simulated.amount == 1000 && simulated.fluid == oil,
            "simulation must represent exactly one bucket of the correct fluid");
        check(single.getContainer().getItem() == cell,
            "simulation must not mutate the container");
        FluidStack extracted = single.drain(1000, FluidAction.EXECUTE);
        check(extracted.amount == 1000 && extracted.fluid == oil,
            "single-cell drain must extract one correct bucket");
        check(single.getContainer().getItem() == IC2Items.CELL_EMPTY &&
            single.getContainer().getCount() == 1,
            "single-cell drain must return exactly one empty IC2 cell");
    }
}
""".replace("/* REAL_DRAIN_METHOD */", method)
        with tempfile.TemporaryDirectory(prefix="bcce-ic2-cells-") as tmp:
            java = Path(tmp) / "Ic2FluidCellStackProbe.java"
            java.write_text(probe, encoding="utf-8")
            subprocess.run(["javac", str(java)], check=True, capture_output=True, text=True)
            subprocess.run(["java", "-cp", tmp, "Ic2FluidCellStackProbe"],
                           check=True, capture_output=True, text=True)
