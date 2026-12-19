/*
 * Copyright (c) 2011-2018 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
 */
package buildcraft.compat.jade;

import buildcraft.energy.event.ChristmasNames;

import buildcraft.lib.balance.BalanceConfig;

import buildcraft.lib.platform.registry.BCRegistryEntry;
import javax.annotation.Nullable;

import buildcraft.api.v2.energy.MjAmount;
import buildcraft.lib.internal.mj.MjFormatting;
import buildcraft.lib.internal.mj.MjReceiverEnergyStorage;
import buildcraft.lib.internal.mj.MjCapabilities;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.mojang.authlib.GameProfile;

import buildcraft.lib.internal.mj.IMjReadable;
import buildcraft.lib.internal.properties.BuildCraftProperties;
import buildcraft.robotics.internal.legacy.robots.DockingStation;
import buildcraft.robotics.internal.legacy.robots.EntityRobotBase;
import buildcraft.transport.internal.EnumWirePart;
import buildcraft.transport.internal.pipe.IPipe.ConnectedType;
import buildcraft.transport.internal.pluggable.PipePluggable;
import buildcraft.transport.BCTransportBlocks;
import buildcraft.core.BCCoreBlocks;
import buildcraft.core.blockEntity.TileEngineCreative;
import buildcraft.energy.BCEnergyFluids;
import buildcraft.energy.tile.TileDynamoMJ;
import buildcraft.lib.BCLibConfig;
import buildcraft.lib.block.BlockBCTile_Neptune;
import buildcraft.lib.engine.TileEngineBase_BC8;
import buildcraft.lib.fluid.Tank;
import buildcraft.lib.misc.FakePlayerProvider;
import buildcraft.lib.misc.LocaleUtil;
import buildcraft.lib.tile.TileBC_Neptune;
import buildcraft.robotics.entity.EntityRobot;
import buildcraft.robotics.tile.TileZonePlanner;
import buildcraft.silicon.tile.TileLaserTableBase;
import buildcraft.transport.pipe.Pipe;
import buildcraft.transport.pipe.PipeRegistry;
import buildcraft.transport.pipe.flow.PipeFlowFluids;
import buildcraft.transport.pipe.flow.PipeFlowForgeEnergy;
import buildcraft.transport.pipe.flow.PipeFlowPower;
import buildcraft.transport.tile.TilePipeHolder;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.registries.Registries;
import buildcraft.lib.compat.neoforge263.energy.IEnergyStorage;
import net.minecraft.world.level.block.state.BlockState;
import buildcraft.lib.fluid.FluidStack;
import buildcraft.lib.compat.neoforge263.fluids.IFluidHandler;
import buildcraft.lib.compat.neoforge263.items.IItemHandler;


import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.minecraft.core.registries.BuiltInRegistries;
import snownee.jade.api.Accessor;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.EntityAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.IEntityComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;
import snownee.jade.api.fluid.JadeFluidObject;
import snownee.jade.api.view.ClientViewGroup;
import snownee.jade.api.view.EnergyView;
import snownee.jade.api.view.FluidView;
import snownee.jade.api.view.IClientExtensionProvider;
import snownee.jade.api.view.IServerExtensionProvider;
import snownee.jade.api.view.ItemView;
import snownee.jade.api.view.ProgressView;
import snownee.jade.api.view.ViewGroup;
import snownee.jade.api.ui.IBoxElement;
import snownee.jade.api.ui.IElement;
import snownee.jade.api.ui.IElementHelper;
import snownee.jade.api.JadeIds;
import buildcraft.lib.compat.GameProfileCompat;
import buildcraft.lib.compat.NbtCompat;
import buildcraft.lib.misc.CapUtil;

@WailaPlugin
public final class BuildCraftJadePlugin implements snownee.jade.api.IWailaPlugin {
    private static final String MODID = "buildcraftlib";
    private static final String DATA_ROOT = "BuildCraft";

    private static final ResourceLocation CONFIG_BLOCK = id("block_details");
    private static final ResourceLocation CONFIG_OWNER = id("owner");
    private static final ResourceLocation CONFIG_PIPE = id("pipe_details");
    private static final ResourceLocation CONFIG_ROBOT = id("robot_details");

    private static final ResourceLocation UID_BLOCK = id("block");
    private static final ResourceLocation UID_BLOCK_DATA = id("block_data");
    private static final ResourceLocation UID_ENTITY_ROBOT = id("robot");
    private static final ResourceLocation UID_ENTITY_ROBOT_DATA = id("robot_data");
    private static final ResourceLocation UID_ITEMS = id("items");
    private static final ResourceLocation UID_FLUIDS = id("fluids");
    private static final ResourceLocation UID_MJ = id("mj");
    private static final ResourceLocation UID_PROGRESS = id("progress");

    private static final int PROVIDER_PRIORITY = -500;

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, "jade_" + path);
    }

    public void register(IWailaCommonRegistration registration) {
        registration.registerBlockDataProvider(BlockServerDataProvider.INSTANCE, TileBC_Neptune.class);
        registration.registerEntityDataProvider(RobotServerDataProvider.INSTANCE, EntityRobot.class);

        registration.registerItemStorage(ItemStorageProvider.INSTANCE, TileBC_Neptune.class);
        registration.registerItemStorage(ItemStorageProvider.INSTANCE, EntityRobotBase.class);

        registration.registerFluidStorage(FluidStorageProvider.INSTANCE, TileBC_Neptune.class);
        registration.registerFluidStorage(FluidStorageProvider.INSTANCE, EntityRobotBase.class);

        registration.registerEnergyStorage(MjStorageProvider.INSTANCE, TileBC_Neptune.class);
        registration.registerEnergyStorage(MjStorageProvider.INSTANCE, EntityRobotBase.class);

        registration.registerProgress(ProgressProvider.INSTANCE, TileZonePlanner.class);
        registration.registerProgress(ProgressProvider.INSTANCE, TileLaserTableBase.class);
        registration.registerProgress(ProgressProvider.INSTANCE, TilePipeHolder.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.addConfig(CONFIG_BLOCK, true);
        registration.addConfig(CONFIG_OWNER, false);
        registration.addConfig(CONFIG_PIPE, true);
        registration.addConfig(CONFIG_ROBOT, true);

        registration.registerBlockComponent(BlockProvider.INSTANCE, BlockBCTile_Neptune.class);
        registration.registerEntityComponent(RobotProvider.INSTANCE, EntityRobot.class);

        registration.registerItemStorageClient(ItemStorageProvider.INSTANCE);
        registration.registerFluidStorageClient(FluidStorageProvider.INSTANCE);
        registration.registerEnergyStorageClient(MjStorageProvider.INSTANCE);
        registration.registerProgressClient(ProgressProvider.INSTANCE);

        registration.usePickedResult(BCCoreBlocks.ENGINE_BC8.get());
        registration.usePickedResult(BCTransportBlocks.pipeHolder.get());
        for (BCRegistryEntry<LiquidBlock> block : BCEnergyFluids.OIL_BLOCK) {
            try {
                registration.usePickedResult(block.get());
            } catch (IllegalStateException ignored) {
                // The registry object is not ready in very early client setup paths.
            }
        }
        registration.addTooltipCollectedCallback(1000, BuildCraftJadePlugin::preserveBuildCraftTitleColours);
    }

    private enum BlockServerDataProvider implements IServerDataProvider<BlockAccessor> {
        INSTANCE;

        public ResourceLocation getUid() {
            return UID_BLOCK_DATA;
        }

        public int getDefaultPriority() {
            return PROVIDER_PRIORITY;
        }

        public void appendServerData(CompoundTag data, BlockAccessor accessor) {
            if (!(accessor.getBlockEntity() instanceof TileBC_Neptune tile)) {
                return;
            }

            CompoundTag root = new CompoundTag();
            appendOwner(root, tile, accessor.showDetails());
            appendEngine(root, tile);
            appendPipe(root, tile, accessor.showDetails());
            appendLaserTable(root, tile);
            appendZonePlanner(root, tile);
            // Preserve fluid names in privacy mode: only quantities are hidden.
            appendFluidNamesWithoutAmounts(root, tile);

            if (!root.isEmpty()) {
                data.put(DATA_ROOT, root);
            }
        }
    }

    private static void appendFluidNamesWithoutAmounts(CompoundTag root, TileBC_Neptune tile) {
        if (!BCLibConfig.hideFluidValues) return;
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        for (Tank tank : tile.tankManager) {
            var fluid = tank.getFluid();
            if (fluid != null && !fluid.isEmpty()) {
                String name = buildcraft.lib.compat.FluidCompat.getDisplayName(fluid).getString();
                if (!name.isBlank()) names.add(name);
            }
            if (names.size() >= 8) break;
        }
        if (!names.isEmpty()) root.putString("FluidNames", String.join(", ", names));
    }

    private enum BlockProvider implements IBlockComponentProvider {
        INSTANCE;

        public ResourceLocation getUid() {
            return UID_BLOCK;
        }

        public int getDefaultPriority() {
            return PROVIDER_PRIORITY;
        }

        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            if (!config.get(CONFIG_BLOCK)) {
                return;
            }
            CompoundTag root = accessor.getServerData().getCompound(DATA_ROOT);
            if (root.isEmpty()) {
                return;
            }

            if (config.get(CONFIG_OWNER) && root.contains("Owner")) {
                tooltip.add(line("owner", Component.literal(NbtCompat.getString(root, "Owner")).withStyle(ChatFormatting.WHITE)));
            }

            if (root.contains("Engine")) {
                appendEngineTooltip(tooltip, NbtCompat.getCompound(root, "Engine"));
            }
            if (config.get(CONFIG_PIPE) && root.contains("Pipe")) {
                appendPipeTooltip(tooltip, NbtCompat.getCompound(root, "Pipe"), accessor.showDetails());
            }
            if (root.contains("LaserTable")) {
                appendLaserTooltip(tooltip, NbtCompat.getCompound(root, "LaserTable"));
            }
            if (root.contains("FluidNames")) {
                tooltip.add(line("fluid", Component.literal(NbtCompat.getString(root, "FluidNames")).withStyle(ChatFormatting.WHITE)));
            }
            if (root.contains("ZonePlanner")) {
                appendZonePlannerTooltip(tooltip, NbtCompat.getCompound(root, "ZonePlanner"));
            }
        }
    }

    private enum RobotServerDataProvider implements IServerDataProvider<EntityAccessor> {
        INSTANCE;

        public ResourceLocation getUid() {
            return UID_ENTITY_ROBOT_DATA;
        }

        public int getDefaultPriority() {
            return PROVIDER_PRIORITY;
        }

        public void appendServerData(CompoundTag data, EntityAccessor accessor) {
            if (!(accessor.getEntity() instanceof EntityRobot robot)) {
                return;
            }

            CompoundTag root = new CompoundTag();
            CompoundTag robotTag = new CompoundTag();
            GameProfile owner = robot.getOwnerProfile();
            if (owner != null
                && !GameProfileCompat.id(FakePlayerProvider.NULL_PROFILE).equals(GameProfileCompat.id(owner))
                && GameProfileCompat.name(owner) != null && !GameProfileCompat.name(owner).isBlank()) {
                robotTag.putString("Owner", GameProfileCompat.name(owner));
            }
            if (robot.getBoardEntry() != null) {
                if (robot.getBoardEntry().id() != null) {
                    robotTag.putString("Board", robot.getBoardEntry().id());
                }
                if (robot.getBoardEntry().key() != null) {
                    robotTag.putString("BoardKey", robot.getBoardEntry().key());
                }
            }
            robotTag.putBoolean("Sleeping", robot.isAsleepForRendering());
            robotTag.putBoolean("Moving", robot.isMoving());
            robotTag.putBoolean("Docked", robot.getDockingStation() != null);
            robotTag.putBoolean("HasItems", robot.containsItems());
            robotTag.putBoolean("HasFreeSlot", robot.hasFreeSlot());
            robotTag.putInt("Energy", robot.getEnergy());
            robotTag.putInt("EnergyMax", BalanceConfig.robotCapacity());

            if (accessor.showDetails()) {
                DockingStation linked = robot.getLinkedStation();
                DockingStation docked = robot.getDockingStation();
                if (linked != null) {
                    robotTag.putString("LinkedStation", stationToString(linked));
                }
                if (docked != null) {
                    robotTag.putString("DockingStation", stationToString(docked));
                }
            }

            root.put("Robot", robotTag);
            data.put(DATA_ROOT, root);
        }
    }

    private enum RobotProvider implements IEntityComponentProvider {
        INSTANCE;

        public ResourceLocation getUid() {
            return UID_ENTITY_ROBOT;
        }

        public int getDefaultPriority() {
            return PROVIDER_PRIORITY;
        }

        public void appendTooltip(ITooltip tooltip, EntityAccessor accessor, IPluginConfig config) {
            if (!config.get(CONFIG_ROBOT)) {
                return;
            }
            CompoundTag root = accessor.getServerData().getCompound(DATA_ROOT);
            CompoundTag robotTag = NbtCompat.getCompound(root, "Robot");
            if (robotTag.isEmpty()) {
                return;
            }

            if (robotTag.contains("Owner")) {
                tooltip.add(line("robot.owner", Component.literal(NbtCompat.getString(robotTag, "Owner")).withStyle(ChatFormatting.WHITE)));
            }
            tooltip.add(line("robot.state", robotState(robotTag)));
            if (accessor.showDetails()) {
                if (robotTag.contains("LinkedStation")) {
                    tooltip.add(line("robot.linked_station", Component.literal(NbtCompat.getString(robotTag, "LinkedStation")).withStyle(ChatFormatting.WHITE)));
                }
                if (robotTag.contains("DockingStation")) {
                    tooltip.add(line("robot.docking_station", Component.literal(NbtCompat.getString(robotTag, "DockingStation")).withStyle(ChatFormatting.WHITE)));
                }
            }
        }
    }

    private enum ItemStorageProvider implements IServerExtensionProvider<ItemStack>, IClientExtensionProvider<ItemStack, ItemView> {
        INSTANCE;

        public ResourceLocation getUid() {
            return UID_ITEMS;
        }

        public int getDefaultPriority() {
            return PROVIDER_PRIORITY;
        }

        public List<ViewGroup<ItemStack>> getGroups(Accessor<?> accessor) {
            Object target = accessor.getTarget();
            boolean showDetails = accessor.showDetails();
            int maxSize = showDetails ? 54 : 9;
            if (target instanceof EntityRobotBase robot) {
                List<ItemStack> stacks = new ArrayList<>();
                ItemStack held = robot.getItemBySlot(EquipmentSlot.MAINHAND);
                if (!held.isEmpty()) {
                    stacks.add(held.copy());
                }
                for (int i = 0; i < robot.getContainerSize(); i++) {
                    ItemStack stack = robot.getItem(i);
                    if (!stack.isEmpty()) {
                        stacks.add(stack.copy());
                    }
                }
                ViewGroup<ItemStack> group = compactedItemGroup(stacks, maxSize);
                group.id = "robot";
                return group.views.isEmpty() ? null : List.of(group);
            }

            if (target instanceof TileBC_Neptune tile) {
                IItemHandler handler = firstItemHandler(tile);
                if (handler == null || handler.getSlots() <= 0) {
                    return null;
                }
                ViewGroup<ItemStack> group = itemHandlerGroup(handler, maxSize);
                group.id = "inventory";
                return group.views.isEmpty() ? null : List.of(group);
            }
            return null;
        }

        public List<ClientViewGroup<ItemView>> getClientGroups(Accessor<?> accessor, List<ViewGroup<ItemStack>> groups) {
            return ClientViewGroup.map(groups, ItemView::new, BuildCraftJadePlugin::decorateGroupTitle);
        }
    }

    private enum FluidStorageProvider implements IServerExtensionProvider<CompoundTag>, IClientExtensionProvider<CompoundTag, FluidView> {
        INSTANCE;

        public ResourceLocation getUid() {
            return UID_FLUIDS;
        }

        public int getDefaultPriority() {
            return PROVIDER_PRIORITY;
        }

        public List<ViewGroup<CompoundTag>> getGroups(Accessor<?> accessor) {
            if (BCLibConfig.hideFluidValues) {
                return Collections.emptyList();
            }
            Object target = accessor.getTarget();
            if (target instanceof EntityRobotBase robot) {
                List<ViewGroup<CompoundTag>> groups = fluidStorageGroups(robot.resourceHandler(), "robot_tank");
                if (groups == null || groups.isEmpty()) {
                    return null;
                }
                groups.get(0).id = "robot_tank";
                return groups;
            }

            if (target instanceof TileBC_Neptune tile) {
                List<ViewGroup<CompoundTag>> groups = new ArrayList<>();
                for (Tank tank : tile.tankManager) {
                    int capacity = tank.getCapacity();
                    if (capacity <= 0) {
                        continue;
                    }
                    FluidStack fluid = tank.getFluid();
                    if (fluid == null) {
                        fluid = FluidStack.EMPTY;
                    }
                    CompoundTag fluidView = writeFluidView(fluid, capacity);
                    if (fluidView == null) {
                        return Collections.emptyList();
                    }
                    ViewGroup<CompoundTag> group = new ViewGroup<>(List.of(fluidView));
                    String tankName = tank.getTankName();
                    group.id = tankName == null || tankName.isBlank() ? "tank" : tankName;
                    groups.add(group);
                }
                if (!groups.isEmpty()) {
                    return groups;
                }

                IFluidHandler handler = firstFluidHandler(tile);
                if (handler == null || handler.getTanks() <= 0) {
                    return null;
                }
                groups = fluidHandlerGroups(handler, "tank");
                if (groups == null || groups.isEmpty()) {
                    return null;
                }
                groups.get(0).id = "tank";
                return groups;
            }
            return null;
        }

        public List<ClientViewGroup<FluidView>> getClientGroups(Accessor<?> accessor, List<ViewGroup<CompoundTag>> groups) {
            if (BCLibConfig.hideFluidValues || groups == null || groups.isEmpty()) {
                return Collections.emptyList();
            }
            return ClientViewGroup.map(groups, FluidView::readDefault, BuildCraftJadePlugin::decorateGroupTitle);
        }
    }

    private enum MjStorageProvider implements IServerExtensionProvider<CompoundTag>, IClientExtensionProvider<CompoundTag, EnergyView> {
        INSTANCE;

        public ResourceLocation getUid() {
            return UID_MJ;
        }

        public int getDefaultPriority() {
            return PROVIDER_PRIORITY;
        }

        public List<ViewGroup<CompoundTag>> getGroups(Accessor<?> accessor) {
            if (BCLibConfig.hidePowerValues) {
                return Collections.emptyList();
            }
            Object target = accessor.getTarget();
            if (target instanceof EntityRobotBase robot) {
                CompoundTag tag = robotEnergyTag(robot.getBattery().getStored(), robot.getBattery().getCapacity());
                ViewGroup<CompoundTag> group = new ViewGroup<>(List.of(tag));
                group.id = "robot_energy";
                group.getExtraData().putString("Unit", "MJ");
                return List.of(group);
            }
            if (!(target instanceof TileBC_Neptune tile)) {
                return null;
            }
            // Pipe energy buffers are transport implementation details, not player-facing batteries.
            // Pipes expose current throughput / throughput capacity through ProgressProvider instead.
            if (tile instanceof TilePipeHolder) {
                return Collections.emptyList();
            }

            List<ViewGroup<CompoundTag>> groups = new ArrayList<>();
            boolean hasDedicatedMjView = false;

            if (tile instanceof TileLaserTableBase table) {
                long targetPower = Math.max(0L, table.getTarget());
                if (targetPower > 0L) {
                    CompoundTag tag = mjEnergyTag(table.power, targetPower);
                    ViewGroup<CompoundTag> group = new ViewGroup<>(List.of(tag));
                    group.id = "mj";
                    group.getExtraData().putString("Unit", "MJ");
                    groups.add(group);
                    hasDedicatedMjView = true;
                }
            } else if (tile instanceof TileDynamoMJ dynamo) {
                CompoundTag tag = mjEnergyTag(dynamo.getMjStored(), dynamo.getMjCapacity());
                ViewGroup<CompoundTag> group = new ViewGroup<>(List.of(tag));
                group.id = "mj";
                group.getExtraData().putString("Unit", "MJ");
                groups.add(group);
                hasDedicatedMjView = true;
            } else if (tile instanceof TileEngineBase_BC8 engine) {
                CompoundTag tag = mjEnergyTag(engine.getEnergyStored(), engine.getMaxPower());
                ViewGroup<CompoundTag> group = new ViewGroup<>(List.of(tag));
                group.id = "mj";
                group.getExtraData().putString("Unit", "MJ");
                groups.add(group);
                hasDedicatedMjView = true;
            }

            if (!hasDedicatedMjView) {
                groups.addAll(mjReadableGroups(tile));
            }
            groups.addAll(feEnergyGroups(tile));
            return groups.isEmpty() ? null : groups;
        }

        public List<ClientViewGroup<EnergyView>> getClientGroups(Accessor<?> accessor, List<ViewGroup<CompoundTag>> groups) {
            if (BCLibConfig.hidePowerValues) {
                return Collections.emptyList();
            }
            return groups.stream().map(group -> {
                String unit = group.getExtraData().contains("Unit") ? group.getExtraData().getString("Unit") : "MJ";
                ClientViewGroup<EnergyView> client = new ClientViewGroup<>(group.views.stream()
                        .map(tag -> readEnergyView(tag, unit.isBlank() ? "MJ" : unit))
                        .filter(view -> view != null)
                        .toList());
                decorateGroupTitle(group, client);
                return client;
            }).toList();
        }
    }

    private enum ProgressProvider implements IServerExtensionProvider<CompoundTag>, IClientExtensionProvider<CompoundTag, ProgressView> {
        INSTANCE;

        public ResourceLocation getUid() {
            return UID_PROGRESS;
        }

        public int getDefaultPriority() {
            return PROVIDER_PRIORITY;
        }

        public List<ViewGroup<CompoundTag>> getGroups(Accessor<?> accessor) {
            Object target = accessor.getTarget();
            if (target instanceof TileZonePlanner planner) {
                if (planner.progress <= 0) {
                    return null;
                }
                return progressGroup("zone_planner", clamp01(planner.progress / (float) TileZonePlanner.CRAFT_TIME));
            }
            if (target instanceof TileLaserTableBase table) {
                long targetPower = table.getTarget();
                if (targetPower <= 0L) {
                    return null;
                }
                return progressGroup("laser", clamp01(table.power / (float) targetPower));
            }
            if (target instanceof TilePipeHolder holder) {
                return pipeThroughputGroups(holder);
            }
            return null;
        }

        public List<ClientViewGroup<ProgressView>> getClientGroups(Accessor<?> accessor, List<ViewGroup<CompoundTag>> groups) {
            return ClientViewGroup.map(groups, ProgressView::read, (serverGroup, clientGroup) -> {
                decorateGroupTitle(serverGroup, clientGroup);
                for (ProgressView view : clientGroup.views) {
                    String flowType = serverGroup.getExtraData().getString("FlowType");
                    if (!flowType.isBlank()) {
                        view.text = pipeThroughputText(
                            flowType,
                            serverGroup.getExtraData().getLong("FlowCurrent")
                        );
                    } else if (serverGroup.id != null) {
                        view.text = Component.translatable("buildcraft.jade.progress." + safeTranslationPart(serverGroup.id));
                    }
                }
            });
        }
    }

    private static ViewGroup<ItemStack> compactedItemGroup(List<ItemStack> stacks, int maxSize) {
        int limit = Math.max(1, maxSize);
        List<ItemStack> compacted = new ArrayList<>();
        for (ItemStack stack : stacks) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            ItemStack matching = null;
            for (ItemStack existing : compacted) {
                if (ItemStack.isSameItemSameComponents(existing, stack)) {
                    matching = existing;
                    break;
                }
            }
            if (matching != null) {
                long combined = (long) matching.getCount() + stack.getCount();
                matching.setCount((int) Math.min(Integer.MAX_VALUE, combined));
            } else if (compacted.size() < 1024) {
                compacted.add(stack.copy());
            }
        }
        // A HUD can show only 9 (or 54 expanded) distinct stacks at once.
        // Rotate through bounded pages instead of permanently hiding every later slot.
        if (compacted.size() <= limit) return new ViewGroup<>(compacted);
        int pageCount = (compacted.size() + limit - 1) / limit;
        int page = (int) Math.floorMod(System.currentTimeMillis() / 4000L, pageCount);
        int first = page * limit;
        return new ViewGroup<>(new ArrayList<>(compacted.subList(first, Math.min(compacted.size(), first + limit))));
    }

    private static ViewGroup<ItemStack> itemHandlerGroup(IItemHandler handler, int maxSize) {
        List<ItemStack> stacks = new ArrayList<>();
        int limit = handler.getSlots();
        for (int slot = 0; slot < limit; slot++) {
            ItemStack stack = handler.getStackInSlot(slot);
            if (!stack.isEmpty()) stacks.add(stack.copy());
        }
        return compactedItemGroup(stacks, maxSize);
    }

    private static List<ViewGroup<CompoundTag>> fluidHandlerGroups(IFluidHandler handler, String defaultId) {
        List<ViewGroup<CompoundTag>> groups = new ArrayList<>();
        for (int index = 0; index < handler.getTanks(); index++) {
            int capacity = handler.getTankCapacity(index);
            if (capacity <= 0) continue;
            CompoundTag view = writeFluidView(handler.getFluidInTank(index), capacity);
            if (view == null) continue;
            ViewGroup<CompoundTag> group = new ViewGroup<>(List.of(view));
            group.id = defaultId;
            groups.add(group);
        }
        return groups.isEmpty() ? null : groups;
    }

    /**
     * Fabric robot tanks expose Storage<FluidVariant>, not NeoForge's
     * ResourceHandler. Convert whole millibuckets only, retaining components.
     * Jade is read-only; no transaction is opened and nothing is extracted.
     */
    private static List<ViewGroup<CompoundTag>> fluidStorageGroups(
        Storage<FluidVariant> storage, String defaultId
    ) {
        if (storage == null) return null;
        final long dropletsPerMb = FluidConstants.BUCKET / 1_000L;
        List<ViewGroup<CompoundTag>> groups = new ArrayList<>();
        for (StorageView<FluidVariant> slot : storage) {
            int capacity = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, slot.getCapacity() / dropletsPerMb));
            if (capacity <= 0) continue;
            FluidVariant nativeFluid = slot.getResource();
            long amount = Math.min(Integer.MAX_VALUE, Math.max(0L, slot.getAmount() / dropletsPerMb));
            FluidStack current = nativeFluid.isBlank() || amount <= 0L ? FluidStack.EMPTY
                : new FluidStack(nativeFluid.getFluid(), (int) amount, nativeFluid.getComponents());
            CompoundTag view = writeFluidView(current, capacity);
            if (view == null) continue;
            ViewGroup<CompoundTag> group = new ViewGroup<>(List.of(view));
            group.id = defaultId;
            groups.add(group);
        }
        return groups.isEmpty() ? null : groups;
    }

    private static CompoundTag writeFluidView(FluidStack fluid, int capacity) {
        return FluidView.writeDefault(JadeFluidObject.of(fluid.getFluid(), (long) fluid.getAmount() * FluidConstants.BUCKET / 1000L, fluid.getComponentsPatch()), (long) capacity * FluidConstants.BUCKET / 1000L);
    }

    private static List<ViewGroup<CompoundTag>> pipeThroughputGroups(TilePipeHolder holder) {
        Pipe pipe = holder.getPipe();
        if (pipe == Pipe.EMPTY || pipe.getFlow() == null) return null;

        if (pipe.getFlow() instanceof PipeFlowPower power) {
            if (BCLibConfig.hidePowerValues) return Collections.emptyList();
            return List.of(pipeThroughputGroup(
                "pipe_mj_flow", "mj", power.getAverageThroughput(), power.getTransferCapacityPerTick()
            ));
        }
        if (pipe.getFlow() instanceof PipeFlowForgeEnergy energy) {
            if (BCLibConfig.hidePowerValues) return Collections.emptyList();
            return List.of(pipeThroughputGroup(
                "pipe_fe_flow", "fe", energy.getAverageThroughput(), energy.getTransferCapacityPerTick()
            ));
        }
        if (pipe.getFlow() instanceof PipeFlowFluids fluids) {
            if (BCLibConfig.hideFluidValues) return Collections.emptyList();
            return List.of(pipeThroughputGroup(
                "pipe_fluid_flow", "fluid", fluids.getAverageThroughput(), fluids.getTransferCapacityPerTick()
            ));
        }
        return null;
    }

    private static ViewGroup<CompoundTag> pipeThroughputGroup(String id, String flowType, long current, long capacity) {
        long safeCapacity = Math.max(0L, capacity);
        long safeCurrent = Math.max(0L, Math.min(safeCapacity, current));
        float ratio = safeCapacity <= 0L ? 0.0F : clamp01(safeCurrent / (float) safeCapacity);
        ViewGroup<CompoundTag> group = new ViewGroup<>(List.of(ProgressView.create(ratio)));
        group.id = id;
        group.getExtraData().putString("FlowType", flowType);
        group.getExtraData().putLong("FlowCurrent", safeCurrent);
        group.getExtraData().putLong("FlowCapacity", safeCapacity);
        return group;
    }

    private static MutableComponent pipeThroughputText(String flowType, long current) {
        return switch (flowType) {
            case "mj" -> LocaleUtil.localizeMjFlow(current);
            case "fe" -> LocaleUtil.localizeFeFlow(current);
            case "fluid" -> LocaleUtil.localizeFluidFlow(current);
            default -> Component.literal(Long.toString(current));
        };
    }

    private static void appendOwner(CompoundTag root, TileBC_Neptune tile, boolean showDetails) {
        if (!showDetails) {
            return;
        }
        GameProfile owner = tile.getKnownOwner();
        if (owner != null && GameProfileCompat.name(owner) != null && !GameProfileCompat.name(owner).isBlank()) {
            root.putString("Owner", GameProfileCompat.name(owner));
        }
    }

    private static void appendEngine(CompoundTag root, TileBC_Neptune tile) {
        if (!(tile instanceof TileEngineBase_BC8 engine)) {
            return;
        }
        CompoundTag tag = new CompoundTag();
        tag.putString("NameKey", engineNameKey(engine));
        String stage = engine instanceof TileEngineCreative ? "blue" : engine.getPowerStage().name().toLowerCase(Locale.ROOT);
        tag.putString("Stage", stage);
        tag.putDouble("Heat", engine.getHeat());
        tag.putFloat("HeatLevel", (float) clamp01(engine.getHeatLevel()));
        tag.putLong("Output", engine.currentOutput);
        tag.putBoolean("OutputFe", engine instanceof TileDynamoMJ);
        tag.putBoolean("Redstone", engine.isRedstonePowered);
        tag.putBoolean("Burning", engine.isBurning());
        root.put("Engine", tag);
    }

    private static void appendPipe(CompoundTag root, TileBC_Neptune tile, boolean showDetails) {
        if (!(tile instanceof TilePipeHolder holder)) {
            return;
        }
        Pipe pipe = holder.getPipe();
        if (pipe == Pipe.EMPTY || pipe.definition == null) {
            return;
        }
        CompoundTag tag = new CompoundTag();
        tag.putString("Id", pipe.definition.identifier.toString());
        // The client-side pipe holder can still be the generic holder while Jade assembles its header. Send the
        // concrete translation key with the server data so the header never needs to guess from that holder item.
        tag.putString("NameKey", pipe.definition.identifier.toLanguageKey("pipe"));
        DyeColor colour = pipe.getColour();
        if (colour != null) {
            tag.putString("Colour", colour.getName());
        }

        ListTag connections = new ListTag();
        ListTag plugs = new ListTag();
        for (Direction direction : Direction.values()) {
            if (pipe.isConnected(direction)) {
                ConnectedType type = pipe.getConnectedType(direction);
                connections.add(StringTag.valueOf(direction.getName() + ":" + (type == null ? "unknown" : type.name().toLowerCase(Locale.ROOT))));
            }
            if (showDetails) {
                PipePluggable plug = holder.getPluggable(direction);
                if (plug != PipePluggable.EMPTY && plug.definition != null) {
                    String plugText = direction.getName() + ":" + plug.definition.identifier;
                    if (plug.isBlocking()) {
                        plugText += ":blocking";
                    }
                    plugs.add(StringTag.valueOf(plugText));
                }
            }
        }
        if (!connections.isEmpty()) {
            tag.put("Connections", connections);
        }
        if (!plugs.isEmpty()) {
            tag.put("Plugs", plugs);
        }

        if (showDetails) {
            ListTag wires = new ListTag();
            for (var entry : holder.wireManager.parts.entrySet()) {
                EnumWirePart part = entry.getKey();
                DyeColor wireColour = entry.getValue();
                String wire = part.name().toLowerCase(Locale.ROOT) + ":" + wireColour.getName();
                if (holder.wireManager.isPowered(part)) {
                    wire += ":powered";
                }
                wires.add(StringTag.valueOf(wire));
            }
            if (!wires.isEmpty()) {
                tag.put("Wires", wires);
            }
        }
        root.put("Pipe", tag);
    }

    private static void appendLaserTable(CompoundTag root, TileBC_Neptune tile) {
        if (!(tile instanceof TileLaserTableBase table)) {
            return;
        }
        long target = Math.max(0L, table.getTarget());
        if (target <= 0L) {
            return;
        }
        CompoundTag tag = new CompoundTag();
        tag.putLong("Power", table.power);
        tag.putLong("Target", target);
        root.put("LaserTable", tag);
    }

    private static void appendZonePlanner(CompoundTag root, TileBC_Neptune tile) {
        if (!(tile instanceof TileZonePlanner planner)) {
            return;
        }
        CompoundTag tag = new CompoundTag();
        tag.putInt("Layer", planner.getCurrentSelectedArea() + 1);
        if (planner.mapName != null && !planner.mapName.isBlank()) {
            tag.putString("MapName", planner.mapName);
        }
        if (planner.progress > 0) {
            tag.putFloat("Progress", clamp01(planner.progress / (float) TileZonePlanner.CRAFT_TIME));
        }
        root.put("ZonePlanner", tag);
    }

    private static void appendEngineTooltip(ITooltip tooltip, CompoundTag tag) {
        if (tag.contains("NameKey")) {
            tooltip.add(line("engine.name", Component.translatable(NbtCompat.getString(tag, "NameKey")).withStyle(ChatFormatting.WHITE)));
        }
        tooltip.add(line("engine.stage", Component.translatable("buildcraft.jade.engine.stage." + safeTranslationPart(NbtCompat.getString(tag, "Stage"))).withStyle(ChatFormatting.WHITE)));
        tooltip.add(line("engine.heat", Component.literal(buildcraft.lib.internal.config.ClientPresentation.temperature(NbtCompat.getDouble(tag, "Heat"))).withStyle(ChatFormatting.WHITE)));
        long output = NbtCompat.getLong(tag, "Output");
        if (output > 0L) {
            MutableComponent value = BCLibConfig.hidePowerValues
                ? Component.translatable("buildcraft.value.hidden")
                : NbtCompat.getBoolean(tag, "OutputFe") ? LocaleUtil.localizeFeFlow(output) : LocaleUtil.localizeMjFlow(output);
            tooltip.add(line("engine.output", value.withStyle(ChatFormatting.WHITE)));
        }
        tooltip.add(line("engine.redstone", bool(NbtCompat.getBoolean(tag, "Redstone"))));
    }

    private static void appendPipeTooltip(ITooltip tooltip, CompoundTag tag, boolean showDetails) {
        tooltip.add(line("pipe.id", Component.literal(NbtCompat.getString(tag, "Id")).withStyle(ChatFormatting.WHITE)));
        if (tag.contains("Colour")) {
            tooltip.add(line("pipe.colour", dyeColorComponent(NbtCompat.getString(tag, "Colour"))));
        }
        int connectionCount = NbtCompat.getList(tag, "Connections").size();
        tooltip.add(line("pipe.connections", Component.literal(Integer.toString(connectionCount)).withStyle(ChatFormatting.WHITE)));
        if (showDetails) {
            addStringList(tooltip, "pipe.connection", NbtCompat.getList(tag, "Connections"));
            addStringList(tooltip, "pipe.pluggable", NbtCompat.getList(tag, "Plugs"));
            addWireList(tooltip, NbtCompat.getList(tag, "Wires"));
        }
    }

    private static void appendLaserTooltip(ITooltip tooltip, CompoundTag tag) {
        MutableComponent value = BCLibConfig.hidePowerValues
            ? Component.translatable("buildcraft.value.hidden")
            : Component.literal(MjFormatting.formatMicroMj(Math.max(0L, NbtCompat.getLong(tag, "Target") - NbtCompat.getLong(tag, "Power"))) + " MJ");
        tooltip.add(line("laser.required", value.withStyle(ChatFormatting.WHITE)));
    }

    private static void appendZonePlannerTooltip(ITooltip tooltip, CompoundTag tag) {
        tooltip.add(line("zone.layer", Component.literal(Integer.toString(NbtCompat.getInt(tag, "Layer"))).withStyle(ChatFormatting.WHITE)));
        if (tag.contains("MapName")) {
            tooltip.add(line("zone.name", Component.literal(NbtCompat.getString(tag, "MapName")).withStyle(ChatFormatting.WHITE)));
        }
    }

    private static IItemHandler firstItemHandler(TileBC_Neptune tile) {
        if (tile.getLevel() == null) return null;
        for (Direction side : nullableDirections()) {
            IItemHandler handler = CapUtil.getItemHandler(tile.getLevel(), tile.getBlockPos(), side);
            if (handler != null && handler.getSlots() > 0) return handler;
        }
        return null;
    }

    private static IFluidHandler firstFluidHandler(TileBC_Neptune tile) {
        if (tile.getLevel() == null) return null;
        for (Direction side : nullableDirections()) {
            IFluidHandler handler = CapUtil.getFluidHandler(tile.getLevel(), tile.getBlockPos(), side);
            if (handler != null && handler.getTanks() > 0) return handler;
        }
        return null;
    }

    private static List<ViewGroup<CompoundTag>> feEnergyGroups(TileBC_Neptune tile) {
        if (tile.getLevel() == null) return Collections.emptyList();
        // The exported Fabric wrappers may be recreated for each side. Deduplicate
        // by the underlying BCCE FE/MJ endpoint, not by transient adapter identity.
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        long stored = 0L;
        long capacity = 0L;
        for (Direction side : nullableDirections()) {
            IEnergyStorage energy = CapUtil.getEnergyStorage(tile.getLevel(), tile.getBlockPos(), side);
            if (energy == null) continue;
            Object backing = tile.getCapability(MjCapabilities.CAP_RECEIVER, side);
            if (backing == null) backing = tile.getCapability(MjCapabilities.CAP_READABLE, side);
            if (backing == null) backing = tile.getCapability(CapUtil.CAP_FE, side);
            if (backing == null) backing = tile;
            if (!seen.add(backing)) continue;
            long max = Math.max(0L, energy.getMaxEnergyStored());
            if (max <= 0) continue;
            long available = Math.max(0L, Math.min(max, energy.getEnergyStored()));
            capacity = capacity > Long.MAX_VALUE - max ? Long.MAX_VALUE : capacity + max;
            stored = stored > Long.MAX_VALUE - available ? Long.MAX_VALUE : stored + available;
        }
        if (capacity <= 0L) return Collections.emptyList();
        ViewGroup<CompoundTag> group = new ViewGroup<>(List.of(energyTag(Math.min(stored, capacity), capacity, 1L)));
        group.id = "fe";
        group.getExtraData().putString("Unit", "FE");
        return List.of(group);
    }

    private static List<ViewGroup<CompoundTag>> mjReadableGroups(TileBC_Neptune tile) {
        List<ViewGroup<CompoundTag>> groups = new ArrayList<>();
        Set<IMjReadable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Direction side : nullableDirections()) {
            IMjReadable readable = tile.getCapability(MjCapabilities.CAP_READABLE, side);
            if (readable == null || !seen.add(readable)) {
                continue;
            }
            if (readable.getCapacity() <= 0L) {
                continue;
            }
            CompoundTag tag = mjEnergyTag(readable.getStored(), readable.getCapacity());
            ViewGroup<CompoundTag> group = new ViewGroup<>(List.of(tag));
            group.id = "mj";
            group.getExtraData().putString("Unit", "MJ");
            groups.add(group);
        }
        return groups;
    }

    private static Direction[] nullableDirections() {
        Direction[] values = Direction.values();
        Direction[] sides = new Direction[values.length + 1];
        sides[0] = null;
        System.arraycopy(values, 0, sides, 1, values.length);
        return sides;
    }

    private static CompoundTag robotEnergyTag(long currentRobotEnergy, long capacityRobotEnergy) {
        return mjEnergyTag(EntityRobot.robotEnergyToMicroMj(currentRobotEnergy),
                EntityRobot.robotEnergyToMicroMj(capacityRobotEnergy));
    }

    private static CompoundTag mjEnergyTag(long current, long capacity) {
        CompoundTag tag = energyTag(current, capacity, MjAmount.MICRO_MJ_PER_MJ);
        tag.putString("Unit", "MJ");
        tag.putLong("MicroCur", Math.max(0L, current));
        tag.putLong("MicroCapacity", Math.max(0L, capacity));
        return tag;
    }

    private static EnergyView readEnergyView(CompoundTag tag, String unit) {
        if (BCLibConfig.hidePowerValues) {
            return null;
        }
        String tagUnit = tag.getString("Unit");
        if (("MJ".equals(unit) || "MJ".equals(tagUnit)) && tag.contains("MicroCapacity", Tag.TAG_LONG)) {
            long capacity = tag.getLong("MicroCapacity");
            if (capacity <= 0L) {
                return null;
            }
            long current = Math.max(0L, Math.min(capacity, tag.getLong("MicroCur")));
            EnergyView view = new EnergyView();
            view.current = MjFormatting.formatMicroMj(current) + " MJ";
            view.max = MjFormatting.formatMicroMj(capacity) + " MJ";
            view.ratio = (float) (current / (double) capacity);
            view.overrideText = Component.literal(view.current + " / " + view.max).withStyle(ChatFormatting.WHITE);
            return view;
        }
        return EnergyView.read(tag, unit);
    }

    private static List<ViewGroup<CompoundTag>> progressGroup(String id, float progress) {
        ViewGroup<CompoundTag> group = new ViewGroup<>(List.of(ProgressView.create(clamp01(progress))));
        group.id = id;
        return List.of(group);
    }

    private static <T> List<ClientViewGroup<T>> inlineClientGroups(List<ClientViewGroup<T>> groups) {
        List<T> views = groups.stream().flatMap(group -> group.views.stream()).toList();
        if (views.isEmpty()) {
            return Collections.emptyList();
        }
        // Jade adds a themed BoxElement whenever it sees more than one group, even without a title.
        // The per-tank groups were therefore rendering as coloured backgrounds behind their own bars.
        // BuildCraft puts the label on each view, so a single inline group retains all information.
        return List.of(new ClientViewGroup<>(views));
    }

    private static void decorateGroupTitle(ViewGroup<?> serverGroup, ClientViewGroup<?> clientGroup) {
        // A non-null ClientViewGroup title makes Jade wrap the group in a themed BoxElement.
        // BuildCraft already labels its values, so that wrapper only adds an unexpected coloured
        // background behind BCCE data. Keep native item/fluid/energy/progress views inline.
        clientGroup.title = null;
    }

    private static Component robotState(CompoundTag robotTag) {
        String state;
        if (NbtCompat.getBoolean(robotTag, "Sleeping")) {
            state = "sleeping";
        } else if (NbtCompat.getBoolean(robotTag, "Docked")) {
            state = "docked";
        } else if (NbtCompat.getBoolean(robotTag, "Moving")) {
            state = "moving";
        } else {
            state = "idle";
        }
        return Component.translatable("buildcraft.jade.robot.state." + state).withStyle(ChatFormatting.WHITE);
    }

    private static Component bool(boolean value) {
        return Component.translatable(value ? "buildcraft.jade.yes" : "buildcraft.jade.no").withStyle(value ? ChatFormatting.GREEN : ChatFormatting.RED);
    }

    private static Component line(String key, Component value) {
        return Component.translatable("buildcraft.jade." + key, value).withStyle(ChatFormatting.GRAY);
    }

    private static void addWireList(ITooltip tooltip, ListTag list) {
        for (Tag entry : list) {
            String[] parts = NbtCompat.getString(entry).split(":");
            if (parts.length >= 2) {
                MutableComponent value = Component.empty()
                        .append(Component.literal(parts[0]).withStyle(ChatFormatting.WHITE))
                        .append(Component.literal(": ").withStyle(ChatFormatting.WHITE))
                        .append(dyeColorComponent(parts[1]));
                if (parts.length >= 3 && "powered".equals(parts[2])) {
                    value.append(Component.literal(" ").append(Component.translatable("buildcraft.jade.pipe.wire.powered").withStyle(ChatFormatting.GREEN)));
                }
                tooltip.add(line("pipe.wire", value));
            } else {
                tooltip.add(line("pipe.wire", Component.literal(NbtCompat.getString(entry)).withStyle(ChatFormatting.WHITE)));
            }
        }
    }

    private static Component dyeColorComponent(String name) {
        DyeColor colour = DyeColor.byName(name, null);
        if (colour == null) {
            return Component.literal(name).withStyle(ChatFormatting.WHITE);
        }
        return Component.translatable("color.minecraft." + colour.getName()).withStyle(style -> style.withColor(colour.getTextColor()));
    }

    private static void addStringList(ITooltip tooltip, String key, ListTag list) {
        for (Tag entry : list) {
            tooltip.add(line(key, Component.literal(NbtCompat.getString(entry)).withStyle(ChatFormatting.WHITE)));
        }
    }

    private static void preserveBuildCraftTitleColours(IBoxElement rootElement, Accessor<?> accessor) {
        ITooltip tooltip = rootElement.getTooltip();
        if (tooltip.isEmpty()) {
            return;
        }
        Component title = getBuildCraftTitle(accessor);
        if (title == null) {
            return;
        }
        List<IElement> left = tooltip.get(0, IElement.Align.LEFT);
        if (left == null || left.isEmpty()) {
            return;
        }
        left.clear();
        left.add(IElementHelper.get().text(title));
    }

    private static Component getBuildCraftTitle(Accessor<?> accessor) {
        if (accessor instanceof BlockAccessor blockAccessor) {
            BlockState state = blockAccessor.getBlockState();
            Block block = state.getBlock();
            if (blockAccessor.getBlockEntity() instanceof TileEngineBase_BC8 engine) {
                return Component.translatable(ChristmasNames.engineNameKey(engineNameKey(engine))).withStyle(ChatFormatting.WHITE);
            }
            if (blockAccessor.getBlockEntity() instanceof TilePipeHolder holder) {
                CompoundTag root = blockAccessor.getServerData().getCompound(DATA_ROOT);
                CompoundTag pipeData = NbtCompat.getCompound(root, "Pipe");
                String nameKey = NbtCompat.getString(pipeData, "NameKey");
                if (!nameKey.isEmpty()) {
                    return Component.translatable(nameKey).withStyle(ChatFormatting.WHITE);
                }
                Pipe pipe = holder.getPipe();
                if (pipe != null && pipe != Pipe.EMPTY) {
                    // Jade is initialised before the public PipeApi bridge is guaranteed to be assigned on every
                    // client reload. The concrete runtime registry owns the actual item mapping at this point.
                    var pipeItem = PipeRegistry.INSTANCE.getItemForPipe(pipe.getDefinition());
                    if (pipeItem instanceof Item item) {
                        return new ItemStack(item).getHoverName();
                    }
                }
            }
            if (state.hasProperty(BuildCraftProperties.ENGINE_TYPE)) {
                return Component.translatable(ChristmasNames.engineNameKey(engineNameKey(state))).withStyle(ChatFormatting.WHITE);
            }
            if (block instanceof LiquidBlock && isBuildCraftBlock(block)) {
                var id = BuiltInRegistries.BLOCK.getKey(block);
                var festive = id == null ? null : ChristmasNames.festiveFluidName(id.getNamespace(), id.getPath());
                if (festive != null) return festive;
                String classicName = id == null ? null : buildcraft.energy.OilIndustry.classicFluidName(
                    id.getNamespace(), id.getPath());
                return classicName == null ? block.getName() : Component.translatable(classicName);
            }
            ItemStack picked = blockAccessor.getPickedResult();
            if (isBuildCraftStack(picked)) {
                return picked.getHoverName();
            }
            if (isBuildCraftBlock(block)) {
                return block.getName();
            }
            return null;
        }
        if (accessor instanceof EntityAccessor entityAccessor && entityAccessor.getEntity() instanceof EntityRobot robot) {
            // Jade's vanilla entity title is always "Robot". Use the board identity from the
            // server-provided Jade payload, which is available even if the client's robot board
            // state has not yet synchronized. Match the item name used for each robot type.
            CompoundTag root = entityAccessor.getServerData().getCompound(DATA_ROOT);
            CompoundTag robotTag = NbtCompat.getCompound(root, "Robot");
            String boardKey = NbtCompat.getString(robotTag, "BoardKey");
            if (boardKey.isBlank() && robot.getBoardEntry() != null) {
                boardKey = robot.getBoardEntry().key();
            }
            String nameKey = boardKey == null || boardKey.isBlank()
                ? "item.buildcraftrobotics.robot.empty"
                : "item.buildcraftrobotics.robot." + boardKey;
            return Component.translatable(nameKey).withStyle(ChatFormatting.WHITE);
        }
        if (accessor instanceof EntityAccessor entityAccessor && entityAccessor.getEntity() instanceof ItemEntity itemEntity) {
            ItemStack stack = itemEntity.getItem();
            if (isBuildCraftStack(stack)) {
                return stack.getHoverName();
            }
        }
        return null;
    }

    private static boolean isBuildCraftBlock(Block block) {
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(block);
        return key != null && key.getNamespace().startsWith("buildcraft");
    }

    private static boolean isBuildCraftStack(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
        return key != null && key.getNamespace().startsWith("buildcraft");
    }

    private static String engineNameKey(TileEngineBase_BC8 engine) {
        if (engine instanceof TileDynamoMJ) {
            return "block.buildcraftenergy.mj_dynamo";
        }
        return engineNameKey(engine.getBlockState());
    }

    private static String engineNameKey(BlockState state) {
        if (state.hasProperty(BuildCraftProperties.ENGINE_TYPE)) {
            return "block.buildcraftcore.engine_" + state.getValue(BuildCraftProperties.ENGINE_TYPE).getSerializedName();
        }
        return "block.buildcraftcore.engine";
    }

    private static String stationToString(DockingStation station) {
        Direction side = station.side();
        return station.x() + ", " + station.y() + ", " + station.z() + (side == null ? "" : " / " + side.getName());
    }

    private static float clamp01(float value) {
        if (Float.isNaN(value) || value <= 0.0F) {
            return 0.0F;
        }
        return Math.min(1.0F, value);
    }

    private static double clamp01(double value) {
        if (Double.isNaN(value) || value <= 0.0D) {
            return 0.0D;
        }
        return Math.min(1.0D, value);
    }

    private static String safeTranslationPart(String id) {
        return id.toLowerCase(Locale.ROOT).replace(':', '.').replace('/', '.').replace('-', '_');
    }

    private static CompoundTag energyTag(long current, long capacity, long divisor) {
        int max = toDisplayEnergy(capacity, divisor);
        int cur = Math.min(max, toDisplayEnergy(current, divisor));
        CompoundTag tag = new CompoundTag();
        tag.putInt("Capacity", max);
        tag.putInt("Cur", Math.max(0, cur));
        return tag;
    }

    private static int toDisplayEnergy(long value, long divisor) {
        if (value <= 0L) {
            return 0;
        }
        long safeDivisor = Math.max(1L, divisor);
        long scaled = (value + safeDivisor - 1L) / safeDivisor;
        return scaled > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) scaled;
    }
}
