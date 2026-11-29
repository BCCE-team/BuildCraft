/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.lib.nbt;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.Tag;
//? if >=1.21.11 {
/*?
import buildcraft.lib.compat.NbtCompat;
?*/
//?}

/** Shared reader for legacy builder snapshots and robot position data. */
public final class LegacyBlockPosNbt {
    private LegacyBlockPosNbt() {
    }

    public static Optional<BlockPos> tryReadBlockPos(Tag tag) {
        if (tag instanceof IntArrayTag arrayTag) {
            int[] values = arrayTag.getAsIntArray();
            if (values.length == 3) {
                return Optional.of(new BlockPos(values[0], values[1], values[2]));
            }
        } else if (tag instanceof CompoundTag compound) {
            if (hasCoordinates(compound, "X", "Y", "Z")) {
                //? if <1.21.11 {
                return Optional.of(new BlockPos(compound.getInt("X"), compound.getInt("Y"), compound.getInt("Z")));
                //?} else {
                /*?
                return Optional.of(new BlockPos(NbtCompat.getInt(compound, "X"), NbtCompat.getInt(compound, "Y"), NbtCompat.getInt(compound, "Z")));
                ?*/
                //?}
            }
            if (hasCoordinates(compound, "x", "y", "z")) {
                //? if <1.21.11 {
                return Optional.of(new BlockPos(compound.getInt("x"), compound.getInt("y"), compound.getInt("z")));
                //?} else {
                /*?
                return Optional.of(new BlockPos(NbtCompat.getInt(compound, "x"), NbtCompat.getInt(compound, "y"), NbtCompat.getInt(compound, "z")));
                ?*/
                //?}
            }
            if (hasCoordinates(compound, "i", "j", "k")) {
                //? if <1.21.11 {
                return Optional.of(new BlockPos(compound.getInt("i"), compound.getInt("j"), compound.getInt("k")));
                //?} else {
                /*?
                return Optional.of(new BlockPos(NbtCompat.getInt(compound, "i"), NbtCompat.getInt(compound, "j"), NbtCompat.getInt(compound, "k")));
                ?*/
                //?}
            }
            if (compound.contains("pos")) {
                return tryReadBlockPos(compound.get("pos"));
            }
        }
        return Optional.empty();
    }

    private static boolean hasCoordinates(CompoundTag tag, String x, String y, String z) {
        //? if <1.21.11 {
        return tag.contains(x, Tag.TAG_ANY_NUMERIC)
            && tag.contains(y, Tag.TAG_ANY_NUMERIC)
            && tag.contains(z, Tag.TAG_ANY_NUMERIC);
        //?} else {
        /*?
        return NbtCompat.contains(tag, x, 99)
            && NbtCompat.contains(tag, y, 99)
            && NbtCompat.contains(tag, z, 99);
        ?*/
        //?}
    }
}
