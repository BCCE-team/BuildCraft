package buildcraft.lib.misc;

import buildcraft.core.item.ItemFragileFluidContainer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.Containers;

/** World-drop batching only. Never change the inventory limit of a shard. */
public final class GroundShardDrops {
    public static final int MAX_GROUND_COUNT = 64;

    private GroundShardDrops() {}

    public static boolean isShard(ItemStack stack) {
        return stack != null && !stack.isEmpty()
            && stack.getItem() instanceof ItemFragileFluidContainer;
    }

    public static boolean isPacked(ItemStack stack) {
        return isShard(stack) && stack.getCount() > 1;
    }

    public static ItemStack withCount(ItemStack stack, int count) {
        if (count <= 0) return ItemStack.EMPTY;
        ItemStack copy = stack.copy();
        copy.setCount(count);
        return copy;
    }

    /** Pack only equal item data, including fluid type, heat/variant and amount per shard. */
    public static List<ItemStack> pack(List<ItemStack> drops, boolean consumeShards) {
        boolean hasShards = false;
        for (ItemStack stack : drops) {
            if (isShard(stack)) { hasShards = true; break; }
        }
        if (!hasShards) return drops;

        List<ItemStack> result = new ArrayList<>();
        List<ItemStack> open = new ArrayList<>();
        for (ItemStack stack : drops) {
            if (!isShard(stack)) {
                result.add(stack);
                continue;
            }
            int remaining = stack.getCount();
            for (Iterator<ItemStack> it = open.iterator(); it.hasNext();) {
                ItemStack group = it.next();
                if (!StackUtil.canMerge(group, stack)) continue;
                int moved = Math.min(remaining, MAX_GROUND_COUNT - group.getCount());
                group.grow(moved);
                remaining -= moved;
                if (group.getCount() == MAX_GROUND_COUNT) it.remove();
                if (remaining == 0) break;
            }
            while (remaining > 0) {
                int count = Math.min(remaining, MAX_GROUND_COUNT);
                ItemStack group = withCount(stack, count);
                result.add(group);
                if (count < MAX_GROUND_COUNT) open.add(group);
                remaining -= count;
            }
            // InventoryUtil.dropAll historically consumes its input stacks.
            if (consumeShards) stack.setCount(0);
        }
        return result;
    }

    /** Give a collector only one inventory-valid shard, returning the full unaccepted remainder. */
    public static ItemStack insertOne(ItemStack ground, Function<ItemStack, ItemStack> insert) {
        if (!isPacked(ground)) return insert.apply(ground);
        ItemStack remainder = insert.apply(withCount(ground, 1));
        return remainder.isEmpty() ? withCount(ground, ground.getCount() - 1) : ground;
    }

    /** The destination performs actual insertions; the input stack is not modified. */
    public static ItemStack insertSingles(ItemStack ground, Function<ItemStack, ItemStack> insert) {
        if (!isPacked(ground)) return insert.apply(ground);
        int remaining = ground.getCount();
        while (remaining > 0) {
            if (!insert.apply(withCount(ground, 1)).isEmpty()) break;
            remaining--;
        }
        return remaining == ground.getCount() ? ground : withCount(ground, remaining);
    }

    /** The creative-break path and addon blocks call Containers.dropContents directly.
     * Keep vanilla behaviour for non-shard lists; consume input only at the world-drop boundary. */
    public static boolean dropContents(Level world, BlockPos pos, List<ItemStack> drops) {
        if (!(world instanceof ServerLevel)) return false;
        List<ItemStack> packed = pack(drops, true);
        if (packed == drops) return false;
        for (ItemStack stack : packed) {
            if (!spawnPacked(world, pos, stack)) {
                Containers.dropItemStack(world, pos.getX(), pos.getY(), pos.getZ(), stack);
            }
        }
        return true;
    }

    /** Containers.dropItemStack randomly splits stacks. Spawn a packed shard as one entity instead. */
    public static boolean spawnPacked(Level world, BlockPos pos, ItemStack stack) {
        if (!isPacked(stack) || !(world instanceof ServerLevel server)) return false;
        double x = pos.getX() + 0.25 + server.getRandom().nextDouble() * 0.5;
        double y = pos.getY() + 0.25 + server.getRandom().nextDouble() * 0.5;
        double z = pos.getZ() + 0.25 + server.getRandom().nextDouble() * 0.5;
        ItemEntity entity = new ItemEntity(server, x, y, z, stack.copy());
        if (!server.addFreshEntity(entity)) return false;
        stack.setCount(0);
        return true;
    }

    /** Remove one shard from a pile after an ordinary collector consumed its single-item view. */
    public static void consumeOne(ItemEntity entity) {
        ItemStack ground = entity.getItem();
        if (isPacked(ground)) entity.setItem(withCount(ground, ground.getCount() - 1));
        else entity.discard();
    }
}
