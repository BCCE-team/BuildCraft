/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.silicon.tile;

import buildcraft.lib.balance.BalanceConfig;

import buildcraft.lib.platform.registry.FabricMenuOpening;

import buildcraft.api.v2.energy.MjAmount;

import javax.annotation.Nonnull;

import buildcraft.lib.internal.core.EnumPipePart;
import buildcraft.lib.internal.mj.IMjConnector;
import buildcraft.lib.internal.mj.IMjRedstoneReceiver;
import buildcraft.lib.internal.mj.MjCapabilityHelper;
import buildcraft.lib.tile.item.ItemHandlerManager;
import buildcraft.lib.tile.item.ItemHandlerSimple;
import buildcraft.lib.platform.storage.EnergyStorage;
import buildcraft.lib.platform.storage.PlatformStorage;
import buildcraft.silicon.BCSiliconBlocks;
import buildcraft.silicon.container.ContainerChargingTable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import buildcraft.lib.compat.neoforge263.fluids.IFluidHandler.FluidAction;

public class TileChargingTable extends TileLaserTableBase implements MenuProvider, IMjRedstoneReceiver {
    public final ItemHandlerSimple invCharge;

    public TileChargingTable(BlockPos pos, BlockState state) {
        super(BCSiliconBlocks.CHARGING_TABLE_TILE.get(), pos, state);
        invCharge = itemManager.addInvHandler("charge", 1, ItemHandlerManager.EnumAccess.BOTH, EnumPipePart.VALUES);
        invCharge.setLimitedInsertor(1);
        invCharge.setChecker((slot, stack) -> isChargeable(stack));
        caps.addProvider(new MjCapabilityHelper(this));
    }

    private static boolean isChargeable(ItemStack stack) {
        if (stack.isEmpty()) {
            return true;
        }
        EnergyStorage energy = PlatformStorage.energy(stack);
        return energy != null && energy.canReceive() && energy.getMaxEnergyStored() > 0;
    }

    private static int getEnergyRequested(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        EnergyStorage energy = PlatformStorage.energy(stack);
        return energy == null ? 0 : Math.max(0, energy.getMaxEnergyStored() - energy.getEnergyStored());
    }

    @Override
    public long getTarget() {
        long requested = getEnergyRequested(invCharge.getStackInSlot(0));
        return Math.min(requested, Integer.MAX_VALUE) * BalanceConfig.machineMj("buildcraftsilicon:charging_table", "energy_per_fe_mj", 1);
    }

    @Override
    public void update() {
        // Keep stored energy and inputs intact while the GUI remains usable.
        if (isPhysicsOperationPaused()) return;
        super.update();
        if (level.isClientSide) {
            return;
        }

        ItemStack stack = invCharge.getStackInSlot(0);
        if (stack.isEmpty() || power < BalanceConfig.machineMj("buildcraftsilicon:charging_table", "energy_per_fe_mj", 1)) {
            return;
        }

        EnergyStorage energy = PlatformStorage.energy(stack);
        if (energy != null) {
            chargeItem(stack, energy);
        }
    }

    private void chargeItem(ItemStack stack, EnergyStorage energy) {
        if (!energy.canReceive()) {
            return;
        }
        long costPerFe = BalanceConfig.machineMj("buildcraftsilicon:charging_table", "energy_per_fe_mj", 1);
        int available = (int) Math.min(BalanceConfig.machineInt("buildcraftsilicon:charging_table", "max_charge_fe_per_tick", 2147483647), power / costPerFe);
        if (available <= 0) {
            return;
        }
        int accepted = energy.receiveEnergy(available, false);
        if (accepted > 0) {
            power -= accepted * costPerFe;
            invCharge.setStackInSlot(0, stack);
            sendNetworkGuiUpdate(NET_GUI_DATA);
        }
    }


    @Override
    public boolean canConnect(@Nonnull IMjConnector other) {
        return true;
    }

    @Override
    public long getPowerRequested() {
        return getDirectPowerRequested();
    }

    @Override
    public long receivePower(long microJoules, FluidAction action) {
        return receiveDirectPower(microJoules, action);
    }

    @Override
    public InteractionResult onActivated(Player player, InteractionHand hand, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer) {
            FabricMenuOpening.open(serverPlayer, this, buffer -> buffer.writeBlockPos(worldPosition));
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new ContainerChargingTable(id, inventory, invCharge, ContainerLevelAccess.create(level, worldPosition));
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable(this.getBlockState().getBlock().getDescriptionId());
    }
}
