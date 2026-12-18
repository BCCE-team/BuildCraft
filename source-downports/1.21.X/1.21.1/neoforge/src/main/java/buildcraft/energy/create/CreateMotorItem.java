package buildcraft.energy.create;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

public final class CreateMotorItem extends BlockItem {
    public CreateMotorItem(Block block, Properties properties) { super(block, properties); }
    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable(CreateMotorRegistration.available()
            ? "buildcraftenergy.create_motor.tooltip" : "buildcraftenergy.create_motor.unavailable").withStyle(ChatFormatting.GRAY));
        if (CreateMotorRegistration.available()) {
            tooltip.add(Component.translatable("buildcraftenergy.create_motor.controls").withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
