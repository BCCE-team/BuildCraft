#!/usr/bin/env python3
"""Guard shared gameplay, serialization, geometry and UI source ownership.

The syntax check parses actual materialized Java, not the conditional templates.
It is not a dependency-resolved Minecraft compilation.
"""
from pathlib import Path
import shutil
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_ids
from source_lookup import read_materialized_java, resolve_target_source
from minecraft_compat_fixture import parse_sources

PROMOTED = (
    'buildcraft/factory/gui/GuiChute.java',
    'buildcraft/lib/block/VanillaRotationHandlers.java',
    'buildcraft/lib/client/guide/GuidePageStore.java',
    'buildcraft/lib/client/model/ModelUtil.java',
    'buildcraft/lib/client/model/json/JsonModel.java',
    'buildcraft/lib/client/model/json/VariablePartCuboidBase.java',
    'buildcraft/lib/client/model/json/VariablePartLed.java',
    'buildcraft/lib/client/render/laser/LaserBoxRenderer.java',
    'buildcraft/lib/gui/Widget_Neptune.java',
    'buildcraft/lib/gui/button/StandardSpriteButtons.java',
    'buildcraft/lib/gui/elem/ToolTip.java',
    'buildcraft/lib/gui/json/ElementTypeButton.java',
    'buildcraft/lib/gui/json/ElementTypeDrawnStack.java',
    'buildcraft/lib/gui/json/ElementTypeLedger.java',
    'buildcraft/lib/gui/json/ElementTypeSprite.java',
    'buildcraft/lib/gui/json/JsonGuiElement.java',
    'buildcraft/lib/gui/json/JsonGuiInfo.java',
    'buildcraft/lib/inventory/filter/ArrayStackFilter.java',
    'buildcraft/lib/item/ItemByEnum.java',
    'buildcraft/lib/misc/data/Box.java',
    'buildcraft/lib/nbt/NbtSquisher.java',
    'buildcraft/lib/net/MessageMarker.java',
    'buildcraft/robotics/ai/AIRobotSearchBlock.java',
    'buildcraft/silicon/gui/LedgerTablePower.java',
    'buildcraft/transport/BCTransportRecipes.java',
)

# Keep the existing native/downport overrides where the API or implementation
# really differs. No full-family copy is allowed for these classes anymore.
REMAINING_OVERRIDES = {
    'buildcraft/lib/block/VanillaRotationHandlers.java': {'1.19.2-forge'},
    'buildcraft/lib/client/model/json/VariablePartLed.java': {
        '1.20.1-fabric', '1.21.1-fabric', '1.21.11-fabric',
        '26.1.2-fabric', '26.2-fabric', '26.3-fabric', '26.4-fabric', '26.4.1-fabric',
    },
    'buildcraft/lib/item/ItemByEnum.java': {'1.21.1-neoforge', '1.21.1-fabric'},
    'buildcraft/silicon/gui/LedgerTablePower.java': {'1.19.2-forge'},
}


class SharedAlgorithmOwnershipTests(unittest.TestCase):
    def test_promoted_sources_have_one_family_independent_owner(self):
        for path in PROMOTED:
            logical = 'src/main/java/' + path
            shared = ROOT / 'source-shared' / logical
            self.assertTrue(shared.is_file(), logical)
            for family in ('old', '1.21.X', '26.X'):
                self.assertFalse((ROOT / 'source-families' / family / logical).exists(), logical)
            for target in target_ids(load_properties()):
                with self.subTest(target=target, path=path):
                    selected = resolve_target_source(target, logical)
                    self.assertTrue(selected.is_file())
                    if target not in REMAINING_OVERRIDES.get(path, set()):
                        self.assertEqual(selected, shared)

    def test_robot_and_nbt_native_calls_are_selected_without_forking_algorithms(self):
        for target in target_ids(load_properties()):
            with self.subTest(target=target):
                search = read_materialized_java(target, 'src/main/java/buildcraft/robotics/ai/AIRobotSearchBlock.java')
                self.assertEqual(search.count('RobotWorldAccess.robotLevel(robot)'), 3)
                self.assertIn('RobotBlockTargetReader.read(nbt, "blockFound")', search)
                self.assertIn('preferredTargets.removeFirst()', search)
                self.assertIn('class CandidateScanner', search)
                self.assertIn('class AreaIterator', search)
                self.assertIn('chunkPos.x()' if target.startswith('26.') else 'chunkPos.x', search)
                nbt = read_materialized_java(target, 'src/main/java/buildcraft/lib/nbt/NbtSquisher.java')
                self.assertEqual(nbt.count('return readVanilla(new DataInputStream(stream));'), 3)
                self.assertEqual(nbt.count('return readVanillaCompressed(stream);'), 3)
                if target.startswith(('1.19.', '1.20.')):
                    self.assertIn('return NbtIo.read(input);', nbt)
                    self.assertIn('return NbtIo.readCompressed(input);', nbt)
                    self.assertNotIn('NbtAccounter', nbt)
                else:
                    self.assertIn('return NbtIo.read(input, NbtAccounter.unlimitedHeap());', nbt)
                    self.assertIn('return NbtIo.readCompressed(input, NbtAccounter.unlimitedHeap());', nbt)

    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_promoted_sources_parse_for_every_target(self):
        with tempfile.TemporaryDirectory(prefix='bc-shared-algorithms-') as tmp:
            legacy, modern = [], []
            for target in target_ids(load_properties()):
                directory = Path(tmp) / target
                (legacy if target.startswith(('1.19.', '1.20.')) else modern).append(directory)
                for path in PROMOTED:
                    output = directory / path
                    output.parent.mkdir(parents=True, exist_ok=True)
                    output.write_text(read_materialized_java(target, 'src/main/java/' + path), encoding='utf-8')
            for roots, release in ((legacy, 17), (modern, 21)):
                result = parse_sources(roots, release=release)
                self.assertEqual(result.count('0 errors (parse only)'), len(roots), result)


if __name__ == '__main__':
    unittest.main()
