/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.transport.pipe.behaviour;

import java.io.IOException;

import buildcraft.lib.internal.core.EnumPipePart;
import buildcraft.lib.internal.core.IStackFilter;
import buildcraft.transport.internal.IItemPluggable;
import buildcraft.transport.internal.pipe.IFlowFluid;
import buildcraft.transport.internal.pipe.IFlowItems;
import buildcraft.transport.internal.pipe.IPipe;
import buildcraft.transport.internal.pipe.IPipeHolder.PipeMessageReceiver;
import buildcraft.lib.inventory.filter.ArrayFluidFilter;
import buildcraft.lib.inventory.filter.DelegatingItemHandlerFilter;
import buildcraft.lib.inventory.filter.InvertedFluidFilter;
import buildcraft.lib.inventory.filter.InvertedStackFilter;
import buildcraft.lib.inventory.filter.StackFilter;
import buildcraft.lib.misc.EntityUtil;
import buildcraft.lib.misc.StackUtil;
import buildcraft.lib.tile.item.ItemHandlerSimple;
import buildcraft.transport.tile.TilePipeHolder;
import buildcraft.transport.container.ContainerDiamondWoodPipe;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
//? if mc_26_x && (>=26.3) {
import buildcraft.lib.misc.InteractionResultHolder;
//? } else {
import net.minecraft.world.InteractionResultHolder;
//?}
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.fluids.FluidStack;
//? if mc_26_x && (>=26.3) {
import net.neoforged.neoforge.transfer.fluid.FluidUtil;
import buildcraft.transport.internal.pipe.FluidAction;
//? } else {
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
//?}
import buildcraft.lib.net.BCNetworkSide;
//? if mc_26_x && (>=26.3) {

//? } else {
import net.neoforged.neoforge.items.IItemHandlerModifiable;
//?}
import buildcraft.lib.net.BCPacketContext;
//? if mc_26_x && (>=26.3) {
import buildcraft.lib.compat.NbtCompat;
//? } else {
//?}

public class PipeBehaviourWoodDiamond extends PipeBehaviourWood implements MenuProvider{

    public enum FilterMode {
        WHITE_LIST,
        BLACK_LIST,
        ROUND_ROBIN,
        ROUND_ROBIN_BLOCKING;

        public boolean usesRoundRobinCursor() {
            return this == ROUND_ROBIN || this == ROUND_ROBIN_BLOCKING;
        }

        public boolean blocksOnMissingFilter() {
            return this == ROUND_ROBIN_BLOCKING;
        }

        public static FilterMode get(int index) {
            switch (index) {
                default:
                case 0:
                    return WHITE_LIST;
                case 1:
                    return BLACK_LIST;
                case 2:
                    return ROUND_ROBIN;
                case 3:
                    return ROUND_ROBIN_BLOCKING;
            }
        }
    }

    public final ItemHandlerSimple filters = new ItemHandlerSimple(9, this::onSlotChanged);
    public FilterMode filterMode = FilterMode.WHITE_LIST;
    public int currentFilter = 0;
    public boolean filterValid = false;
    protected DataSlot modeData = new DataSlot() {
    	public int get(){
    		return filterMode.ordinal();
    	}
    	public void set(int i){
    		filterMode = FilterMode.get(i);
    	}
    };
    protected DataSlot filterData = new DataSlot() {
//? if mc_26_x && (>=26.3) {
//? } else {
		@Override
//?}
		public int get() {
			return !filterValid?currentFilter:currentFilter+128;
		}
//? if mc_26_x && (>=26.3) {
//? } else {
		@Override
//?}
		public void set(int p_39402_) {}
    };

    public PipeBehaviourWoodDiamond(IPipe pipe) {
        super(pipe);
    }

    public PipeBehaviourWoodDiamond(IPipe pipe, CompoundTag nbt) {
        super(pipe, nbt);
//? if mc_26_x && (>=26.3) {
        filters.deserializeNBT(TilePipeHolder.getRegistryAccess(pipe), NbtCompat.getCompound(nbt, "filters"));
        filterMode = FilterMode.get(NbtCompat.getByte(nbt, "mode"));
        currentFilter = NbtCompat.getByte(nbt, "currentFilter") % filters.getSlots();
//? } else {
        filters.deserializeNBT(TilePipeHolder.getRegistryAccess(pipe), nbt.getCompound("filters"));
        filterMode = FilterMode.get(nbt.getByte("mode"));
        currentFilter = nbt.getByte("currentFilter") % filters.getSlots();
//?}
        filterValid = !filters.extract(StackFilter.ALL, 1, 1, true).isEmpty();
    }

//? if mc_26_x && (>=26.3) {
//? } else {
    @Override
//?}
    public CompoundTag writeToNbt() {
        CompoundTag nbt = super.writeToNbt();
        nbt.put("filters", filters.serializeNBT(TilePipeHolder.getRegistryAccess(pipe)));
        nbt.putByte("mode", (byte) filterMode.ordinal());
        nbt.putByte("currentFilter", (byte) currentFilter);
        return nbt;
    }

//? if mc_26_x && (>=26.3) {
//? } else {
    @Override
//?}
    public void readPayload(FriendlyByteBuf buffer, BCNetworkSide side, BCPacketContext ctx) throws IOException {
        super.readPayload(buffer, side, ctx);
        if (side == BCNetworkSide.CLIENT) {
            filterMode = FilterMode.get(buffer.readUnsignedByte());
            currentFilter = buffer.readUnsignedByte() % filters.getSlots();
            filterValid = buffer.readBoolean();
        }
    }

//? if mc_26_x && (>=26.3) {
//? } else {
    @Override
//?}
    public void writePayload(FriendlyByteBuf buffer, BCNetworkSide side) {
        super.writePayload(buffer, side);
        if (side == BCNetworkSide.SERVER) {
            buffer.writeByte(filterMode.ordinal());
            buffer.writeByte(currentFilter);
            buffer.writeBoolean(filterValid);
        }
    }

//? if mc_26_x && (>=26.3) {
//? } else {
    @Override
//?}
    public boolean onPipeActivate(Player player, BlockHitResult trace, Level level,
        EnumPipePart part) {
        if (EntityUtil.getWrenchHand(player) != null) {
            return super.onPipeActivate(player, trace, level, part);
        }
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (!held.isEmpty()) {
            if (held.getItem() instanceof IItemPluggable) {
                return false;
            }
        }
        if (!player.level().isClientSide() && player instanceof ServerPlayer serverPlayer) {
            serverPlayer.openMenu(this, buffer -> buffer.writeBlockPos(pipe.getHolder().getPipePos()));
        }
        return true;
    }
    
//? if mc_26_x && (>=26.3) {
    private void onSlotChanged(Object itemHandler, int slot, ItemStack before, ItemStack after) {
//? } else {
    private void onSlotChanged(IItemHandlerModifiable itemHandler, int slot, ItemStack before, ItemStack after) {
//?}
        if (!after.isEmpty()) {
            if (!filterValid) {
                currentFilter = slot;
                filterValid = true;
            }
        } else if (slot == currentFilter) {
            advanceFilter();
        }
        pipe.getHolder().getPipeTile().setChanged();
    }

    private IStackFilter getStackFilter() {
        switch (filterMode) {
            default:
            case WHITE_LIST:
                if (filters.extract(s -> true, 1, 1, true).isEmpty()) {
                    return s -> true;
                }
                return new DelegatingItemHandlerFilter(StackUtil::isMatchingItemOrList, filters);
            case BLACK_LIST:
                return new InvertedStackFilter(
                    new DelegatingItemHandlerFilter(StackUtil::isMatchingItemOrList, filters));
            case ROUND_ROBIN:
            case ROUND_ROBIN_BLOCKING:
                return (comparison) -> {
                    ItemStack filter = filters.getStackInSlot(currentFilter);
                    return StackUtil.isMatchingItemOrList(filter, comparison);
                };
        }
    }

//? if mc_26_x && (>=26.3) {
//? } else {
    @Override
//?}
    protected int extractItems(IFlowItems flow, Direction dir, int count, FluidAction simulate) {
        if (!filterMode.usesRoundRobinCursor()) {
            if (filters.getStackInSlot(currentFilter).isEmpty()) {
                advanceFilter();
            }
            return flow.tryExtractItems(1, getCurrentDir(), null, getStackFilter(), simulate);
        }

        if (filters.getStackInSlot(currentFilter).isEmpty()) {
            advanceFilter();
        }
        if (!filterValid) {
            return 0;
        }

        if (filterMode.blocksOnMissingFilter()) {
            ItemStack filter = filters.getStackInSlot(currentFilter);
            int extracted = flow.tryExtractItems(1, getCurrentDir(), null,
                comparison -> StackUtil.isMatchingItemOrList(filter, comparison), simulate);
            if (extracted > 0 && simulate.execute()) {
                advanceFilter();
            }
            return extracted;
        }

        int slots = filters.getSlots();
        for (int offset = 0; offset < slots; offset++) {
            int filterIndex = (currentFilter + offset) % slots;
            ItemStack filter = filters.getStackInSlot(filterIndex);
            if (filter.isEmpty()) {
                continue;
            }
            int extracted = flow.tryExtractItems(1, getCurrentDir(), null,
                comparison -> StackUtil.isMatchingItemOrList(filter, comparison), simulate);
            if (extracted > 0) {
                if (simulate.execute()) {
                    currentFilter = filterIndex;
                    filterValid = true;
                    advanceFilter();
                }
                return extracted;
            }
        }
        return 0;
    }

//? if mc_26_x && (>=26.3) {
//? } else {
    @Override
//?}
    protected FluidStack extractFluid(IFlowFluid flow, Direction dir, int millibuckets, FluidAction simulate) {
        if (!filterMode.usesRoundRobinCursor() && filters.getStackInSlot(currentFilter).isEmpty()) {
            advanceFilter();
        }

        ArrayFluidFilter fluidFilter = new ArrayFluidFilter(filters.stacks);
        switch (filterMode) {
            default:
            case WHITE_LIST:
                // Empty slots and non-fluid items are not fluid filters. If no valid fluid is configured,
                // preserve the unfiltered wooden-pipe behaviour.
                if (!fluidFilter.hasFilter()) {
                    return flow.tryExtractFluid(millibuckets, dir, FluidStack.EMPTY, simulate);
                }
                // Firstly try the advanced version - if that fails we will need to try the basic version.
                InteractionResultHolder<FluidStack> result =
                    flow.tryExtractFluidAdv(millibuckets, dir, fluidFilter, simulate);
                FluidStack extracted = result.getObject();
                if (result.getResult() != InteractionResult.PASS) {
                    return extracted == null ? FluidStack.EMPTY : extracted;
                }

                // Some IFlowFluid implementations can only perform basic, exact-fluid extraction.
                // Try each valid fluid filter and skip ordinary/empty filter items.
                for (int i = 0; i < filters.getSlots(); i++) {
                    ItemStack stack = filters.getStackInSlot(i);
                    if (stack.isEmpty()) {
                        continue;
                    }
//? if mc_26_x && (>=26.3) {
                    FluidStack target = FluidUtil.getFirstStackContained(stack);
//? } else {
                    FluidStack target = FluidUtil.getFluidContained(stack).orElse(FluidStack.EMPTY);
//?}
                    if (target.isEmpty() || target.getAmount() <= 0) {
                        continue;
                    }
                    extracted = flow.tryExtractFluid(millibuckets, dir, target, simulate);
                    if (extracted != null && !extracted.isEmpty() && extracted.getAmount() > 0) {
                        return extracted;
                    }
                }
                return FluidStack.EMPTY;
            case BLACK_LIST:
                // With no valid fluid entries the blacklist blocks nothing.
                if (!fluidFilter.hasFilter()) {
                    return flow.tryExtractFluid(millibuckets, dir, FluidStack.EMPTY, simulate);
                }
                // We cannot fallback to the basic version - only use the advanced version.
                InvertedFluidFilter filter = new InvertedFluidFilter(fluidFilter);
                FluidStack blacklistedResult = flow.tryExtractFluidAdv(millibuckets, dir, filter, simulate).getObject();
                return blacklistedResult == null ? FluidStack.EMPTY : blacklistedResult;
            case ROUND_ROBIN:
                int slots = filters.getSlots();
                for (int offset = 0; offset < slots; offset++) {
                    int filterIndex = (currentFilter + offset) % slots;
                    ItemStack stack = filters.getStackInSlot(filterIndex);
//? if mc_26_x && (>=26.3) {
                    FluidStack target = stack.isEmpty() ? FluidStack.EMPTY : FluidUtil.getFirstStackContained(stack);
//? } else {
                    FluidStack target = stack.isEmpty() ? FluidStack.EMPTY : FluidUtil.getFluidContained(stack).orElse(FluidStack.EMPTY);
//?}
                    if (target.isEmpty()) continue;

                    FluidStack roundRobinResult = flow.tryExtractFluid(millibuckets, dir, target, simulate);
                    if (roundRobinResult != null && !roundRobinResult.isEmpty() && roundRobinResult.getAmount() > 0) {
                        if (simulate.execute()) {
                            currentFilter = filterIndex;
                            filterValid = true;
                            advanceFluidFilter();
                        }
                        return roundRobinResult;
                    }
                }
                return FluidStack.EMPTY;
        }
    }

    private void advanceFluidFilter() {
        int lastFilter = currentFilter;
        filterValid = false;
        do {
            currentFilter = (currentFilter + 1) % filters.getSlots();
            ItemStack candidate = filters.getStackInSlot(currentFilter);
//? if mc_26_x && (>=26.3) {
            if (!candidate.isEmpty() && !FluidUtil.getFirstStackContained(candidate).isEmpty()) {
//? } else {
            if (!candidate.isEmpty() && FluidUtil.getFluidContained(candidate).filter(stack -> !stack.isEmpty()).isPresent()) {
//?}
                filterValid = true;
                break;
            }
        } while (currentFilter != lastFilter);
        if (lastFilter != currentFilter) {
            pipe.getHolder().scheduleNetworkGuiUpdate(PipeMessageReceiver.BEHAVIOUR);
        }
    }

    private void advanceFilter() {
        int lastFilter = currentFilter;
        filterValid = false;
        while (true) {
            currentFilter++;
            if (currentFilter >= filters.getSlots()) {
                currentFilter = 0;
            }
            if (!filters.getStackInSlot(currentFilter).isEmpty()) {
                filterValid = true;
                break;
            }
            if (currentFilter == lastFilter) {
                break;
            }
        }
        if (lastFilter != currentFilter) {
            pipe.getHolder().scheduleNetworkGuiUpdate(PipeMessageReceiver.BEHAVIOUR);
        }
    }

//? if mc_26_x && (>=26.3) {
//? } else {
	@Override
//?}
	public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
		return new ContainerDiamondWoodPipe(id, inventory, filters, this);
	}

//? if mc_26_x && (>=26.3) {
//? } else {
	@Override
//?}
	public Component getDisplayName() {
		return Component.translatable(pipe.getDefinition().identifier.toLanguageKey());
	}
}
