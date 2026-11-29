package buildcraft.robotics.item;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
//? if >=1.21.1 {
import buildcraft.lib.misc.ItemStackUtil;
//?}

/** Copy of a robot-related item's root data, using the existing version-specific storage. */
final class RobotItemData {
    private RobotItemData() { }

    static CompoundTag root(ItemStack stack) {
        //? if >=1.21.1 {
        return ItemStackUtil.getCustomData(stack);
        //?} else {
        return stack.getTag() == null ? new CompoundTag() : stack.getTag().copy();
        //?}
    }
}
