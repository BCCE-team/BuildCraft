/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.transport.pipe.flow;

import buildcraft.lib.internal.mj.MjCapabilities;
import buildcraft.lib.logic.distribution.WeightedAllocation;
import buildcraft.lib.logic.energy.EnergyMath;
import buildcraft.transport.BCTransportConfig;

import java.io.IOException;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.List;
import java.util.function.ToLongFunction;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import buildcraft.lib.internal.core.EnumPipePart;
import buildcraft.lib.internal.core.SafeTimeTracker;
import buildcraft.lib.internal.mj.IMjConnector;
import buildcraft.lib.internal.mj.IMjPassiveProvider;
import buildcraft.lib.internal.mj.IMjReceiver;
import buildcraft.lib.internal.mj.IMjRedstoneReceiver;
import buildcraft.lib.internal.mj.MjToFeAutoConverter;
import buildcraft.lib.internal.tiles.IDebuggable;
import buildcraft.transport.internal.pipe.IFlowPower;
import buildcraft.transport.internal.pipe.IPipe;
import buildcraft.transport.internal.pipe.IPipe.ConnectedType;
import buildcraft.api.v2.energy.MjAmount;
import buildcraft.transport.internal.pipe.PipeApi;
import buildcraft.transport.internal.pipe.PipeEventPower;
import buildcraft.transport.internal.pipe.PipeFlow;
import buildcraft.transport.internal.pluggable.PipePluggable;
import buildcraft.core.BCCoreConfig;
import buildcraft.lib.misc.LocaleUtil;
import buildcraft.lib.misc.CapUtil;
import buildcraft.lib.misc.MathUtil;
import buildcraft.lib.misc.VecUtil;
import buildcraft.lib.misc.data.AverageInt;
import buildcraft.lib.platform.storage.EnergyStorage;
import buildcraft.lib.platform.storage.PlatformStorage;
import buildcraft.lib.platform.storage.StorageAdapters;
import buildcraft.transport.pipe.Pipe;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import buildcraft.lib.platform.capability.BlockCapability;

import buildcraft.transport.internal.pipe.FluidAction;
import buildcraft.lib.net.BCNetworkSide;
import buildcraft.lib.compat.NbtCompat;

public class PipeFlowPower extends PipeFlow implements IFlowPower, IDebuggable {
    private static final Direction[] DIRECTIONS = Direction.values();
    private long apiPowerLimit(buildcraft.api.v2.pipe.PowerMovementPhase phase,
                                 Direction side, long offered, boolean simulate) {
        if (offered <= 0) return 0;
        return buildcraft.transport.api2.PipeFlowEventRuntime.powerLimit(pipe,
            buildcraft.api.v2.pipe.PipeMedium.MJ, phase, side, offered,
            simulate ? buildcraft.api.v2.OperationMode.SIMULATE : buildcraft.api.v2.OperationMode.EXECUTE);
    }

    private static final long DEFAULT_MAX_POWER = MjAmount.MICRO_MJ_PER_MJ * 10;
    public static final int NET_POWER_AMOUNTS = 2;

    public Vec3 clientDisplayFlowCentre = Vec3.ZERO;
    public Vec3 clientDisplayFlowCentreLast = Vec3.ZERO;
    public long clientLastDisplayTime = 0;

    private long maxPower = -1;
    private long powerLoss = -1;
    private long powerResistance = -1;
    private boolean disabled = false;

    private long currentWorldTime = Long.MIN_VALUE;
    private buildcraft.transport.api2.RemotePowerDemand remoteDemand;
    private final buildcraft.lib.compat.transfer.TransferJournal<PowerTransferState> transferJournal =
        new buildcraft.lib.compat.transfer.TransferJournal<>(this::capturePowerTransfer, this::restorePowerTransfer,
            old -> pipe.getHolder().getPipeTile().setChanged());

    private record PowerSectionState(long powerQuery, long nextPowerQuery, long internalPower, long internalNextPower, long debugPowerInput, long debugPowerOutput, long debugPowerOffered) {}
    private record PowerTransferState(long time, EnumMap<Direction, PowerSectionState> states) {}

    private PowerTransferState capturePowerTransfer() {
        EnumMap<Direction, PowerSectionState> states = new EnumMap<>(Direction.class);
        sections.forEach((face, s) -> states.put(face, new PowerSectionState(s.powerQuery, s.nextPowerQuery, s.internalPower, s.internalNextPower, s.debugPowerInput, s.debugPowerOutput, s.debugPowerOffered)));
        return new PowerTransferState(currentWorldTime, states);
    }

    private void restorePowerTransfer(PowerTransferState state) {
        currentWorldTime = state.time();
        state.states().forEach((face, value) -> {
            Section s = sections.get(face);
            s.powerQuery = value.powerQuery(); s.nextPowerQuery = value.nextPowerQuery(); s.internalPower = value.internalPower(); s.internalNextPower = value.internalNextPower(); s.debugPowerInput = value.debugPowerInput(); s.debugPowerOutput = value.debugPowerOutput(); s.debugPowerOffered = value.debugPowerOffered();
        });
    }


    private boolean isReceiver = false;
    private final EnumMap<Direction, Section> sections;

    private final SafeTimeTracker networkTracker = new SafeTimeTracker(BCCoreConfig.networkUpdateRate, 2);
    private final EnumFlow[] lastObservedFlows = new EnumFlow[DIRECTIONS.length];
    private final int[] lastObservedDisplayPower = new int[DIRECTIONS.length];
    private boolean networkUpdatePending;
    // Lazily allocated: a pipe which never carries demand needs no scratch array.
    private long[] transferQueries;

    public PipeFlowPower(IPipe pipe) {
        super(pipe);
        sections = new EnumMap<>(Direction.class);
        for (Direction face : DIRECTIONS) {
            sections.put(face, new Section(face));
        }
    }

    public PipeFlowPower(IPipe pipe, CompoundTag nbt) {
        super(pipe, nbt);
        isReceiver = NbtCompat.getBoolean(nbt, "isReceiver");
        sections = new EnumMap<>(Direction.class);
        for (Direction face : DIRECTIONS) {
            sections.put(face, new Section(face));
        }
        CompoundTag energyBuffers = NbtCompat.getCompound(nbt, "energyBuffers");
        for (Direction face : DIRECTIONS) {
            CompoundTag sectionNbt = NbtCompat.getCompound(energyBuffers, Integer.toString(face.ordinal()));
            Section section = sections.get(face);
            section.internalPower = Math.max(0L, NbtCompat.getLong(sectionNbt, "power"));
            section.internalNextPower = Math.max(0L, NbtCompat.getLong(sectionNbt, "nextPower"));
        }
    }

    public CompoundTag writeToNbt() {
        CompoundTag nbt = super.writeToNbt();
        nbt.putBoolean("isReceiver", isReceiver);
        CompoundTag energyBuffers = new CompoundTag();
        for (Direction face : DIRECTIONS) {
            Section section = sections.get(face);
            CompoundTag sectionNbt = new CompoundTag();
            sectionNbt.putLong("power", Math.max(0L, section.internalPower));
            sectionNbt.putLong("nextPower", Math.max(0L, section.internalNextPower));
            energyBuffers.put(Integer.toString(face.ordinal()), sectionNbt);
        }
        nbt.put("energyBuffers", energyBuffers);
        return nbt;
    }

    public boolean requiresPeriodicSave() {
        for (Direction face : DIRECTIONS) {
            Section section = sections.get(face);
            if (section.internalPower > 0 || section.internalNextPower > 0) return true;
        }
        return false;
    }

    public void writePayload(int id, FriendlyByteBuf buffer, BCNetworkSide side) {
        super.writePayload(id, buffer, side);
        if (side == BCNetworkSide.SERVER) {
            if (id == NET_POWER_AMOUNTS || id == NET_ID_FULL_STATE) {
                for (Direction face : DIRECTIONS) {
                    Section s = sections.get(face);
                    buffer.writeInt(s.displayPower);
                    buffer.writeEnum(s.displayFlow);
                }
            }
        }
    }

    public void readPayload(int id, FriendlyByteBuf buffer, BCNetworkSide side) throws IOException {
        super.readPayload(id, buffer, side);
        if (side == BCNetworkSide.CLIENT) {
            if (id == NET_POWER_AMOUNTS || id == NET_ID_FULL_STATE) {
                for (Direction face : DIRECTIONS) {
                    Section s = sections.get(face);
                    s.displayPower = buffer.readInt();
                    s.displayFlow = buffer.readEnum(EnumFlow.class);
                }
            }
        }
    }

    public boolean canConnect(Direction face, PipeFlow other) {
        return other instanceof PipeFlowPower;
    }

    public boolean canConnect(Direction face, BlockEntity oTile) {
        if (oTile == null || oTile.getLevel() == null) {
            return false;
        }
        return canConnect(face, oTile.getLevel(), oTile.getBlockPos(), oTile);
    }

    public boolean canConnect(Direction face, Level level, BlockPos pos, @Nullable BlockEntity oTile) {
        ensureConfigured();
        Direction targetSide = face.getOpposite();
        if (isReceiver) {
            IMjPassiveProvider provider = CapUtil.getCapability(level, pos, MjCapabilities.CAP_PASSIVE_PROVIDER, targetSide);
            if (provider != null) {
                return true;
            }
        }
        IMjConnector receiver = CapUtil.getCapability(level, pos, MjCapabilities.CAP_CONNECTOR, targetSide);
        if (receiver != null && receiver.canConnect(sections.get(face))) {
            return true;
        }

        // Keep topology and transfer logic in sync: automatic MJ -> FE conversion is a valid endpoint too.
        var external = CapUtil.getEnergyStorage(level, pos, targetSide);
        EnergyStorage fe = external == null ? null : StorageAdapters.fromNativeEnergy(external);
        IMjReceiver converted = MjToFeAutoConverter.createReceiver(fe);
        return converted != null && converted.canConnect(sections.get(face));
    }

    private void ensureConfigured() {
        if (maxPower < 0) {
            reconfigure();
        }
    }

    public void reconfigure() {
        PipeEventPower.Configure configure = new PipeEventPower.Configure(pipe.getHolder(), this);
        PipeApi.PowerTransferInfo transferInfo = PipeApi.getPowerTransferInfo(pipe.getDefinition());
        configure.setReceiver(transferInfo.isReceiver);
        configure.setMaxPower(transferInfo.transferPerTick);
        configure.setPowerLoss(transferInfo.lossPerTick);
        configure.setPowerResistance(transferInfo.resistancePerTick);
        pipe.getHolder().fireEvent(configure);
        buildcraft.api.v2.pipe.PowerFlowSettings settings = buildcraft.transport.api2.PipeFlowEventRuntime.configure(
            pipe, new buildcraft.api.v2.pipe.PowerFlowSettings(buildcraft.api.v2.pipe.PipeMedium.MJ,
                configure.getMaxPower() > 0 ? configure.getMaxPower() : DEFAULT_MAX_POWER,
                configure.getPowerLoss(), Math.max(-1L, Math.min(1_000_000L, configure.getPowerResistance())),
                configure.isReceiver(), configure.isTransferDisabled()));
        configure.setMaxPower(settings.maxPerTick());
        configure.setPowerLoss(settings.lossPerTick());
        configure.setPowerResistance(settings.resistancePpm());
        configure.setReceiver(settings.receiver());
        if (settings.disabled()) configure.disableTransfer();
        isReceiver = configure.isReceiver();
        maxPower = configure.getMaxPower();
        disabled = configure.isTransferDisabled();
        if (maxPower <= 0) {
            maxPower = DEFAULT_MAX_POWER;
        }
        powerLoss = MathUtil.clamp(configure.getPowerLoss(), -1, maxPower);
        powerResistance = MathUtil.clamp(configure.getPowerResistance(), -1, MjAmount.MICRO_MJ_PER_MJ);

        if (powerLoss < 0) {
            if (powerResistance < 0) {
                // 1% resistance
                powerResistance = MjAmount.MICRO_MJ_PER_MJ / 100;
            }
            powerLoss = maxPower * powerResistance / MjAmount.MICRO_MJ_PER_MJ;
        } else if (powerResistance < 0) {
            powerResistance = powerLoss * MjAmount.MICRO_MJ_PER_MJ / maxPower;
        }
    }

    public long tryExtractPower(long maxExtracted, Direction from) {
        if (maxPower < 0) {
            reconfigure();
        }
        if (!isReceiver || disabled || from == null || maxExtracted <= 0) {
            return 0;
        }
        IMjPassiveProvider provider = pipe.getHolder().getCapabilityFromPipe(from, MjCapabilities.CAP_PASSIVE_PROVIDER);
        if (provider == null) {
            return 0;
        }

        step();
        Section section = sections.get(from);
        long freeCapacity = Math.max(0, maxPower - section.internalNextPower);
        long requested = Math.min(Math.min(Math.min(maxExtracted, maxPower), getPowerRequested(from)), freeCapacity);
        requested = apiPowerLimit(buildcraft.api.v2.pipe.PowerMovementPhase.EXTRACT,
            from, requested, false);
        if (requested <= 0) return 0;

        // Existing BuildCraft providers use false for a dry run and true for the actual extraction.
        long simulated = Math.max(0, Math.min(requested, provider.extractPower(0, requested, false)));
        if (simulated <= 0) {
            return 0;
        }
        long extracted = Math.max(0, Math.min(simulated, provider.extractPower(0, simulated, true)));
        if (extracted <= 0) {
            return 0;
        }

        long leftover = section.receivePowerInternal(extracted);
        long accepted = extracted - leftover;
        if (accepted > 0) {
            section.debugPowerInput += accepted;
        }
        return accepted;
    }

    public boolean onFlowActivate(Player player, BlockHitResult trace, Level level,
        EnumPipePart part) {
        return super.onFlowActivate(player, trace, level, part);
    }

    public Section getSection(Direction side) {
        return sections.get(side);
    }

    /** API2 bridge: accepts MJ into this pipe without exposing legacy MJ capability interfaces. */
    public long receivePowerFromApi(Direction side, long offered, boolean simulate) {
        if (side == null || offered <= 0) return 0;
        ensureConfigured();
        Section section = sections.get(side);
        if (section == null) return 0;
        long remainder = section.receivePower(offered, simulate ? FluidAction.SIMULATE : FluidAction.EXECUTE);
        return Math.max(0, offered - remainder);
    }

    public long getStoredPowerForApi(Direction side) {
        if (side == null) return 0;
        ensureConfigured();
        Section section = sections.get(side);
        return section == null ? 0 : Math.max(0, Math.min(maxPower, saturatingAdd(section.internalPower, section.internalNextPower)));
    }

    public long getMaxPowerForApi() {
        ensureConfigured();
        return Math.max(0, maxPower);
    }

    private long lastApiSendTick = Long.MIN_VALUE;
    private long apiSentThisTick;
    private long lastApiReceiveTick = Long.MIN_VALUE;
    private long apiReceivedThisTick;

    /** Amount of buffered micro-MJ currently available to an external consumer. */
    public long extractPowerForApi(Direction side, long requested, boolean simulate) {
        if (side == null || requested <= 0) return 0;
        ensureConfigured();
        if (disabled) return 0;
        Section section = sections.get(side);
        long now = pipe.getHolder().getPipeWorld().getGameTime();
        long available = currentWorldTime == now ? section.internalPower
            : Math.min(maxPower, section.internalNextPower);
        long remaining = Math.max(0, maxPower - (lastApiSendTick == now ? apiSentThisTick : 0));
        long taken = Math.max(0, Math.min(requested, Math.min(available, remaining)));
        taken = apiPowerLimit(buildcraft.api.v2.pipe.PowerMovementPhase.EXTRACT, side, taken, simulate);
        if (!simulate && taken > 0) {
            step();
            section.internalPower -= taken;
            if (lastApiSendTick != now) apiSentThisTick = 0;
            lastApiSendTick = now;
            apiSentThisTick += taken;
            transferJournal.record();
        }
        return taken;
    }

    /** Server-thread transfer between two native MJ buffers; no capability callbacks are invoked. */
    public long transferPowerForApi(PipeFlowPower target, Direction sourceSide, Direction targetSide,
                                    long maximum, boolean simulate) {
        if (target == null || target == this || sourceSide == null || targetSide == null || maximum <= 0) return 0;
        ensureConfigured();
        target.ensureConfigured();
        if (disabled || target.disabled) return 0;
        Section from = sections.get(sourceSide);
        Section to = target.sections.get(targetSide);
        long sourceTick = pipe.getHolder().getPipeWorld().getGameTime();
        long targetTick = target.pipe.getHolder().getPipeWorld().getGameTime();
        long available = currentWorldTime == sourceTick ? from.internalPower
            : Math.min(maxPower, from.internalNextPower);
        long buffered = target.currentWorldTime == targetTick
            ? saturatingAdd(to.internalPower, to.internalNextPower)
            : Math.min(target.maxPower, saturatingAdd(to.internalPower, to.internalNextPower));
        long sourceBudget = Math.max(0, maxPower - (lastApiSendTick == sourceTick ? apiSentThisTick : 0));
        long targetBudget = Math.max(0, target.maxPower - (target.lastApiReceiveTick == targetTick ? target.apiReceivedThisTick : 0));
        long accepted = Math.max(0, Math.min(maximum, Math.min(available,
            Math.min(Math.max(0, target.maxPower - buffered), Math.min(sourceBudget, targetBudget)))));
        accepted = apiPowerLimit(buildcraft.api.v2.pipe.PowerMovementPhase.PIPE_TRANSFER,
            sourceSide, accepted, simulate);
        accepted = target.apiPowerLimit(buildcraft.api.v2.pipe.PowerMovementPhase.PIPE_TRANSFER,
            targetSide, accepted, simulate);
        if (accepted == 0 || simulate) return accepted;
        step();
        target.step();
        from.internalPower -= accepted;
        to.internalNextPower += accepted;
        if (lastApiSendTick != sourceTick) apiSentThisTick = 0;
        lastApiSendTick = sourceTick;
        apiSentThisTick += accepted;
        if (target.lastApiReceiveTick != targetTick) target.apiReceivedThisTick = 0;
        target.lastApiReceiveTick = targetTick;
        target.apiReceivedThisTick += accepted;
        transferJournal.record();
        target.transferJournal.record();
        return accepted;
    }

    /** Rolling server-side MJ throughput through the pipe, in micro-MJ per tick. */
    public long getAverageThroughput() {
        ensureConfigured();
        if (disabled || maxPower <= 0) return 0L;
        double maxAverage = 0.0D;
        for (Section section : sections.values()) {
            maxAverage = Math.max(maxAverage, section.powerAverage.getAverage());
        }
        return Math.min(maxPower, Math.max(0L, Math.round(maxAverage)));
    }

    /** Effective MJ throughput ceiling after pipe behaviours, in micro-MJ/t. */
    public long getTransferCapacityPerTick() {
        ensureConfigured();
        return disabled ? 0L : Math.max(0L, maxPower);
    }

    public boolean canReceivePowerFromApi() {
        ensureConfigured();
        return isReceiver && !disabled;
    }

    @Nullable
    @SuppressWarnings("unchecked")
    public <T> T getCapability(
        BlockCapability<T, Direction> capability, @Nullable Direction facing
    ) {
        if (facing == null) {
            return null;
        } else if (capability == MjCapabilities.CAP_RECEIVER) {
            return isReceiver ? (T) sections.get(facing) : null;
        } else if (capability == MjCapabilities.CAP_CONNECTOR) {
            return (T) sections.get(facing);
        }
        return null;
    }

    public void getDebugInfo(List<String> left, List<String> right, Direction side) {
        left.add("maxPower = " + LocaleUtil.localizeMj(maxPower));
        left.add("isReceiver = " + isReceiver);
        left.add("disabled = " + disabled);
        left.add("powerLoss = " + LocaleUtil.localizeMj(BCTransportConfig.energyLossEnabled ? powerLoss : 0));
        left.add("powerResistance = " + (effectiveResistance() * 100.0 / MjAmount.MICRO_MJ_PER_MJ) + "%");
        left.add(
            "internalPower = " + arrayToString(s -> s.internalPower) + " <- " + arrayToString(s -> s.internalNextPower)
        );
        left.add("- powerQuery: " + arrayToString(s -> s.powerQuery) + " <- " + arrayToString(s -> s.nextPowerQuery));
        left.add(
            "- power: IN " + arrayToString(s -> s.debugPowerInput) + ", OUT " + arrayToString(s -> s.debugPowerOutput)
        );
        left.add("- power: OFFERED " + arrayToString(s -> s.debugPowerOffered));
    }

    private String arrayToString(ToLongFunction<Section> getter) {
        long[] arr = new long[6];
        for (Direction face : DIRECTIONS) {
            arr[face.ordinal()] = getter.applyAsLong(sections.get(face)) / MjAmount.MICRO_MJ_PER_MJ;
        }
        return Arrays.toString(arr);
    }

    public void onTick() {
        if (maxPower == -1) {
            reconfigure();
        }
        if (pipe.getHolder().getPipeWorld().isClientSide()) {
            clientDisplayFlowCentreLast = clientDisplayFlowCentre;
            for (Direction face : DIRECTIONS) {
                Section s = sections.get(face);
                s.clientDisplayFlowLast = s.clientDisplayFlow;
                double diff = s.displayFlow.value * 2.4 * face.getAxisDirection().getStep();
                s.clientDisplayFlow += 16 + diff;
                s.clientDisplayFlow %= 16;

                double cVal = VecUtil.getValue(clientDisplayFlowCentre, face.getAxis());
                cVal += 16 + diff / 2;
                cVal %= 16;
                clientDisplayFlowCentre = VecUtil.replaceValue(clientDisplayFlowCentre, face.getAxis(), cVal);
            }
            return;
        }

        step();

        // The zero-state check deliberately reads live buffers rather than a persistent sleeping flag:
        // capability transfers, API transfers and transaction rollback can all change them between ticks.
        boolean idle = isIdle();
        if (!idle) {
            distributePower();
            updatePowerDisplay();
        }
        pollLocalConsumers();
        // Local consumers (including MJ pluggables) must be polled even while idle.
        // Recheck because a consumer or API callback can have queued power or a new request.
        if (idle && isIdle()) return;
        propagatePowerRequests();
        syncPowerDisplay();
    }

    private boolean isIdle() {
        if (networkUpdatePending || remotePowerDemand() > 0) return false;
        for (Direction face : DIRECTIONS) {
            Section section = sections.get(face);
            int index = face.ordinal();
            if (section.hasPendingState() || !section.powerAverage.isEmpty() || section.displayPower != 0
                || lastObservedDisplayPower[index] != 0 || lastObservedFlows[index] != section.displayFlow) return false;
        }
        return true;
    }

    private void distributePower() {
        Pipe runtimePipe = pipe instanceof Pipe p ? p : null;
        boolean customRouting = false;
        boolean routingChecked = runtimePipe == null;
        for (Direction face : DIRECTIONS) {
            Section s = sections.get(face);
            if (s.internalPower > 0) {
                int candidates = 0;
                for (Direction face2 : DIRECTIONS) {
                    if (face != face2 && sections.get(face2).powerQuery > 0) candidates |= 1 << face2.ordinal();
                }
                if (candidates == 0) continue;
                if (!routingChecked) {
                    // Do not inspect API components when there is no energy to route.
                    routingChecked = true;
                    customRouting = !runtimePipe.componentsOfType(buildcraft.api.v2.pipe.MjRouteComponent.class).isEmpty();
                }
                Map<Direction, Long> routeWeights = null;
                if (customRouting) {
                    EnumSet<Direction> routeCandidates = EnumSet.noneOf(Direction.class);
                    for (Direction candidate : DIRECTIONS) {
                        if ((candidates & (1 << candidate.ordinal())) != 0) routeCandidates.add(candidate);
                    }
                    routeWeights = runtimePipe.applyMjRouting(face, MjAmount.ofMicro(s.internalPower), routeCandidates);
                }

                WeightedAllocation allocation = new WeightedAllocation();
                for (Direction face2 : DIRECTIONS) {
                    if ((candidates & (1 << face2.ordinal())) == 0) continue;
                    allocation.add(sections.get(face2).powerQuery, routeWeights == null ? 1L : routeWeights.getOrDefault(face2, 0L));
                }

                if (allocation.hasDemand()) {
                    for (Direction face2 : DIRECTIONS) {
                        if ((candidates & (1 << face2.ordinal())) == 0) {
                            continue;
                        }
                        Section s2 = sections.get(face2);
                        long routeWeight = routeWeights == null ? 1L : routeWeights.getOrDefault(face2, 0L);
                        if (s2.powerQuery > 0 && routeWeight > 0) {
                            long offeredInput = Math.min(allocation.offer(s.internalPower, s2.powerQuery, routeWeight),
                                grossForLoss(s2.powerQuery));
                            offeredInput = apiPowerLimit(buildcraft.api.v2.pipe.PowerMovementPhase.SEND,
                                face2, offeredInput, false);

                            long offeredAfterLoss = applyResistance(offeredInput);
                            if (offeredAfterLoss <= 0) {
                                continue;
                            }

                            IPipe neighbour = pipe.getConnectedPipe(face2);
                            long leftover = offeredAfterLoss;
                            if (
                                neighbour != null && neighbour.getFlow() instanceof PipeFlowPower && neighbour
                                    .isConnected(face2.getOpposite())
                            ) {
                                PipeFlowPower oFlow = (PipeFlowPower) neighbour.getFlow();
                                long remoteOffer = oFlow.apiPowerLimit(buildcraft.api.v2.pipe.PowerMovementPhase.RECEIVE,
                                    face2.getOpposite(), offeredAfterLoss, false);
                                leftover = offeredAfterLoss - remoteOffer
                                    + oFlow.sections.get(face2.getOpposite()).receivePowerInternal(remoteOffer);
                            } else {
                                IMjReceiver receiver = getPowerSink(face2);
                                if (receiver != null && receiver.canReceive()) {
                                    leftover = receiver.receivePower(offeredAfterLoss, buildcraft.lib.compat.neoforge263.fluids.IFluidHandler.FluidAction.EXECUTE);
                                }
                            }

                            leftover = Math.max(0, Math.min(offeredAfterLoss, leftover));
                            long delivered = offeredAfterLoss - leftover;
                            // A fully accepted transfer consumes the entire offered input. Reconstructing it from the
                            // resistance-rounded output can be one microjoule short and leave permanent power dust.
                            long consumed = delivered == offeredAfterLoss
                                ? offeredInput
                                : getInputForDelivered(delivered, offeredInput);
                            if (consumed <= 0) {
                                continue;
                            }
                            s.internalPower -= consumed;
                            s2.debugPowerOutput += delivered;

                            s.powerAverage.push((int) Math.min(Integer.MAX_VALUE, consumed));
                            s2.powerAverage.push((int) Math.min(Integer.MAX_VALUE, delivered));

                            s.displayFlow = EnumFlow.OUT;
                            s2.displayFlow = EnumFlow.IN;
                        }
                    }
                }
            }
        }
    }

    private void updatePowerDisplay() {
        // Render compute goes here
        for (Direction face : DIRECTIONS) {
            Section s = sections.get(face);
            if (s.powerAverage.isEmpty() && s.displayPower == 0) continue;
            s.powerAverage.tick();
            double value = s.powerAverage.getAverage() / maxPower;
            value = Math.sqrt(value);
            s.displayPower = (int) (value * MjAmount.MICRO_MJ_PER_MJ);
        }
    }

    private void pollLocalConsumers() {
        // Compute local consumers requesting power. This includes both external tiles and internal pluggables such as
        // robot stations. A robot station blocks the pipe side, so it never appears as ConnectedType.TILE, but it still
        // must contribute a request to the power network to preserve pluggable energy-receiver semantics.
        for (Direction face : DIRECTIONS) {
            IMjReceiver recv = getPowerSink(face);
            if (recv != null && recv.canReceive()) {
                long requested = recv.getPowerRequested();
                if (requested > 0) {
                    requestPower(face, requested);
                }
            }
        }
    }

    private void propagatePowerRequests() {
        if (disabled) return;
        long total = 0;
        for (Direction face : DIRECTIONS) {
            total = saturatingAdd(total, sections.get(face).powerQuery);
        }
        long remote = remotePowerDemand();
        if (total <= 0 && remote <= 0) return;
        if (transferQueries == null) transferQueries = new long[DIRECTIONS.length];
        long[] transferQueryTemp = transferQueries;
        for (Direction face : DIRECTIONS) {
            if (!pipe.isConnected(face)) {
                transferQueryTemp[face.ordinal()] = 0;
                continue;
            }
            // Subtracting from a saturated total can undercount the other five sides.
            long query = total == Long.MAX_VALUE ? sumOtherQueries(face) : total - sections.get(face).powerQuery;
            query = Math.min(maxPower, saturatingAdd(query, remote));
            transferQueryTemp[face.ordinal()] = grossForLoss(query);
        }

        // Transfer requested power to neighbouring pipes
        for (Direction face : DIRECTIONS) {
            if (disabled) {
                continue;
            }
            if (transferQueryTemp[face.ordinal()] <= 0 || !pipe.isConnected(face)) {
                continue;
            }
            IPipe oPipe = pipe.getHolder().getNeighbourPipe(face);
            if (oPipe == Pipe.EMPTY || !(oPipe.getFlow() instanceof PipeFlowPower)) {
                continue;
            }
            PipeFlowPower oFlow = (PipeFlowPower) oPipe.getFlow();
            oFlow.requestPower(face.getOpposite(), transferQueryTemp[face.ordinal()]);
        }
        // Powered wooden/diamond-wood pipes actively pull from passive providers. The extracted power is queued in
        // this side's section and becomes available to the network on the next power step.
        if (isReceiver && !disabled) {
            for (Direction face : DIRECTIONS) {
                long requested = transferQueryTemp[face.ordinal()];
                if (requested > 0 && pipe.getConnectedType(face) == ConnectedType.TILE) {
                    tryExtractPower(requested, face);
                }
            }
        }
    }

    private long sumOtherQueries(Direction excluded) {
        long query = 0;
        for (Direction face : DIRECTIONS) {
            if (face != excluded) query = Math.min(maxPower, saturatingAdd(query, sections.get(face).powerQuery));
        }
        return query;
    }

    private void syncPowerDisplay() {
        // Networking
        boolean didChange = false;
        for (Direction face : DIRECTIONS) {
            Section s = sections.get(face);
            int i = face.ordinal();
            if (lastObservedFlows[i] != s.displayFlow || lastObservedDisplayPower[i] != s.displayPower) {
                didChange = true;
            }
            lastObservedFlows[i] = s.displayFlow;
            lastObservedDisplayPower[i] = s.displayPower;
        }

        if (didChange) {
            networkUpdatePending = true;
        }
        if (networkUpdatePending && networkTracker.markTimeIfDelay(pipe.getHolder().getPipeWorld())) {
            sendPayload(NET_POWER_AMOUNTS);
            networkUpdatePending = false;
        }
    }

    private void step() {
        transferJournal.record();
        ensureConfigured();
        long now = pipe.getHolder().getPipeWorld().getGameTime();
        if (currentWorldTime != now) {
            currentWorldTime = now;
            for (Direction face : DIRECTIONS) {
                Section section = sections.get(face);
                // Advancing four zero values cannot change state. Avoid the per-section journal and clamping work.
                if (section.hasPendingState()) section.step();
            }
        }
    }


    private void requestPower(Direction from, long amount) {
        if (disabled || amount <= 0) {
            return;
        }
        step();

        Section s = sections.get(from);
        long requested = pipe.getBehaviour() instanceof IPipeTransportPowerHook
            ? ((IPipeTransportPowerHook) pipe.getBehaviour()).requestPower(from, amount)
            : amount;
        requested = apiPowerLimit(buildcraft.api.v2.pipe.PowerMovementPhase.REQUEST,
            from, Math.max(0, requested), false);
        s.nextPowerQuery = Math.min(maxPower, saturatingAdd(s.nextPowerQuery, requested));
    }

    @Nullable
    private IMjReceiver getPowerSink(Direction face) {
        PipePluggable plug = pipe.getHolder().getPluggable(face);
        if (plug != null && plug != PipePluggable.EMPTY) {
            IMjReceiver pluggableReceiver = plug.getInternalCapability(MjCapabilities.CAP_RECEIVER);
            if (pluggableReceiver != null) {
                return pluggableReceiver;
            }
            if (plug.isBlocking()) {
                return null;
            }
        }

        if (pipe.getConnectedType(face) != ConnectedType.TILE) {
            return null;
        }

        IMjReceiver receiver = pipe.getHolder().getCapabilityFromPipe(face, MjCapabilities.CAP_RECEIVER);
        if (receiver != null) {
            return receiver;
        }
        var fe = pipe.getHolder().getCapabilityFromPipe(face, CapUtil.CAP_FE);
        return MjToFeAutoConverter.createReceiver(fe == null ? null : StorageAdapters.fromNativeEnergy(fe));
    }

    public long getPowerRequested(@Nullable Direction side) {
        ensureConfigured();
        if (disabled) {
            return 0;
        }
        long req = 0;
        for (Direction face : DIRECTIONS) {
            if (side == null || face != side) {
                req = saturatingAdd(req, sections.get(face).getEffectivePowerQuery());
            }
        }
        return grossForLoss(saturatingAdd(req, remotePowerDemand()));
    }

    /** Non-local consumers request energy without claiming a physical connection. */
    public void offerRemoteDemandForApi(long requested) {
        ensureConfigured();
        if (disabled || requested <= 0) return;
        if (remoteDemand == null) remoteDemand = new buildcraft.transport.api2.RemotePowerDemand();
        remoteDemand.offer(pipe.getHolder().getPipeWorld().getGameTime(), requested, maxPower);
    }

    private long remotePowerDemand() {
        return remoteDemand == null ? 0 : remoteDemand.get(pipe.getHolder().getPipeWorld().getGameTime());
    }

    /** Choose an internal ingress section distinct from the physical face
     * with demand. Prefer an unconnected section; no face is reserved. */
    public Direction bridgeIngressForApi() {
        ensureConfigured();
        if (disabled) return null;
        Direction output = null;
        long best = 0;
        for (Direction side : DIRECTIONS) {
            long query = pipe.isConnected(side) ? sections.get(side).getEffectivePowerQuery() : 0;
            if (query > best) { best = query; output = side; }
        }
        if (output == null) return null;
        for (Direction side : DIRECTIONS) {
            if (side != output && !pipe.isConnected(side)) return side;
        }
        return output.getOpposite();
    }

    /** Saved receivers from the old bridge may have energy in the sole
     * outlet section. Move that energy to an unused ingress, without adding
     * energy or claiming a physical port. Ordinary connected pipes are untouched. */
    public boolean repairBridgeIngressForApi(Direction ingress) {
        if (ingress == null || disabled || pipe.isConnected(ingress)) return false;
        Direction outlet = null;
        for (Direction side : DIRECTIONS) {
            if (!pipe.isConnected(side)) continue;
            if (outlet != null) return false;
            outlet = side;
        }
        if (outlet == null || sections.get(outlet).getEffectivePowerQuery() <= 0) return false;
        Section from = sections.get(outlet), to = sections.get(ingress);
        long free = Math.max(0, maxPower - saturatingAdd(to.internalPower, to.internalNextPower));
        long current = Math.min(free, Math.max(0, from.internalPower));
        long queued = Math.min(free - current, Math.max(0, from.internalNextPower));
        if (current == 0 && queued == 0) return false;
        from.internalPower -= current;
        to.internalPower += current;
        from.internalNextPower -= queued;
        to.internalNextPower += queued;
        transferJournal.record();
        return true;
    }

    /** Only actual directional demand is relayed, not demand from another
     * virtual link. Existing queued energy is deducted before asking for more. */
    public long bridgeDemandForApi(Direction ingress) {
        if (ingress == null || disabled) return 0;
        long query = 0, buffered = 0;
        for (Direction side : DIRECTIONS) {
            if (side != ingress && pipe.isConnected(side)) {
                query = saturatingAdd(query, sections.get(side).getEffectivePowerQuery());
            }
            buffered = saturatingAdd(buffered, getStoredPowerForApi(side));
        }
        return Math.max(0, Math.min(maxPower, grossForLoss(query)) - buffered);
    }

    private long effectiveResistance() {
        return BCTransportConfig.energyLossEnabled ? powerResistance : 0;
    }

    private long grossForLoss(long delivered) {
        return EnergyMath.inputForDelivered(delivered, maxPower, effectiveResistance(), MjAmount.MICRO_MJ_PER_MJ);
    }

    private long applyResistance(long input) {
        return EnergyMath.applyResistance(input, effectiveResistance(), MjAmount.MICRO_MJ_PER_MJ);
    }

    private long getInputForDelivered(long delivered, long maxInput) {
        return EnergyMath.inputForDelivered(delivered, maxInput, effectiveResistance(), MjAmount.MICRO_MJ_PER_MJ);
    }

    private static long saturatingAdd(long a, long b) {
        return EnergyMath.saturatingAdd(a, b);
    }

    public double getMaxTransferForRender(float partialTicks) {
//        if (true)
            return maxPower / (double) MjAmount.MICRO_MJ_PER_MJ;
/*        double max = 0;
        for (Section s : sections.values()) {
            double value = s.displayPower / (double) MjAmount.MICRO_MJ_PER_MJ;
            // value = MathUtil.interp(partialTicks, value, value);
            max = Math.max(max, value);
        }
        return max;*/
    }

    public class Section implements IMjReceiver, IMjRedstoneReceiver {
        public final Direction side;

        public final AverageInt clientDisplayAverage = new AverageInt(10);
        public double clientDisplayFlow, clientDisplayFlowLast;

        /** Range: 0 to {@link MjAmount#MICRO_MJ_PER_MJ} */
        public int displayPower;
        public EnumFlow displayFlow = EnumFlow.STATIONARY;
        public long nextPowerQuery;
        public long internalNextPower;
        public final AverageInt powerAverage = new AverageInt(10);

        long powerQuery;
        long internalPower;

        /** Debugging fields */
        long debugPowerInput, debugPowerOutput, debugPowerOffered;

        public Section(Direction side) {
            this.side = side;
        }

        private boolean hasPendingState() {
            return (powerQuery | nextPowerQuery | internalPower | internalNextPower) != 0;
        }

        void step() {
            transferJournal.record();
            powerQuery = Math.min(maxPower, Math.max(0, nextPowerQuery));
            nextPowerQuery = 0;

            long next = Math.min(maxPower, Math.max(0, internalPower));
            internalPower = Math.min(maxPower, Math.max(0, internalNextPower));
            internalNextPower = next;
        }

        long getEffectivePowerQuery() {
            long now = pipe.getHolder().getPipeWorld().getGameTime();
            return currentWorldTime == now ? powerQuery : nextPowerQuery;
        }

        long getEffectivePendingPower() {
            long now = pipe.getHolder().getPipeWorld().getGameTime();
            return currentWorldTime == now ? internalNextPower : internalPower;
        }

        public boolean canConnect(@Nonnull IMjConnector other) {
            return true;
        }

        public long getPowerRequested() {
            return PipeFlowPower.this.getPowerRequested(side);
        }

        long receivePowerInternal(long sent) {
            transferJournal.record();
            ensureConfigured();
            if (disabled || sent <= 0) {
                return sent;
            }
            debugPowerOffered = saturatingAdd(debugPowerOffered, sent);
            long free = Math.max(0, maxPower - internalNextPower);
            long accepted = Math.min(sent, free);
            internalNextPower += accepted;
            return sent - accepted;
        }

        /** Bridge the MJ receiver contract to the legacy pipe action enum. */
    @Override
    public long receivePower(long microJoules, buildcraft.lib.compat.neoforge263.fluids.IFluidHandler.FluidAction action) {
        return receivePower(microJoules, FluidAction.valueOf(action.name()));
    }

    public long receivePower(long microJoules, FluidAction action) {
            if (!isReceiver || disabled || microJoules <= 0) {
                return microJoules;
            }

            long requested = Math.min(maxPower, getPowerRequested());
            long free = Math.max(0, maxPower - getEffectivePendingPower());
            long accepted = Math.min(microJoules, Math.min(requested, free));
            accepted = apiPowerLimit(buildcraft.api.v2.pipe.PowerMovementPhase.RECEIVE,
                side, accepted, action == FluidAction.SIMULATE);
            if (action == FluidAction.SIMULATE) {
                return microJoules - accepted;
            }

            PipeFlowPower.this.step();
            // Recalculate after stepping because another nested transfer may have changed this section.
            requested = Math.min(maxPower, getPowerRequested());
            free = Math.max(0, maxPower - internalNextPower);
            accepted = Math.min(microJoules, Math.min(requested, free));
            accepted = apiPowerLimit(buildcraft.api.v2.pipe.PowerMovementPhase.RECEIVE,
                side, accepted, false);
            if (accepted <= 0) {
                return microJoules;
            }
            return microJoules - accepted + receivePowerInternal(accepted);
        }

        public boolean canReceive() {
            return isReceiver && !disabled;
        }
    }

    public enum EnumFlow {
        IN(-1),
        OUT(1),
        STATIONARY(0);

        public final int value;

        private EnumFlow(int value) {
            this.value = value;
        }
    }
}
