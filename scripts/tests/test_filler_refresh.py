"""Filler manual recheck: cooldown boundary and source wiring, not Minecraft runtime acceptance."""
from pathlib import Path
import json
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
JAVA = 'src/main/java/buildcraft/'
TILE_OWNERS = ('source-platforms/forge', 'source-platforms/neoforge',
               'source-family-platforms/old/fabric', 'source-family-platforms/26.X/fabric',
               'source-downports/1.21.X/1.21.1/fabric')

class FillerRefresh(unittest.TestCase):
    def test_exact_cooldown_and_persistence(self):
        cooldown = ROOT / ('source-shared/' + JAVA + 'builders/tile/FillerRefreshCooldown.java')
        probe = """import buildcraft.builders.tile.FillerRefreshCooldown;
public class RefreshProbe {
    static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) {
        for (long start : new long[]{0L, 123L, 2147483648L, 100000000000L}) {
            FillerRefreshCooldown a = new FillerRefreshCooldown();
            check(a.remainingSeconds(start) == 0);
            check(a.tryStart(start));
            for (int tick = 0; tick < 300; tick++) {
                check(a.remainingSeconds(start + tick) == (300 - tick + 19) / 20);
                for (int click = 0; click < 20; click++) check(!a.tryStart(start + tick));
                check(a.deadline() == start + 300);
            }
            FillerRefreshCooldown restored = new FillerRefreshCooldown();
            restored.restore(a.deadline());
            check(!restored.tryStart(start + 299));
            check(restored.remainingSeconds(start + 299) == 1);
            check(restored.remainingSeconds(start + 300) == 0);
            check(restored.tryStart(start + 300));
            check(restored.remainingSeconds(start + 300) == 15);
            check(a.remainingSeconds(start + 500) == 0);
            check(a.tryStart(start + 500));
        }
        System.out.println("Cooldown boundary, spam and reload passed");
    }
}
"""
        with tempfile.TemporaryDirectory() as tmp:
            probe_file = Path(tmp) / 'RefreshProbe.java'
            probe_file.write_text(probe, encoding='utf-8')
            subprocess.run(['javac', '-d', tmp, str(cooldown), str(probe_file)], check=True)
            subprocess.run(['java', '-cp', tmp, 'RefreshProbe'], check=True)

    def test_tile_guard_and_persistence(self):
        for owner in TILE_OWNERS:
            with self.subTest(owner=owner):
                src = (ROOT / owner / (JAVA + 'builders/tile/TileFiller.java')).read_text(encoding='utf-8')
                self.assertIn('private final FillerRefreshCooldown refreshCooldown', src)
                self.assertIn('refreshCooldown.restore(', src)
                self.assertIn('"refreshReadyAt", refreshCooldown.deadline()', src)
                method = src.split('public boolean requestRefresh()', 1)[1].split('public boolean isFinished()', 1)[0]
                self.assertIn('getRefreshState() != 0', method)
                self.assertIn('level instanceof net.minecraft.server.level.ServerLevel', method)
                self.assertLess(method.index('refreshCooldown.tryStart('), method.index('forceRecheckCurrentTask()'))
                self.assertIn('finished = false;', method)
                self.assertIn('setChanged();', method)
                self.assertNotIn('updateBuildingInfo()', method)

    def test_menu_and_gui_wiring(self):
        for family in ('old', '1.21.X'):
            src = (ROOT / ('source-families/' + family) / (JAVA + 'builders/menu/ContainerFiller.java')).read_text(encoding='utf-8')
            self.assertIn('IDS.makeChild("filler")', src)
            self.assertIn('addDataSlot(refreshState);', src)
            self.assertIn('return tile == null ? -1 : tile.getRefreshState();', src)
            self.assertIn('ctx.player() == getPlayer()', src)
            self.assertIn('buffer.readableBytes() == 0', src)
            self.assertIn('stillValid(getPlayer())', src)
            self.assertIn('tile.requestRefresh();', src)
        for family in ('old', '1.21.X', '26.X'):
            src = (ROOT / ('source-families/' + family) / (JAVA + 'builders/gui/GuiFiller.java')).read_text(encoding='utf-8')
            self.assertLess(src.index('preLoad(jsonGui);'), src.index('jsonGui.load();'))
            self.assertLess(src.index('jsonGui.load();'), src.index('new FillerRefreshButton(jsonGui, container)'))
            self.assertIn('FillerRefreshButton.register(json, container);', src)
            self.assertIn('refreshButton.tick();', src)
        helper = (ROOT / ('source-shared/' + JAVA + 'builders/gui/FillerRefreshButton.java')).read_text(encoding='utf-8')
        self.assertIn('button.enabled && button.visible', helper)
        self.assertIn('container.canRequestRefresh()', helper)
        self.assertIn('container.tickRefreshRequest()', helper)

    def test_atlas_coordinates(self):
        base = ROOT / 'source-shared/src/main/resources/assets/buildcraftbuilders/gui'
        gui = json.loads((base / 'filler.json').read_text(encoding='utf-8'))
        button = gui['elements']['button_refresh']
        self.assertEqual(button['texture'], 'buildcraftbuilders:gui/filler_buttons')
        self.assertEqual(button['texture_size'], 64)
        self.assertEqual(button['area'], [130, 20, 16, 16])
        self.assertEqual(button['modes']['enabled'], [32, 32])
        self.assertEqual(button['modes']['hovered'], [32, 48])
        self.assertEqual(button['modes']['disabled'], [48, 32])
        self.assertEqual(button['modes']['active_disabled'], [48, 32])
        for name in button['modes']:
            self.assertEqual(button['modes.' + name + '.texture_size'], 64)
        self.assertNotIn('button_refresh', (base / 'filler_base.json').read_text(encoding='utf-8'))
        self.assertNotIn('button_refresh', (base / 'filler_planner.json').read_text(encoding='utf-8'))

if __name__ == '__main__':
    unittest.main()
