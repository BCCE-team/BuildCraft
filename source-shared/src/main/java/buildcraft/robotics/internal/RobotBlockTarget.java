/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.robotics.internal;

import buildcraft.lib.internal.core.BlockIndex;
import buildcraft.robotics.internal.legacy.robots.EntityRobotBase;
import buildcraft.robotics.internal.legacy.robots.ResourceIdBlock;
import net.minecraft.nbt.CompoundTag;

/** Shared operations on a board's existing block target; the board still owns its state. */
public final class RobotBlockTarget {
    private RobotBlockTarget() { }

    public static void write(CompoundTag nbt, BlockIndex blockFound) {
        write(nbt, "blockFound", blockFound);
    }

    public static void write(CompoundTag nbt, String key, BlockIndex blockFound) {
        if (blockFound != null) {
            CompoundTag tag = new CompoundTag();
            blockFound.writeTo(tag);
            nbt.put(key, tag);
        }
    }

    public static void releaseReservation(EntityRobotBase robot, BlockIndex blockFound) {
        if (robot.getRegistry() != null) {
            robot.getRegistry().release(new ResourceIdBlock(blockFound));
        }
    }
}
