"""Catch missing mandatory Gradle target properties before launching Gradle."""
from pathlib import Path
import re
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import COMMON_PROPERTIES, TARGETS_PROPERTIES, read_properties


class RequiredTargetPropertiesTests(unittest.TestCase):
    def test_26x_gradle_required_properties(self):
        props = read_properties(COMMON_PROPERTIES) | read_properties(TARGETS_PROPERTIES)
        common = (ROOT / 'build-logic/common-target.gradle').read_text(encoding='utf-8')
        for target in props['targets'].split(','):
            if props[f'target.{target}.build.generation'] != '26.X':
                continue
            loader = target.rsplit('-', 1)[1]
            adapter = (ROOT / f'build-logic/loaders/{loader}-target.gradle').read_text(encoding='utf-8')
            # Include literal calls as well as the REI dependency loop using a variable key.
            keys = set(re.findall(r"requiredProperty\('([^']+)'\)", common + '\n' + adapter))
            keys.update(('deps.rei', 'deps.rei_architectury', 'deps.rei_cloth'))
            # The NeoForge loader reads the Ponder API pin only for targets that
            # declare a Create motor dependency (not for the 26.x targets).
            if not props.get(f'target.{target}.deps.create_motor', '').strip():
                keys.discard('deps.create_motor_ponder')
            for key in sorted(keys):
                with self.subTest(target=target, key=key):
                    self.assertTrue(props.get(f'target.{target}.{key}', props.get(f'common.{key}', '')).strip(),
                                    f'{target}: missing mandatory Gradle property {key}')

    def test_264_previous_viewers_are_not_runtime_dependencies(self):
        props = read_properties(TARGETS_PROPERTIES)
        for loader in ('fabric', 'neoforge'):
            target = f'target.26.4.1-{loader}.'
            for viewer in ('rei', 'emi'):
                with self.subTest(loader=loader, viewer=viewer):
                    self.assertTrue(props[target + f'deps.{viewer}'])
                    self.assertEqual(props[target + f'compat.{viewer}.runtime.enabled'], 'false')


if __name__ == '__main__':
    unittest.main()
