/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.lib.engine;

import buildcraft.lib.compat.minecraft.persistence.BCValueOutput;
import buildcraft.lib.compat.minecraft.persistence.BCValueInput;
import buildcraft.api.v2.BuildCraftApi;
import buildcraft.api.v2.BuildCraftServices;
import buildcraft.api.v2.OperationMode;
import buildcraft.api.v2.content.BuildCraftContentIds;
import buildcraft.api.v2.energy.MjAmount;
import buildcraft.api.v2.energy.MjConnectionContext;
import buildcraft.api.v2.energy.MjPort;
import buildcraft.api.v2.energy.MjPortDescriptor;
import buildcraft.api.v2.energy.MjPortProvider;
import buildcraft.api.v2.energy.MjPortRole;
import buildcraft.api.v2.energy.MjTransferResult;
import buildcraft.api.v2.machine.EngineStage;
import buildcraft.api.v2.machine.EngineView;
import buildcraft.api.v2.machine.HeatPort;
import buildcraft.api.v2.machine.HeatProfile;
import buildcraft.api.v2.machine.HeatState;
import buildcraft.api.v2.machine.MachineComponent;
import buildcraft.api.v2.machine.MachineControl;
import buildcraft.api.v2.machine.WorkState;
import buildcraft.api.v2.machine.WorkStatus;
import buildcraft.lib.internal.mj.MjCapabilities;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.jetbrains.annotations.NotNull;
import buildcraft.lib.internal.enums.EnumEngineType;
import buildcraft.lib.internal.enums.EnumPowerStage;
import buildcraft.lib.internal.properties.BuildCraftProperties;
import buildcraft.lib.internal.mj.IMjConnector;
import buildcraft.lib.internal.mj.MjCapabilityHelper;
import buildcraft.lib.internal.tiles.IDebuggable;
import buildcraft.lib.block.VanillaRotationHandlers;
import buildcraft.lib.misc.NBTUtilBC;
import buildcraft.lib.misc.AdvancementUtil;
import buildcraft.lib.misc.collect.OrderedEnumMap;
import buildcraft.lib.tile.TileBC_Neptune;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
//? if mc_26_x {
import net.minecraft.resources.Identifier;
//? } else {
import net.minecraft.resources.ResourceLocation;
//?}
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
//? if mc_26_x {
import net.neoforged.neoforge.model.data.ModelData;
import net.neoforged.neoforge.model.data.ModelProperty;
//? } else {
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
//?}
import net.neoforged.neoforge.capabilities.BlockCapability;
import buildcraft.lib.net.BCNetworkSide;
import buildcraft.lib.net.BCPacketContext;
//? if mc_26_x {
import buildcraft.lib.compat.GameProfileCompat;
//? } else {
//?}

public abstract class TileEngineBase_BC8 extends TileBC_Neptune implements IDebuggable, EngineView, MjPortProvider {

    /**
     * Server-safe visual family used by the client renderer. Keeping this as plain enum data is important: block
     * entities are loaded on dedicated servers and therefore must never expose Minecraft client classes in their
     * method signatures or bytecode dependencies.
     */
    public enum EngineVisualType {
        REDSTONE,
        STONE,
        IRON,
        CREATIVE,
        FE,
        MJ_DYNAMO
    }

    /** Model-data key shared with the client model without making the block entity depend on a client model class. */
    public static final ModelProperty<Direction> ENGINE_MODEL_FACING = new ModelProperty<>();

//? if mc_26_x {
    private static final Identifier ADVANCEMENT_POWERING_UP =
        Identifier.parse("buildcraftenergy:powering_up");
    private static final Identifier MJ_NETWORK_ID = Identifier.parse("buildcraft:mj");
//? } else {
    private static final ResourceLocation ADVANCEMENT_POWERING_UP =
        ResourceLocation.parse("buildcraftenergy:powering_up");
    private static final ResourceLocation MJ_NETWORK_ID = ResourceLocation.parse("buildcraft:mj");
//?}

    private final MjPort api2OutputPort = new MjPort() {
//? if mc_26_x {
        public MjTransferResult insert(MjAmount offered, OperationMode mode) { return MjTransferResult.none(offered); }
        public MjTransferResult extract(MjAmount requested, OperationMode mode) {
//? } else {
        @Override public MjTransferResult insert(MjAmount offered, OperationMode mode) { return MjTransferResult.none(offered); }
        @Override public MjTransferResult extract(MjAmount requested, OperationMode mode) {
//?}
            long extracted = extractPower(0L, requested.microMj(), mode == OperationMode.EXECUTE);
            return MjTransferResult.of(requested, MjAmount.ofMicro(extracted));
        }
//? if mc_26_x {
        public MjAmount stored() { return MjAmount.ofMicro(Math.max(0L, power)); }
        public MjAmount capacity() { return MjAmount.ofMicro(Math.max(0L, getMaxPower())); }
        public boolean canInsert() { return false; }
        public boolean canExtract() { return true; }
//? } else {
        @Override public MjAmount stored() { return MjAmount.ofMicro(Math.max(0L, power)); }
        @Override public MjAmount capacity() { return MjAmount.ofMicro(Math.max(0L, getMaxPower())); }
        @Override public boolean canInsert() { return false; }
        @Override public boolean canExtract() { return true; }
//?}
    };

    /** Heat per {@link MjAmount#MICRO_MJ_PER_MJ}. */
    public static final double HEAT_PER_MJ = 0.0023;

    public static final double MIN_HEAT = 20;
    public static final double IDEAL_HEAT = 100;
    public static final double MAX_HEAT = 250;

    @Nonnull
    public final IMjConnector mjConnector = createConnector();
    private final MjCapabilityHelper mjCaps = new MjCapabilityHelper(mjConnector);

    protected double heat = MIN_HEAT;
    protected long power = 0;
    private long lastPower = 0;
    /** Increments from 0 to 1. Above 0.5 all of the held power is emitted. */
    public float progress;
    private float lastProgress;

    public float RenderProgress;
    private int progressPart = 0;

    protected EnumPowerStage powerStage = EnumPowerStage.BLUE;
    protected Direction currentDirection = Direction.UP;
    // A dynamo deliberately aimed with a wrench must not be reoriented by receiver discovery.
    // Other engine types never set this flag and retain their automatic orientation behavior.
    private boolean manuallySelectedDirection;

    public long currentOutput;
    public boolean isRedstonePowered = false;
    protected boolean isPumping = false;
    /** Exact server-side piston speed for the current stroke, used by the client to keep the visual cycle aligned
     * with the authoritative extraction/power pulse. */
    private float clientPistonSpeed = Float.NaN;
    private ClientPistonAnimation clientAnimation;

    boolean movingState;
    private boolean wasOperationalForAdvancement;
    private long lastPersistenceMarkTick = Long.MIN_VALUE;
    private double persistedHeat = Double.NaN;
    private long persistedPower = Long.MIN_VALUE;
    private float persistedProgress = Float.NaN;
    private int persistedProgressPart = Integer.MIN_VALUE;
    private Direction persistedDirection;
    private boolean persistedRedstonePowered;
    private Level cachedBiomeLevel;
    private BlockPos cachedBiomePos;
    private Biome cachedBiome;

    // Needed: Power stored

    public TileEngineBase_BC8(BlockEntityType<?> bet, BlockPos pos, BlockState state) {
    	super(bet, pos, state);
    }

//? if mc_26_x {
//? } else {
    @Override
//?}
    public void onLoad() {
        super.onLoad();
        lastProgress = progress;
        syncRenderProgressFromProgress();
//? if mc_26_x {
        if (level != null && level.isClientSide()) {
//? } else {
        if (level != null && level.isClientSide) {
//?}
            refreshEngineModelData();
        }
    }

    private void refreshEngineModelData() {
        if (level == null) {
            return;
        }
        requestModelDataUpdate();
        BlockState state = getBlockState();
        // Rotation changes both the baked static shell and the block-entity-rendered moving assembly. Force the
        // section to rebuild immediately so a wrench turn cannot show the two halves with different facings.
        level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_CLIENTS | Block.UPDATE_IMMEDIATE);
    }

    private ClientPistonAnimation clientAnimation() {
        if (clientAnimation == null) clientAnimation = new ClientPistonAnimation();
        return clientAnimation;
    }

    private void syncRenderProgressFromProgress() {
        RenderProgress = computeRenderProgress(progress);
    }

    private static float computeRenderProgress(float progress) {
        return progress > 0.5F ? ((1 - progress) * (8 * 2 - 0.01F)) * 0.125F : (progress * (8 * 2 - 0.01F) * 0.125F);
    }

//? if mc_26_x {
//? } else {
    @Override
//?}
    protected void readData(BCValueInput bcData) {
        CompoundTag nbt = bcData.tag();
        super.readData(bcData);
        currentDirection = NBTUtilBC.readEnum(nbt.get("currentDirection"), Direction.class);
        if (currentDirection == null) {
            currentDirection = Direction.UP;
        }
        manuallySelectedDirection = bcData.has("manualDirection") && bcData.readBoolean("manualDirection");
        isRedstonePowered = bcData.readBoolean("isRedstonePowered");
        heat = bcData.readDouble("heat");
        if (!Double.isFinite(heat)) heat = MIN_HEAT;
        power = bcData.readLong("power");
        progress = bcData.readFloat("progress");
        lastProgress = progress;
        progressPart = bcData.readInt("progressPart");
        syncRenderProgressFromProgress();
        capturePersistedState();
    }

//? if mc_26_x {
//? } else {
    @Override
//?}
    protected void writeData(BCValueOutput bcData) {
        CompoundTag nbt = bcData.tag();
        super.writeData(bcData);
        nbt.put("currentDirection", NBTUtilBC.writeEnum(currentDirection));
        if (manuallySelectedDirection) bcData.writeBoolean("manualDirection", true);
        bcData.writeBoolean("isRedstonePowered", isRedstonePowered);
        bcData.writeDouble("heat", heat);
        bcData.writeLong("power", power);
        bcData.writeFloat("progress", progress);
        bcData.writeInt("progressPart", progressPart);
    }

//? if mc_26_x {
//? } else {
    @Override
//?}
    public void readPayload(int id, FriendlyByteBuf buffer, BCNetworkSide side, BCPacketContext ctx) throws IOException {
        super.readPayload(id, buffer, side, ctx);
        if (side == BCNetworkSide.CLIENT) {
            if (id == NET_RENDER_DATA) {
                isPumping = buffer.readBoolean();
                Direction newDir = buffer.readEnum(Direction.class);
                if (newDir == null) {
                    newDir = Direction.UP;
                }
                boolean directionChanged = newDir != currentDirection;
                currentDirection = newDir;
                powerStage = buffer.readEnum(EnumPowerStage.class);
                float serverProgress = buffer.readFloat();
                clientPistonSpeed = buffer.readFloat();
                ClientPistonAnimation animation = clientAnimation();
                boolean initialSync = !animation.hasSnapshot();
                progress = animation.synchronize(progress, serverProgress, isPumping);
                if (initialSync) lastProgress = progress;
                syncRenderProgressFromProgress();
                if (directionChanged) {
                    refreshEngineModelData();
                }
            } else if (id == NET_GUI_DATA) {
                heat = buffer.readFloat();
                currentOutput = buffer.readLong();
                power = buffer.readLong();
            } else if (id == NET_GUI_TICK) {
                heat = buffer.readFloat();
                currentOutput = buffer.readLong();
                power = buffer.readLong();

            }
        }
    }

//? if mc_26_x {
//? } else {
    @Override
//?}
    public void writePayload(int id, FriendlyByteBuf buffer, BCNetworkSide side) {
        super.writePayload(id, buffer, side);
        if (side == BCNetworkSide.SERVER) {
            if (id == NET_RENDER_DATA) {
                buffer.writeBoolean(isPumping);
                buffer.writeEnum(currentDirection);
                buffer.writeEnum(powerStage);
                buffer.writeFloat(progress);
                // The old client-side stage approximation can differ substantially from the continuous server
                // speed (notably a hot redstone engine: ~0.064/t instead of the RED-stage 0.08/t). Send the
                // authoritative speed so one visible piston cycle stays one server stroke/pulse.
                buffer.writeFloat((float) getPistonSpeed());
            } else if (id == NET_GUI_DATA) {
                buffer.writeFloat((float) heat);
                buffer.writeLong(currentOutput);
                buffer.writeLong(power);
            } else if (id == NET_GUI_TICK) {
                buffer.writeFloat((float) heat);
                buffer.writeLong(currentOutput);
                buffer.writeLong(power);

            }
        }
    }

    /** Automatic rotation continues to prefer an actual connected receiver. */
    public InteractionResult attemptRotation() {
        return attemptRotation(false);
    }

    /** A wrench turn is an explicit player choice, even with no energy receiver adjacent. */
    public InteractionResult attemptManualRotation() {
        return attemptRotation(true);
    }

    private InteractionResult attemptRotation(boolean manual) {
        if (manual && (level == null || level.isClientSide)) return InteractionResult.FAIL;
        OrderedEnumMap<Direction> possible = VanillaRotationHandlers.ROTATE_FACING;
        Direction current = currentDirection;
        for (int i = 0; i < 6; i++) {
            current = possible.next(current);
            if (manual || isFacingReceiver(current)) {
                if (currentDirection != current) {
                    Direction previousDirection = currentDirection;
                    currentDirection = current;
                    if (manual) manuallySelectedDirection = true;
                    // The MJ/FE output capability is sided by currentDirection. Invalidate NeoForge capability
                    // caches whenever that side changes so queries see the current output face.
                    level.invalidateCapabilities(worldPosition);
                    sendNetworkUpdate(NET_RENDER_DATA);
                    redrawBlock();
                    markChunkDirty();
                    capturePersistedState();
                    // The exposed output capability changes with the engine direction. Notify both sides so adjacent
                    // pipes immediately recompute their functional connection after automatic rotation.
                    Block sourceBlock = getBlockState().getBlock();
                    if (previousDirection != null && previousDirection != current) {
//? if mc_26_x {
                        level.neighborChanged(worldPosition.relative(previousDirection), sourceBlock, null);
//? } else {
                        level.neighborChanged(worldPosition.relative(previousDirection), sourceBlock, worldPosition);
//?}
                    }
//? if mc_26_x {
                    level.neighborChanged(worldPosition.relative(current), sourceBlock, null);
//? } else {
                    level.neighborChanged(worldPosition.relative(current), sourceBlock, worldPosition);
//?}
                    onEnergyDirectionChanged();
                    return InteractionResult.SUCCESS;
                }
                return InteractionResult.FAIL;
            }
        }
        return InteractionResult.FAIL;
    }

    /**
     * Prefer the receiver on the face the engine was placed against. If that face cannot receive power then the
     * direction already selected by the normal placement scan is preserved.
     */
    public void preferDirectionOnPlacement(Direction preferredDirection) {
        if (preferredDirection == null || preferredDirection == currentDirection || !isFacingReceiver(preferredDirection)) {
            return;
        }
        Direction previousDirection = currentDirection;
        currentDirection = preferredDirection;
        level.invalidateCapabilities(worldPosition);
        sendNetworkUpdate(NET_RENDER_DATA);
        redrawBlock();
        markChunkDirty();
        capturePersistedState();
        Block sourceBlock = getBlockState().getBlock();
        if (previousDirection != null && previousDirection != preferredDirection) {
//? if mc_26_x {
            level.neighborChanged(worldPosition.relative(previousDirection), sourceBlock, null);
//? } else {
            level.neighborChanged(worldPosition.relative(previousDirection), sourceBlock, worldPosition);
//?}
        }
//? if mc_26_x {
        level.neighborChanged(worldPosition.relative(preferredDirection), sourceBlock, null);
//? } else {
        level.neighborChanged(worldPosition.relative(preferredDirection), sourceBlock, worldPosition);
//?}
        onEnergyDirectionChanged();
    }

    /** A converter can be an MJ destination without being a link in an MJ engine chain. */
    protected boolean isMjChainLink() {
        return true;
    }

    /** Called after a server-side orientation change and its energy-side notifications. */
    protected void onEnergyDirectionChanged() {
    }

    protected boolean isFacingReceiver(Direction dir) {
        MjPort receiver = getPortToPower(dir);
        return receiver != null && receiver.canInsert();
    }

    protected final boolean canChain() {
        return getMaxChainLength() > 0;
    }

    /** @return The number of additional engines that this engine can send power through. */
    protected int getMaxChainLength() {
        return 2;
    }

    public void rotateIfInvalid() {
        if (manuallySelectedDirection || (currentDirection != null && isFacingReceiver(currentDirection))) {
            return;
        }
        attemptRotation();
        if (currentDirection == null) {
            currentDirection = Direction.UP;
        }
    }

//? if mc_26_x {
//? } else {
    @Override
//?}
    public void onPlacedBy(LivingEntity placer, ItemStack stack) {
        super.onPlacedBy(placer, stack);
        manuallySelectedDirection = false;
        currentDirection = null;// Force rotateIfInvalid to always attempt to rotate
        rotateIfInvalid();
    }

    protected Biome getBiome() {
        if (level == null) {
            throw new IllegalStateException("Cannot query an engine biome before it is attached to a level");
        }
        if (cachedBiome == null || cachedBiomeLevel != level || !worldPosition.equals(cachedBiomePos)) {
            cachedBiomeLevel = level;
            cachedBiomePos = worldPosition.immutable();
            cachedBiome = level.getBiome(worldPosition).value();
        }
        return cachedBiome;
    }

    /** @return The heat of the current biome, in celsius. */
    protected float getBiomeHeat() {
        float temperature = getBiome().getBaseTemperature();
        return Math.max(0, Math.min(30, temperature * 15f));
    }

    public double getPowerLevel() {
        return power / (double) getMaxPower();
    }

    protected EnumPowerStage computePowerStage() {
        double heatLevel = getHeatLevel();
        if (heatLevel < 0.25f) return EnumPowerStage.BLUE;
        else if (heatLevel < 0.5f) return EnumPowerStage.GREEN;
        else if (heatLevel < 0.75f) return EnumPowerStage.YELLOW;
        else if (heatLevel < 0.85f) return EnumPowerStage.RED;
        else return EnumPowerStage.OVERHEAT;
    }

    public final EnumPowerStage getPowerStage() {
//? if mc_26_x {
        if (!level.isClientSide()) {
//? } else {
        if (!level.isClientSide) {
//?}
            EnumPowerStage newStage = computePowerStage();

            if (powerStage != newStage) {
                powerStage = newStage;
                sendNetworkUpdate(NET_RENDER_DATA);
            }
        }

        return powerStage;
    }

    public void updateHeatLevel() {
        heat = ((MAX_HEAT - MIN_HEAT) * getPowerLevel()) + MIN_HEAT;
    }

    public double getHeatLevel() {
        return (heat - MIN_HEAT) / (MAX_HEAT - MIN_HEAT);
    }

    public double getIdealHeatLevel() {
        return heat / IDEAL_HEAT;
    }

    public double getHeat() {
        return heat;
    }

    private final HeatPort api2HeatPort = new HeatPort() {
        @Override public HeatState heatState() {
            return new HeatState(getHeat(), MIN_HEAT + (MAX_HEAT - MIN_HEAT) * 0.85);
        }
        @Override public HeatProfile profile() { return new HeatProfile(MIN_HEAT, IDEAL_HEAT, MAX_HEAT); }
        @Override public boolean canSetTemperature() { return false; }
        @Override public HeatState setTemperature(double temperature, OperationMode mode) {
            throw new UnsupportedOperationException("Native engine temperature is controlled by its power cycle");
        }
    };

    @Override public Optional<HeatPort> heatPort() { return Optional.of(api2HeatPort); }

    public double getPistonSpeed() {
        // BC8 uses the continuous heat-derived speed for server-side engine timing. The stage values below are only
        // the client-side approximation used to animate the piston between network updates. Using the staged values
        // on the server slows hot engines (and therefore wooden-pipe extraction pulses) below the original cadence.
//? if mc_26_x {
        if (!level.isClientSide()) {
//? } else {
        if (!level.isClientSide) {
//?}
            return Math.max(0.16 * getHeatLevel(), 0.01);
        }
        switch (getPowerStage()) {
            case BLUE:
                return 0.02;
            case GREEN:
                return 0.04;
            case YELLOW:
                return 0.08;
            case RED:
                return 0.16;
            default:
                return 0;
        }
    }

    @Nonnull
    protected abstract IMjConnector createConnector();

//? if mc_26_x {
//? } else {
    @Override
//?}
    public void neighbourBlockChanged(BlockState state, BlockPos nehighbour, boolean a) {
    	super.onNeighbourBlockChanged(state, nehighbour);
        isRedstonePowered = level.hasNeighborSignal(worldPosition);
    }

    public void update() {
        deltaManager.tick();
        if (cannotUpdate()) return;

        boolean overheat = getPowerStage() == EnumPowerStage.OVERHEAT;

//? if mc_26_x {
        if (level.isClientSide()) {
//? } else {
        if (level.isClientSide) {
//?}
            lastProgress = progress;
            double pistonSpeed = Float.isFinite(clientPistonSpeed) && clientPistonSpeed > 0
                ? clientPistonSpeed
                : getPistonSpeed();
            progress = clientAnimation().tick(progress, isPumping, pistonSpeed);
            syncRenderProgressFromProgress();
//            clientModelData.tick();
            return;
        }

        // Neighbour notifications can be skipped while a physical ship is assembled or restored.
        // Query the real local redstone circuit; do not move the machine or synthesize extra ticks.
        if (isOnPhysicalStructure()) isRedstonePowered = level.hasNeighborSignal(worldPosition);
        lastPower = 0;

        if (!isRedstonePowered) {
            if (power > MjAmount.MICRO_MJ_PER_MJ) {
                power -= MjAmount.MICRO_MJ_PER_MJ;
            } else if (power > 0) {
                power = 0;
            }
        }

        updateHeatLevel();
        overheat = getPowerStage() == EnumPowerStage.OVERHEAT;
        engineUpdate();
        if (overheat && explodeIfOverheated()) {
            return;
        }

        beginPowerTargetReuse();
        try {
            boolean pulsedPower = isPulsedPowerReceiver(currentDirection);
            if (progressPart != 0) {
                progress += getPistonSpeed();

                if (progress > 0.5 && progressPart == 1) {
                    progressPart = 2;
                    if (pulsedPower) {
                        sendPower();
                    }
                } else if (progress >= 1) {
                    progress = 0;
                    progressPart = 0;
                }
            } else if (isRedstonePowered && isActive()) {
                if (getPowerToExtract(false) > 0) {
                    progressPart = 1;
                    boolean wasPumping = isPumping;
                    setPumping(true);
                    if (wasPumping) {
                        // setPumping(true) only sends when the boolean changes. A continuously working engine still
                        // starts a new authoritative stroke here, so refresh progress + exact piston speed every cycle.
                        sendNetworkUpdate(NET_RENDER_DATA);
                    }
                } else {
                    setPumping(false);
                }
            } else {
                setPumping(false);
            }

            // Ordinary MJ consumers still receive power continuously. Redstone receivers are pulse-driven by design:
            // wooden extraction pipes must receive one transfer at the piston midpoint so their extraction cadence stays
            // in lockstep with the engine stroke instead of turning into a per-tick stream of closely spaced items.
            if (!pulsedPower && isRedstonePowered && isActive()) {
                sendPower();
            }
        } finally {
            endPowerTargetReuse();
        }

        if (!overheat) {
            burn();
            if (explodeIfOverheated()) {
                return;
            }
        }

        boolean operationalForAdvancement = canUnlockPoweringUpAdvancement()
            && isRedstonePowered && isBurning();
        if (operationalForAdvancement && !wasOperationalForAdvancement && getOwner() != null) {
//? if mc_26_x {
            AdvancementUtil.unlockAdvancement(GameProfileCompat.id(getOwner()), ADVANCEMENT_POWERING_UP);
//? } else {
            AdvancementUtil.unlockAdvancement(getOwner().getId(), ADVANCEMENT_POWERING_UP);
//?}
        }
        wasOperationalForAdvancement = operationalForAdvancement;

        markPersistentStateIfNeeded();
    }

    private void markPersistentStateIfNeeded() {
//? if mc_26_x {
        if (level == null || level.isClientSide() || !hasPersistentStateChanged()) {
//? } else {
        if (level == null || level.isClientSide || !hasPersistentStateChanged()) {
//?}
            return;
        }
        long now = level.getGameTime();
        if (lastPersistenceMarkTick == Long.MIN_VALUE || now - lastPersistenceMarkTick >= 20) {
            markChunkDirty();
            lastPersistenceMarkTick = now;
            capturePersistedState();
        }
    }

    private boolean hasPersistentStateChanged() {
        return Double.doubleToLongBits(heat) != Double.doubleToLongBits(persistedHeat)
            || power != persistedPower
            || Float.floatToIntBits(progress) != Float.floatToIntBits(persistedProgress)
            || progressPart != persistedProgressPart
            || currentDirection != persistedDirection
            || isRedstonePowered != persistedRedstonePowered;
    }

    private void capturePersistedState() {
        persistedHeat = heat;
        persistedPower = power;
        persistedProgress = progress;
        persistedProgressPart = progressPart;
        persistedDirection = currentDirection;
        persistedRedstonePowered = isRedstonePowered;
    }

    // Only the engine's own transfer phase uses this cache. Rotation and chain probes stay live.
    private boolean reusingPowerTarget;
    private boolean powerTargetResolved;
    private Direction powerTargetSide;
    private Level powerTargetLevel;
    private MjPort powerTarget;

    private void beginPowerTargetReuse() {
        endPowerTargetReuse();
        reusingPowerTarget = true;
    }

    private void endPowerTargetReuse() {
        reusingPowerTarget = false;
        powerTargetResolved = false;
        powerTargetSide = null;
        powerTargetLevel = null;
        powerTarget = null;
    }

    private MjPort getUpdatePowerTarget() {
        if (!reusingPowerTarget) return getPortToPower(currentDirection);
        if (!powerTargetResolved || powerTargetSide != currentDirection || powerTargetLevel != level) {
            Direction side = currentDirection;
            Level world = level;
            MjPort resolved = getPortToPower(side);
            powerTarget = resolved;
            powerTargetSide = side;
            powerTargetLevel = world;
            powerTargetResolved = true;
        }
        return powerTarget;
    }

    protected long getPowerToExtract(boolean doExtract) {
        MjPort receiver = getUpdatePowerTarget();
        if (receiver == null) return 0;
        long available = extractPower(0, maxPowerExtracted(), false);
        if (available <= 0) return 0;
        long accepted = receiver.insert(MjAmount.ofMicro(available), OperationMode.SIMULATE).transferred().microMj();
        accepted = Math.max(0L, Math.min(available, accepted));
        if (doExtract && accepted > 0) extractPower(accepted, accepted, true);
        return accepted;
    }

    protected void sendPower() {
        MjPort receiver = getUpdatePowerTarget();
        if (receiver == null) return;
        long offered = getPowerToExtract(false);
        if (offered <= 0) return;
        long accepted = receiver.insert(MjAmount.ofMicro(offered), OperationMode.EXECUTE).transferred().microMj();
        accepted = Math.max(0L, Math.min(offered, accepted));
        if (accepted > 0) extractPower(accepted, accepted, true);
    }

    // Uncomment out for constant power
    // public float getActualOutput() {
    // float heatLevel = getIdealHeatLevel();
    // return getCurrentOutput() * heatLevel;
    // }
    protected void burn() {}

    /** Only combustion-style engines opt into destructive overheating. */
    protected boolean shouldExplodeOnOverheat() {
        return false;
    }

    private boolean explodeIfOverheated() {
//? if mc_26_x {
        if (level == null || level.isClientSide() || !shouldExplodeOnOverheat()
//? } else {
        if (level == null || level.isClientSide || !shouldExplodeOnOverheat()
//?}
            || getPowerStage() != EnumPowerStage.OVERHEAT) {
            return false;
        }

        BlockPos pos = worldPosition.immutable();
        level.explode(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
            explosionRange(), buildcraft.energy.BCEnergyConfig.engineExplosionBlockDamage
                ? net.minecraft.world.level.Level.ExplosionInteraction.BLOCK
                : net.minecraft.world.level.Level.ExplosionInteraction.NONE);
        if (level.getBlockEntity(pos) == this) {
            level.removeBlock(pos, false);
        }
        return true;
    }

    /** Only fuel-burning engines participate in the Powering Up advancement. */
    protected boolean canUnlockPoweringUpAdvancement() {
        return false;
    }

    protected void engineUpdate() {
        if (!isRedstonePowered) {
            if (power >= 1) {
                power -= 1;
            } else if (power < 1) {
                power = 0;
            }
        }
    }

    public boolean isActive() {
        return true;
    }

    protected final void setPumping(boolean isActive) {
        if (this.isPumping == isActive) {
            return;
        }

        this.isPumping = isActive;
        sendNetworkUpdate(NET_RENDER_DATA);
    }

    @FunctionalInterface
    public interface ITileBuffer {
        BlockEntity getTile();
    }

    /** Returns the neighbour through TileBC's invalidation-aware neighbour cache. */
    public ITileBuffer getTileBuffer(Direction side) {
        return () -> getNeighbourTile(side);
    }

//? if mc_26_x {
//? } else {
    @Override
//?}
    public void setRemoved() {
        super.setRemoved();
        cachedBiomeLevel = null;
        cachedBiomePos = null;
        cachedBiome = null;
    }

//? if mc_26_x {
//? } else {
    @Override
//?}
    public void clearRemoved() {
        super.clearRemoved();
        cachedBiomeLevel = null;
        cachedBiomePos = null;
        cachedBiome = null;
    }

    /* STATE INFORMATION */
    public abstract boolean isBurning();

    // IPowerReceptor stuffs -- move!
    // @Override
    // public PowerReceiver getPowerReceiver(ForgeDirection side) {
    // return powerHandler.getPowerReceiver();
    // }
    //
    // @Override
    // public void doWork(PowerHandler workProvider) {
    // if (worldObj.isRemote) {
    // return;
    // }
    //
    // addEnergy(powerHandler.useEnergy(1, maxEnergyReceived(), true) * 0.95F);
    // }

    public void addPower(long microJoules) {
        power += microJoules;
        lastPower += microJoules;

        if (power > getMaxPower()) {
            power = getMaxPower();
        }
    }

    public long extractPower(long min, long max, boolean doExtract) {
        if (power < min) {
            return 0;
        }

        long actualMax;

        if (max > maxPowerExtracted()) {
            actualMax = maxPowerExtracted();
        } else {
            actualMax = max;
        }

        if (actualMax < min) {
            return 0;
        }

        long extracted;

        if (power >= actualMax) {
            extracted = actualMax;

            if (doExtract) {
                power -= actualMax;
            }
        } else {
            extracted = power;

            if (doExtract) {
                power = 0;
            }
        }

        return extracted;
    }

    public boolean isPoweredTile(BlockEntity tile, Direction side) {
        if (tile == null) return false;
        if (tile.getClass() == getClass()) {
            TileEngineBase_BC8 other = (TileEngineBase_BC8) tile;
            return other.currentDirection == currentDirection;
        }
        return BuildCraftApi.service(BuildCraftServices.ENERGY)
            .port(level, tile.getBlockPos(), side.getOpposite()).isPresent();
    }

    /** Returns true when the final receiver reached through an engine chain uses redstone/piston pulses. */
    private boolean isPulsedPowerReceiver(Direction side) {
        if (!isMjChainLink() || level == null || side == null) return false;
        TileEngineBase_BC8 engine = this;
        BlockPos targetPos = engine.worldPosition.relative(side);
        for (int len = 0; len <= getMaxChainLength(); len++) {
            BlockEntity next = level.getBlockEntity(targetPos);
            if (!(next instanceof TileEngineBase_BC8 nextEngine) || !nextEngine.isMjChainLink()) {
                break;
            }
            if (len >= getMaxChainLength()) return false;
            if (nextEngine.getClass() != getClass() || side != nextEngine.currentDirection) return false;
            engine = nextEngine;
            targetPos = engine.worldPosition.relative(side);
        }

        // Modern NeoForge capabilities are positional: the final receiver may intentionally have no BlockEntity.
        // Resolve the role at the same final position used by getPortToPower() so a positional REDSTONE_RECEIVER
        // still receives one piston-midpoint pulse instead of continuous per-tick MJ.
        return BuildCraftApi.service(BuildCraftServices.ENERGY)
            .descriptor(level, targetPos, side.getOpposite())
            .map(descriptor -> descriptor.has(MjPortRole.REDSTONE_RECEIVER))
            .orElse(false);
    }

    /** Returns the API2 MJ endpoint reached through a valid same-engine chain. */
    public MjPort getPortToPower(Direction side) {
        if (!isMjChainLink() || level == null || side == null) {
            return null;
        }

        TileEngineBase_BC8 engine = this;
        BlockPos targetPos = engine.worldPosition.relative(side);
        for (int len = 0; len <= getMaxChainLength(); len++) {
//? if mc_26_x {
            // Endpoint availability is capability-driven, so resolve the block entity directly instead
//? } else {
            // Endpoint availability is capability-driven on 1.21.11, so resolve the block entity directly instead
//?}
            // of using a neighbour cache that may be stale.
            BlockEntity next = level.getBlockEntity(targetPos);
            if (!(next instanceof TileEngineBase_BC8 nextEngine) || !nextEngine.isMjChainLink()) {
                break;
            }
            // Preserve the original BC8 chain limit: len==max is reserved for the final non-engine endpoint.
            if (len >= getMaxChainLength()) {
                return null;
            }
            if (nextEngine.getClass() != getClass() || side != nextEngine.currentDirection) {
                return null;
            }
            engine = nextEngine;
            targetPos = engine.worldPosition.relative(side);
        }

//? if mc_26_x {
        // The final endpoint does not have to own a BlockEntity. NeoForge block capabilities are positional,
//? } else {
        // The final endpoint does not have to own a BlockEntity. NeoForge 1.21.11 block capabilities are positional,
//?}
        // and BuildCraft's API2 EnergyService already knows how to bridge MJ and the modern FE handler.
        var energy = BuildCraftApi.service(BuildCraftServices.ENERGY);
        MjPort remotePort = energy.port(level, targetPos, side.getOpposite()).orElse(null);
        if (remotePort == null) return null;
        Optional<MjPortDescriptor> localDescriptor = engine.mjPortDescriptor(side);
        Optional<MjPortDescriptor> remoteDescriptor = energy.descriptor(level, targetPos, side.getOpposite());
        if (localDescriptor.isPresent() && remoteDescriptor.isPresent()
            && !energy.canConnect(new MjConnectionContext(level, engine.worldPosition, side,
                localDescriptor.get(), remoteDescriptor.get()))) {
            return null;
        }
        return remotePort;
    }

//? if mc_26_x {
//? } else {
    @Override
//?}
    @Nullable
    public <T> T getCapability(BlockCapability<T, Direction> capability, @Nullable Direction facing) {
        if (facing == currentDirection) {
            T value = mjCaps.getCapability(capability, facing);
            if (value != null) {
                return value;
            }
        }
        return super.getCapability(capability, facing);
    }

    public abstract long getMaxPower();

    public long minPowerReceived() {
        return 2 * MjAmount.MICRO_MJ_PER_MJ;
    }

    public abstract long maxPowerReceived();

    public abstract long maxPowerExtracted();

    public abstract float explosionRange();

    public long getEnergyStored() {
        return power;
    }

    public abstract long getCurrentOutput();

    public boolean isEngineOn() {
        return isPumping;
    }
    public float getProgressClient(float partialTicks) {
        float last = lastProgress;
        float now = progress;
        if (last > 0.5 && now < 0.5) {
            // we just returned
            now += 1;
        }
        float interp = last * (1 - partialTicks) + now * partialTicks;
        return interp % 1;
    }
    public float getRenderProgress(float partialTicks) {
        return computeRenderProgress(getProgressClient(partialTicks));
    }

    public Direction getCurrentFacing() {
        return currentDirection;
    }

//? if mc_26_x {
    public Identifier typeId() {
//? } else {
    @Override
    public ResourceLocation typeId() {
//?}
        BlockState state = getBlockState();
        if (state.hasProperty(BuildCraftProperties.ENGINE_TYPE)) {
            EnumEngineType type = state.getValue(BuildCraftProperties.ENGINE_TYPE);
            return switch (type) {
                case WOOD -> BuildCraftContentIds.Engines.REDSTONE;
                case STONE -> BuildCraftContentIds.Engines.STONE;
                case IRON -> BuildCraftContentIds.Engines.IRON;
                case CREATIVE -> BuildCraftContentIds.Engines.CREATIVE;
                case FE -> BuildCraftContentIds.Engines.FE;
            };
        }
        return BuildCraftContentIds.Engines.REDSTONE;
    }

//? if mc_26_x {
    public BlockPos position() { return worldPosition; }
//? } else {
    @Override public BlockPos position() { return worldPosition; }
//?}

//? if mc_26_x {
//? } else {
    @Override
//?}
    public WorkStatus workStatus() {
        WorkState state = !isRedstonePowered ? WorkState.PAUSED
            : (isPumping || isBurning() ? WorkState.RUNNING : WorkState.IDLE);
        double p = Math.max(0.0, Math.min(1.0, progress));
        return new WorkStatus(state, p, getPowerStage().name().toLowerCase(java.util.Locale.ROOT));
    }

//? if mc_26_x {
//? } else {
    @Override
//?}
    public Collection<MachineComponent> machineComponents() {
        return List.of((MachineComponent) () -> BuildCraftContentIds.MachineComponents.ENERGY);
    }

//? if mc_26_x {
    public Optional<MachineControl> control() { return Optional.empty(); }
    public Optional<MjPort> mjPort(Direction side) {
//? } else {
    @Override public Optional<MachineControl> control() { return Optional.empty(); }
    @Override public Optional<MjPort> mjPort(Direction side) {
//?}
        return side == currentDirection ? Optional.of(api2OutputPort) : Optional.empty();
    }
//? if mc_26_x {
    public Optional<MjPortDescriptor> mjPortDescriptor(Direction side) {
//? } else {
    @Override public Optional<MjPortDescriptor> mjPortDescriptor(Direction side) {
//?}
        if (side != currentDirection) return Optional.empty();
        return Optional.of(new MjPortDescriptor(MJ_NETWORK_ID,
            Set.of(MjPortRole.PROVIDER, MjPortRole.CONNECTOR, MjPortRole.READABLE),
            MjAmount.ZERO, MjAmount.ofMicro(Math.max(0L, maxPowerExtracted()))));
    }
//? if mc_26_x {
    public EngineStage stage() {
//? } else {
    @Override public EngineStage stage() {
//?}
        return switch (getPowerStage()) {
            case BLUE -> new EngineStage(BuildCraftContentIds.EngineStages.BLUE, 0);
            case GREEN -> new EngineStage(BuildCraftContentIds.EngineStages.GREEN, 1);
            case YELLOW -> new EngineStage(BuildCraftContentIds.EngineStages.YELLOW, 2);
            case RED -> new EngineStage(BuildCraftContentIds.EngineStages.RED, 3);
            case OVERHEAT -> new EngineStage(BuildCraftContentIds.EngineStages.OVERHEAT, 4);
            case BLACK -> new EngineStage(BuildCraftContentIds.EngineStages.BLACK, 5);
        };
    }
//? if mc_26_x {
    public MjAmount outputPerTick() { return MjAmount.ofMicro(Math.max(0L, getCurrentOutput())); }
//? } else {
    @Override public MjAmount outputPerTick() { return MjAmount.ofMicro(Math.max(0L, getCurrentOutput())); }
//?}

//? if mc_26_x {
//? } else {
    @Override
//?}
    public void getDebugInfo(List<String> left, List<String> right, Direction side) {
        left.add("facing = " + currentDirection);
        left.add("heat = " + (heat) + " -- " + String.format("%.2f %%", getHeatLevel()));
        left.add("power = " + (power));
        left.add("stage = " + powerStage);
        left.add("progress = " + progress);
        left.add("last = " + (lastPower));
    }
//? if mc_26_x {
//? } else {
    @Override
//?}
    public void getClientDebugInfo(List<String> left, List<String> right, Direction side) {
        left.add("Current Model Variables:");
//        clientModelData.addDebugInfo(left);
    }
    
    /**
     * Selects the renderer texture family without exposing client-only texture classes to dedicated servers.
     * Standard engine blocks already carry their family in ENGINE_TYPE; standalone converter blocks override this.
     */
    public EngineVisualType getVisualType() {
        BlockState state = getBlockState();
        if (state.hasProperty(BuildCraftProperties.ENGINE_TYPE)) {
            return switch (state.getValue(BuildCraftProperties.ENGINE_TYPE)) {
                case WOOD -> EngineVisualType.REDSTONE;
                case STONE -> EngineVisualType.STONE;
                case IRON -> EngineVisualType.IRON;
                case CREATIVE -> EngineVisualType.CREATIVE;
                case FE -> EngineVisualType.FE;
            };
        }
        return EngineVisualType.REDSTONE;
    }

//? if mc_26_x {
//? } else {
	@Override
//?}
	public @NotNull ModelData getModelData() {
		return ModelData.builder().with(ENGINE_MODEL_FACING, currentDirection).build();
	}
    
    

}
