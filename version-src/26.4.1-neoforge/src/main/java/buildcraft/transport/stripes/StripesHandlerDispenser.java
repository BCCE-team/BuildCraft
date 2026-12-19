/* Copyright (c) 2017 SpaceToad and the BuildCraft team. MPL-2.0. */
package buildcraft.transport.stripes;

import java.util.ArrayList;
import java.util.List;
import buildcraft.api.v2.automation.StripesOutput;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseBehavior;
import net.minecraft.core.dispenser.DispenseBehaviorIds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** 26.4 dispenser behavior is selected by item data, not a reflected item map. */
public enum StripesHandlerDispenser {
    INSTANCE;
    public static final List<Item> ITEMS = new ArrayList<>();
    public static final List<Class<? extends Item>> ITEM_CLASSES = new ArrayList<>();

    public boolean handle(Level world, BlockPos pos, Direction direction, ItemStack stack,
                          Player player, StripesOutput activator) {
        if (!(world instanceof ServerLevel serverLevel) || stack.isEmpty()) return false;
        var entry = stack.get(DataComponents.DISPENSE_BEHAVIOR);
        if (entry == null || entry.is(DispenseBehaviorIds.DEFAULT) || entry.value().isEmpty()) return false;
        BlockState state = Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, direction);
        DispenserBlockEntity dispenser = new DispenserBlockEntity(pos, state);
        dispenser.setLevel(serverLevel);
        BlockSource source = new BlockSource(serverLevel, pos, state, dispenser);
        ItemStack result = DispenseBehavior.dispense(entry.value(), source, stack.copy());
        player.getInventory().setItem(player.getInventory().getSelectedSlot(), result);
        // Behaviors such as emptying buckets can place remainders in the temporary
        // dispenser inventory. Route those back to the actor instead of losing them.
        for (int i = 0; i < dispenser.getContainerSize(); i++) {
            ItemStack remainder = dispenser.removeItemNoUpdate(i);
            if (!remainder.isEmpty()) player.getInventory().placeItemBackInInventory(remainder, net.minecraft.util.Prediction.SERVER_ONLY);
        }
        return true;
    }
}
