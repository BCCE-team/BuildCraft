package buildcraft.lib.compat;


import buildcraft.lib.misc.ItemStackUtil;
import buildcraft.lib.net.FabricServerState;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

/** 1.21.11 compatibility helpers for ItemStack APIs changed since 1.21.1. */
public final class ItemCompat {
    // Forge ItemAbility has no Fabric equivalent. Preserve vanilla classes via
    // vanilla tags and the conventional cross-mod tool tags for Fabric addons.
    private static final TagKey<Item> C_AXES = convention("axes");
    private static final TagKey<Item> C_PICKAXES = convention("pickaxes");
    private static final TagKey<Item> C_SHOVELS = convention("shovels");
    private static final TagKey<Item> C_SWORDS = convention("swords");

    private static TagKey<Item> convention(String name) {
        return TagKey.create(Registries.ITEM, new ResourceLocation("c", "tools/" + name));
    }

    private ItemCompat() {}

    public static boolean isArmor(ItemStack stack) {
        return stack != null && stack.getItem() instanceof net.minecraft.world.item.ArmorItem;
    }

    public static int getArmorDefense(ItemStack stack) {
        EquipmentSlot slot = getArmorSlot(stack);
        if (slot == null) return 0;
        double base=0,multiplyBase=0,multiplyTotal=1;
        for (var modifier : stack.getAttributeModifiers(slot).get(Attributes.ARMOR)) {
            switch(modifier.getOperation()) {case ADDITION -> base+=modifier.getAmount();case MULTIPLY_BASE -> multiplyBase+=modifier.getAmount();case MULTIPLY_TOTAL -> multiplyTotal*=1+modifier.getAmount();}
        }
        return Math.max(0,(int)Math.round(base*(1+multiplyBase)*multiplyTotal));
    }

    public static boolean isSword(ItemStack stack) {
        return stack != null && !stack.isEmpty()
            && (stack.is(ItemTags.SWORDS) || stack.is(C_SWORDS));
    }

    public static boolean isAxe(ItemStack stack) {
        return stack != null && !stack.isEmpty()
            && (stack.is(ItemTags.AXES) || stack.is(C_AXES));
    }

    public static boolean isPickaxe(ItemStack stack) {
        return stack != null && !stack.isEmpty()
            && (stack.is(ItemTags.PICKAXES) || stack.is(C_PICKAXES));
    }

    public static boolean isShovel(ItemStack stack) {
        return stack != null && !stack.isEmpty()
            && (stack.is(ItemTags.SHOVELS) || stack.is(C_SHOVELS));
    }

    public static EquipmentSlot getArmorSlot(ItemStack stack) {
        return stack != null && stack.getItem() instanceof net.minecraft.world.item.ArmorItem armor ? armor.getEquipmentSlot() : null;
    }

    public static int getBurnTime(ItemStack stack) {
        return stack == null || stack.isEmpty() ? 0 : java.util.Optional.ofNullable(net.fabricmc.fabric.api.registry.FuelRegistry.INSTANCE.get(stack.getItem())).orElse(0);
    }

    public static boolean isFuel(ItemStack stack) { return getBurnTime(stack) > 0; }

    public static int getBurnTime(ItemStack stack, net.minecraft.world.level.block.entity.BlockEntity machine,
        net.minecraft.world.Container inventory) {
        if (stack == null || stack.isEmpty()) return 0;
        return getBurnTime(stack);
    }

    public static ItemStack getCraftingRemainingItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return ItemStack.EMPTY;
        return stack.getItem().hasCraftingRemainingItem() ? new ItemStack(stack.getItem().getCraftingRemainingItem()) : ItemStack.EMPTY;
    }

    /** Serialize an ItemStack with the registry-aware 1.21.11 codec. Empty stacks encode as an empty compound. */
    public static CompoundTag saveOptional(ItemStack stack, HolderLookup.Provider registries) {
        return ItemStackUtil.saveOptional(stack);
    }

    /** Decode the current 1.21.11 ItemStack codec representation. Legacy normalization is handled by ItemStackUtil. */
    public static ItemStack parseOptional(HolderLookup.Provider registries, CompoundTag tag) {
        return parseOptional(registries, (Tag) tag);
    }

    public static ItemStack parseOptional(HolderLookup.Provider registries, Tag tag) {
        return tag instanceof CompoundTag compound ? ItemStackUtil.parseOptional(compound) : ItemStack.EMPTY;
    }
}
