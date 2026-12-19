"""Held equipment is part of the read-only cargo snapshot on every target."""
from pathlib import Path
import sys
import unittest

ROOT = Path(__file__).resolve().parents[4]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_lookup import read_materialized_java

TARGETS = ('1.19.2-forge', '1.20.1-forge', '1.21.1-neoforge', '1.21.11-neoforge',
           '26.1.2-neoforge', '26.2-neoforge', '26.3-neoforge', '26.3-fabric')





class HeldCargoTests(unittest.TestCase):
    def test_selected_loaded_robots_send_nonempty_held_stack_before_cargo(self):
        for target in TARGETS:
            with self.subTest(target=target):
                menu = read_materialized_java(target, 'src/main/java/buildcraft/robotics/container/ContainerRobotProcessor.java')
                self.assertIn('import net.minecraft.world.entity.EquipmentSlot;', menu)
                snapshot = menu.split('private void refreshCargoSnapshot() {', 1)[1].split('private void sendCargo(', 1)[0]
                read_hand = 'ItemStack held = robot.getItemBySlot(EquipmentSlot.MAINHAND);'
                copy_hand = 'if (!held.isEmpty()) current.add(new CargoEntry(held.copy(), "", 0, 0));'
                self.assertEqual(snapshot.count(read_hand), 1)
                self.assertIn(copy_hand, snapshot)
                self.assertLess(snapshot.index('!processor.isRobotLinked(robotId)'), snapshot.index(read_hand))
                self.assertLess(snapshot.index('if (robot == null || robot.isRemoved())'), snapshot.index(read_hand))
                self.assertLess(snapshot.index(read_hand), snapshot.index(copy_hand))
                self.assertLess(snapshot.index(copy_hand), snapshot.index('robot.getItem(slot)'))
                self.assertLess(snapshot.index('robot.getItem(slot)'), snapshot.index('robot.getFluidInTank(tank)'))
                self.assertEqual(snapshot.count('if (current.size() >= MAX_CARGO_ENTRIES) break;'), 2)
                self.assertIn('sendCargo(robotId, true, current);', snapshot)
                self.assertNotIn('setItemInUse(', snapshot)
                self.assertNotIn('forceRobotChunk(', snapshot)
                self.assertIn('if (requestedCargoRobotId > 0) refreshCargoSnapshot();', menu)

    def test_actual_hand_is_separate_from_transfer_inventory_and_uses_existing_item_renderer(self):
        for target in TARGETS:
            with self.subTest(target=target):
                robot = read_materialized_java(target, 'src/main/java/buildcraft/robotics/entity/EntityRobot.java')
                gui = read_materialized_java(target, 'src/main/java/buildcraft/robotics/gui/GuiRobotProcessor.java')
                self.assertIn('if (slot == EquipmentSlot.MAINHAND) {\n            return itemInUse;', robot)
                self.assertIn('return inventory.size();', robot)
                self.assertIn('inventory.get(slot)', robot)
                self.assertIn('renderCargoItem(entry.stack(),', gui)
                self.assertIn('processorMenu.getCargo()', gui)
                self.assertRegex(gui, r'renderTooltip\([^;]*cargoItem, mouseX, mouseY\);')
                self.assertIn('cargoOffset', gui)


if __name__ == '__main__':
    unittest.main()
