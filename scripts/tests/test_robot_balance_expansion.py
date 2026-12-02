"""Balance coverage and panel disable gate in the effective Java sources."""
from pathlib import Path
import sys
import unittest
import re

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import target_ids
from source_lookup import read_materialized_java


class RobotBalanceExpansionTest(unittest.TestCase):
    def test_consumers_across_all_targets(self):
        for target in target_ids():
            with self.subTest(target=target):
                def read(path):
                    return read_materialized_java(target, 'src/main/java/buildcraft/' + path + '.java')
                schema = read('lib/balance/BalanceIni')
                keys = re.findall(r'p\.add\((?:integer|decimal)\(FileKind\.ROBOTS, "robot\.([^"]+)", "([^"]+)"', schema)
                self.assertEqual(len(keys), 80)
                entity = read('robotics/entity/EntityRobot')
                renderer = read('robotics/client/render/RenderRobot')
                item = read('robotics/item/ItemRobot')
                panel = read('robotics/tile/TileRobotProcessor')
                menu = read('robotics/container/ContainerRobotProcessor')
                self.assertIn('new MjBattery(BalanceConfig.robotCapacity())', entity)
                self.assertIn('getEnergyCapacityForRendering()', entity)
                self.assertIn('robot.getEnergyCapacityForRendering()', renderer)
                self.assertIn('getEnergyCapacity(ItemStack stack)', item)
                self.assertIn('"energy_capacity"', item)
                self.assertEqual(panel.count('!BalanceConfig.robotPanelEnabled() || !hasMountedDisk() || isPhysicsOperationPaused()'), 2)
                self.assertIn('requestedPower = 0;\n            stopScheduling();', panel)
                self.assertIn('public boolean hasLinkedRobots()', menu)
                self.assertIn('public boolean hasLinkedStations()', menu)
                self.assertIn('BalanceConfig.robotPlacementCost(', read('builders/snapshot/BlueprintBuilder'))
                self.assertIn('BalanceConfig.robotMovementCost(', read('robotics/scheduler/RobotWorkEnergyPlanner'))
                for cls in ('AIRobotLoadFluids', 'AIRobotUnloadFluids', 'AIRobotPumpBlock', 'AIRobotBreak', 'AIRobotGoto', 'AIRobotSleep'):
                    self.assertIn('BalanceConfig.robotCost(', read('robotics/ai/' + cls))

if __name__ == '__main__':
    unittest.main()
