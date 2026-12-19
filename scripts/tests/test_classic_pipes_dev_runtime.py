"""Check every dev target, standalone exporter and actual loader-list assertion."""
from pathlib import Path
import shutil
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_ids
from source_lookup import read_materialized_java
from materialize_project import _write_gradle_project
from java_fixture_support import run_java_probe


class ClassicPipesDevRuntimeTests(unittest.TestCase):
    def test_pins_match_supported_targets(self):
        props = load_properties()
        targets = target_ids(props)
        supported = {t for t in targets if not t.startswith(('1.19.2-', '26.3-', '26.4.1-'))}
        self.assertEqual(10, len(supported))
        self.assertEqual('true', props['common.dev_classic_pipes'])
        for target in targets:
            with self.subTest(target=target):
                pin = props.get(f'target.{target}.deps.classic_pipes', '')
                self.assertEqual(target in supported, bool(pin))
                if pin:
                    self.assertRegex(pin, r'^(maven\.modrinth:xX5VOqpH:[A-Za-z0-9]{8}|curse\.maven:classic-pipes-1351745:\d+)$')

    def test_each_loader_uses_native_runtime_and_verification(self):
        common = (ROOT / 'build-logic/common-target.gradle').read_text()
        self.assertIn("!booleanProperty('use_production_jar_runtime', false)", common)
        self.assertIn("classicPipesRuntimeProfile in ['default', 'all']", common)
        for loader, dep in {
            'forge': 'runtimeOnly(fg.deobf(bc.devClassicPipesDependency))',
            'neoforge': 'localRuntime(bc.devClassicPipesDependency)',
            'fabric': 'add(modRuntime, bc.devClassicPipesDependency)',
        }.items():
            with self.subTest(loader=loader):
                text = (ROOT / f'build-logic/loaders/{loader}-target.gradle').read_text()
                self.assertIn(dep, text)
                self.assertEqual(2, text.count('buildcraft.dev.requireClassicPipes'))
                self.assertIn('classic-pipes-dev-runtime.gradle', text)
        verifier = (ROOT / 'build-logic/classic-pipes-dev-runtime.gradle').read_text()
        self.assertIn('configurations.runtimeClasspath.files', verifier)
        self.assertIn('metadata.id == \'classicpipes\'', verifier)
        self.assertIn('META-INF/mods.toml', verifier)
        self.assertIn('META-INF/neoforge.mods.toml', verifier)
        self.assertIn("it.name in ['runClient', 'runServer']", verifier)
        self.assertIn('jars.size() != 1', verifier)

    def test_effective_entrypoints_check_loaded_mod_for_all_targets(self):
        for target in target_ids():
            with self.subTest(target=target):
                text = read_materialized_java(target, 'src/main/java/buildcraft/lib/BCLib.java')
                self.assertEqual(1, text.count('DevRuntimeChecks.verifyClassicPipes('))
                expected = 'FabricLoader.getInstance().isModLoaded(id)' if target.endswith('-fabric') else 'ModList.get().isLoaded(id)'
                self.assertIn(expected, text)

    def test_standalone_exports_copy_runtime_and_include_pins(self):
        props = load_properties()
        for target in target_ids(props):
            if target.endswith('-fabric'):
                continue  # The existing standalone exporter supports Forge/NeoForge.
            with self.subTest(target=target), tempfile.TemporaryDirectory() as tmp:
                directory = Path(tmp)
                _write_gradle_project(directory, props, target)
                build = (directory / 'build.gradle').read_text()
                pin = props.get(f'target.{target}.deps.classic_pipes', '')
                self.assertIn(f"getOrElse('{pin}').trim()", build)
                self.assertEqual(2, build.count('buildcraft.dev.requireClassicPipes'))
                expected = 'runtimeOnly(fg.deobf(classicPipesDependency))' if target.endswith('-forge') else 'localRuntime(classicPipesDependency)'
                self.assertIn(expected, build)
                if pin.startswith('curse.maven:'):
                    self.assertIn("includeModule 'curse.maven', 'classic-pipes-1351745'", build)
                self.assertIn("apply from: 'classic-pipes-dev-runtime.gradle'", build)
                self.assertEqual((ROOT / 'build-logic/classic-pipes-dev-runtime.gradle').read_bytes(),
                                 (directory / 'classic-pipes-dev-runtime.gradle').read_bytes())

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_actual_dev_runtime_assertion(self):
        rel = 'buildcraft/lib/internal/debug/DevRuntimeChecks.java'
        files = {
            rel: (ROOT / 'source-shared/src/main/java' / rel).read_text(),
            'buildcraft/lib/internal/debug/BCLog.java': '''package buildcraft.lib.internal.debug;
public final class BCLog {
    public static final Logger logger = new Logger();
    public static class Logger { public void info(String text) { System.out.println(text); } }
}''',
            'Probe.java': '''import buildcraft.lib.internal.debug.DevRuntimeChecks;
public class Probe {
    public static void main(String[] args) {
        String key = "buildcraft.dev.requireClassicPipes";
        System.clearProperty(key);
        DevRuntimeChecks.verifyClassicPipes(id -> { throw new AssertionError("production checks loader"); });
        System.setProperty(key, "true");
        try {
            DevRuntimeChecks.verifyClassicPipes(id -> false);
            throw new AssertionError("missing mod was accepted");
        } catch (IllegalStateException expected) {
            if (!expected.getMessage().contains("classicpipes")) throw expected;
        }
        DevRuntimeChecks.verifyClassicPipes("classicpipes"::equals);
        System.setProperty(key, "false");
        DevRuntimeChecks.verifyClassicPipes(id -> { throw new AssertionError("disabled checks loader"); });
        System.out.println("dev runtime check OK");
    }
}''',
        }
        output = run_java_probe(files, 'Probe')
        self.assertIn('Classic Pipes dev runtime: classicpipes loaded', output)
        self.assertIn('dev runtime check OK', output)


if __name__ == '__main__':
    unittest.main()
