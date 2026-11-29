/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.robotics;

import buildcraft.lib.misc.BlockUtil;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Resolve the complete adjacent inventory, including combined double chests. */
final class RobotStationInventory {
    private RobotStationInventory() {}

    static Container getNeighbourItemContainer(BlockEntity neighbour) {
        if (neighbour == null) {
            return null;
        }

        // A vanilla double chest is stored as two separate ChestBlockEntity instances. Returning the raw neighbour
        // container exposes only the contacted half, so robots treat a 54-slot chest as a 27-slot chest.
        Container doubleChest = BlockUtil.getCombinedDoubleChestContainer(neighbour);
        if (doubleChest != null) {
            return doubleChest;
        }

        return neighbour instanceof Container container ? container : null;
    }
}
