/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.builders.snapshot;

import buildcraft.lib.balance.BalanceConfig;

import buildcraft.api.v2.energy.MjAmount;

import buildcraft.builders.tile.TileFiller;

/**
 * Snapshot builder tuned specifically for the Filler.
 *
 * <p>The regular Builder also uses {@link TemplateBuilder}, so changing its constants would speed up both machines.
 * Keeping the Filler tuning in a dedicated subclass guarantees that Builder timing and power use remain unchanged.</p>
 */
public class FillerTemplateBuilder extends TemplateBuilder {
    private static final int FILLER_CHECKS_PER_TICK = 128;
    private static final int FILLER_FAST_CHECKS_PER_TICK = 256;
    private static final long FILLER_MAX_POWER_PER_TICK = 512 * MjAmount.MICRO_MJ_PER_MJ;

    public FillerTemplateBuilder(TileFiller tile) {
        super(tile);
    }

    @Override
    protected String balanceMachineId() { return "buildcraftbuilders:filler"; }

    @Override
    protected int getChecksPerTick() {
        return BalanceConfig.machineInt("buildcraftbuilders:filler", "checks_per_tick", 128);
    }

    @Override
    protected int getFastChecksPerTick() {
        return BalanceConfig.machineInt("buildcraftbuilders:filler", "initial_checks_per_tick", 256);
    }

    @Override
    protected long getMaxPowerPerTick() {
        return BalanceConfig.machineMj("buildcraftbuilders:filler", "max_work_mj_per_tick", 512);
    }
}
