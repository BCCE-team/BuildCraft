/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.robotics.ai;

import buildcraft.lib.internal.core.IFluidFilter;
import buildcraft.robotics.internal.legacy.robots.DockingStation;
import buildcraft.robotics.statements.RobotStationGateRules;

/** Common gate and station acceptance rules for fluid unloading. */
final class RobotFluidUnloading {
    private RobotFluidUnloading() {}

    static boolean canUnloadFluid(DockingStation station, IFluidFilter filter, boolean requireAcceptAction) {
        // A fluid docking station must have an active acceptance action,
        // regardless of the board's legacy requireAcceptAction setting.
        return RobotStationGateRules.canAcceptFluid(station, filter);
    }
}
