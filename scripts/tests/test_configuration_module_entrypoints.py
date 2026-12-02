"""Every declared BuildCraft mod-list entry opens the common configuration editor."""
import json
from pathlib import Path
import re
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_lookup import read_materialized_java, resolve_target_source
from target_matrix import load_targets

MODULES = {
    'buildcraftlib': 'lib/BCLib',
    'buildcraftcore': 'core/BCCore',
    'buildcraftbuilders': 'builders/BCBuilders',
    'buildcraftfactory': 'factory/BCFactory',
    'buildcraftrobotics': 'robotics/BCRobotics',
    'buildcraftenergy': 'energy/BCEnergy',
    'buildcraftsilicon': 'silicon/BCSilicon',
    'buildcrafttransport': 'transport/BCTransport',
    'buildcraftcompat': 'compat/BuildCraftCompat',
}


def java(target, path):
    return read_materialized_java(target, f'src/main/java/buildcraft/{path}.java')


class ConfigurationModuleEntrypointsTest(unittest.TestCase):
    def test_native_modules_register_exactly_once(self):
        for target in load_targets():
            if target.loader == 'fabric':
                continue
            manifest = 'mods.toml' if target.loader == 'forge' else 'neoforge.mods.toml'
            metadata = resolve_target_source(target.id, f'src/main/resources/META-INF/{manifest}')
            ids = re.findall(r'\[\[mods\]\]\s*modId\s*=\s*"([^"]+)"', metadata.read_text(encoding='utf-8'))
            with self.subTest(target=target.id):
                self.assertCountEqual(ids, MODULES.keys())
            for mod_id, path in MODULES.items():
                with self.subTest(target=target.id, module=mod_id):
                    code = java(target.id, path)
                    ctor = path.rsplit('/', 1)[1]
                    self.assertRegex(code, rf'@Mod\({ctor}\.MODID\)')
                    self.assertRegex(code, rf'\bMODID\s*=\s*"{mod_id}"')
                    constructor = re.search(rf'public {ctor}\(([^)]*)\)\s*\{{', code)
                    self.assertIsNotNone(constructor)
                    arg = '' if target.loader == 'forge' else 'modContainer'
                    if arg:
                        self.assertRegex(constructor[1], r'\bModContainer\s+modContainer\b')
                    registration = f'ConfigScreenRegistration.register({arg});'
                    self.assertEqual(code.count('ConfigScreenRegistration.register('), 1)
                    # Registration must occur during the module's own construction,
                    # not a later event with a potentially unrelated Forge context.
                    after = code[constructor.end():]
                    next_member = re.search(r'\n    (?:public|private|protected)\s', after)
                    body = after[:next_member.start()] if next_member else after
                    self.assertIn(registration, body)

    def test_native_factory_is_client_only_and_common(self):
        for target in load_targets():
            if target.loader == 'fabric':
                continue
            with self.subTest(target=target.id):
                code = java(target.id, 'lib/platform/config/ConfigScreenRegistration')
                self.assertIn('Dist.CLIENT', code)
                self.assertIn('private static final class Client', code)
                self.assertIn('registerExtensionPoint(', code)
                outer, inner = code.split('private static final class Client', 1)
                self.assertNotIn('BuildCraftConfigurationScreen', outer)
                self.assertNotIn('registerExtensionPoint(', outer)
                self.assertIn('Client.register(', outer)
                if target.loader == 'forge':
                    self.assertIn('ModLoadingContext.get().registerExtensionPoint(', inner)
                    self.assertIn('ConfigScreenHandler.ConfigScreenFactory.class', inner)
                    self.assertIn('BuildCraftConfigurationScreen::new', inner)
                else:
                    self.assertIn('container.registerExtensionPoint(', inner)
                    self.assertIn('IConfigScreenFactory.class', inner)
                    self.assertIn('new buildcraft.lib.client.config.BuildCraftConfigurationScreen(parent)', inner)

    def test_fabric_single_mod_entrypoint(self):
        for target in load_targets():
            if target.loader != 'fabric':
                continue
            with self.subTest(target=target.id):
                manifest = resolve_target_source(target.id, 'src/main/resources/fabric.mod.json')
                data = json.loads(manifest.read_text(encoding='utf-8'))
                self.assertEqual(data['id'], 'buildcraftlib')
                self.assertCountEqual([data['id'], *data['provides']], MODULES.keys())
                self.assertIn('buildcraft.fabric.BuildCraftModMenu', data['entrypoints']['modmenu'])
                self.assertNotIn('modmenu', data.get('depends', {}))
                self.assertIn('BuildCraftConfigurationScreen::new', java(target.id, 'fabric/BuildCraftModMenu'))


if __name__ == '__main__':
    unittest.main()
