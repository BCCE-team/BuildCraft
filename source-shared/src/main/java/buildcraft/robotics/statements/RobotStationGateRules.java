package buildcraft.robotics.statements;

import buildcraft.lib.internal.core.IFluidFilter;
import buildcraft.lib.internal.statement.StatementSlot;
import buildcraft.robotics.internal.legacy.robots.DockingStation;
import net.minecraft.world.item.ItemStack;

/** Gate permissions shared by robot AI and the actual station insertion endpoints. */
public final class RobotStationGateRules {
    private RobotStationGateRules() {}

    public static boolean canAcceptItem(DockingStation station, ItemStack stack) {
        if (station == null || stack == null || stack.isEmpty()) return false;
        for (StatementSlot slot : station.getActiveActions()) {
            if (slot.statement instanceof ActionStationAcceptItems
                    && RobotGateItemFilter.matches(slot.parameters, stack)) {
                return true;
            }
            // An empty request is not a wildcard; request gates name the wanted cargo.
            if (slot.statement instanceof ActionStationRequestItems
                    && ActionStationRequestItems.requests(slot.parameters, stack)) {
                return true;
            }
        }
        return false;
    }

    public static boolean canAcceptFluid(DockingStation station, IFluidFilter filter) {
        return station != null && ActionRobotFilter.canInteractWithFluid(
                station, filter, ActionStationAcceptFluids.class);
    }
}
