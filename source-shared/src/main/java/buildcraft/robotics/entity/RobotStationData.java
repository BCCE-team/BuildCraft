/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.robotics.entity;

import javax.annotation.Nullable;
//? if >=1.21.11 {
/*?
import buildcraft.lib.compat.NbtCompat;
?*/
//?}
import buildcraft.lib.internal.core.BlockIndex;
import buildcraft.robotics.internal.legacy.robots.DockingStation;
import buildcraft.robotics.internal.legacy.robots.IRobotRegistry;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;

/** Shared station lookup, defensive coordinate copies and persisted station identifiers. */
final class RobotStationData {
    private RobotStationData() {}

    @Nullable
    static DockingStation getStation(@Nullable IRobotRegistry registry, @Nullable BlockIndex index,
                                             @Nullable Direction side) {
        if (registry == null || index == null) {
            return null;
        }
        return registry.getStation(index.toBlockPos(), side);
    }

    @Nullable
    static BlockIndex copyIndex(@Nullable BlockIndex index) {
        return index == null ? null : new BlockIndex(index.x, index.y, index.z);
    }

    static CompoundTag writeStation(BlockIndex index, @Nullable Direction side) {
        CompoundTag tag = new CompoundTag();
        CompoundTag indexTag = new CompoundTag();
        index.writeTo(indexTag);
        tag.put("index", indexTag);
        tag.putByte("side", (byte) (side == null ? -1 : side.ordinal()));
        return tag;
    }

    @Nullable
    static Direction readSide(CompoundTag tag) {
        //? if <1.21.11 {
        int sideId = tag.getByte("side");
        //?} else {
        /*?
        int sideId = NbtCompat.getByte(tag, "side");
        ?*/
        //?}
        return sideId >= 0 && sideId < Direction.values().length ? Direction.values()[sideId] : null;
    }
}
