package buildcraft.energy.tile;

import buildcraft.lib.platform.storage.PlatformStorage;
import buildcraft.lib.platform.storage.EnergyStorage;
import buildcraft.api.v2.energy.MjAmount;
import buildcraft.lib.internal.mj.MjCapabilities;

import buildcraft.api.v2.BuildCraftApi;
import buildcraft.api.v2.BuildCraftServices;
import buildcraft.api.v2.OperationMode;
import buildcraft.api.v2.content.BuildCraftContentIds;
import buildcraft.api.v2.energy.MjPort;
import buildcraft.api.v2.energy.MjPortDescriptor;
import buildcraft.api.v2.energy.MjPortRole;
import buildcraft.api.v2.platform.ExternalEnergyPort;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import javax.annotation.Nonnull;

import org.jetbrains.annotations.NotNull;

import buildcraft.lib.internal.mj.IMjConnector;
import buildcraft.lib.internal.mj.MjBattery;
import buildcraft.transport.internal.pipe.IItemPipe;
import buildcraft.core.BCCoreItems;
import buildcraft.energy.BCEnergyBlocks;
import buildcraft.energy.menu.ContainerDynamoMJ;
import buildcraft.lib.engine.TileEngineBase_BC8;
import buildcraft.lib.misc.EntityUtil;
import buildcraft.lib.misc.CapUtil;
import buildcraft.lib.internal.mj.MjBatteryReceiver;
import buildcraft.lib.tile.item.ItemHandlerManager.EnumAccess;
import buildcraft.lib.tile.item.IItemHandlerAdv;
import buildcraft.lib.tile.item.ItemHandlerSimple;
import buildcraft.lib.platform.storage.EnergyStorage;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.LazyOptional;
import buildcraft.lib.net.BCNetworkSide;
import buildcraft.lib.net.BCPacketContext;

/** BuildCraft 8 MJ Dynamo: consumes MJ and produces Forge Energy. */
public class TileDynamoMJ extends TileEngineBase_BC8 implements MenuProvider {
    public static final int MAX_FE = 10_000;
    public static final long MAX_MJ = 1_000L * MjAmount.MICRO_MJ_PER_MJ;
    public static final double HEAT_RATE = 0.06;
    public static final double COOLDOWN_RATE = 0.01;

    public static final Map<Item, Long> FE_UPGRADES = new LinkedHashMap<>();

    /* Assigned by createConnector(), which is invoked by TileEngineBase_BC8 during base initialization. */
    private MjBattery mjBattery;
    private MjBatteryReceiver mjReceiver;

    public final ItemHandlerSimple invUpgrades;
    private int currentFe;
    private int persistedFeState;
    private long persistedMjState;
    private boolean energyStateCaptured;

    private final EnergyStorage feStorage = new FeStorage();
    private final ExternalEnergyPort api2FeOutputPort = new ExternalEnergyPort() {
        @Override public long insert(long offered, OperationMode mode) { return 0; }
        @Override public long extract(long requested, OperationMode mode) {
            long extracted = Math.min(Math.max(0L, requested), Math.min(currentFe, maxPowerExtracted()));
            if (mode == OperationMode.EXECUTE && extracted > 0) {
                currentFe -= (int) extracted;
                markEnergyStateDirty();
            }
            return extracted;
        }
        @Override public long stored() { return currentFe; }
        @Override public long capacity() { return MAX_FE; }
        @Override public boolean canInsert() { return false; }
        @Override public boolean canExtract() { return true; }
    };
    public TileDynamoMJ(BlockPos pos, BlockState state) {
        super(BCEnergyBlocks.DYNAMO_MJ_TILE.get(), pos, state);
        invUpgrades = itemManager.addInvHandler("upgrades",
            new ConverterUpgradeInventory(TileDynamoMJ::isValidUpgrade, itemManager.callback), EnumAccess.NONE);
        caps.addProvider(itemManager);
        registerEnergyCapabilities();
    }

    private void registerEnergyCapabilities() {
        // Forge's LazyOptional handles must expire when their exposed side changes. The
        // tile's capability manager owns per-side handles and invalidates them on replacement/unload.
        caps.addCapabilityInstance(MjCapabilities.CAP_CONNECTOR, mjReceiver, buildcraft.lib.internal.core.EnumPipePart.VALUES);
        caps.addCapabilityInstance(MjCapabilities.CAP_RECEIVER, mjReceiver, buildcraft.lib.internal.core.EnumPipePart.VALUES);
        caps.addCapabilityInstance(MjCapabilities.CAP_READABLE, mjReceiver, buildcraft.lib.internal.core.EnumPipePart.VALUES);
        caps.addEnergyStorage(side -> side == currentDirection ? feStorage : null,
            buildcraft.lib.internal.core.EnumPipePart.VALUES);
    }

    private static void ensureUpgradeMap() {
        if (!FE_UPGRADES.isEmpty()) return;
        FE_UPGRADES.put(BCCoreItems.GEAR_IRON.get(), 2L * MjAmount.MICRO_MJ_PER_MJ);
        FE_UPGRADES.put(BCCoreItems.GEAR_GOLD.get(), 3L * MjAmount.MICRO_MJ_PER_MJ);
    }

    public static boolean isValidUpgrade(ItemStack stack) {
        ensureUpgradeMap();
        return ConverterUpgradeInventory.bonusFor(stack, FE_UPGRADES) != null;
    }

    @Nonnull
    @Override
    protected IMjConnector createConnector() {
        mjBattery = new MjBattery(MAX_MJ);
        mjReceiver = new MjBatteryReceiver(mjBattery);
        return mjReceiver;
    }

    public static long getMjPerTick(IItemHandlerAdv upgrades) {
        ensureUpgradeMap();
        return ConverterUpgradeInventory.maxMicroMjPerTick(upgrades, FE_UPGRADES);
    }

    public long getMjPerTick() {
        return getMjPerTick(invUpgrades);
    }

    public static int getFeGenerationRate(IItemHandlerAdv upgrades) {
        long ratio = BuildCraftApi.service(BuildCraftServices.ENERGY).conversion().microMjPerFe();
        if (ratio <= 0) return 0;
        return (int) Math.min(Integer.MAX_VALUE, getMjPerTick(upgrades) / ratio);
    }

    public int getFeGenerationRate() {
        return getFeGenerationRate(invUpgrades);
    }

    private void captureEnergyState() {
        persistedFeState = currentFe;
        persistedMjState = mjBattery.getStored();
        energyStateCaptured = true;
    }

    private void markEnergyStateDirty() {
        markChunkDirty();
        captureEnergyState();
    }

    private void markEnergyStateDirtyIfChanged() {
        if (!energyStateCaptured) {
            captureEnergyState();
            return;
        }
        if (persistedFeState != currentFe || persistedMjState != mjBattery.getStored()) {
            markEnergyStateDirty();
        }
    }

    @Override
    protected void engineUpdate() {
        /* Original BC8 slowly discharged its FE buffer while disabled. */
        if (!isRedstonePowered && currentFe > 0) {
            currentFe--;
        }
        currentOutput = 0;
        mjBattery.tick(level, worldPosition);
        markEnergyStateDirtyIfChanged();
    }

    @Override
    protected void burn() {
        if (!isRedstonePowered || currentFe >= MAX_FE) return;

        long ratio = BuildCraftApi.service(BuildCraftServices.ENERGY).conversion().microMjPerFe();
        if (ratio <= 0) return;

        long stored = mjBattery.getStored();
        if (stored <= 0) return;

        int maxFe = Math.min(getFeGenerationRate(), (int) Math.min(Integer.MAX_VALUE, stored / ratio));
        if (maxFe <= 0) return;

        /* Preserve BC8 behavior: do not consume MJ if this pulse would fill or overflow the FE buffer. */
        maxFe = Math.min(maxFe, Math.max(0, MAX_FE - currentFe));
        if (maxFe <= 0) return;

        long cost = Math.multiplyExact((long) maxFe, ratio);
        if (mjBattery.extractPower(cost)) {
            currentFe += maxFe;
            currentOutput = maxFe;
            heat = Math.min(200.0, heat + HEAT_RATE);
            markEnergyStateDirty();
        }
    }

    @Override
    public void updateHeatLevel() {
        if (heat > MIN_HEAT) heat -= COOLDOWN_RATE;
        if (heat <= MIN_HEAT) heat = MIN_HEAT;
        getPowerStage();
    }

    @Override
    public boolean isBurning() {
        return mjBattery.getStored() > 0 && isRedstonePowered;
    }

    @Override
    public double getPistonSpeed() {
        return switch (getPowerStage()) {
            case BLUE -> 0.04;
            case GREEN -> 0.05;
            case YELLOW -> 0.06;
            case RED -> 0.07;
            default -> 0;
        };
    }

    @Override
    public double getPowerLevel() {
        return currentFe / (double) MAX_FE;
    }

    @Override
    public long extractPower(long min, long max, boolean doExtract) {
        if (min < 0 || max < min || currentFe < min) return 0;
        long actualMax = Math.min(max, maxPowerExtracted());
        if (actualMax < min) return 0;
        int extracted = (int) Math.min(currentFe, actualMax);
        if (doExtract && extracted > 0) {
            currentFe -= extracted;
            markEnergyStateDirty();
        }
        return extracted;
    }

    @Override
    protected boolean isMjChainLink() {
        // MJ terminates here and is converted into FE; never forward it through an engine chain.
        return false;
    }

    @Override
    protected void onEnergyDirectionChanged() {
        registerEnergyCapabilities();
        // The narrow trunk is inset on lateral faces. Even an input that remains connected can
        // need a new length when the output axis changes, not just the old and new output sides.
        if (level == null) return;
        for (Direction side : Direction.values()) {
            BlockPos pos = worldPosition.relative(side);
            if (!level.hasChunkAt(pos)) continue;
            if (level.getBlockEntity(pos) instanceof buildcraft.transport.tile.TilePipeHolder holder
                && holder.getPipe() != buildcraft.transport.pipe.Pipe.EMPTY) {
                holder.getPipe().markForUpdate();
            }
        }
    }

    @Override
    protected boolean isFacingReceiver(Direction side) {
        return getFeReceiver(side) != null;
    }

    @Override
    protected long getPowerToExtract(boolean doExtract) {
        EnergyStorage receiver = getFeReceiver(currentDirection);
        if (receiver == null) return 0;
        int offered = (int) Math.min(Integer.MAX_VALUE, Math.min(currentFe, maxPowerExtracted()));
        if (offered <= 0) return 0;
        int accepted = receiver.receiveEnergy(offered, true);
        accepted = Math.max(0, Math.min(offered, accepted));
        if (doExtract && accepted > 0) {
            currentFe -= accepted;
            markEnergyStateDirty();
        }
        return accepted;
    }

    @Override
    protected void sendPower() {
        EnergyStorage receiver = getFeReceiver(currentDirection);
        if (receiver == null) return;
        int offered = (int) Math.min(Integer.MAX_VALUE, Math.min(currentFe, maxPowerExtracted()));
        if (offered <= 0) return;
        int accepted = receiver.receiveEnergy(offered, false);
        accepted = Math.max(0, Math.min(offered, accepted));
        if (accepted > 0) {
            currentFe -= accepted;
            markEnergyStateDirty();
        }
    }

    @Override
    public boolean isPoweredTile(BlockEntity tile, Direction side) {
        if (tile == null) return false;
        if (tile.getClass() == getClass()) {
            TileDynamoMJ other = (TileDynamoMJ) tile;
            return other.currentDirection == currentDirection;
        }
        return getFeReceiver(tile, side) != null;
    }

    private EnergyStorage getFeReceiver(BlockEntity tile, Direction side) {
        return tile == null || tile.isRemoved() ? null : getFeReceiver(tile.getBlockPos(), side);
    }

    private EnergyStorage getFeReceiver(BlockPos pos, Direction side) {
        if (level == null || side == null || !level.hasChunkAt(pos)) return null;
        EnergyStorage receiver = PlatformStorage.energy(level, pos, side.getOpposite());
        return receiver != null && receiver.canReceive() ? receiver : null;
    }

    private EnergyStorage getFeReceiver(Direction side) {
        if (level == null || side == null) return null;
        BlockPos target = worldPosition.relative(side);
        for (int len = 0; len <= getMaxChainLength(); len++) {
            if (!level.hasChunkAt(target)) return null;
            BlockEntity next = level.getBlockEntity(target);
            if (next instanceof TileDynamoMJ other) {
                if (other.isRemoved() || other.currentDirection != side || len == getMaxChainLength()) return null;
                target = target.relative(side);
            } else {
                // Modern FE capabilities can be provided by a block without a block entity.
                return getFeReceiver(target, side);
            }
        }
        return null;
    }

    @Override public net.minecraft.resources.ResourceLocation typeId() { return BuildCraftContentIds.Engines.MJ_DYNAMO; }
    @Override public MjAmount outputPerTick() { return MjAmount.ZERO; }
    @Override public Optional<MjPort> mjPort(Direction side) {
        return side != currentDirection ? Optional.of(mjReceiver) : Optional.empty();
    }
    @Override public Optional<MjPortDescriptor> mjPortDescriptor(Direction side) {
        if (side == currentDirection) return Optional.empty();
        return Optional.of(new MjPortDescriptor(new net.minecraft.resources.ResourceLocation("buildcraft", "mj"),
            Set.of(MjPortRole.CONSUMER, MjPortRole.CONNECTOR, MjPortRole.READABLE),
            MjAmount.ofMicro(getMjPerTick()), MjAmount.ZERO));
    }
    @Override public Optional<ExternalEnergyPort> externalEnergyPort(Direction side) {
        return side == currentDirection ? Optional.of(api2FeOutputPort) : Optional.empty();
    }

    @Override public long getMaxPower() { return MAX_MJ; }
    @Override public long minPowerReceived() { return 0; }
    @Override public long maxPowerReceived() { return 0; }
    @Override public long maxPowerExtracted() { return getFeGenerationRate(); }
    @Override public float explosionRange() { return 4; }
    @Override protected int getMaxChainLength() { return 3; }
    @Override public long getCurrentOutput() { return currentOutput; }

    public int getCurrentFe() { return currentFe; }
    public long getMjStored() { return mjBattery.getStored(); }
    public long getMjCapacity() { return mjBattery.getCapacity(); }
    public Direction getCurrentDirection() { return currentDirection; }
    public boolean isRedstonePowered() { return isRedstonePowered; }

    @Override
    public void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("currentFE", currentFe);
        tag.put("mj", mjBattery.serializeNBT());
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        currentFe = Math.max(0, Math.min(MAX_FE, tag.getInt("currentFE")));
        if (tag.contains("mj")) mjBattery.deserializeNBT(tag.getCompound("mj"));
        captureEnergyState();
    }

    @Override
    public void writePayload(int id, FriendlyByteBuf buffer, BCNetworkSide side) {
        super.writePayload(id, buffer, side);
        if (side == BCNetworkSide.SERVER && (id == NET_GUI_DATA || id == NET_GUI_TICK)) {
            buffer.writeVarInt(currentFe);
            buffer.writeLong(mjBattery.getStored());
        }
    }

    @Override
    public void readPayload(int id, FriendlyByteBuf buffer, BCNetworkSide side, BCPacketContext ctx) throws IOException {
        super.readPayload(id, buffer, side, ctx);
        if (side == BCNetworkSide.CLIENT && (id == NET_GUI_DATA || id == NET_GUI_TICK)) {
            currentFe = buffer.readVarInt();
            CompoundTag battery = new CompoundTag();
            battery.putLong("stored", buffer.readLong());
            mjBattery.deserializeNBT(battery);
        }
    }

    @Override
    public InteractionResult onActivated(Player player, InteractionHand hand, BlockHitResult hit) {
        ItemStack held = player.getItemInHand(hand).copy();
        InteractionResult parent = super.onActivated(player, hand, hit);
        if (parent.consumesAction()) return parent;
        if (!held.isEmpty()) {
            if (EntityUtil.getWrenchHand(player) != null) return InteractionResult.PASS;
            if (held.getItem() instanceof IItemPipe) return InteractionResult.PASS;
        }
        if (!level.isClientSide && player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            net.minecraftforge.network.NetworkHooks.openScreen(serverPlayer, this, worldPosition);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.buildcraftenergy.mj_dynamo");
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new ContainerDynamoMJ(id, inventory, invUpgrades, ContainerLevelAccess.create(level, worldPosition));
    }

    private static boolean isMjCapability(Capability<?> capability) {
        return capability == MjCapabilities.CAP_CONNECTOR
            || capability == MjCapabilities.CAP_RECEIVER
            || capability == MjCapabilities.CAP_REDSTONE_RECEIVER
            || capability == MjCapabilities.CAP_READABLE
            || capability == MjCapabilities.CAP_PASSIVE_PROVIDER;
    }

    @Override
    public <T> @NotNull LazyOptional<T> getCapability(@Nonnull Capability<T> capability, Direction side) {
        if (isMjCapability(capability)) {
            return side != currentDirection ? caps.getCapability(capability, side) : LazyOptional.empty();
        }
        // Bypass the engine's generic MJ-to-FE bridge. Dedicated converters expose real FE
        // only at the output, in every power mode, and never an automatically converted input.
        if (capability == CapUtil.CAP_FE) {
            return side != null && side == currentDirection ? caps.getCapability(capability, side) : LazyOptional.empty();
        }
        return super.getCapability(capability, side);
    }

    private final class FeStorage implements EnergyStorage {
        @Override public int receiveEnergy(int maxReceive, boolean simulate) { return 0; }
        @Override public int extractEnergy(int maxExtract, boolean simulate) {
            int extracted = (int) Math.min(Math.max(0, maxExtract), Math.min(currentFe, maxPowerExtracted()));
            if (!simulate && extracted > 0) {
                currentFe -= extracted;
                markEnergyStateDirty();
            }
            return extracted;
        }
        @Override public int getEnergyStored() { return currentFe; }
        @Override public int getMaxEnergyStored() { return MAX_FE; }
        @Override public boolean canExtract() { return true; }
        @Override public boolean canReceive() { return false; }
    }

    @Override
    public EngineVisualType getVisualType() {
        return EngineVisualType.MJ_DYNAMO;
    }

}
