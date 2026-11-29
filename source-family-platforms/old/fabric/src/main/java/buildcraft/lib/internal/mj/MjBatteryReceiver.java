/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.lib.internal.mj;

import javax.annotation.Nonnull;

import buildcraft.api.v2.OperationMode;
import buildcraft.api.v2.energy.MjAmount;
import buildcraft.api.v2.energy.MjPort;
import buildcraft.api.v2.energy.MjTransferResult;

import buildcraft.lib.internal.mj.IMjConnector;
import buildcraft.lib.internal.mj.IMjReadable;
import buildcraft.lib.internal.mj.IMjReceiver;
import buildcraft.lib.internal.mj.MjBattery;

import buildcraft.lib.compat.neoforge263.fluids.IFluidHandler.FluidAction;

public class MjBatteryReceiver implements IMjReceiver, IMjReadable, MjPort {
    private final MjBattery battery;

    public MjBatteryReceiver(MjBattery battery) {
        this.battery = battery;
    }

    public MjBattery battery() { return battery; }

    @Override
    public boolean canConnect(@Nonnull IMjConnector other) {
        return true;
    }

    @Override
    public long getPowerRequested() {
        return battery.getCapacity() - battery.getStored();
    }

    @Override
    public long receivePower(long microJoules, FluidAction simulate) {
        return battery.addPowerChecking(microJoules, simulate);
    }

    @Override
    public long getStored() {
        return battery.getStored();
    }

    @Override
    public long getCapacity() {
        return battery.getCapacity();
    }

    @Override
    public MjTransferResult insert(MjAmount offered, OperationMode mode) {
        long remainder = receivePower(offered.microMj(), mode == OperationMode.EXECUTE ? FluidAction.EXECUTE : FluidAction.SIMULATE);
        remainder = Math.max(0L, Math.min(offered.microMj(), remainder));
        return MjTransferResult.of(offered, MjAmount.ofMicro(offered.microMj() - remainder));
    }

    @Override
    public MjTransferResult extract(MjAmount requested, OperationMode mode) {
        return MjTransferResult.none(requested);
    }

    @Override public MjAmount stored() { return MjAmount.ofMicro(Math.max(0L, getStored())); }
    @Override public MjAmount capacity() { return MjAmount.ofMicro(Math.max(0L, getCapacity())); }
    @Override public boolean canExtract() { return false; }
}
