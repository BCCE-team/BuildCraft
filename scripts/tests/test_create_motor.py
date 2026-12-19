"""Executable balance/animation fixture; no Minecraft dependencies."""
import json
import pathlib
import subprocess
import sys
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
from materialize_project import _forge_build_gradle, _neoforge_build_gradle
from source_config import load_properties, target_layout
from source_layout import effective_source_files, materialize_source_file

BALANCE = ROOT / "source-shared/src/main/java/buildcraft/energy/create/MotorBalance.java"
ENGINE = ROOT / "source-shared/src/main/java/buildcraft/lib/engine"
TARGETS = ("1.19.2-forge", "1.20.1-forge", "1.21.1-neoforge")
ASSETS = "src/main/resources/assets/buildcraftenergy"
DATA = "src/main/resources/data/buildcraftenergy"
JAVA = "src/main/java/buildcraft/energy/create"

class CreateMotorTests(unittest.TestCase):
    def test_java_balance_and_animation(self):
        fixture = """
import buildcraft.energy.create.MotorBalance;
import buildcraft.lib.engine.ClientEngineStroke;
public class MotorFixture {
    static void check(boolean condition) { if (!condition) throw new AssertionError(); }
    public static void main(String[] args) {
        int[] speeds = {16,32,64,128};
        for (int i=0; i<speeds.length; i++) {
            int rpm = speeds[i];
            long cost = MotorBalance.cost(rpm);
            check(cost == (2L << i) * MotorBalance.MICRO);
            check(MotorBalance.nextRpm(rpm) == speeds[(i+1)%4]);
            check(MotorBalance.canRun(cost, rpm, true, true));
            check(!MotorBalance.canRun(cost-1, rpm, true, true));
            check(!MotorBalance.canRun(cost*10-1, rpm, false, true));
            check(MotorBalance.canRun(cost*10, rpm, false, true));
            check(!MotorBalance.canRun(MotorBalance.BUFFER, rpm, true, false));
            check(MotorBalance.STRESS_PER_RPM*rpm == 128 * (cost/MotorBalance.MICRO));
            long stored = MotorBalance.BUFFER, paid = 0;
            while (MotorBalance.canRun(stored, rpm, true, true)) { stored -= cost; paid += cost; }
            check(stored >= 0 && stored < cost && paid + stored == MotorBalance.BUFFER);
            check(MotorBalance.shaftStep(-rpm) == -MotorBalance.shaftStep(rpm));
            check(MotorBalance.pistonStep(-rpm) == MotorBalance.pistonStep(rpm));
        }
        check(MotorBalance.pistonStep(0) == 0);
        check(MotorBalance.pistonStep(128) == MotorBalance.pistonStep(256));
        check(MotorBalance.pistonStep(256)*20 == 1.25f);
        ClientEngineStroke stroke = new ClientEngineStroke();
        float speed = MotorBalance.pistonStep(128);
        for (int tick = 0; tick < 8; tick++) {
            stroke.tick(speed);
            check(stroke.offset(1) > stroke.offset(0));
            check(stroke.offset(1) <= 8f / 16);
        }
        check(stroke.offset(1) > 7.9f / 16);
        for (int tick = 0; tick < 8; tick++) {
            stroke.tick(0); // BC8 returns smoothly to its bottom when stopped.
            check(stroke.offset(1) <= stroke.offset(0));
            check(stroke.offset(.5f) >= 0);
        }
        check(stroke.offset(1) == 0);
        // No jump through the other end of the stroke at the cycle seam.
        stroke = new ClientEngineStroke();
        for (int tick = 0; tick < 16; tick++) stroke.tick(speed);
        check(stroke.offset(0) > stroke.offset(.5f) && stroke.offset(.5f) > stroke.offset(1));
        check(stroke.offset(1) == 0);
        stroke.tick(speed);
        check(stroke.offset(1) == 0); // the native one-tick reset
        stroke.tick(speed);
        check(stroke.offset(1) > 0);
        check(MotorBalance.wrap(-1,360) == 359);
        check(MotorBalance.wrap(361,360) == 1);
    }
}
"""
        with tempfile.TemporaryDirectory() as td:
            fixture_path = pathlib.Path(td) / "MotorFixture.java"
            fixture_path.write_text(fixture)
            subprocess.run([
                "javac", "--release", "17", "-d", td, str(BALANCE),
                str(ENGINE / "ClientPistonAnimation.java"), str(ENGINE / "ClientEngineStroke.java"), str(fixture_path),
            ], check=True)
            subprocess.run(["java", "-cp", td, "MotorFixture"], check=True)

    def test_model_and_assets(self):
        properties = load_properties()
        visuals = {}
        for target in TARGETS:
            with self.subTest(target=target):
                paths = effective_source_files(target_layout(target, properties), properties)
                models = [f"{ASSETS}/models/block/engine_create/{part}.json" for part in ("base", "shaft")]
                models.append(f"{ASSETS}/models/item/engine_create.json")
                visuals[target] = tuple(paths[path] for path in models)
                for path in models:
                    model = json.loads(paths[path].read_text())
                    for texture in model["textures"].values():
                        if texture.startswith("#"):
                            self.assertIn(texture[1:], model["textures"])
                            continue
                        namespace, relative = texture.split(":")
                        # Motor-private sprites are discovered through block/. The stock BC8
                        # engine uses its already registered sprites from the native engine atlas.
                        self.assertIn(namespace, ("buildcraftenergy", "buildcraftcore", "buildcraftlib"))
                        self.assertTrue(relative.startswith("block/engine_create/" if namespace == "buildcraftenergy" else "blocks/engine/"), texture)
                        png = paths[f"src/main/resources/assets/{namespace}/textures/{relative}.png"]
                        self.assertTrue(png.read_bytes().startswith(b"\x89PNG\r\n\x1a\n"))
                    for element in model["elements"]:
                        self.assertTrue(all(0 <= n <= 16 for n in element["from"] + element["to"]))
                base = json.loads(paths[models[0]].read_text())
                self.assertEqual(base["elements"][0]["to"], [16, 4, 16])
                self.assertEqual(base["elements"][1]["to"], [12, 13, 12])
                selection = paths[f"{JAVA}/CreateMotorRegistration.java"].read_text()
                self.assertIn("Block.box(4, 4, 4, 12, 13, 12), Block.box(6, 13, 6, 10, 16, 10)", selection)
                self.assertIn("Block.box(4, 3, 4, 12, 12, 12), Block.box(6, 0, 6, 10, 3, 10)", selection)
                self.assertIn('motorData.putDouble("MotorHeat", tag.getDouble("MotorHeat"))', selection)
                self.assertEqual(base["textures"]["back"], "buildcraftcore:blocks/engine/wood/back")
                self.assertEqual(base["textures"]["side"], "buildcraftcore:blocks/engine/wood/side")
                renderer = paths[f"{JAVA}/CreateMotorRenderer.java"].read_text()
                self.assertIn("visual != null && CreateMotorRegistration.available()", renderer)
                self.assertIn("CreateMotorShaftRender.render(tile, facing, nativeModel, pose, buffers, light)", renderer)
                self.assertIn('"create", "block/shaft_half"', renderer)
                self.assertIn("if (CreateMotorRegistration.available()) event.register(CREATE_SHAFT)", renderer)
                self.assertIn("if (!nativeShaft)", renderer)
                self.assertIn("RenderEngine_BC8.renderShortRedstoneHead", renderer)
                self.assertIn("motor.heatStage()", renderer)
                stock_renderer = paths["src/main/java/buildcraft/core/client/render/RenderEngine_BC8.java"].read_text()
                self.assertIn("renderAssembly(REDSTONE_BACK, REDSTONE_SIDE", stock_renderer)
                self.assertIn("matrix.scale(1, .75f, 1)", stock_renderer)
                states = json.loads(paths[f"{ASSETS}/blockstates/engine_create.json"].read_text())["variants"]
                self.assertEqual(set(states), {"facing=" + d for d in ("up", "down", "north", "south", "west", "east")})
                self.assertEqual(paths[f"{JAVA}/MotorBalance.java"], BALANCE)
                for unit in ("BlockCreateMotor", "TileCreateMotor", "CreateMotorRenderer", "CreateMotorRegistration"):
                    self.assertIn(f"{JAVA}/{unit}.java", paths)
                forge = target.endswith("-forge")
                recipe_dir = "recipes" if forge else "recipe"
                recipe = json.loads(paths[f"{DATA}/{recipe_dir}/engine_create.json"].read_text())
                if forge:
                    self.assertEqual(recipe["type"], "forge:conditional")
                    self.assertTrue(recipe["recipes"][0]["conditions"])
                    recipe = recipe["recipes"][0]["recipe"]
                else:
                    self.assertTrue(recipe["neoforge:conditions"])
                self.assertEqual(recipe["result"]["item" if forge else "id"], "buildcraftenergy:engine_create")
                tags = "tags/blocks" if forge else "tags/block"
                for resource in (f"create/{tags}/non_movable.json", f"minecraft/{tags}/mineable/pickaxe.json"):
                    tag = json.loads(paths["src/main/resources/data/" + resource].read_text())
                    self.assertIn("buildcraftenergy:engine_create", tag["values"])
        self.assertEqual(len(set(visuals.values())), 1, "all motor renderers must share one set of model resources")

    def test_forge_motor_registrations_survive_effective_source_layering(self):
        properties = load_properties()
        registry_path = "src/main/java/buildcraft/energy/BCEnergyBlocks.java"
        for target in ("1.19.2-forge", "1.20.1-forge"):
            with self.subTest(target=target):
                paths = effective_source_files(target_layout(target, properties), properties)
                registry = paths[registry_path].read_text()
                self.assertRegex(registry, r'CREATE_MOTOR\s*=\s*BLOCKS\.register\(\s*"engine_create"')
                self.assertRegex(registry, r'CREATE_MOTOR_ITEM\s*=\s*BCEnergy\.ITEMS\.register\(\s*"engine_create"')
                self.assertRegex(registry, r'CREATE_MOTOR_TILE\s*=\s*BLOCK_ENTITYS\.register\(\s*"entity_engine_create"')
                self.assertIn("CreateMotorRegistration::tile, CREATE_MOTOR.get()", registry)
                self.assertIn("BLOCK_ENTITYS.register(bus)", registry)
                for unit in ("BlockCreateMotor", "CreateMotorFactory", "CreateMotorRegistration"):
                    self.assertIn("BCEnergyBlocks.CREATE_MOTOR_TILE.get()", paths[f"{JAVA}/{unit}.java"].read_text())

    def test_shaft_phase_follows_the_connected_create_output(self):
        properties = load_properties()
        with tempfile.TemporaryDirectory() as directory:
            for target in TARGETS:
                with self.subTest(target=target):
                    layout = target_layout(target, properties)
                    paths = effective_source_files(layout, properties)
                    tile_path = f"{JAVA}/TileCreateMotor.java"
                    tile = paths[tile_path].read_text()
                    self.assertNotIn("shaftPhase", tile)
                    self.assertIn("MotorBalance.pistonStep(rpm)", tile)
                    relative = f"{JAVA}/CreateMotorShaftRender.java"
                    output = pathlib.Path(directory) / f"{target}.java"
                    materialize_source_file(layout, properties, relative, paths[relative], output)
                    shaft = output.read_text()
                    baker = ".standardModelRender(" if target.startswith("1.19.2") else ".createForBlock("
                    self.assertIn(baker + "baked, key.state(), orientHalfShaft(output)", shaft)
                    self.assertIn("CACHE.get(SHAFT, key", shaft)
                    self.assertIn("KineticBlockEntityRenderer.renderRotatingBuffer(shaft, model, pose,", shaft)
                    self.assertIn("level.hasChunkAt(neighborPos)", shaft)
                    self.assertIn("hasShaftTowards(level, neighborPos, neighbor, output.getOpposite())", shaft)
                    self.assertIn("light = LevelRenderer.getLightColor(level, neighborPos)", shaft)
                    self.assertIn("XP.rotationDegrees(-90)", shaft)

    def test_jade_motor_hook_is_optional_and_target_bound(self):
        properties = load_properties()
        plugin = "src/main/java/buildcraft/compat/jade/BuildCraftJadePlugin.java"
        for target in (*TARGETS, "1.20.1-fabric", "1.21.1-fabric", "1.21.11-neoforge", "26.4.1-neoforge"):
            with self.subTest(target=target):
                paths = effective_source_files(target_layout(target, properties), properties)
                if target not in TARGETS:
                    if plugin in paths:
                        self.assertNotIn("CreateMotorJade", paths[plugin].read_text())
                    continue
                jade = paths[plugin].read_text()
                self.assertIn("if (CreateMotorRegistration.available()) CreateMotorJade.register(registration);", jade)
                self.assertIn("if (CreateMotorRegistration.available()) CreateMotorJade.registerClient(registration);", jade)
                self.assertIn("mjEnergyTag(motor.storedMj(), MotorBalance.BUFFER)", jade)
                self.assertIn('tag.putDouble("Heat", motor.heatCelsius())', jade)
                self.assertIn('tag.putInt("GeneratedRpm", rpm)', jade)

    def test_untargeted_builds_do_not_register_motor(self):
        properties = load_properties()
        for target in ("1.20.1-fabric", "1.21.1-fabric", "1.21.11-neoforge", "26.4.1-neoforge"):
            with self.subTest(target=target):
                paths = effective_source_files(target_layout(target, properties), properties)
                self.assertNotIn(f"{JAVA}/CreateMotorRegistration.java", paths)
                self.assertNotIn(f"{DATA}/recipe/engine_create.json", paths)
                self.assertNotIn(f"{DATA}/recipes/engine_create.json", paths)
                self.assertNotIn(f"target.{target}.deps.create_motor", properties)

    def test_standalone_exports_enable_only_targeted_development_runtimes(self):
        properties = load_properties()
        for target in (*TARGETS, "1.21.11-neoforge"):
            with self.subTest(target=target):
                render = _forge_build_gradle if target.endswith("-forge") else _neoforge_build_gradle
                gradle = render(properties, target)
                if target not in TARGETS:
                    self.assertNotIn("createMotorDevRuntime", gradle)
                    continue
                pin = properties[f"target.{target}.deps.create_motor"]
                notation = f"fg.deobf('{pin}')" if target.endswith("-forge") else f"'{pin}'"
                runtime = "runtimeOnly" if target.endswith("-forge") else "localRuntime"
                self.assertIn(f"compileOnly({notation})", gradle)
                self.assertIn(f"if (createMotorDevRuntime) {runtime}({notation})", gradle)
                self.assertIn("use_production_jar_runtime", gradle)
                self.assertIn("enable_create_runtime", gradle)
                self.assertIn("!gameTestRunRequested", gradle)
                self.assertNotIn(f"jarJar({notation})", gradle)


if __name__ == "__main__":
    unittest.main()
