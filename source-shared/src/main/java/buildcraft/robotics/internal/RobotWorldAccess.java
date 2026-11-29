/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.robotics.internal;

import buildcraft.robotics.internal.legacy.robots.EntityRobotBase;
import net.minecraft.world.level.Level;

/** Keeps the legacy entity-level API difference out of robot boards and schedulers. */
public final class RobotWorldAccess {
    private RobotWorldAccess() { }

    public static Level robotLevel(EntityRobotBase robot) {
        //? if <1.20 {
        return robot.level;
        //?} else {
        /*?
        return robot.level();
        ?*/
        //?}
    }
}
