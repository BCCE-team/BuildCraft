//? source if >=1.21.1
package buildcraft.robotics.item;

import buildcraft.lib.balance.BalanceConfig;

import buildcraft.lib.misc.ItemStackUtil;
import java.util.List;
import java.util.function.Consumer;

import javax.annotation.Nullable;

import buildcraft.robotics.internal.legacy.robots.DockingStation;
import buildcraft.robotics.internal.legacy.robots.EntityRobotBase;
import buildcraft.api.v2.robot.RobotEventKind;
import buildcraft.robotics.internal.api2.RobotEventSupport;
import buildcraft.robotics.BCRoboticsBoards;
import buildcraft.robotics.BCRoboticsBoards.BoardEntry;
import buildcraft.robotics.BCRoboticsItems;

import buildcraft.robotics.entity.EntityRobot;
import buildcraft.robotics.plug.RobotStationPluggable;
import buildcraft.transport.tile.TilePipeHolder;
import buildcraft.transport.block.BlockPipeHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import buildcraft.lib.item.ICreativeTabItemProvider;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import buildcraft.lib.compat.NbtCompat;

public class ItemRobot extends Item implements ICreativeTabItemProvider {
    public ItemRobot(Properties properties) {
        super(properties);
    }

    public static ItemStack createRobotStack(BoardEntry board, int energy) {
        ItemStack stack = new ItemStack(BCRoboticsItems.ROBOT.get());
        CompoundTag boardTag = new CompoundTag();
        board.nbt().createBoard(boardTag);
        CompoundTag tag = new CompoundTag();
        tag.put("board", boardTag);
        tag.putInt("energy", Math.max(0, Math.min(BalanceConfig.robotCapacity(), energy)));
        tag.putInt("energy_capacity", BalanceConfig.robotCapacity());
        tag.putString("robot_key", board.key());
        ItemStackUtil.setCustomData(stack, tag);
        return stack;
    }

    public static int getEnergy(ItemStack stack) {
        return NbtCompat.getInt(ItemStackUtil.getCustomData(stack), "energy");
    }

    public static int getEnergyCapacity(ItemStack stack) {
        int capacity = NbtCompat.getInt(ItemStackUtil.getCustomData(stack), "energy_capacity");
        return capacity > 0 && capacity <= 100_000_000 ? capacity : BalanceConfig.robotCapacity();
    }

    public void addCreativeTabItems(Consumer<ItemStack> output) {
        BCRoboticsBoards.init();
        output.accept(createRobotStack(BCRoboticsBoards.EMPTY, 0));
        for (BoardEntry board : BCRoboticsBoards.robotEntries()) {
            output.accept(createRobotStack(board, 0));
            output.accept(createRobotStack(board, BalanceConfig.robotCapacity()));
        }
    }

    public Component getName(ItemStack stack) {
        BoardEntry board = BCRoboticsBoards.getRobotBoard(stack);
        if (board == BCRoboticsBoards.EMPTY) {
            return Component.translatable("item.buildcraftrobotics.robot.empty");
        }
        return Component.translatable("item.buildcraftrobotics.robot." + board.key());
    }

	public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        BoardEntry board = BCRoboticsBoards.getRobotBoard(stack);
        if (board != BCRoboticsBoards.EMPTY) {
            String legacyKey = board.legacyLangKey();
            tooltip.accept(board.displayName().copy().withStyle(ChatFormatting.BOLD));
            tooltip.accept(Component.translatable("buildcraft." + legacyKey + ".desc").withStyle(ChatFormatting.GRAY));
            if (board.isInDev()) {
                tooltip.accept(Component.translatable("tooltip.buildcraftrobotics.in_dev").withStyle(ChatFormatting.RED));
            }
            tooltip.accept(Component.translatable("tooltip.buildcraftrobotics.robot.energy",
                    EntityRobot.formatRobotEnergy(getEnergy(stack)), EntityRobot.formatRobotEnergy(getEnergyCapacity(stack)))
                    .withStyle(ChatFormatting.GRAY));
        }
    }

    public EntityRobot createRobot(ItemStack stack, Level level) {
        BoardEntry board = BCRoboticsBoards.getRobotBoard(stack);
        if (board == BCRoboticsBoards.EMPTY) {
            return null;
        }
        EntityRobot robot = new EntityRobot(level, board);
        robot.setEnergy(getEnergy(stack));
        return robot;
    }

    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        BlockEntity blockEntity = level.getBlockEntity(context.getClickedPos());
        if (!(blockEntity instanceof TilePipeHolder tile)) {
            return InteractionResult.PASS;
        }

        Direction side = BlockPipeHolder.rayTracePluggableSide(level, context.getClickedPos(), player);
        if (side == null) {
            return InteractionResult.PASS;
        }
        if (!(tile.getPluggable(side) instanceof RobotStationPluggable station)) {
            return InteractionResult.PASS;
        }
        return placeOnStation(context.getItemInHand(), player, level, tile, side, station);
    }

    public static InteractionResult placeOnStation(ItemStack currentItem, Player player, Level level, TilePipeHolder tile,
                                                   Direction side, RobotStationPluggable pluggable) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        DockingStation station = pluggable.getStation();
        if (station == null || station.isTaken()) {
            return InteractionResult.SUCCESS;
        }
        BoardEntry board = BCRoboticsBoards.getRobotBoard(currentItem);
        if (board == BCRoboticsBoards.EMPTY) {
            return InteractionResult.SUCCESS;
        }
        EntityRobot robot = ((ItemRobot) currentItem.getItem()).createRobot(currentItem, level);
        if (robot == null || robot.getRegistry() == null) {
            return InteractionResult.SUCCESS;
        }
        long savedId = RobotItemIdentity.preparePlacement(currentItem, robot, player);
        if (savedId < 0) return InteractionResult.FAIL;
        if (RobotEventSupport.denied(RobotEventKind.PLACE, robot, player, currentItem)) {
            return InteractionResult.SUCCESS;
        }

        var registry = robot.getRegistry();
        if (!RobotItemIdentity.claimPlacement(currentItem, registry, savedId)) return InteractionResult.FAIL;
        boolean placed = false;
        try {
            robot.setUniqueRobotId(savedId == 0 ? registry.getNextRobotId() : savedId);
            BlockPos pos = tile.getPipePos();
            robot.setPos(pos.getX() + 0.5D + side.getStepX() * 0.5D,
                    pos.getY() + 0.5D + side.getStepY() * 0.5D,
                    pos.getZ() + 0.5D + side.getStepZ() * 0.5D);
            if (station.takeAsMain(robot)) {
                robot.dock(robot.getLinkedStation());
                if (level.addFreshEntity(robot)) {
                    placed = true;
                    // A packed identity is single use even in Creative mode.
                    if (savedId > 0 || !player.isCreative()) currentItem.shrink(1);
                    tile.scheduleRenderUpdate();
                    return InteractionResult.SUCCESS;
                }
            }
        } finally {
            // Failed placement must not leave a ghost robot or burn the one-use identity.
            if (!placed) {
                if (registry.getLoadedRobot(robot.getRobotId()) == robot) registry.killRobot(robot);
                RobotItemIdentity.cancelPlacement(currentItem, registry, savedId);
            }
        }
        return InteractionResult.SUCCESS;
    }

}
