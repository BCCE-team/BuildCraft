package buildcraft.robotics.ai;

import buildcraft.lib.balance.BalanceConfig;

import buildcraft.robotics.internal.legacy.robots.AIRobot;
import buildcraft.robotics.internal.legacy.robots.DockingStation;
import buildcraft.robotics.internal.legacy.robots.EntityRobotBase;
import buildcraft.robotics.internal.api2.RobotAutomationSupport;
import buildcraft.api.v2.OperationMode;
import buildcraft.transport.internal.IInjectable;
import buildcraft.robotics.DockingStationPipe;
import buildcraft.robotics.statements.RobotStationGateRules;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

public class AIRobotUnload extends AIRobot {
    private static int unloadDelayTicksBalance() { return BalanceConfig.robotInt("actions", "unload_items_delay_ticks", 10); }
    private int waitedCycles;
    private boolean requireAcceptAction;

    public AIRobotUnload(EntityRobotBase robot) {
        super(robot);
    }

    public AIRobotUnload(EntityRobotBase robot, boolean requireAcceptAction) {
        this(robot);
        this.requireAcceptAction = requireAcceptAction;
    }

    @Override
    public void update() {
        waitedCycles++;
        if (waitedCycles > unloadDelayTicksBalance()) {
            if (unload(robot, robot.getDockingStation(), true, requireAcceptAction)) {
                waitedCycles = 0;
            } else {
                DockingStation station = robot.getDockingStation();
                if (robot.containsItems() && isTemporarilyBlocked(station)
                    && hasAcceptableCargo(robot, station)) {
                    waitedCycles = 0;
                    return;
                }
                setSuccess(!robot.containsItems());
                terminate();
            }
        }
    }

    public static boolean unload(EntityRobotBase robot, DockingStation station, boolean doUnload) {
        return unload(robot, station, doUnload, false);
    }

    public static boolean unload(EntityRobotBase robot, DockingStation station, boolean doUnload, boolean requireAcceptAction) {
        if (robot == null || station == null) return false;
        if (!RobotAutomationSupport.permitsInventory(robot, station, false,
                doUnload ? OperationMode.EXECUTE : OperationMode.SIMULATE)) return false;

        for (int slot = 0; slot < robot.getContainerSize(); slot++) {
            ItemStack stack = robot.getItem(slot);
            if (stack.isEmpty()) continue;
            if (!canUnloadStack(station, stack, requireAcceptAction)) {
                continue;
            }

            int before = stack.getCount();
            ItemStack remaining = offer(station, stack, doUnload);
            int used = before - remaining.getCount();
            if (used > 0) {
                if (doUnload) robot.removeItem(slot, used);
                return true;
            }
        }

        ItemStack held = robot.getItemBySlot(EquipmentSlot.MAINHAND);
        if (!held.isEmpty()) {
            if (!canUnloadStack(station, held, requireAcceptAction)) {
                return false;
            }

            ItemStack remaining = offer(station, held, doUnload);
            if (remaining.getCount() < held.getCount()) {
                if (doUnload) {
                    robot.setItemInUse(remaining.isEmpty() ? ItemStack.EMPTY : remaining);
                }
                return true;
            }
        }

        return false;
    }

    /**
     * Simulate acceptance of prospective cargo while the carrier is still
     * empty. Do not mutate the robot or destination, and preserve station
     * gate and automation permissions from the real unload path.
     */
    public static int previewAcceptance(EntityRobotBase robot, DockingStation station,
                                        ItemStack stack, boolean requireAcceptAction) {
        if (robot == null || station == null || stack == null || stack.isEmpty()) return 0;
        if (!RobotAutomationSupport.permitsInventory(robot, station, false, OperationMode.SIMULATE)
                || !canUnloadStack(station, stack, requireAcceptAction)) return 0;
        ItemStack remaining = offer(station, stack, false);
        return Math.max(0, stack.getCount() - remaining.getCount());
    }

    private static boolean hasAcceptableCargo(EntityRobotBase robot, DockingStation station) {
        for (int slot = 0; slot < robot.getContainerSize(); slot++) {
            if (RobotStationGateRules.canAcceptItem(station, robot.getItem(slot))) return true;
        }
        return RobotStationGateRules.canAcceptItem(station, robot.getItemBySlot(EquipmentSlot.MAINHAND));
    }

    private static boolean isTemporarilyBlocked(DockingStation station) {
        return station instanceof DockingStationPipe pipeStation && pipeStation.isItemOutputBusy();
    }

    private static boolean canUnloadStack(DockingStation station, ItemStack stack, boolean requireAcceptAction) {
        // A dock alone is not permission to unload, including for picker
        // robots and callers using the legacy requireAcceptAction=false overload.
        return RobotStationGateRules.canAcceptItem(station, stack);
    }

    private static ItemStack offer(DockingStation station, ItemStack stack, boolean doAdd) {
        IInjectable output = station.getItemOutput();
        Direction side = station.getItemOutputSide();
        if (output != null && side != null && output.canInjectItems(side)) {
            ItemStack remaining = output.injectItem(stack.copy(), doAdd, side, null, 0.08D);
            if (remaining.getCount() < stack.getCount()) {
                return remaining;
            }
        }
        if (station instanceof DockingStationPipe) return stack;
        Container container = station.getItemInput();
        if (container != null) {
            return insertIntoContainer(container, stack, doAdd, station.getItemInputSide());
        }
        return stack;
    }

    private static boolean mayInsert(Container container, int slot, ItemStack stack, Direction side) {
        if (!container.canPlaceItem(slot, stack)) return false;
        if (!(container instanceof WorldlyContainer sided)) return true;
        if (side == null || !sided.canPlaceItemThroughFace(slot, stack, side)) return false;
        for (int allowed : sided.getSlotsForFace(side)) {
            if (allowed == slot) return true;
        }
        return false;
    }

    private static ItemStack insertIntoContainer(Container container, ItemStack stack, boolean doAdd, Direction side) {
        ItemStack remaining = stack.copy();
        for (int i = 0; i < container.getContainerSize() && !remaining.isEmpty(); i++) {
            ItemStack existing = container.getItem(i);
            if (!existing.isEmpty() && mayInsert(container, i, remaining, side) && ItemStack.isSameItemSameComponents(existing, remaining) && existing.isStackable()) {
                int limit = Math.min(existing.getMaxStackSize(), container.getMaxStackSize());
                int move = Math.min(limit - existing.getCount(), remaining.getCount());
                if (move > 0) {
                    if (doAdd) {
                        existing.grow(move);
                        container.setChanged();
                    }
                    remaining.shrink(move);
                }
            }
        }
        for (int i = 0; i < container.getContainerSize() && !remaining.isEmpty(); i++) {
            if (container.getItem(i).isEmpty() && mayInsert(container, i, remaining, side)) {
                int move = Math.min(Math.min(remaining.getMaxStackSize(), container.getMaxStackSize()), remaining.getCount());
                if (doAdd) {
                    ItemStack inserted = remaining.copy();
                    inserted.setCount(move);
                    container.setItem(i, inserted);
                    container.setChanged();
                }
                remaining.shrink(move);
            }
        }
        return remaining;
    }

    @Override
    public int getEnergyCost() {
        return BalanceConfig.robotCost("unload_items_mj_per_tick", 10);
    }
}
