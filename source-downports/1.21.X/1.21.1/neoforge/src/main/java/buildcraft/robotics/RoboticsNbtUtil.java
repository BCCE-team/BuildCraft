/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.robotics;

import buildcraft.lib.misc.FluidStackUtil;
import buildcraft.lib.nbt.LegacyBlockPosNbt;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.neoforged.neoforge.fluids.FluidStack;

/** NBT compatibility helpers for pre-1.21 BuildCraft robot data. */
public final class RoboticsNbtUtil {
    private RoboticsNbtUtil() {
    }

    public static BlockPos readBlockPos(CompoundTag parent, String key) {
        return NbtUtils.readBlockPos(parent, key)
            .or(() -> LegacyBlockPosNbt.tryReadBlockPos(parent.get(key)))
            .orElse(BlockPos.ZERO);
    }

    /** Reads Forge fluid NBT. The registry argument is retained for call-site compatibility. */
    public static FluidStack readFluidStack(HolderLookup.Provider registries, CompoundTag nbt) {
        return FluidStackUtil.parseOptional(registries, nbt);
    }
}
