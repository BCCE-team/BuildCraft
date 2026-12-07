//? source if >=26.3
/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.transport.pipe.flow;

import buildcraft.transport.compat.NativeFluidStorage263;
import buildcraft.lib.platform.storage.FilteredFluidStorage;
import buildcraft.lib.platform.storage.FluidStorage;
import buildcraft.lib.platform.storage.PlatformStorage;
import buildcraft.lib.fluid.FluidDropRuntime;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import org.jetbrains.annotations.NotNull;

import buildcraft.lib.internal.debug.BCLog;
import buildcraft.lib.internal.core.EnumPipePart;
import buildcraft.lib.logic.distribution.EqualFlowMath;
import buildcraft.lib.logic.routing.WeightedOrder;
import buildcraft.api.v2.pipe.FluidRouteComponent;
import buildcraft.lib.internal.core.IFluidFilter;
import buildcraft.lib.internal.core.SafeTimeTracker;
import buildcraft.lib.internal.tiles.IDebuggable;
import buildcraft.transport.internal.pipe.IFlowFluid;
import buildcraft.transport.internal.pipe.IPipe;
import buildcraft.transport.internal.pipe.PipeApi;
import buildcraft.transport.internal.pipe.PipeEventFluid;
import buildcraft.transport.internal.pipe.PipeEventFluid.OnMoveToCentre;
import buildcraft.transport.internal.pipe.PipeEventFluid.PreMoveToCentre;
import buildcraft.transport.internal.pipe.PipeEventHandler;
import buildcraft.transport.internal.pipe.PipeEventStatement;
import buildcraft.transport.internal.pipe.PipeFlow;
import buildcraft.compat.CompatCapTransfromer;
import buildcraft.core.BCCoreConfig;
import buildcraft.lib.fluid.FluidCompatRegistry;
import buildcraft.lib.fluid.FuelApiBridge;
import buildcraft.lib.misc.CapUtil;
import buildcraft.lib.misc.FluidStackUtil;
import buildcraft.lib.misc.LocaleUtil;
import buildcraft.lib.misc.MathUtil;
import buildcraft.lib.misc.data.AverageInt;
import buildcraft.lib.misc.StringUtilBC;
import buildcraft.lib.misc.VecUtil;
import buildcraft.lib.net.cache.BuildCraftObjectCaches;
import buildcraft.lib.net.cache.NetworkedObjectCache;
import buildcraft.transport.tile.TilePipeHolder;
import buildcraft.transport.BCTransportStatements;
import buildcraft.transport.pipe.Pipe;
import buildcraft.lib.compat.minecraft.text.BCTextFormat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.InteractionResult;
import buildcraft.lib.misc.InteractionResultHolder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.TransferPreconditions;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import net.neoforged.neoforge.fluids.FluidStack;

import buildcraft.transport.internal.pipe.FluidAction;
import buildcraft.lib.net.BCNetworkSide;
import buildcraft.lib.compat.FluidCompat;
import buildcraft.lib.compat.NbtCompat;

public class PipeFlowFluids extends PipeFlow implements IFlowFluid, IDebuggable {
    private int apiFluidLimit(buildcraft.api.v2.pipe.FluidMovementPhase phase, Direction side,
                              FluidStack fluid, int offered, int capacity, boolean simulate) {
        if (offered <= 0) return 0;
        if (!buildcraft.transport.api2.PipeFlowEventRuntime.hasFluidListeners(pipe)) return offered;
        return buildcraft.transport.api2.PipeFlowEventRuntime.fluidLimit(pipe, phase, side,
            FuelApiBridge.volumeOf(fluid), offered, capacity,
            simulate ? buildcraft.api.v2.OperationMode.SIMULATE : buildcraft.api.v2.OperationMode.EXECUTE);
    }

    private int apiFluidLimit(buildcraft.api.v2.pipe.FluidMovementPhase phase, Direction side,
                              int offered, int capacity, boolean simulate) {
        if (currentFluid.isEmpty() || offered <= 0) return 0;
        if (!buildcraft.transport.api2.PipeFlowEventRuntime.hasFluidListeners(pipe)) return offered;
        return apiFluidLimit(phase, side, currentFluid.copyWithAmount(offered), offered, capacity, simulate);
    }


    private static final int DIRECTION_COOLDOWN = 60;
    private static final int COOLDOWN_INPUT = -DIRECTION_COOLDOWN;
    private static final int COOLDOWN_OUTPUT = DIRECTION_COOLDOWN;

    private static final InteractionResultHolder<FluidStack> FAILED_EXTRACT = new InteractionResultHolder<>(InteractionResult.FAIL, FluidStack.EMPTY);
    private static final InteractionResultHolder<FluidStack> PASSED_EXTRACT = new InteractionResultHolder<>(InteractionResult.PASS, FluidStack.EMPTY);

    public static final int NET_FLUID_AMOUNTS = 2;

    /** The number of pixels the fluid moves by per millisecond */
    public static final double FLOW_MULTIPLIER = 0.016;

    private final PipeApi.FluidTransferInfo fluidTransferInfo = PipeApi.getFluidTransferInfo(pipe.getDefinition());
    private final int transferPerTick = Math.max(0, fluidTransferInfo.transferPerTick);
    private final int transferDelayTicks = Math.max(1, (int) Math.ceil(fluidTransferInfo.transferDelayMultiplier));

    /** Per-section capacity derived from the pipe type's throughput/delay contract. */
    public final int capacity = fluidTransferInfo.bufferCapacity;

    private final Map<EnumPipePart, Section> sections = new EnumMap<>(EnumPipePart.class);
    private FluidStack currentFluid = FluidStack.EMPTY;
    // Server-side block-light cache. Fluid brightness can change without replacing the pipe block.
    private int lastEmittedLight = -1;
    private boolean serverIdle;
    private boolean clientIdle;
    private int currentDelay;
    private final buildcraft.lib.compat.transfer.TransferJournal<FluidTransferState> transferJournal =
        new buildcraft.lib.compat.transfer.TransferJournal<>(this::captureFluidTransfer, this::restoreFluidTransfer,
            old -> pipe.getHolder().getPipeTile().setChanged());

    private record FluidSectionState(int amount, int time, int[] incoming, int incomingTotal, int direction) {}
    private record FluidTransferState(FluidStack fluid, int delay, Map<EnumPipePart, FluidSectionState> sections,
        long lastSendTick, int sent, long lastReceiveTick, int received) {}

    private FluidTransferState captureFluidTransfer() {
        Map<EnumPipePart, FluidSectionState> states = new EnumMap<>(EnumPipePart.class);
        sections.forEach((part, s) -> states.put(part,
            new FluidSectionState(s.amount, s.currentTime, s.incoming.clone(), s.incomingTotalCache, s.ticksInDirection)));
        return new FluidTransferState(currentFluid.copy(), currentDelay, states, lastApiTransferTick, apiSentThisTick, lastApiReceiveTick, apiReceivedThisTick);
    }

    private void restoreFluidTransfer(FluidTransferState saved) {
        serverIdle = false;
        currentFluid = saved.fluid().copy();
        currentDelay = saved.delay();
        lastApiTransferTick = saved.lastSendTick();
        apiSentThisTick = saved.sent();
        lastApiReceiveTick = saved.lastReceiveTick();
        apiReceivedThisTick = saved.received();
        saved.sections().forEach((part, state) -> {
            Section s = sections.get(part);
            s.amount = state.amount(); s.currentTime = state.time(); s.incoming = state.incoming().clone();
            s.incomingTotalCache = state.incomingTotal(); s.ticksInDirection = state.direction();
        });
    }

    private final SafeTimeTracker tracker = new SafeTimeTracker(BCCoreConfig.networkUpdateRate, 4);
    private final AverageInt throughputAverage = new AverageInt(10);

    // Client fields for interpolating amounts
    private long lastMessage, lastMessageMinus1;
    private NetworkedObjectCache<FluidStack>.Link clientFluid = null;

    public PipeFlowFluids(IPipe pipe) {
        super(pipe);
        for (EnumPipePart part : EnumPipePart.VALUES) {
            sections.put(part, new Section(part));
        }
    }

    public PipeFlowFluids(IPipe pipe, CompoundTag nbt) {
        super(pipe, nbt);
        for (EnumPipePart part : EnumPipePart.VALUES) {
            sections.put(part, new Section(part));
        }
        if (nbt.contains("fluid")) {
            setFluid(readFluidStack(TilePipeHolder.getRegistryAccess(pipe), NbtCompat.getCompound(nbt, "fluid")));
        } else {
            setFluid(FluidStack.EMPTY);
        }

        for (EnumPipePart part : EnumPipePart.VALUES) {
            int direction = part.getIndex();
            if (nbt.contains("tank[" + direction + "]")) {
                CompoundTag compound = NbtCompat.getCompound(nbt, "tank[" + direction + "]");
                if (compound.contains("FluidType") || compound.contains("FluidName") || compound.contains("id")) {
                    FluidStack stack = readFluidStack(TilePipeHolder.getRegistryAccess(pipe), compound);
                    if (currentFluid.isEmpty()) {
                        setFluid(stack);
                    }
                    if (!stack.isEmpty() && FluidCompatRegistry.areEquivalent(stack, currentFluid)) {
                        sections.get(part).readFromNbt(compound);
                    }
                } else {
                    sections.get(part).readFromNbt(compound);
                }
            }
        }
    }

    private static FluidStack readFluidStack(HolderLookup.Provider registries, CompoundTag nbt) {
        return FluidStackUtil.parseOptional(registries, nbt);
    }

    private long lastApiTransferTick = Long.MIN_VALUE;
    private int apiSentThisTick;
    private long lastApiReceiveTick = Long.MIN_VALUE;
    private int apiReceivedThisTick;

    /** Matured, extractable fluid in the requested section, including variant components. */
    public buildcraft.api.v2.fluid.FluidVolume availableFluidForApi(Direction side) {
        if (side == null || currentFluid.isEmpty()) return buildcraft.api.v2.fluid.FluidVolume.empty();
        Section section = sections.get(EnumPipePart.fromFacing(side));
        int available = Math.max(0, section.getMaxDrained());
        if (available == 0) return buildcraft.api.v2.fluid.FluidVolume.empty();
        return FuelApiBridge.volumeOf(currentFluid.copyWithAmount(available));
    }

    /** Move matured fluid directly between loaded pipe sections without external handler callbacks. */
    public int transferFluidForApi(PipeFlowFluids target, Direction sourceSide, Direction targetSide,
                                   int maximum, boolean simulate) {
        if (target == null || target == this || sourceSide == null || targetSide == null
            || maximum <= 0 || currentFluid.isEmpty()) return 0;
        if (!target.currentFluid.isEmpty()
            && !FuelApiBridge.volumeOf(currentFluid.copyWithAmount(1)).sameVariant(
                FuelApiBridge.volumeOf(target.currentFluid.copyWithAmount(1)))) return 0;
        Section from = sections.get(EnumPipePart.fromFacing(sourceSide));
        Section to = target.sections.get(EnumPipePart.fromFacing(targetSide));
        long sourceTick = pipe.getHolder().getPipeWorld().getGameTime();
        long targetTick = target.pipe.getHolder().getPipeWorld().getGameTime();
        int leftSource = transferPerTick - (lastApiTransferTick == sourceTick ? apiSentThisTick : 0);
        int leftTarget = target.transferPerTick - (target.lastApiReceiveTick == targetTick ? target.apiReceivedThisTick : 0);
        int amount = Math.max(0, Math.min(maximum, Math.min(from.getMaxDrained(),
            Math.min(to.getMaxFilled(), Math.min(leftSource, leftTarget)))));
        amount = apiFluidLimit(buildcraft.api.v2.pipe.FluidMovementPhase.PIPE_TRANSFER,
            sourceSide, amount, target.capacity, simulate);
        if (amount <= 0) return 0;
        amount = target.apiFluidLimit(buildcraft.api.v2.pipe.FluidMovementPhase.PIPE_TRANSFER,
            targetSide, currentFluid.copyWithAmount(amount), amount, target.capacity, simulate);
        if (amount == 0 || simulate) return amount;
        // Snapshot both pipes before changing fluid, cooldowns or per-tick bandwidth.
        transferJournal.record();
        target.transferJournal.record();
        if (target.currentFluid.isEmpty()) target.setFluid(currentFluid.copy());
        int extracted = from.drainInternal(amount, true);
        if (extracted <= 0) return 0;
        int inserted = to.fill(extracted, FluidAction.EXECUTE);
        if (inserted < extracted) {
            // The target changed since capacity was calculated. Return any undelivered fluid.
            int refunded = from.fill(extracted - inserted, FluidAction.EXECUTE);
            if (refunded != extracted - inserted) {
                BCLog.logger.error("Pipe transfer could not restore {} mB at {}", extracted - inserted - refunded,
                    pipe.getHolder().getPipePos());
            }
        }
        if (inserted <= 0) return 0;
        from.ticksInDirection = COOLDOWN_OUTPUT;
        to.ticksInDirection = COOLDOWN_INPUT;
        if (lastApiTransferTick != sourceTick) apiSentThisTick = 0;
        lastApiTransferTick = sourceTick;
        apiSentThisTick += inserted;
        if (target.lastApiReceiveTick != targetTick) target.apiReceivedThisTick = 0;
        target.lastApiReceiveTick = targetTick;
        target.apiReceivedThisTick += inserted;
        return inserted;
    }

    public boolean requiresPeriodicSave() {
        for (EnumPipePart part : EnumPipePart.VALUES) {
            Section section = sections.get(part);
            if (section.amount > 0 || section.incomingTotalCache > 0) return true;
        }
        return false;
    }

    public CompoundTag writeToNbt() {
        CompoundTag nbt = super.writeToNbt();

        if (!currentFluid.isEmpty()) {
            nbt.put("fluid", FluidCompat.saveOptional(currentFluid, TilePipeHolder.getRegistryAccess(pipe)));

            for (EnumPipePart part : EnumPipePart.VALUES) {
                int direction = part.getIndex();
                CompoundTag subTag = new CompoundTag();
                sections.get(part).writeToNbt(subTag);
                nbt.put("tank[" + direction + "]", subTag);
            }
        }

        return nbt;
    }

    public boolean canConnect(Direction face, PipeFlow other) {
        return other instanceof IFlowFluid;
    }

    public boolean canConnect(Direction face, BlockEntity oTile) {
        return oTile != null && oTile.getLevel() != null &&
            oTile.getLevel().getCapability(Capabilities.Fluid.BLOCK, oTile.getBlockPos(), face.getOpposite()) != null;
    }

    public boolean canConnect(Direction face, Level level, BlockPos pos, @Nullable BlockEntity oTile) {
        return level.getCapability(Capabilities.Fluid.BLOCK, pos, face.getOpposite()) != null;
    }

    public ResourceHandler<FluidResource> resourceHandler(@Nullable Direction face) {
        Section section = sections.get(EnumPipePart.fromFacing(face));
        return new NativeSectionHandler(section);
    }

    private FluidStorage<FluidStack> adjacentFluidStorage(Direction from) {
        var nativeHandler = pipe.getHolder().getCapabilityFromPipe(from, Capabilities.Fluid.BLOCK);
        if (nativeHandler != null) return new NativeFluidStorage263(nativeHandler);
        return pipe instanceof Pipe runtime
            ? buildcraft.transport.api2.ApiExternalStorage263.fluid(runtime, from) : null;
    }

    private final class NativeSectionHandler implements ResourceHandler<FluidResource> {
        private final Section section;
        private NativeSectionHandler(Section section) { this.section = section; }
        private void requireIndex(int index) { java.util.Objects.checkIndex(index, 1); }
        public int size() { return 1; }
        public FluidResource getResource(int index) {
            requireIndex(index);
            return section.amount > 0 && !currentFluid.isEmpty() ? FluidResource.of(currentFluid) : FluidResource.EMPTY;
        }
        public long getAmountAsLong(int index) { requireIndex(index); return currentFluid.isEmpty() ? 0 : Math.max(0, section.amount); }
        public long getCapacityAsLong(int index, FluidResource resource) {
            requireIndex(index);
            return resource.isEmpty() || isValid(index, resource) ? capacity : 0;
        }
        public boolean isValid(int index, FluidResource resource) {
            requireIndex(index);
            return !resource.isEmpty() && section.isFluidValid(0, resource.toStack(1));
        }
        public int insert(int index, FluidResource resource, int amount, TransactionContext transaction) {
            requireIndex(index);
            TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
            if (amount == 0 || !isValid(index, resource)) return 0;
            try (Transaction nested = Transaction.open(transaction)) {
                int inserted = section.fill(resource.toStack(amount), false);
                if (inserted > 0) nested.commit();
                return inserted;
            }
        }
        public int extract(int index, FluidResource resource, int amount, TransactionContext transaction) {
            requireIndex(index);
            TransferPreconditions.checkNonEmptyNonNegative(resource, amount);
            // External pipes receive from an actively driven section; they never pull liquid out of its latency buffer.
            return 0;
        }
    }

    public void addDrops(NonNullList<ItemStack> toDrop, int fortune) {
        super.addDrops(toDrop, fortune);
        if (!currentFluid.isEmpty()) {
            int totalAmount = 0;
            for (EnumPipePart part : EnumPipePart.VALUES) {
                totalAmount += sections.get(part).amount;
            }
            if (totalAmount > 0) {
                FluidDropRuntime.addFluidDrops(toDrop, currentFluid.copyWithAmount(totalAmount));
            }
        }
    }

    public boolean doesContainFluid() {
        for (EnumPipePart part : EnumPipePart.VALUES) {
            if (sections.get(part).amount > 0) {
                return true;
            }
        }
        return false;
    }

    public boolean doesContainFluid(@NotNull FluidStack fluid) {
        return (fluid.isEmpty() || FluidCompatRegistry.areEquivalent(fluid, currentFluid)) ? doesContainFluid() : false;
    }

    @PipeEventHandler
    public static void addTriggers(PipeEventStatement.AddTriggerInternal event) {
        event.triggers.add(BCTransportStatements.TRIGGER_FLUIDS_TRAVERSING);
    }

    // IFlowFluid

    public FluidStack tryExtractFluid(int millibuckets, Direction from, @Nullable FluidStack filter, FluidAction simulate) {
        FluidExtractor extractor = (mb, c, handler) -> {
            // No explicit filter means "keep the pipe's current fluid if it has one, otherwise drain anything".
            // An explicit filter must be passed through unchanged.
            FluidStack selectedFilter = filter == null || filter.isEmpty() ? c : filter;
            return extractSimple(mb, selectedFilter, handler, simulate);
        };
        return tryExtractFluidInternal(millibuckets, from, extractor, simulate.simulate()).getObject();
    }

    public InteractionResultHolder<FluidStack> tryExtractFluidAdv(int millibuckets, Direction from, IFluidFilter filter,
        FluidAction simulate) {
        FluidExtractor extractor = (mb, c, handler) -> {
            if (!c.isEmpty()) {
                if (!filter.matches(c)) {
                    return FluidStack.EMPTY;
                }
                return extractSimple(mb, c, handler, simulate);
            }
            if (handler instanceof FilteredFluidStorage<FluidStack> handlerAdv) {
                // Preserve the native filtered-drain fast path, including its side restrictions.
                return handlerAdv.drain(filter::matches, mb, simulate.simulate());
            }

            // Search for the first valid fluid

            int tanks = handler.getTanks();
            if (tanks == 0) {
                return FluidStack.EMPTY;
            }
            for (int i=0; i< tanks;i++) {
                FluidStack contents = handler.getFluidInTank(i);
                if (!contents.isEmpty() && filter.matches(contents)) {
                    FluidStack extracted = extractSimple(mb, contents, handler, simulate);
                    if (!extracted.isEmpty()) {
                        return extracted;
                    }
                }
            }
            return FluidStack.EMPTY;
        };
        return tryExtractFluidInternal(millibuckets, from, extractor, simulate.simulate());
    }

    @FunctionalInterface
    private interface FluidExtractor {
        FluidStack extract(int millibuckets, FluidStack current, FluidStorage<FluidStack> handler);
    }

    private InteractionResultHolder<FluidStack> tryExtractFluidInternal(int millibuckets, Direction from,
        FluidExtractor extractor, boolean simulate) {
        if (from == null || millibuckets <= 0) {
            return FAILED_EXTRACT;
        }
        FluidStorage<FluidStack> fluidHandler = adjacentFluidStorage(from);
        if (fluidHandler == null) {
            return PASSED_EXTRACT;
        }
        Section section = sections.get(EnumPipePart.fromFacing(from));
        Section middle = sections.get(EnumPipePart.CENTER);
        millibuckets = Math.min(millibuckets, capacity * 2 - section.amount - middle.amount);
        if (millibuckets <= 0) {
            return FAILED_EXTRACT;
        }
        if (!simulate) transferJournal.record();
        FluidStack toAdd;
        try {
            toAdd = extractor.extract(millibuckets, currentFluid, fluidHandler);
        } catch (RuntimeException rejectedByHandler) {
            BCLog.logger.warn("Fluid handler rejected pipe extraction at {}", pipe.getHolder().getPipePos(), rejectedByHandler);
            return FAILED_EXTRACT;
        }
        if (toAdd == null || toAdd.isEmpty() || toAdd.getAmount() <= 0) {
            return FAILED_EXTRACT;
        }
        // Third-party handlers can return more than the requested amount. Put the
        // overage back rather than overflowing a pipe section or duplicating a fluid.
        if (toAdd.getAmount() > millibuckets) {
            if (!simulate) restoreUnexpectedFluid(fluidHandler, toAdd.copyWithAmount(toAdd.getAmount() - millibuckets));
            toAdd = toAdd.copyWithAmount(millibuckets);
        }
        millibuckets = toAdd.getAmount();
        if (currentFluid.isEmpty() && !simulate) {
            setFluid(toAdd);
        }
        int reallyFilled = section.fillInternal(millibuckets, !simulate);
        int leftOver = millibuckets - reallyFilled;
        reallyFilled += middle.fillInternal(leftOver, !simulate);
        if (!simulate) {
            section.ticksInDirection = COOLDOWN_INPUT;
        }
        if (reallyFilled != millibuckets) {
            if (!simulate && reallyFilled < millibuckets) {
                restoreUnexpectedFluid(fluidHandler, toAdd.copyWithAmount(millibuckets - reallyFilled));
                toAdd = toAdd.copyWithAmount(Math.max(0, reallyFilled));
            }
            BCLog.logger.warn(
                "[tryExtractFluidAdv] Filled "
                + reallyFilled + " != extracted " + millibuckets //
                + " (handler = " + fluidHandler.getClass() + ") @" + pipe.getHolder().getPipePos()
            );
        }
        return reallyFilled > 0
            ? new InteractionResultHolder<>(InteractionResult.SUCCESS, toAdd) : FAILED_EXTRACT;
    }

    /** Best effort recovery after a broken external fluid handler violates its transfer contract. */
    private static void restoreUnexpectedFluid(FluidStorage<FluidStack> handler, FluidStack amount) {
        if (amount == null || amount.isEmpty()) return;
        try {
            int accepted = handler.fill(amount, false);
            if (accepted < amount.getAmount()) {
                BCLog.logger.error("External fluid handler rejected {} mB during transfer recovery",
                    amount.getAmount() - Math.max(0, accepted));
            }
        } catch (RuntimeException refusedRefund) {
            BCLog.logger.error("External fluid handler failed to restore {} mB", amount.getAmount(), refusedRefund);
        }
    }

    private static FluidStack extractSimple(int millibuckets, FluidStack filter, FluidStorage<FluidStack> handler,
        FluidAction simulate) {
        if (filter.isEmpty()) {
            return handler.drain(millibuckets, simulate.simulate());
        }
        filter = filter.copy();
        filter.setAmount(millibuckets);
        FluidStack drained = handler.drain(filter, simulate.simulate());
        if (!drained.isEmpty()) {
            if (!FluidCompatRegistry.areEquivalent(filter, drained)) {
                String detail = "(Filter = " + StringUtilBC.fluidToString(filter);
                detail += ",\nactually drained = " + StringUtilBC.fluidToString(drained) + ")";
                detail += ",\nIFluidHandler = " + handler.getClass() + "(" + handler + ")";
                // A third-party fluid storage violated the filtered-drain contract.
                // Attempt to return it instead of crashing the server or silently discarding it.
                if (simulate.execute()) {
                    restoreUnexpectedFluid(handler, drained);
                }
                BCLog.logger.warn("Ignoring invalid filtered fluid transfer: {}", detail);
                return FluidStack.EMPTY;
            }
        }
        return drained;
    }

    public int insertFluidsForce(FluidStack fluid, @Nullable Direction from, FluidAction simulate) {
        Section s = sections.get(EnumPipePart.CENTER);
        if (fluid.isEmpty() || fluid.getAmount() == 0) {
            return 0;
        }
        if (!currentFluid.isEmpty() && !FluidCompatRegistry.areEquivalent(currentFluid, fluid)) {
            return 0;
        }
        if (currentFluid.isEmpty() && simulate.execute()) {
            setFluid(fluid.copy());
        }
        int filled = s.fill(fluid.getAmount(), simulate);
        if (filled == 0) {
            return 0;
        }
        if (simulate.simulate()) {
            return filled;
        }
        if (from != null) {
            sections.get(EnumPipePart.fromFacing(from)).ticksInDirection = COOLDOWN_INPUT;
        }
        return filled;
    }

    @NotNull
    public FluidStack extractFluidsForce(int min, int max, @Nullable Direction section, FluidAction simulate) {
        if (min > max) {
            throw new IllegalArgumentException("Minimum (" + min + ") > maximum (" + max + ")");
        }
        if (max < 0) {
            return FluidStack.EMPTY;
        }
        Section s = sections.get(EnumPipePart.fromFacing(section));
        if (s.amount < min) {
            return FluidStack.EMPTY;
        }
        int amount = MathUtil.clamp(s.amount, min, max);
        FluidStack fluid = currentFluid.copyWithAmount(amount);
        if (simulate.execute()) {
            s.forceDrain(amount);
            if (s.amount == 0) {
                boolean isEmpty = true;
                for (Section s2 : sections.values()) {
                    isEmpty &= s2.amount == 0;
                }
                if (isEmpty) {
                    setFluid(FluidStack.EMPTY);
                }
            }
        }
        return fluid;
    }

    // IDebuggable

    public void getDebugInfo(List<String> left, List<String> right, Direction side) {
        boolean isClientSide = pipe.getHolder().getPipeWorld().isClientSide();

        FluidStack fluid = isClientSide ? getFluidStackForRender() : currentFluid;
        left.add(" - FluidType = " + (fluid.isEmpty() ? "empty" : FluidCompat.getDisplayName(fluid)));

        for (EnumPipePart part : EnumPipePart.VALUES) {
            Section section = sections.get(part);
            if (section == null) {
                continue;
            }
            StringBuilder line = new StringBuilder(" - " + LocaleUtil.localizeFacing(part.face) + " = ");
            int amount = isClientSide ? section.target : section.amount;
            line.append(amount > 0 ? BCTextFormat.GREEN : "");
            line.append(amount).append("").append(BCTextFormat.RESET).append("mB");
            line.append(" ").append(section.getCurrentDirection()).append(" (").append(section.ticksInDirection).append(
                ")"
            );

            line.append(" [");
            int last = -1;
            int skipped = 0;

            for (int i : section.incoming) {
                if (i != last) {
                    if (skipped > 0) {
                        line.append("...").append(skipped).append("... ");
                        skipped = 0;
                    }
                    last = i;
                    line.append(i).append(", ");
                } else {
                    skipped++;
                }
            }
            if (skipped > 0) {
                line.append("...").append(skipped).append("... ");
                skipped = 0;
            }
            line.append("0]");

            left.add(line.toString());
        }
    }

    // Rendering

    public FluidStack getFluidStackForRender() {
        return clientFluid == null ? FluidStack.EMPTY : clientFluid.get();
    }

    public double[] getAmountsForRender(float partialTicks) {
        double[] arr = new double[7];
        for (EnumPipePart part : EnumPipePart.VALUES) {
            Section s = sections.get(part);
            arr[part.getIndex()] = s.clientAmountLast * (1 - partialTicks) + s.clientAmountThis * (partialTicks);
        }
        return arr;
    }

    public Vec3[] getOffsetsForRender(float partialTicks) {
        Vec3[] arr = new Vec3[7];
        for (EnumPipePart part : EnumPipePart.VALUES) {
            Section s = sections.get(part);
            if (s.offsetLast != null & s.offsetThis != null) {
                arr[part.getIndex()] = s.offsetLast.scale(1 - partialTicks).add(s.offsetThis.scale(partialTicks));
            }
        }
        return arr;
    }

    // Internal logic

    /** Dynamic luminous-fluid light, with no glow when all pipe sections are empty. */
    public int getEmittedFluidLight() {
        if (currentFluid.isEmpty()) return 0;
        for (Section section : sections.values()) {
            if (section.amount > 0) {
                return Math.max(0, Math.min(15, currentFluid.getFluid().getFluidType().getLightLevel()));
            }
        }
        return 0;
    }

    private void setFluid(FluidStack fluid) {
        transferJournal.record();
        serverIdle = false;
        currentFluid = FluidCompatRegistry.canonicalize(fluid);
        fluid = currentFluid;
        if (fluid.isEmpty()) {
            currentDelay = (int) transferDelayTicks;
            // (int) (fluidTransferInfo.transferDelayMultiplier * fluid.getFluid().getViscosity(fluid) / 100);
        } else {
            currentDelay = (int) transferDelayTicks;
        }
        for (Section section : sections.values()) {
            if (section.incoming.length == currentDelay) {
                Arrays.fill(section.incoming, 0);
            } else {
                section.incoming = new int[currentDelay];
            }
            section.incomingTotalCache = 0;
            section.currentTime = 0;
            section.ticksInDirection = 0;
        }
    }

    public void onTick() {
        Level world = pipe.getHolder().getPipeWorld();
        if (world.isClientSide()) {
            if (clientIdle) return;
            boolean idle = true;
            for (EnumPipePart part : EnumPipePart.VALUES) {
                Section section = sections.get(part);
                section.tickClient();
                idle &= section.target == 0 && section.clientAmountThis == 0
                    && section.clientAmountLast == 0 && section.ticksInDirection == 0;
            }
            clientIdle = idle;
            return;
        }
        // Keep ticking until the final empty-state packet and rolling throughput have settled.
        if (serverIdle && currentFluid.isEmpty()) return;

        int movedFromCentre = 0;
        int movedToCentre = 0;
        if (!currentFluid.isEmpty()) {
            // int timeSlot = (int) (world.getTotalWorldTime() % currentDelay);
            int totalFluid = 0;
            boolean canOutput = false;

            for (EnumPipePart part : EnumPipePart.VALUES) {
                Section section = sections.get(part);
                section.currentTime = (section.currentTime + 1) % currentDelay;
                section.advanceForMovement();
                totalFluid += section.amount;
                if (part.face != null && section.getCurrentDirection().canOutput() && section.getMaxDrained() > 0) {
                    canOutput = true;
                }
            }
            if (totalFluid == 0) {
                setFluid(FluidStack.EMPTY);
            } else {
                // Fluid movement is split into 3 parts
                // - move from pipe (to other tiles)
                // - move from center (to sides)
                // - move into center (from sides)

                if (canOutput) {
                    moveFromPipe();
                }
                movedFromCentre = moveFromCenter();
                movedToCentre = moveToCenter();
            }

            // tick cooldowns
            for (EnumPipePart part : EnumPipePart.VALUES) {
                Section section = sections.get(part);
                if (section.ticksInDirection > 0) {
                    section.ticksInDirection--;
                } else if (section.ticksInDirection < 0) {
                    section.ticksInDirection++;
                }
            }
        }

        // Recompute block light only when fluid volume crosses zero or the liquid type
        // changes brightness. The light engine must run on the owning server level.
        int emittedLight = getEmittedFluidLight();
        if (emittedLight != lastEmittedLight) {
            lastEmittedLight = emittedLight;
            if (world.hasChunkAt(pipe.getHolder().getPipePos())) {
                world.getChunkSource().getLightEngine().checkBlock(pipe.getHolder().getPipePos());
            }
        }

        int throughputThisTick = Math.min(transferPerTick, Math.max(movedFromCentre, movedToCentre));
        throughputAverage.tick(Math.max(0, throughputThisTick));

        boolean send = false;

        for (EnumPipePart part : EnumPipePart.VALUES) {
            Section section = sections.get(part);
            if (section.amount != section.lastSentAmount) {
                send = true;
                break;
            } else {
                Dir should = Dir.get(section.ticksInDirection);
                if (section.lastSentDirection != should) {
                    send = true;
                    break;
                }
            }
        }

        if (send && tracker.markTimeIfDelay(world)) {
            // send a net update
            sendPayload(NET_FLUID_AMOUNTS);
        }
        serverIdle = !send && currentFluid.isEmpty() && throughputAverage.isEmpty();
    }

    private void moveFromPipe() {
        for (EnumPipePart part : EnumPipePart.FACES) {
            Section section = sections.get(part);
            if (section.getCurrentDirection().canOutput()) {
                int maxDrain = section.drainInternal(transferPerTick, false);
                if (maxDrain <= 0) {
                    continue;
                }
                boolean allowed = true;
                if (pipe.getHolder().hasEventHandlers(PipeEventFluid.SideCheck.class)) {
                    PipeEventFluid.SideCheck sideCheck = new PipeEventFluid.SideCheck(pipe.getHolder(), this, currentFluid);
                    sideCheck.disallowAllExcept(part.face);
                    pipe.getHolder().fireEvent(sideCheck);
                    allowed = sideCheck.getOrder().size() == 1;
                }
                if (allowed) {
                    maxDrain = apiFluidLimit(buildcraft.api.v2.pipe.FluidMovementPhase.OUTPUT,
                        part.face, maxDrain, transferPerTick, false);
                    if (maxDrain <= 0) continue;
                    FluidStorage<FluidStack> fluidHandler = adjacentFluidStorage(part.face);
                    if (fluidHandler == null) continue;

                    FluidStack fluidToPush = currentFluid.copyWithAmount(maxDrain);

                    if (fluidToPush.getAmount() > 0) {
                        int filled;
                        try {
                            filled = fluidHandler.fill(fluidToPush, false);
                        } catch (RuntimeException rejectedByHandler) {
                            // Untrusted external capabilities must never crash the pipe's server tick.
                            // Leave the local fluid untouched when insertion fails.
                            BCLog.logger.warn("External fluid handler failed during pipe output at {}",
                                pipe.getHolder().getPipePos(), rejectedByHandler);
                            continue;
                        }
                        if (filled < 0 || filled > fluidToPush.getAmount()) {
                            BCLog.logger.warn("External fluid handler returned invalid inserted amount {} of {} at {}",
                                filled, fluidToPush.getAmount(), pipe.getHolder().getPipePos());
                            filled = Math.max(0, Math.min(fluidToPush.getAmount(), filled));
                        }
                        if (filled > 0) {
                            section.drainInternal(filled, true);
                            section.ticksInDirection = COOLDOWN_OUTPUT;
                        }
                    }
                }
            }
        }
    }

    /** Whether the neighbouring storage would take fluid from this pipe right now (simulated, 1 mB). */
    private boolean neighbourAccepts(FluidStorage<FluidStack> neighbour) {
        try {
            return neighbour.fill(currentFluid.copyWithAmount(1), true) > 0;
        } catch (RuntimeException rejectedByHandler) {
            return false;
        }
    }

    private int moveFromCenter() {
        int moved = 0;
        Section center = sections.get(EnumPipePart.CENTER);
        // Split liquids moving to output equally based on flowrate, how much each side can accept and available liquid
        int totalAvailable = center.getMaxDrained();
        if (totalAvailable < 1) {
            return 0;
        }

        int flowRate = transferPerTick;
        Set<Direction> realDirections = EnumSet.noneOf(Direction.class);

        // Move liquid from the center to the output sides
        for (EnumPipePart part : EnumPipePart.FACES) {
            Direction direction = part.face;
            Section section = sections.get(part);
            if (!section.getCurrentDirection().canOutput()) {
                continue;
            }
            if (section.getMaxFilled() <= 0) {
                continue;
            }
            // Do not buffer fluid into a side whose neighbour refuses it right now (full, or taken as an input by an
            // opposing flow). Doing so re-marks the side as OUT every tick, which locks out the opposing flow and
            // back-fills it with this pipe's fluid.
            FluidStorage<FluidStack> neighbour = adjacentFluidStorage(direction);
            if (neighbour != null && neighbourAccepts(neighbour)) {
                realDirections.add(direction);
            }
        }

        if (realDirections.size() > 0) {
            Set<Direction> set = realDirections;
            if (pipe.getHolder().hasEventHandlers(PipeEventFluid.SideCheck.class)) {
                PipeEventFluid.SideCheck sideCheck = new PipeEventFluid.SideCheck(pipe.getHolder(), this, currentFluid);
                sideCheck.disallowAllExcept(realDirections);
                pipe.getHolder().fireEvent(sideCheck);
                set = sideCheck.getOrder();
            }

            List<Direction> random;
            if (pipe instanceof Pipe runtimePipe) {
                if (runtimePipe.componentsOfType(FluidRouteComponent.class).isEmpty()) {
                    // Default routing uses unit weights. Preserve its RNG and stable tie order without maps.
                    random = WeightedOrder.uniformOrder(set, () -> pipe.getHolder().getPipeWorld().getRandom().nextLong());
                } else {
                    EnumSet<Direction> inputs = EnumSet.noneOf(Direction.class);
                    for (EnumPipePart part : EnumPipePart.FACES) {
                        if (sections.get(part).getCurrentDirection().canInput()) inputs.add(part.face);
                    }
                    random = runtimePipe.applyFluidRouting(
                        inputs,
                        FuelApiBridge.volumeOf(currentFluid.copyWithAmount(totalAvailable)),
                        set
                    );
                }
            } else {
                random = new ArrayList<>(set);
                Collections.shuffle(random);
            }

            if (random.isEmpty()) return 0;
            for (Direction direction : random) {
                Section section = sections.get(EnumPipePart.fromFacing(direction));
                int available = section.fill(flowRate, FluidAction.SIMULATE);
                int amountToPush = EqualFlowMath.share(available, flowRate, random.size(), totalAvailable);

                amountToPush = center.drainInternal(amountToPush, false);
                amountToPush = apiFluidLimit(buildcraft.api.v2.pipe.FluidMovementPhase.FROM_CENTRE,
                    direction, amountToPush, flowRate, false);
                if (amountToPush > 0) {
                    int filled = section.fill(amountToPush, FluidAction.EXECUTE);
                    if (filled > 0) {
                        center.drainInternal(filled, true);
                        moved += filled;
                        section.ticksInDirection = COOLDOWN_OUTPUT;
                    }
                    // flow[direction.ordinal()] = 1;
                }
            }
        }
        return Math.min(transferPerTick, moved);
    }

    private int moveToCenter() {
        int moved = 0;
        int transferInCount = 0;
        Section center = sections.get(EnumPipePart.CENTER);
        int spaceAvailable = capacity - center.amount;
        if (spaceAvailable <= 0 || center.getMaxFilled() <= 0) {
            return 0;
        }
        int flowRate = transferPerTick;

        // Gathering offers does not change any section; only the later ordered loop moves fluid.
        int[] inputPerTick = null;
        for (EnumPipePart part : EnumPipePart.FACES) {
            Section section = sections.get(part);
            if (section.getCurrentDirection().canInput()) {
                int offered = section.drainInternal(flowRate, false);
                if (offered > 0) {
                    if (inputPerTick == null) inputPerTick = new int[6];
                    inputPerTick[part.getIndex()] = offered;
                    transferInCount++;
                }
            }
        }

        boolean hasPreMove = pipe.getHolder().hasEventHandlers(PreMoveToCentre.class);
        if (inputPerTick == null) {
            if (!hasPreMove && !pipe.getHolder().hasEventHandlers(OnMoveToCentre.class)) return 0;
            inputPerTick = new int[6];
        }
        int[] totalOffered = inputPerTick;
        if (hasPreMove) {
            totalOffered = Arrays.copyOf(inputPerTick, 6);
            PreMoveToCentre preMove = new PreMoveToCentre(
                pipe.getHolder(), this, currentFluid, Math.min(flowRate, spaceAvailable), totalOffered, inputPerTick
            );
            // Event handlers edit the array in-place.
            pipe.getHolder().fireEvent(preMove);
        }
        for (EnumPipePart part : EnumPipePart.FACES) {
            Direction side = part.face;
            int index = side.ordinal();
            inputPerTick[index] = apiFluidLimit(buildcraft.api.v2.pipe.FluidMovementPhase.BEFORE_CENTRE,
                side, Math.max(0, Math.min(totalOffered[index], inputPerTick[index])), spaceAvailable, false);
        }

        // Never reuse arrays that were exposed to event handlers.
        int[] fluidLeavingSide = hasPreMove ? new int[6] : inputPerTick;

        // Work out how much fluid should leave
        int left = Math.min(flowRate, spaceAvailable);
        for (EnumPipePart part : EnumPipePart.FACES) {
            Section section = sections.get(part);
            // Move liquid from input sides to the centre
            int i = part.getIndex();
            int offered = inputPerTick[i];
            fluidLeavingSide[i] = 0;
            if (offered > 0) {
                int amountToDrain = EqualFlowMath.share(offered, flowRate, transferInCount, spaceAvailable);
                if (amountToDrain > left) {
                    amountToDrain = left;
                }
                int amountToPush = section.drainInternal(amountToDrain, false);
                if (amountToPush > 0) {
                    fluidLeavingSide[i] = amountToPush;
                    left -= amountToPush;
                }
            }
        }

        int[] fluidEnteringCentre = fluidLeavingSide;
        // Check again after pre-move/API callbacks, which may change the subscriptions.
        if (pipe.getHolder().hasEventHandlers(OnMoveToCentre.class)) {
            fluidEnteringCentre = Arrays.copyOf(fluidLeavingSide, 6);
            OnMoveToCentre move = new OnMoveToCentre(
                pipe.getHolder(), this, currentFluid, fluidLeavingSide, fluidEnteringCentre
            );
            pipe.getHolder().fireEvent(move);
        }
        for (EnumPipePart part : EnumPipePart.FACES) {
            Direction side = part.face;
            int index = side.ordinal();
            int leaving = Math.max(0, fluidLeavingSide[index]);
            int entering = Math.max(0, fluidEnteringCentre[index]);
            int allowed = apiFluidLimit(buildcraft.api.v2.pipe.FluidMovementPhase.TO_CENTRE,
                side, Math.min(leaving, entering), spaceAvailable, false);
            if (allowed < Math.min(leaving, entering)) {
                fluidLeavingSide[index] = allowed;
                fluidEnteringCentre[index] = allowed;
            }
        }

        for (EnumPipePart part : EnumPipePart.FACES) {
            Section section = sections.get(part);
            int i = part.getIndex();
            int leaving = fluidLeavingSide[i];
            if (leaving > 0) {
                int actuallyDrained = section.drainInternal(leaving, true);
                if (actuallyDrained != leaving) {
                    BCLog.logger.warn("Pipe {} drained {} of requested {} mB from {}",
                        pipe.getHolder().getPipePos(), actuallyDrained, leaving, part);
                }
                if (actuallyDrained > 0) {
                    section.ticksInDirection = COOLDOWN_INPUT;
                }
                int entering = fluidEnteringCentre[i];
                if (entering > 0) {
                    int moving = Math.min(entering, actuallyDrained);
                    int actuallyFilled = center.fill(moving, FluidAction.EXECUTE);
                    // Refund only what the centre refused of the requested fill.
                    // Do not refund (actuallyDrained - entering): OnMoveToCentre uses that
                    // difference to destroy fluid (void fluid pipe zeros entering).
                    if (actuallyFilled < moving) {
                        int refunded = section.fill(moving - actuallyFilled, FluidAction.EXECUTE);
                        if (refunded != moving - actuallyFilled) {
                            BCLog.logger.error("Failed to restore {} mB in pipe {} after centre rejection",
                                moving - actuallyFilled - refunded, pipe.getHolder().getPipePos());
                        }
                    }
                    moved += actuallyFilled;
                }
                // entering == 0: the event destroyed the drained fluid. Do not refund it.
            }
        }
        return Math.min(transferPerTick, moved);
    }

    /** Rolling server-side fluid throughput through the pipe centre, in mB/t. */
    public int getAverageThroughput() {
        return Math.min(transferPerTick, Math.max(0, (int) Math.round(throughputAverage.getAverage())));
    }

    /** Declared fluid throughput ceiling for this pipe, in mB/t. */
    public int getTransferCapacityPerTick() {
        return Math.max(0, transferPerTick);
    }

    public void writePayload(int id, FriendlyByteBuf buffer, BCNetworkSide side) {
        if (side == BCNetworkSide.SERVER) {
            if (id == NET_FLUID_AMOUNTS || id == NET_ID_FULL_STATE) {
                boolean full = id == NET_ID_FULL_STATE;
                if (currentFluid.isEmpty()) {
                    buffer.writeBoolean(false);
                } else {
                    buffer.writeBoolean(true);
                    buffer.writeInt(BuildCraftObjectCaches.CACHE_FLUIDS.server().store(currentFluid));
                }
                for (EnumPipePart part : EnumPipePart.VALUES) {
                    Section section = sections.get(part);
                    if (full) {
                        buffer.writeVarInt(section.amount);
                    } else if (section.amount == section.lastSentAmount) {
                        buffer.writeBoolean(false);
                    } else {
                        buffer.writeBoolean(true);
                        buffer.writeVarInt(section.amount);
                        section.lastSentAmount = section.amount;
                    }
                    Dir should = Dir.get(section.ticksInDirection);
                    buffer.writeEnum(should); // This writes out 2 bits so don't bother with a boolean flag
                    section.lastSentDirection = should;
                }
            }
        }
    }

    public void readPayload(int id, FriendlyByteBuf buffer, BCNetworkSide side) throws IOException {
        if (side == BCNetworkSide.CLIENT) {
            if (id == NET_FLUID_AMOUNTS || id == NET_ID_FULL_STATE) {
                clientIdle = false;
                boolean full = id == NET_ID_FULL_STATE;
                if (buffer.readBoolean()) {
                    int fluidId = buffer.readInt();
                    clientFluid = BuildCraftObjectCaches.CACHE_FLUIDS.client().retrieve(fluidId);
                }
                for (EnumPipePart part : EnumPipePart.VALUES) {
                    Section section = sections.get(part);
                    if (full || buffer.readBoolean()) {
                        section.target = buffer.readVarInt();
                        if (full) {
                            section.clientAmountLast = section.clientAmountThis = section.target;
                        }
                    }

                    Dir dir = buffer.readEnum(Dir.class);
                    section.ticksInDirection = dir == Dir.NONE ? 0 : dir == Dir.IN ? COOLDOWN_INPUT : COOLDOWN_OUTPUT;
                }
                lastMessageMinus1 = lastMessage;
                lastMessage = pipe.getHolder().getPipeWorld().getGameTime();
            }
        }
    }

    /** Holds data about a single section of this pipe. */
    class Section implements FluidStorage<FluidStack> {
        final EnumPipePart part;

        int amount = 0;

        int lastSentAmount = 0;

        Dir lastSentDirection = Dir.NONE;

        int currentTime = 0;

        /** Map of [time] -> [amount inserted]. Used to implement the delayed fluid travelling. */
        int[] incoming = new int[1];

        int incomingTotalCache = 0;

        /** If 0 then fluids can move from this in either direction. If less than 0 then fluids can only move into this
         * section from other tiles, and outputs to other sections. If greater than 0 then fluids can only move out of
         * this section into other tiles. */
        int ticksInDirection = 0;

        // Client side fields

        /** Used to interpolate between {@link #clientAmountThis} and {@link #clientAmountLast} for rendering. */
        int clientAmountThis, clientAmountLast;

        /** Holds the amount of fluid was last sent to us from the sever */
        int target = 0;

        Vec3 offsetLast, offsetThis;

        Section(EnumPipePart part) {
            this.part = part;
        }

        void writeToNbt(CompoundTag nbt) {
            nbt.putInt("capacity", amount);
            nbt.putInt("lastSentAmount", lastSentAmount);
            nbt.putInt("ticksInDirection", ticksInDirection);
            nbt.putInt("currentTime", currentTime);

            for (int i = 0; i < incoming.length; ++i) {
                nbt.putInt("in[" + i + "]", incoming[i]);
            }
        }

        void readFromNbt(CompoundTag nbt) {
            this.amount = Math.max(0, NbtCompat.getInt(nbt, "capacity"));
            this.lastSentAmount = Math.max(0, NbtCompat.getInt(nbt, "lastSentAmount"));
            this.ticksInDirection = NbtCompat.getInt(nbt, "ticksInDirection");
            this.currentTime = incoming.length == 0 ? 0 : Math.floorMod(NbtCompat.getInt(nbt, "currentTime"), incoming.length);

            incomingTotalCache = 0;
            for (int i = 0; i < incoming.length; ++i) {
                incomingTotalCache += incoming[i] = Math.max(0, NbtCompat.getInt(nbt, "in[" + i + "]"));
            }
            trimDelayedFluidToAmount();
        }

        /** @return The maximum amount of fluid that can be inserted into this pipe on this tick. */
        int getMaxFilled() {
            int availableTotal = capacity - amount;
            int availableThisTick = transferPerTick - incoming[currentTime];
            return Math.min(availableTotal, availableThisTick);
        }

        /** @return The maximum amount of fluid that can be extracted out of this pipe this tick. */
        int getMaxDrained() {
            return Math.min(Math.max(0, amount - incomingTotalCache), transferPerTick);
        }

        /** @return The fluid filled */
        int fill(int maxFill, FluidAction doFill) {
            int amountToFill = Math.min(getMaxFilled(), maxFill);
            if (amountToFill <= 0) {
                return 0;
            }
            if (doFill == FluidAction.EXECUTE) {
                transferJournal.record();
                incoming[currentTime] += amountToFill;
                incomingTotalCache += amountToFill;
                amount += amountToFill;
            }
            return amountToFill;
        }

        public int fillInternal(int maxFill, boolean doFill) {
            int amountToFill = Math.min(capacity - amount, maxFill);
            if (amountToFill <= 0) {
                return 0;
            }
            if (doFill) {
                transferJournal.record();
                incoming[currentTime] += amountToFill;
                incomingTotalCache += amountToFill;
                amount += amountToFill;
            }
            return amountToFill;
        }

        /** @param maxDrain
         * @param doDrain
         * @return The amount drained */
        int drainInternal(int maxDrain, boolean doDrain) {
            maxDrain = Math.min(maxDrain, getMaxDrained());
            if (maxDrain <= 0) {
                return 0;
            } else {
                if (doDrain) {
                    transferJournal.record();
                    amount -= maxDrain;
                }
                return maxDrain;
            }
        }

        void forceDrain(int maxDrain) {
            int drained = Math.min(Math.max(0, maxDrain), amount);
            if (drained <= 0) {
                return;
            }
            int matured = Math.max(0, amount - incomingTotalCache);
            int delayedToRemove = Math.max(0, drained - matured);
            amount -= drained;
            removeDelayedFluid(delayedToRemove);
            trimDelayedFluidToAmount();
        }

        private void trimDelayedFluidToAmount() {
            if (incomingTotalCache > amount) {
                removeDelayedFluid(incomingTotalCache - amount);
            }
        }

        private void removeDelayedFluid(int toRemove) {
            int remaining = Math.min(Math.max(0, toRemove), incomingTotalCache);
            // Drain the newest delayed buckets first so already-aged fluid keeps its original latency.
            for (int age = 0; age < incoming.length && remaining > 0; age++) {
                int index = Math.floorMod(currentTime - age, incoming.length);
                int removed = Math.min(incoming[index], remaining);
                incoming[index] -= removed;
                incomingTotalCache -= removed;
                remaining -= removed;
            }
        }

        void advanceForMovement() {
            incomingTotalCache -= incoming[currentTime];
            incoming[currentTime] = 0;
        }

        void setTime(int current) {
            currentTime = current;
        }

        Dir getCurrentDirection() {
            Dir dir = ticksInDirection == 0 ? Dir.NONE : ticksInDirection < 0 ? Dir.IN : Dir.OUT;
            return dir;
        }

        /** @return True if this still contains fluid, false if not. */
        boolean tickClient() {
            clientAmountLast = clientAmountThis;

            if (target != clientAmountThis) {
                int delta = target - clientAmountThis;
                long msgDelta = lastMessage - lastMessageMinus1;
                msgDelta = MathUtil.clamp((int) msgDelta, 1, 60);
                if (Math.abs(delta) < msgDelta) {
                    clientAmountThis += delta;
                } else {
                    clientAmountThis += delta / (int) msgDelta;
                }
            }

            if (offsetThis == null || (clientAmountThis == 0 && clientAmountLast == 0)) {
                offsetThis = Vec3.ZERO;
            }
            offsetLast = offsetThis;

            if (part.face == null) {
                Vec3 dir = Vec3.ZERO;
                // Firstly find all the outgoing faces
                for (EnumPipePart p : EnumPipePart.FACES) {
                    Section s = sections.get(p);
                    if (s.ticksInDirection > 0) {
                        dir = dir.add(p.face.getStepX(), p.face.getStepY(), p.face.getStepZ());
                    }
                }
                // If that failed then find all of the incoming faces
                for (EnumPipePart p : EnumPipePart.FACES) {
                    Section s = sections.get(p);
                    if (s.ticksInDirection < 0) {
                        dir = dir.add(-p.face.getStepX(), -p.face.getStepY(), -p.face.getStepZ());
                    }
                }
                dir = new Vec3(Math.signum(dir.x), Math.signum(dir.y), Math.signum(dir.z));
                offsetThis = offsetThis.add(dir.scale(-FLOW_MULTIPLIER));
            } else {
                double mult = Math.signum(ticksInDirection);
                offsetThis = VecUtil.offset(offsetLast, part.face, -FLOW_MULTIPLIER * (mult));
            }

            double dx = offsetThis.x >= 0.5 ? -1 : offsetThis.x <= -0.5 ? 1 : 0;
            double dy = offsetThis.y >= 0.5 ? -1 : offsetThis.y <= -0.5 ? 1 : 0;
            double dz = offsetThis.z >= 0.5 ? -1 : offsetThis.z <= -0.5 ? 1 : 0;
            if (dx != 0 || dy != 0 || dz != 0) {
                offsetThis = offsetThis.add(dx, dy, dz);
                offsetLast = offsetLast.add(dx, dy, dz);
            }
            return clientAmountThis > 0 | clientAmountLast > 0;
        }

        // IFluidHandler

        @Deprecated
        public FluidStack drain(FluidStack resource, boolean simulate) {
            return FluidStack.EMPTY;
        }

        public FluidStack drain(int maxDrain, boolean simulate) {
            return FluidStack.EMPTY;
        }

        public int fill(FluidStack resource, boolean simulate) {
            if (!getCurrentDirection().canInput() || !pipe.isConnected(part.face) || resource.isEmpty()) {
                return 0;
            }
            resource = resource.copy();
            PipeEventFluid.TryInsert tryInsert = new PipeEventFluid.TryInsert(
                pipe.getHolder(), PipeFlowFluids.this, part.face, resource
            );
            pipe.getHolder().fireEvent(tryInsert);
            if (tryInsert.isCanceled()) {
                return 0;
            }

            if (currentFluid.isEmpty() || FluidCompatRegistry.areEquivalent(currentFluid, resource)) {
                FluidAction action = simulate ? FluidAction.SIMULATE : FluidAction.EXECUTE;
                int offered = apiFluidLimit(buildcraft.api.v2.pipe.FluidMovementPhase.INSERT,
                    part.face, resource, resource.getAmount(), capacity, simulate);
                if (offered > 0 && !simulate && currentFluid.isEmpty()) setFluid(resource.copy());
                int filled = offered <= 0 ? 0 : fill(offered, action);
                if (filled > 0 && !simulate) {
                    ticksInDirection = COOLDOWN_INPUT;
                }
                return filled;
            }
            return 0;
        }

        public int getTanks() {
            return 1;
        }

        public @NotNull FluidStack getFluidInTank(int tank) {
            if (tank != 0 || amount <= 0 || currentFluid.isEmpty()) {
                return FluidStack.EMPTY;
            }
            return currentFluid.copyWithAmount(amount);
        }

        public int getTankCapacity(int tank) {
            return tank == 0 ? capacity : 0;
        }

        public boolean isFluidValid(int tank, @NotNull FluidStack stack) {
            if (tank != 0 || stack.isEmpty() || part.face == null) {
                return false;
            }
            if (!getCurrentDirection().canInput() || !pipe.isConnected(part.face)) {
                return false;
            }
            return currentFluid.isEmpty() || FluidCompatRegistry.areEquivalent(currentFluid, stack);
        }
    }

    /** Enum used for the current direction that a fluid is flowing. */
    enum Dir {
        IN(-1),
        NONE(0),
        OUT(1);

        final byte nbtValue;

        private Dir(int nbtValue) {
            this.nbtValue = (byte) nbtValue;
        }

        public boolean isInput() {
            return this == IN;
        }

        public boolean canInput() {
            return this != OUT;
        }

        public boolean isOutput() {
            return this == OUT;
        }

        public boolean canOutput() {
            return this != IN;
        }

        public static Dir get(int dir) {
            if (dir == 0) {
                return Dir.NONE;
            } else if (dir < 0) {
                return IN;
            } else {
                return OUT;
            }
        }
    }
}
