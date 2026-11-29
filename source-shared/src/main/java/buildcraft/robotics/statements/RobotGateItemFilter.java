/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.robotics.statements;

import buildcraft.lib.internal.core.IStackFilter;
import buildcraft.lib.internal.statement.IStatement;
import buildcraft.lib.internal.statement.IStatementParameter;
import buildcraft.lib.internal.statement.StatementSlot;
import buildcraft.lib.inventory.filter.ArrayStackOrListFilter;
import buildcraft.lib.inventory.filter.PassThroughStackFilter;
import buildcraft.robotics.internal.legacy.robots.DockingStation;
import java.util.ArrayList;
import java.util.Collection;
import net.minecraft.world.item.ItemStack;

/** Item matching and passive gate filters shared by robot station implementations. */
final class RobotGateItemFilter {
    private RobotGateItemFilter() {}

    static boolean matches(IStatementParameter[] parameters, ItemStack stack) {
        if (parameters == null) return true;
        boolean hasFilter = false;
        for (IStatementParameter p : parameters) {
            if (p == null) continue;
            ItemStack filterStack = p.getItemStack();
            if (!filterStack.isEmpty()) {
                hasFilter = true;
                //? if <1.20.5 {
                if (ItemStack.isSameItemSameTags(filterStack, stack)) return true;
                //?} else {
                /*?
                if (ItemStack.isSameItemSameComponents(filterStack, stack)) return true;
                ?*/
                //?}
            }
        }
        return !hasFilter;
    }

    static Collection<ItemStack> getGateFilterStacks(DockingStation station) {
        Collection<ItemStack> result = new ArrayList<>();
        if (station == null) {
            return result;
        }

        for (StatementSlot slot : station.getActiveActions()) {
            if (slot.statement instanceof ActionRobotFilter && slot.parameters != null) {
                for (IStatementParameter parameter : slot.parameters) {
                    if (parameter == null) continue;
                    ItemStack stack = parameter.getItemStack();
                    if (!stack.isEmpty()) {
                        result.add(stack.copy());
                    }
                }
            }
        }
        return result;
    }

    static IStackFilter getGateFilter(DockingStation station) {
        Collection<ItemStack> stacks = getGateFilterStacks(station);
        return stacks.isEmpty()
                ? new PassThroughStackFilter()
                : new ArrayStackOrListFilter(stacks.toArray(new ItemStack[0]));
    }

    static boolean canInteractWithItem(DockingStation station, IStackFilter filter, Class<?> actionClass) {
        if (station == null) {
            return false;
        }

        for (StatementSlot slot : station.getActiveActions()) {
            IStatement statement = slot.statement;
            if (statement != null && actionClass.isAssignableFrom(statement.getClass()) && parametersAllow(slot.parameters, filter)) {
                return true;
            }
        }
        return false;
    }

    private static boolean parametersAllow(IStatementParameter[] parameters, IStackFilter filter) {
        if (parameters == null || parameters.length == 0) {
            return true;
        }

        boolean hasFilter = false;
        for (IStatementParameter parameter : parameters) {
            if (parameter == null) continue;
            ItemStack stack = parameter.getItemStack();
            if (!stack.isEmpty()) {
                hasFilter = true;
                if (filter == null || filter.matches(stack)) {
                    return true;
                }
            }
        }
        return !hasFilter;
    }
}
