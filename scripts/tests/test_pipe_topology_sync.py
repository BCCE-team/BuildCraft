"""Source-selection regression for pipe topology sync on every maintained target."""
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import load_properties, target_layout
from source_layout import resolve_effective_source

PIPE = 'src/main/java/buildcraft/transport/pipe/Pipe.java'
HOLDER = 'src/main/java/buildcraft/transport/tile/TilePipeHolder.java'


class PipeTopologySyncTests(unittest.TestCase):
    def test_all_targets_separate_topology_invalidation_from_sync(self):
        props = load_properties()
        for target in props['targets'].split(','):
            with self.subTest(target=target):
                layout = target_layout(target, props)
                pipe = resolve_effective_source(layout, props, PIPE).read_text(encoding='utf-8')
                holder = resolve_effective_source(layout, props, HOLDER).read_text(encoding='utf-8')
                scan = pipe.split('private void updateConnections() {', 1)[1].split('// API2 pipe runtime surface', 1)[0]
                self.assertIn('boolean topologyChanged = !old.equals(connected) || !oldTypes.equals(types);', scan)
                self.assertIn('if (topologyChanged || connectionSyncPending) {', scan)
                self.assertEqual(scan.count('scheduleNetworkUpdate(PipeMessageReceiver.BEHAVIOUR)'), 1)
                self.assertIn('connectionSyncPending = false;', scan)
                self.assertNotIn('syncRequested', scan)
                self.assertIn('private boolean connectionSyncPending = true;', pipe)
                self.assertIn('public void onLoad() {\n        connectionSyncPending = true;', pipe)
                self.assertIn('if (this.colour != colour) connectionSyncPending = true;', pipe)
                self.assertIn('behaviour.rotate(rot);\n        connectionSyncPending = true;\n        markForUpdate();', pipe)
                # Fabric's ordinary block callbacks must not be suppressed. Legacy Forge's
                # data-change hook is already empty. Only NeoForge needs the save-event filter.
                filter_guard = 'level.getBlockEntity(neighbour) instanceof TilePipeHolder'
                if layout.platform == 'neoforge':
                    ordinary = holder.split('public void neighbourBlockChanged(', 1)[1].split('public void onNeighbourBlockChanged(', 1)[0]
                    data_change = holder.split('public void onNeighbourBlockChanged(', 1)[1].split('private void markPipeTopologyDirty()', 1)[0]
                    self.assertIn('markPipeTopologyDirty();', ordinary)
                    self.assertNotIn(filter_guard, ordinary)
                    self.assertIn('super.onNeighbourBlockChanged(state, neighbour);', data_change)
                    self.assertIn(filter_guard, data_change)
                    self.assertIn('markPipeTopologyDirty();', data_change)
                else:
                    self.assertNotIn(filter_guard, holder)


if __name__ == '__main__':
    unittest.main()
