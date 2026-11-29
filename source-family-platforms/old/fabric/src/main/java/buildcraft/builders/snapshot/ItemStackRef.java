/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.builders.snapshot;

import java.util.Optional;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import net.minecraft.core.registries.BuiltInRegistries;

public class ItemStackRef {
    private final NbtRef<StringTag> item;
    private final NbtRef<IntTag> amount;
    private final NbtRef<CompoundTag> tagCompound;

    public ItemStackRef(NbtRef<StringTag> item, NbtRef<IntTag> amount, NbtRef<CompoundTag> tagCompound) {
        this.item = item;
        this.amount = amount;
        this.tagCompound = tagCompound;
    }

    public ItemStack get(Tag nbt) {
        String id = item.get(nbt)
            .map(StringTag::getAsString)
            .orElseThrow(() -> new IllegalArgumentException("Missing item registry ID for " + item));
        ResourceLocation key = parseRegistryId("item", id);
        if (!BuiltInRegistries.ITEM.containsKey(key)) {
            throw new IllegalArgumentException("Unknown item registry ID '" + key + "'");
        }
        Item value = BuiltInRegistries.ITEM.get(key);
        if (value == null) {
            throw new IllegalArgumentException("Registry returned no item for ID '" + key + "'");
        }
        int resolvedAmount = Optional.ofNullable(amount)
            .flatMap(ref -> ref.get(nbt))
            .map(IntTag::getAsInt)
            .orElse(1);
        if (resolvedAmount < 0) {
            throw new IllegalArgumentException("Negative item amount " + resolvedAmount + " for registry ID '" + key + "'");
        }

        ItemStack itemStack = new ItemStack(value, resolvedAmount);
        Optional.ofNullable(tagCompound)
            .flatMap(ref -> ref.get(nbt))
            .map(CompoundTag::copy)
            .ifPresent(itemStack::setTag);
        return itemStack;
    }

    private static ResourceLocation parseRegistryId(String type, String id) {
        try {
            return new ResourceLocation(id);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid " + type + " registry ID '" + id + "'", e);
        }
    }
}
