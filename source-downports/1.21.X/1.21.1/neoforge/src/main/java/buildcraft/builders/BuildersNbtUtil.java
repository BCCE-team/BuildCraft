/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.builders;

import buildcraft.lib.misc.FluidStackUtil;
import buildcraft.lib.nbt.LegacyBlockPosNbt;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.neoforged.neoforge.fluids.FluidStack;

/** NBT compatibility helpers for pre-1.21 BuildCraft snapshots and world data. */
public final class BuildersNbtUtil {
    private BuildersNbtUtil() {
    }

    public static BlockPos readBlockPos(CompoundTag parent, String key) {
        return NbtUtils.readBlockPos(parent, key)
            .or(() -> LegacyBlockPosNbt.tryReadBlockPos(parent.get(key)))
            .orElse(BlockPos.ZERO);
    }

    public static ListTag writeBlockPosList(Stream<BlockPos> positions) {
        ListTag list = new ListTag();
        positions.map(NbtUtils::writeBlockPos).forEach(list::add);
        return list;
    }

    public static Stream<BlockPos> readBlockPosList(Tag tag) {
        if (!(tag instanceof ListTag list)) {
            return Stream.empty();
        }
        return IntStream.range(0, list.size())
            .mapToObj(list::get)
            .map(LegacyBlockPosNbt::tryReadBlockPos)
            .flatMap(Optional::stream);
    }

    /** Reads Forge fluid NBT. The registry argument is retained for call-site compatibility. */
    public static FluidStack readFluidStack(HolderLookup.Provider registries, CompoundTag nbt) {
        return FluidStackUtil.parseOptional(registries, nbt);
    }
}
