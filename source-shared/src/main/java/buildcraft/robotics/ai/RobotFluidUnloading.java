/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.robotics.ai;

import buildcraft.lib.internal.core.IFluidFilter;
import buildcraft.lib.internal.statement.StatementSlot;
import buildcraft.robotics.internal.legacy.robots.DockingStation;
import buildcraft.robotics.statements.ActionRobotFilter;
import buildcraft.robotics.statements.ActionStationAcceptFluids;

/** Common gate and station acceptance rules for fluid unloading. */
final class RobotFluidUnloading {
    private RobotFluidUnloading() {}

    static boolean canUnloadFluid(DockingStation station, IFluidFilter filter, boolean requireAcceptAction) {
        boolean hasExplicitAcceptAction = false;
        for (StatementSlot slot : station.getActiveActions()) {
            if (slot.statement instanceof ActionStationAcceptFluids) {
                hasExplicitAcceptAction = true;
                break;
            }
        }

        if (hasExplicitAcceptAction) {
            return ActionRobotFilter.canInteractWithFluid(station, filter, ActionStationAcceptFluids.class);
        }

        if (requireAcceptAction) {
            return false;
        }

        // A plain robot station on a fluid pipe should be usable without forcing the player to add a gate action.
        return station.getFluidOutput() != null;
    }
}
