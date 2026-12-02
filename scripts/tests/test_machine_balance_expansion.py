"""Check schema consumers in the effective Java sources, not shadowed copies."""
from pathlib import Path
import re
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_config import target_ids
from source_lookup import read_materialized_java

# Direct balance keys declared for each machine, with the shared/API paths
# checked below. This includes the new settings added after the original INI split.
CLASSES = {
    'buildcraftfactory:pump': ['factory/tile/TilePump'],
    'buildcraftfactory:mining_well': ['factory/tile/TileMiningWell'],
    'buildcraftfactory:distiller': ['factory/tile/TileDistiller', 'factory/tile/TileDistiller_BC8'],
    'buildcraftfactory:heat_exchanger': ['factory/tile/TileHeatExchange'],
    'buildcraftfactory:flood_gate': ['factory/tile/TileFloodGate'],
    'buildcraftfactory:tank': ['factory/tile/TileTank'],
    'buildcraftfactory:chute': ['factory/tile/TileChute'],
    'buildcraftfactory:auto_workbench': ['factory/tile/TileAutoWorkbenchBase'],
    'buildcraftsilicon:laser': ['silicon/tile/TileLaser'],
    'buildcraftsilicon:advanced_crafting_table': ['silicon/tile/TileAdvancedCraftingTable'],
    'buildcraftsilicon:charging_table': ['silicon/tile/TileChargingTable'],
    'buildcraftbuilders:quarry': ['builders/tile/TileQuarry'],
    'buildcraftbuilders:builder': ['builders/tile/TileBuilder', 'builders/snapshot/SnapshotBuilder', 'builders/snapshot/BlueprintBuilder'],
    'buildcraftbuilders:filler': ['builders/tile/TileFiller', 'builders/snapshot/SnapshotBuilder', 'builders/snapshot/FillerTemplateBuilder'],
    'buildcraftrobotics:robot_processor': ['robotics/tile/TileRobotProcessor'],
    'mining': ['lib/misc/BlockUtil'],
}

class MachineBalanceExpansionTest(unittest.TestCase):
    def test_consumers_across_all_targets(self):
        for target in target_ids():
            with self.subTest(target=target):
                def read(path):
                    return read_materialized_java(target, 'src/main/java/buildcraft/' + path + '.java')
                schema = read('lib/balance/BalanceIni')
                keys = re.findall(r'p\.add\((?:integer|decimal)\(FileKind\.MACHINES, "machine\.([^"]+)", "([^"]+)"', schema)
                bridge = read('lib/internal/api/v2/MachineDefinitionLookup')
                self.assertIn('"battery_capacity_mj"', bridge)
                self.assertIn('"max_work_mj_per_tick"', bridge)
                bodies = {path: read(path) for path in set(sum(CLASSES.values(), []))}
                for machine, key in keys:
                    if machine not in CLASSES or key in ('energy_multiplier', 'max_depth'):
                        continue # Existing legacy settings covered by configuration audit.
                    src = '\n'.join(bodies[path] for path in CLASSES[machine])
                    if machine in ('buildcraftfactory:pump', 'buildcraftfactory:mining_well', 'buildcraftfactory:distiller', 'buildcraftbuilders:quarry') and key == 'battery_capacity_mj':
                        self.assertIn('MachineDefinitionLookup.capacityMicroMj(', src, (target,machine,key))
                    elif machine in ('buildcraftfactory:distiller', 'buildcraftbuilders:quarry') and key == 'max_work_mj_per_tick':
                        self.assertIn('MachineDefinitionLookup.maxInputMicroMj(', src, (target,machine,key))
                    elif machine in ('buildcraftfactory:mining_well', 'buildcraftfactory:pump') and key == 'max_work_mj_per_tick':
                        self.assertIn('BalanceConfig.limitWorkPower("'+machine+'"', src, (target,machine,key))
                    else:
                        self.assertIn('"'+key+'"', src, (target,machine,key))
                for machine, cls in [('assembly_table','TileAssemblyTable'), ('integration_table','TileIntegrationTable'), ('programming_table','TileProgrammingTable_Neptune')]:
                    self.assertIn('BalanceConfig.scaleEnergy("buildcraftsilicon:'+machine+'", "energy_cost_multiplier"',read('silicon/tile/'+cls))
                self.assertIn('BalanceConfig.scaleEnergy("buildcraftfactory:distiller", "energy_cost_multiplier"',bodies['factory/tile/TileDistiller'])
                self.assertIn('return "buildcraftbuilders:filler";',bodies['builders/snapshot/FillerTemplateBuilder'])
                self.assertIn('BalanceConfig.machineInt(balanceMachineId(), "progress_per_mj", 2)',bodies['builders/snapshot/SnapshotBuilder'])

if __name__ == '__main__':
    unittest.main()
