/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.builders.snapshot;

import buildcraft.lib.balance.BalanceConfig;

import buildcraft.lib.misc.SaturatingAmounts;

import buildcraft.lib.compat.NbtCompat;

import buildcraft.api.v2.OperationMode;
import buildcraft.api.v2.energy.MjAmount;
import buildcraft.api.v2.permission.WorldOperationKind;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.google.common.collect.ImmutableList;

import buildcraft.lib.internal.debug.BCLog;
import buildcraft.lib.internal.inventory.IItemTransactor;
import buildcraft.lib.misc.AutomationPermissionUtil;
import buildcraft.lib.misc.BlockUtil;
import buildcraft.lib.misc.InventoryUtil;
import buildcraft.lib.misc.MessageUtil;
import buildcraft.lib.misc.NBTUtilBC;
import buildcraft.builders.BuildersNbtUtil;
import buildcraft.lib.misc.ItemStackUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.BlockPositionSource;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.GameEventListener;
import net.minecraft.world.level.gameevent.PositionSource;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import buildcraft.lib.compat.neoforge121111.common.util.INBTSerializable;
import buildcraft.lib.compat.neoforge263.fluids.IFluidHandler.FluidAction;

public abstract class SnapshotBuilder<T extends ITileForSnapshotBuilder> implements INBTSerializable<CompoundTag> {
    private static final int MAX_QUEUE_SIZE = 64;
    protected static final byte CHECK_RESULT_UNKNOWN = 0;
    protected static final byte CHECK_RESULT_CORRECT = 1;
    protected static final byte CHECK_RESULT_TO_BREAK = 2;
    protected static final byte CHECK_RESULT_TO_PLACE = 3;
    private static final byte REQUIRED_UNKNOWN = 0;
    private static final byte REQUIRED_TRUE = 1;
    private static final byte REQUIRED_FALSE = 2;
    private static final int CHECKS_PER_TICK = 24;
    private static final int FAST_CHECKS_PER_TICK = 128;
    private static final long MAX_POWER_PER_TICK = 512 * MjAmount.MICRO_MJ_PER_MJ;
    private static final int POWER_EFFICIENCY_MULTIPLIER = 2;

    protected final T tile;
	private BlockPositionSource blockPosSource;
    private final GameEventListener worldEventListener = new GameEventListener() {
    	@Override
    	public PositionSource getListenerSource() {
    		if(blockPosSource == null)
    			blockPosSource = new BlockPositionSource(tile.getBuilderPos());
    		return blockPosSource;
    	}
    	@Override
    	public int getListenerRadius() {
    		return 64;
    	}
    	@Override
        public boolean handleGameEvent(ServerLevel level, Holder<GameEvent> event, GameEvent.Context context, Vec3 pos) {
            if (event == GameEvent.BLOCK_PLACE || event == GameEvent.BLOCK_DESTROY) {
                if (tile.getBuilder() == SnapshotBuilder.this && isInitialized()
                    && getBuildingInfo() != null && getBuildingInfo().box.contains(pos)) {
                    if (check(BlockPos.containing(pos))) {
                        afterChecks();
                        return true;
                    }
                }
                return false;
    		}
    		return false;
    	}
    };
    private final Queue<BreakTask> breakTasks = new ArrayDeque<>();
    public final Queue<BreakTask> clientBreakTasks = new ArrayDeque<>();
   
    public final Queue<BreakTask> prevClientBreakTasks = new ArrayDeque<>();
    private final Queue<PlaceTask> placeTasks = new ArrayDeque<>();
    public final Queue<PlaceTask> clientPlaceTasks = new ArrayDeque<>();
   
    public final Queue<PlaceTask> prevClientPlaceTasks = new ArrayDeque<>();
   
    protected byte[] checkResults;
    private byte[] requiredCache;
    private int[] breakOrder;
    private int[] placeOrder;
    private int[] checkOrder;
    private int currentCheckIndex;
    private int unknownCheckResults = 0;
    // Never traverse the complete blueprint on every server tick. Cursor scheduling spreads even
    // enormous snapshots across bounded slices, while check() maintains exact remaining counts.
    private static final int TASK_SCAN_BUDGET = 2048;
    private int breakScanCursor;
    private int placeScanCursor;
    private int correctCheckResults;
    private int pendingBreakResults;
    private int pendingPlaceResults;

    public int leftToBreak = 0;
    public int leftToPlace = 0;
    private boolean renderWork = false;
    /** Energy removed for active tasks that could not yet be returned because the machine buffer was full. */
    private long pendingPowerRefund;

   
    protected SnapshotBuilder(T tile) {
        this.tile = tile;
    }

    /**
     * Runtime limits are exposed through accessors so specialised machines can be tuned without changing the
     * behaviour of every snapshot builder. The normal Builder keeps the original values, while machines such as the
     * Filler may override only the limits that are relevant to them.
     */
    protected String balanceMachineId() { return "buildcraftbuilders:builder"; }

    protected int getChecksPerTick() {
        return BalanceConfig.machineInt("buildcraftbuilders:builder", "checks_per_tick", 24);
    }

    protected int getFastChecksPerTick() {
        return BalanceConfig.machineInt("buildcraftbuilders:builder", "initial_checks_per_tick", 128);
    }

    protected long getMaxPowerPerTick() {
        return BalanceConfig.machineMj("buildcraftbuilders:builder", "max_work_mj_per_tick", 512);
    }

    protected abstract Snapshot.BuildingInfo getBuildingInfo();

    /**
     * Iteration order for blocks that should be removed before building.
     * Kept behind an accessor so subclasses do not depend on field visibility.
     */
    protected int[] getBreakOrder() {
        return breakOrder;
    }

    /**
     * Iteration order for blocks that should be placed by normal builder logic or builder robots.
     * Kept behind an accessor so subclasses do not depend on field visibility.
     */
    protected int[] getPlaceOrder() {
        return placeOrder;
    }

    /**
     * The BlockBuilder block already registers TileBuilder.worldEventListener via its
     * getListener hook. Never double-register this child with an individual chunk:
     * the parent forwards each change to both snapshot builders.
     */
    public void validate() {
    	Level level = tile.getWorldBC();
        if (!level.isClientSide()) {
//        	BlockPos pos = tile.getBuilderPos();
//        	level.getChunk(pos).getEventDispatcher(SectionPos.blockToSectionCoord(pos.getY())).register(worldEventListener);
        }
    }

    public void invalidate() {
    	Level level = tile.getWorldBC();
        if (!level.isClientSide()) {
//        	BlockPos pos = tile.getBuilderPos();
//        	level.getChunk(pos).getEventDispatcher(SectionPos.blockToSectionCoord(pos.getY())).unregister(worldEventListener);
        }
    }

    public boolean isInitialized() {
        return checkResults != null
            && requiredCache != null
            && breakOrder != null
            && placeOrder != null
            && checkOrder != null
            && checkOrder.length > 0;
    }

    public void resetWorkRendering() {
        renderWork = false;
    }

    /** Keeps excavation drops instead of letting the drop-capture helper delete them. */
    protected final void handleExcavationDrops(List<ItemStack> drops) {
        if (drops == null || drops.isEmpty()) {
            return;
        }

        IItemTransactor resources = null;
        if (tile instanceof ITileForBlueprintBuilder) {
            resources = ((ITileForBlueprintBuilder) tile).getInvResources();
        } else if (tile instanceof ITileForTemplateBuilder) {
            resources = ((ITileForTemplateBuilder) tile).getInvResources();
        }

        for (ItemStack drop : drops) {
            if (drop == null || drop.isEmpty()) {
                continue;
            }
            ItemStack remainder = drop.copy();
            if (resources != null) {
                remainder = resources.insert(remainder, false, false);
            }
            if (!remainder.isEmpty()) {
                InventoryUtil.addToBestAcceptor(tile.getWorldBC(), tile.getBuilderPos(), null, remainder);
            }
        }
    }

    /**
     * Fingerprint of the non-interpolated part of {@link #writeToByteBuf(FriendlyByteBuf)}. A change here must be sent
     * immediately: it means that a task appeared/disappeared, its target changed, or rendering was stopped.
     */
    public int getRenderStructureFingerprint() {
        int result = Boolean.hashCode(renderWork);
        if (!renderWork) {
            return result;
        }
        result = 31 * result + breakTasks.size();
        for (BreakTask task : breakTasks) {
            result = 31 * result + task.pos.hashCode();
        }
        result = 31 * result + placeTasks.size();
        for (PlaceTask task : placeTasks) {
            result = 31 * result + task.pos.hashCode();
            result = 31 * result + task.items.size();
            for (ItemStack stack : task.items) {
                result = 31 * result + stack.getItem().hashCode();
                result = 31 * result + stack.getCount();
                result = 31 * result + stack.getComponents().hashCode();
            }
        }
        return result;
    }

    /** Fingerprint of all render data, including task progress that may be rate-limited for network transmission. */
    public int getRenderDataFingerprint() {
        int result = getRenderStructureFingerprint();
        result = 31 * result + leftToBreak;
        result = 31 * result + leftToPlace;
        if (!renderWork) {
            return result;
        }
        for (BreakTask task : breakTasks) {
            result = 31 * result + Long.hashCode(task.power);
        }
        for (PlaceTask task : placeTasks) {
            result = 31 * result + Long.hashCode(task.power);
        }
        return result;
    }

    protected abstract boolean isAir(BlockPos blockPos);

    protected abstract boolean canPlace(BlockPos blockPos);

    protected abstract boolean isReadyToPlace(BlockPos blockPos);

    protected abstract boolean hasEnoughToPlaceItems(BlockPos blockPos);

    protected abstract List<ItemStack> getToPlaceItems(BlockPos blockPos);

    /**
     * @return true if task done successfully, false otherwise
     */
    protected abstract boolean doPlaceTask(PlaceTask placeTask);

    /**
     * Executed if break task failed
     */
    private void cancelBreakTask(BreakTask breakTask) {
        queuePowerRefund(breakTask.reservedPower);
    }

    /**
     * Executed if {@link #doPlaceTask} failed
     */
    protected void cancelPlaceTask(PlaceTask placeTask) {
        queuePowerRefund(placeTask.reservedPower);
    }

    protected final PlacementRollback capturePlacementRollback(BlockPos pos) {
        if (!(tile.getWorldBC() instanceof ServerLevel level)) {
            return null;
        }
        return new PlacementRollback(
            BuildersPlacementSnapshot.capture(level, pos),
            level.getBlockState(pos)
        );
    }

    protected final boolean rollbackPlacement(PlacementRollback rollback, BlockPos pos) {
        if (rollback == null) {
            // SnapshotBuilder work is server-side; retain the legacy refund behaviour for non-server test worlds.
            return true;
        }
        boolean restored = rollback.snapshot.restore();
        return restored && tile.getWorldBC().getBlockState(pos).equals(rollback.previousState);
    }

    protected static final class PlacementRollback {
        private final BuildersPlacementSnapshot snapshot;
        private final BlockState previousState;

        private PlacementRollback(BuildersPlacementSnapshot snapshot, BlockState previousState) {
            this.snapshot = snapshot;
            this.previousState = previousState;
        }
    }

    private void queuePowerRefund(long power) {
        if (power <= 0) {
            return;
        }
        pendingPowerRefund += Math.min(power, Long.MAX_VALUE - pendingPowerRefund);
        markTileDirty();
        flushPendingPowerRefund();
    }

    private void flushPendingPowerRefund() {
        if (pendingPowerRefund <= 0) {
            return;
        }
        long free = Math.max(0, tile.getBattery().getCapacity() - tile.getBattery().getStored());
        long refunded = Math.min(free, pendingPowerRefund);
        if (refunded > 0) {
            tile.getBattery().addPower(refunded, FluidAction.EXECUTE);
            pendingPowerRefund -= refunded;
            markTileDirty();
        }
    }

    protected void markTileDirty() {
        if (tile instanceof BlockEntity blockEntity) {
            blockEntity.setChanged();
        }
    }

    /**
     * @return true if block in wold is correct (is not to break) according to snapshot, false otherwise
     */
    protected abstract boolean isBlockCorrect(BlockPos blockPos);

    /**
     * @return Pos where flying item should be rendered
     */
    public Vec3 getPlaceTaskItemPos(PlaceTask placeTask) {
        Vec3 height = Vec3.atLowerCornerOf(placeTask.pos.subtract(tile.getBuilderPos()));
        double progress = placeTask.power * 1D / placeTask.getTarget();
        return Vec3.atLowerCornerOf(tile.getBuilderPos())
            .add(height.scale(progress))
            .add(new Vec3(0, Math.sin(progress * Math.PI) * (Math.abs(height.y) + 1), 0))
            .add(new Vec3(0.5, 1, 0.5));
    }

    public void updateSnapshot() {
        Snapshot.BuildingInfo buildingInfo = getBuildingInfo();
        if (buildingInfo == null) {
            // Client block entities may receive the marker box before the filler pattern/building info.
            // Treat that transient state as "not initialized" instead of dereferencing a missing snapshot.
            cancel();
            return;
        }

        net.minecraft.util.profiling.Profiler.get().push("init");
        int size = buildingInfo.box.size().getX() *
            buildingInfo.box.size().getY() *
            buildingInfo.box.size().getZ();
        checkResults = new byte[size];
        Arrays.fill(checkResults, CHECK_RESULT_UNKNOWN);
        unknownCheckResults = checkResults.length;
        correctCheckResults = pendingBreakResults = pendingPlaceResults = 0;
        breakScanCursor = placeScanCursor = 0;
        requiredCache = new byte[size];
        Arrays.fill(requiredCache, REQUIRED_UNKNOWN);
        breakOrder = buildingInfo.box.getBlocksInArea().stream()
            .sorted(BlockUtil.uniqueBlockPosComparator(Comparator.comparingDouble(blockPos ->
                Math.pow(blockPos.getX() - buildingInfo.box.center().getX(), 2) +
                    Math.pow(blockPos.getZ() - buildingInfo.box.center().getZ(), 2) +
                    100_000 - Math.abs(blockPos.getY() - tile.getBuilderPos().getY()) * 100_000
            )))
            .mapToInt(this::posToIndex)
            .toArray();
        placeOrder = buildingInfo.box.getBlocksInArea().stream()
            .sorted(BlockUtil.uniqueBlockPosComparator(Comparator.comparingDouble(blockPos ->
                100_000 - (Math.pow(blockPos.getX() - tile.getBuilderPos().getX(), 2) +
                    Math.pow(blockPos.getZ() - tile.getBuilderPos().getZ(), 2)) +
                    Math.abs(blockPos.getY() - tile.getBuilderPos().getY()) * 100_000
            )))
            .mapToInt(this::posToIndex)
            .toArray();
        checkOrder = buildingInfo.box.getBlocksInArea().stream()
            .sorted(BlockUtil.uniqueBlockPosComparator(Comparator.comparingDouble(blockPos ->
                Math.pow(blockPos.getX() - buildingInfo.box.center().getX(), 2) +
                    Math.pow(blockPos.getY() - buildingInfo.box.center().getY(), 2) +
                    Math.pow(blockPos.getZ() - buildingInfo.box.center().getZ(), 2)
            )))
            .mapToInt(this::posToIndex)
            .toArray();
        net.minecraft.util.profiling.Profiler.get().pop();
    }

    public void resourcesChanged() {
        if (requiredCache != null) {
            Arrays.fill(requiredCache, REQUIRED_UNKNOWN);
        }
    }

    public void forceRecheckCurrentTask() {
        if (getBuildingInfo() == null) {
            cancel();
            return;
        }
        if (!isInitialized()) {
            updateSnapshot();
        } else {
            Arrays.fill(checkResults, CHECK_RESULT_UNKNOWN);
            Arrays.fill(requiredCache, REQUIRED_UNKNOWN);
            currentCheckIndex = 0;
            unknownCheckResults = checkResults.length;
            correctCheckResults = pendingBreakResults = pendingPlaceResults = 0;
            breakScanCursor = placeScanCursor = 0;
        }
        clearActiveTasks();
        resourcesChanged();
    }

    public void cancel() {
        breakTasks.forEach(this::cancelBreakTask);
        placeTasks.forEach(this::cancelPlaceTask);
        breakTasks.clear();
        clientBreakTasks.clear();
        prevClientBreakTasks.clear();
        placeTasks.clear();
        clientPlaceTasks.clear();
        prevClientPlaceTasks.clear();
        checkResults = null;
        requiredCache = null;
        breakOrder = null;
        placeOrder = null;
        checkOrder = null;
        currentCheckIndex = 0;
        unknownCheckResults = 0;
        correctCheckResults = pendingBreakResults = pendingPlaceResults = 0;
        breakScanCursor = placeScanCursor = 0;
        leftToBreak = 0;
        leftToPlace = 0;
        renderWork = false;
    }

    private void clearActiveTasks() {
        breakTasks.forEach(this::cancelBreakTask);
        placeTasks.forEach(this::cancelPlaceTask);
        breakTasks.clear();
        clientBreakTasks.clear();
        prevClientBreakTasks.clear();
        placeTasks.clear();
        clientPlaceTasks.clear();
        prevClientPlaceTasks.clear();
        leftToBreak = 0;
        leftToPlace = 0;
        renderWork = false;
    }

    /**
     * @return true is building is finished, false otherwise
     */
    @SuppressWarnings("resource")
	public boolean tick() {
    	Level level = tile.getWorldBC();
        if (level.isClientSide()) {
            prevClientBreakTasks.clear();
            prevClientBreakTasks.addAll(clientBreakTasks);
            clientBreakTasks.clear();
            clientBreakTasks.addAll(breakTasks);
            prevClientPlaceTasks.clear();
            prevClientPlaceTasks.addAll(clientPlaceTasks);
            clientPlaceTasks.clear();
            clientPlaceTasks.addAll(placeTasks);
            return false;
        }

        flushPendingPowerRefund();

        if (!isInitialized()) {
            if (getBuildingInfo() == null) {
                return false;
            }
            updateSnapshot();
        }
        if (!isInitialized()) {
            return false;
        }

        boolean checkResultsChanged = false;

        net.minecraft.util.profiling.Profiler.get().push("scan");
        int checksThisTick = unknownCheckResults > 0 ? getFastChecksPerTick() : getChecksPerTick();
        for (int i = 0; i < checksThisTick; i++) {
            if (check(indexToPos(checkOrder[currentCheckIndex]))) {
                checkResultsChanged = true;
            }
            currentCheckIndex = (currentCheckIndex + 1) % checkOrder.length;
        }
        
        int checkIndex0 = (currentCheckIndex + 1) % checkOrder.length;
        boolean isDone = checkResults[checkOrder[checkIndex0]] != CHECK_RESULT_UNKNOWN; //FIXED add uncheckResult check
        
        net.minecraft.util.profiling.Profiler.get().pop();

        net.minecraft.util.profiling.Profiler.get().push("remove tasks");
        net.minecraft.util.profiling.Profiler.get().push("break");
        for (Iterator<BreakTask> iterator = breakTasks.iterator(); iterator.hasNext(); ) {
            BreakTask breakTask = iterator.next();
            if (checkResults[posToIndex(breakTask.pos)] == CHECK_RESULT_CORRECT) {
                iterator.remove();
                cancelBreakTask(breakTask);
            }
        }
        net.minecraft.util.profiling.Profiler.get().popPush("place");
        for (Iterator<PlaceTask> iterator = placeTasks.iterator(); iterator.hasNext(); ) {
            PlaceTask placeTask = iterator.next();
            if (checkResults[posToIndex(placeTask.pos)] == CHECK_RESULT_CORRECT) {
                iterator.remove();
                cancelPlaceTask(placeTask);
            }
        }
        net.minecraft.util.profiling.Profiler.get().pop();
        net.minecraft.util.profiling.Profiler.get().pop();

        // Disabling excavation must also invalidate already queued break tasks.
        // They may have been restored from NBT or reserved while excavation was enabled.
        if (!tile.canExcavate() && !breakTasks.isEmpty()) {
            for (BreakTask breakTask : breakTasks) {
                cancelBreakTask(breakTask);
            }
            breakTasks.clear();
        }
        net.minecraft.util.profiling.Profiler.get().push("add tasks");
        net.minecraft.util.profiling.Profiler.get().push("break");
        if (tile.canExcavate()) {
            Set<Integer> breakTasksIndexes = breakTasks.stream()
                .map(breakTask -> posToIndex(breakTask.pos))
                .collect(Collectors.toSet());
            int[] blocks = pendingSlice(breakOrder, breakScanCursor, CHECK_RESULT_TO_BREAK,
                breakTasksIndexes);
            breakScanCursor = advanceScanCursor(breakOrder, breakScanCursor);
            leftToBreak = Math.max(0, pendingBreakResults - breakTasksIndexes.size());
            if (pendingBreakResults != 0) {
                isDone = false;
            }
            Arrays.stream(blocks)
                .mapToObj(this::indexToPos)
                .filter(blockPos -> BlockUtil.getFluidWithFlowing(tile.getWorldBC(), blockPos) == Fluids.EMPTY)
                .filter(blockPos -> !BlockUtil.isUnbreakableBlock(
                    tile.getWorldBC(), blockPos, tile.getOwner()))
                .filter(blockPos -> AutomationPermissionUtil.mayBlock(
                    tile.getWorldBC(), tile.getBuilderPos(), blockPos, tile.getOwner(),
                    AutomationPermissionUtil.SOURCE_BUILDER, WorldOperationKind.BLOCK_BREAK, OperationMode.SIMULATE
                ))
                .map(blockPos ->
                    new BreakTask(
                        blockPos,
                        0
                    )
                )
                .limit(Math.max(0, BalanceConfig.machineInt(balanceMachineId(), "max_queued_tasks", 64) - breakTasks.size()))
                .forEach(breakTasks::add);
        } else {
            leftToBreak = 0;
        }
        net.minecraft.util.profiling.Profiler.get().pop();
        net.minecraft.util.profiling.Profiler.get().push("place");
        {
            Set<Integer> placeTasksIndexes = placeTasks.stream()
                .map(placeTask -> posToIndex(placeTask.pos))
                .collect(Collectors.toSet());
            int[] blocks = pendingSlice(placeOrder, placeScanCursor, CHECK_RESULT_TO_PLACE,
                placeTasksIndexes);
            placeScanCursor = advanceScanCursor(placeOrder, placeScanCursor);
            leftToPlace = Math.max(0, pendingPlaceResults - placeTasksIndexes.size());
            // Only executable excavation tasks should delay placements.
            // Inaccessible cells remain pending, never silently completed.
            if (!tile.canExcavate() || breakTasks.isEmpty()) {
                if (pendingPlaceResults != 0) {
                    isDone = false;
                }
                Arrays.stream(blocks)
                    .filter(i -> {
                        if (requiredCache[i] != REQUIRED_UNKNOWN) {
                            return requiredCache[i] == REQUIRED_TRUE;
                        }
                        boolean has = hasEnoughToPlaceItems(indexToPos(i));
                        requiredCache[i] = has ? REQUIRED_TRUE : REQUIRED_FALSE;
                        return has;
                    })
                    .mapToObj(this::indexToPos)
                    .filter(this::isReadyToPlace)
                    .limit(Math.max(0, BalanceConfig.machineInt(balanceMachineId(), "max_queued_tasks", 64) - placeTasks.size()))
                    .filter(this::canPlace)
                    .map(blockPos ->
                        new PlaceTask(
                            blockPos,
                            getToPlaceItems(blockPos),
                            0
                        )
                    )
                    .filter(placeTask -> placeTask.items != null)
                    .forEach(placeTasks::add);
            }
        }
        net.minecraft.util.profiling.Profiler.get().pop();
        net.minecraft.util.profiling.Profiler.get().pop();

        net.minecraft.util.profiling.Profiler.get().push("do tasks");
        long maxPowerPerTick = getMaxPowerPerTick();
        long max = Math.min(
            (long) (
                maxPowerPerTick *
                    (double) (tile.getBattery().getStored() + maxPowerPerTick / 10) /
                    Math.max(1.0, tile.getBattery().getCapacity() / 2.0)
            ),
            maxPowerPerTick
        );
        net.minecraft.util.profiling.Profiler.get().push("break");
        if (!breakTasks.isEmpty()) {
            for (Iterator<BreakTask> iterator = breakTasks.iterator(); iterator.hasNext(); ) {
                BreakTask breakTask = iterator.next();
                if (breakTask.isImpossible()) {
                    // A task may become unbreakable after energy was reserved (for example after a protection/config
                    // change). Do not leave its reservation trapped forever.
                    cancelBreakTask(breakTask);
                    iterator.remove();
                    continue;
                }
                long target = breakTask.getTarget();
                long progress = extractProgressPower(
                    target,
                    breakTask.power,
                    max / breakTasks.size(),
                    extracted -> breakTask.reservedPower = saturatingAdd(breakTask.reservedPower, extracted)
                );
                breakTask.power += progress;
                if (progress > 0) {
                    renderWork = true;
                }
                if (breakTask.power >= target) {
                    if (!AutomationPermissionUtil.mayBlock(
                        tile.getWorldBC(), tile.getBuilderPos(), breakTask.pos, tile.getOwner(),
                        AutomationPermissionUtil.SOURCE_BUILDER, WorldOperationKind.BLOCK_BREAK, OperationMode.EXECUTE
                    )) {
                        cancelBreakTask(breakTask);
                        if (check(breakTask.pos)) {
                            checkResultsChanged = true;
                        }
                        iterator.remove();
                        continue;
                    }
                    net.minecraft.util.profiling.Profiler.get().push("work");
                    tile.getWorldBC().destroyBlockProgress(
                        breakTask.pos.hashCode(),
                        breakTask.pos,
                        -1
                    );
                    Optional<List<ItemStack>> stacks = BlockUtil.breakBlockAndGetDrops(
                        (ServerLevel) tile.getWorldBC(),
                        breakTask.pos,
                        new ItemStack(Items.DIAMOND_PICKAXE),
                        tile.getOwner()
                    );
                    net.minecraft.util.profiling.Profiler.get().pop();
                    if (!stacks.isPresent()) {
                        cancelBreakTask(breakTask);
                    } else {
                        handleExcavationDrops(stacks.get());
                    }
                    if (check(breakTask.pos)) {
                        checkResultsChanged = true;
                    }
                    iterator.remove();
                } else {
                    net.minecraft.util.profiling.Profiler.get().push("work");
                    tile.getWorldBC().destroyBlockProgress(
                        breakTask.pos.hashCode(),
                        breakTask.pos,
                        (int) ((breakTask.power * 9) / target)
                    );
                    net.minecraft.util.profiling.Profiler.get().pop();
                }
            }
        }
        net.minecraft.util.profiling.Profiler.get().popPush("place");
        if (!placeTasks.isEmpty()) {
            for (Iterator<PlaceTask> iterator = placeTasks.iterator(); iterator.hasNext(); ) {
                PlaceTask placeTask = iterator.next();
                long target = placeTask.getTarget();
                long progress = extractProgressPower(
                    target,
                    placeTask.power,
                    max / placeTasks.size(),
                    extracted -> placeTask.reservedPower = saturatingAdd(placeTask.reservedPower, extracted)
                );
                placeTask.power += progress;
                if (progress > 0) {
                    renderWork = true;
                }
                if (placeTask.power >= target) {
                    net.minecraft.util.profiling.Profiler.get().push("work");
                    PlacementRollback rollback = capturePlacementRollback(placeTask.pos);
                    doPlaceTask(placeTask);
                    // Commit resources only when the requested schematic state exists. If a handler partially changed
                    // the target and then failed, restore the exact pre-placement block snapshot before refunding.
                    // If rollback itself cannot be proven, keep the reservation consumed rather than creating items/MJ.
                    if (!isBlockCorrect(placeTask.pos)) {
                        if (rollbackPlacement(rollback, placeTask.pos)) {
                            cancelPlaceTask(placeTask);
                        } else {
                            BCLog.logger.warn(
                                "Builder placement at {} failed and could not be rolled back; keeping reservations consumed",
                                placeTask.pos
                            );
                        }
                    }
                    net.minecraft.util.profiling.Profiler.get().pop();
                    if (check(placeTask.pos)) {
                        checkResultsChanged = true;
                    }
                    iterator.remove();
                }
            }
        }
        net.minecraft.util.profiling.Profiler.get().pop();
        net.minecraft.util.profiling.Profiler.get().pop();

        if (checkResultsChanged) {
            afterChecks();
        }
//        if(isDone)
        //	BCLog.d(getBuildingInfo().box+" : done");
  //      return isDone;
        // A full scan here used to make every tick O(total blueprint volume).
        return unknownCheckResults == 0 && correctCheckResults == checkResults.length;
    }


    private static int advanceScanCursor(int[] order, int cursor) {
        return order.length == 0 ? 0 : (int) (((long) cursor + TASK_SCAN_BUDGET) % order.length);
    }

    private int[] pendingSlice(int[] order, int cursor, byte wanted, Set<Integer> activeTasks) {
        if (order.length == 0) return new int[0];
        int[] pending = new int[Math.min(TASK_SCAN_BUDGET, order.length)];
        int count = 0;
        for (int step = 0; step < pending.length; step++) {
            int idx = order[(int) (((long) cursor + step) % order.length)];
            if (checkResults[idx] == wanted && !activeTasks.contains(idx)) {
                pending[count++] = idx;
            }
        }
        return Arrays.copyOf(pending, count);
    }

    private long extractProgressPower(long target, long currentProgress, long maxPower,
                                      java.util.function.LongConsumer reservePower) {
        long remainingProgress = target - currentProgress;
        if (remainingProgress <= 0 || maxPower <= 0) {
            return 0;
        }
        int efficiency = BalanceConfig.machineInt(balanceMachineId(), "progress_per_mj", 2);
        long wantedPower = Math.min(ceilDiv(remainingProgress, efficiency), maxPower);
        long extractedPower = tile.getBattery().extractPower(0, wantedPower);
        if (extractedPower > 0) {
            // Progress is scaled by POWER_EFFICIENCY_MULTIPLIER, while refunds must use the physical amount
            // removed from the battery so energy remains conserved.
            reservePower.accept(extractedPower);
        }
        return Math.min(remainingProgress, extractedPower * efficiency);
    }

    static long legacyReservedPowerForProgress(long progress) {
        return progress <= 0 ? 0 : ceilDiv(progress, POWER_EFFICIENCY_MULTIPLIER);
    }

    static long saturatingAdd(long left, long right) {
        return SaturatingAmounts.saturatingAdd(left, right);
    }

    private static long ceilDiv(long value, long divisor) {
        return value <= 0 ? 0 : 1 + (value - 1) / divisor;
    }

    protected int posToIndex(BlockPos blockPos) {
        return getBuildingInfo().getSnapshot().posToIndex(getBuildingInfo().fromWorld(blockPos));
    }

   
    protected BlockPos indexToPos(int i) {
        return getBuildingInfo().toWorld(getBuildingInfo().getSnapshot().indexToPos(i));
    }

    /**
     * @return true if changed, false otherwise
     */
    protected boolean check(BlockPos blockPos) {
        int i = posToIndex(blockPos);
        byte prev = checkResults[i];
        if (isAir(blockPos)) {
            if (tile.getWorldBC().isEmptyBlock(blockPos)) {
                checkResults[i] = CHECK_RESULT_CORRECT;
            } else {
                checkResults[i] = CHECK_RESULT_TO_BREAK;
            }
        } else {
            if (isBlockCorrect(blockPos)) {
                checkResults[i] = CHECK_RESULT_CORRECT;
            } else if (canPlace(blockPos)) {
                // Filler/template placement may replace grass, snow layers, plants and other replaceable states
                // directly. Do not turn those into excavation tasks first.
                checkResults[i] = CHECK_RESULT_TO_PLACE;
            } else if (!tile.getWorldBC().isEmptyBlock(blockPos)) {
                checkResults[i] = CHECK_RESULT_TO_BREAK;
            } else {
                // A missing support or an occupied second half is NOT a block to excavate.
                // Classify empty destinations as pending placement, even when canBuild()
                // currently says 'not yet': isReadyToPlace/canPlace will retry once the
                // prerequisite exists. Otherwise break tasks target air forever and can
                // suppress every valid placement task (especially beds and doors).
                checkResults[i] = CHECK_RESULT_TO_PLACE;
            }
        }
        byte current = checkResults[i];
        if (prev != current) {
            if (prev == CHECK_RESULT_CORRECT) correctCheckResults--;
            if (prev == CHECK_RESULT_TO_BREAK) pendingBreakResults--;
            if (prev == CHECK_RESULT_TO_PLACE) pendingPlaceResults--;
            if (current == CHECK_RESULT_CORRECT) correctCheckResults++;
            if (current == CHECK_RESULT_TO_BREAK) pendingBreakResults++;
            if (current == CHECK_RESULT_TO_PLACE) pendingPlaceResults++;
        }
        if (prev == CHECK_RESULT_UNKNOWN && checkResults[i] != CHECK_RESULT_UNKNOWN && unknownCheckResults > 0) {
            unknownCheckResults--;
        }
        return prev != checkResults[i];
    }

    private int countUnknownCheckResults() {
        int unknown = 0;
        for (byte checkResult : checkResults) {
            if (checkResult == CHECK_RESULT_UNKNOWN) {
                unknown++;
            }
        }
        return unknown;
    }

    protected void afterChecks() {
    }

    public void stopRenderingForNoPower() {
        renderWork = false;
        if (!tile.getWorldBC().isClientSide()) {
            for (BreakTask breakTask : breakTasks) {
                tile.getWorldBC().destroyBlockProgress(breakTask.pos.hashCode(), breakTask.pos, -1);
            }
        }
        clientBreakTasks.clear();
        prevClientBreakTasks.clear();
        clientPlaceTasks.clear();
        prevClientPlaceTasks.clear();
    }
    
    public GameEventListener getListener() {
    	return this.worldEventListener;
    }

    public void writeToByteBuf(FriendlyByteBuf buffer) {
        if (!renderWork) {
            buffer.writeInt(0);
            buffer.writeInt(0);
            buffer.writeInt(leftToBreak);
            buffer.writeInt(leftToPlace);
            return;
        }
        buffer.writeInt(breakTasks.size());
        breakTasks.forEach(breakTask -> breakTask.writePayload(buffer));
        buffer.writeInt(placeTasks.size());
        placeTasks.forEach(placeTask -> placeTask.writePayload(buffer));
        buffer.writeInt(leftToBreak);
        buffer.writeInt(leftToPlace);
    }

    public void readFromByteBuf(FriendlyByteBuf buffer) {
        breakTasks.clear();
        IntStream.range(0, buffer.readInt()).mapToObj(i -> new BreakTask(buffer)).forEach(breakTasks::add);
        placeTasks.clear();
        IntStream.range(0, buffer.readInt()).mapToObj(i -> new PlaceTask(buffer)).forEach(placeTasks::add);
        leftToBreak = buffer.readInt();
        leftToPlace = buffer.readInt();
    }

    public CompoundTag serializeNBT() {
        return serializeNBT(ItemStackUtil.requireActiveRegistryProvider());
    }

    @Override
    public CompoundTag serializeNBT(HolderLookup.Provider registries) {
        CompoundTag nbt = new CompoundTag();
        if (pendingPowerRefund > 0) {
            nbt.putLong("pendingPowerRefund", pendingPowerRefund);
        }
        if (!isInitialized()) {
            return nbt;
        }
        nbt.putByteArray("checkResults", checkResults);
        nbt.put("breakTasks", NBTUtilBC.writeObjectList(breakTasks.stream().map(BreakTask::writeToNBT)));
        nbt.put("placeTasks", NBTUtilBC.writeObjectList(placeTasks.stream().map(task -> task.writeToNBT(registries))));
        nbt.putInt("currentCheckIndex", currentCheckIndex);
        return nbt;
    }

    public void deserializeNBT(CompoundTag nbt) {
        deserializeNBT(ItemStackUtil.requireActiveRegistryProvider(), nbt);
    }

    @Override
    public void deserializeNBT(HolderLookup.Provider registries, CompoundTag nbt) {
        // Per-block completion state is intentionally rechecked against the live world, but resources already
        // reserved by saved tasks must be returned rather than silently discarded.
        pendingPowerRefund = Math.max(0, NbtCompat.getLong(nbt, "pendingPowerRefund"));
        NBTUtilBC.readCompoundList(nbt.get("breakTasks"))
            .map(BreakTask::new)
            .forEach(this::cancelBreakTask);
        NBTUtilBC.readCompoundList(nbt.get("placeTasks"))
            .map(tag -> new PlaceTask(tag, registries))
            .forEach(this::cancelPlaceTask);
        forceRecheckCurrentTask();
        flushPendingPowerRefund();
    }

    public class BreakTask {
        public final BlockPos pos;
        /** Visual/work progress. This is not necessarily equal to MJ withdrawn from the battery. */
        public long power;
        /** Exact battery energy reserved for this task and refundable until the world mutation commits. */
        public long reservedPower;

       
        public BreakTask(BlockPos pos, long power) {
            this.pos = pos;
            this.power = power;
            this.reservedPower = legacyReservedPowerForProgress(power);
        }

       
        public BreakTask(FriendlyByteBuf buffer) {
            pos = MessageUtil.readBlockPos(buffer);
            power = buffer.readLong();
            reservedPower = 0; // render payloads never own server-side reservations
        }

       
        public BreakTask(CompoundTag nbt) {
            pos = BuildersNbtUtil.readBlockPos(nbt, "pos");
            power = NbtCompat.getLong(nbt, "power");
            reservedPower = nbt.contains("reservedPower")
                ? Math.max(0, NbtCompat.getLong(nbt, "reservedPower"))
                : legacyReservedPowerForProgress(power);
        }

       
        public boolean isImpossible() {
            return BlockUtil.isUnbreakableBlock(tile.getWorldBC(), pos, tile.getOwner());
        }

        public long getTarget() {
            return BalanceConfig.scaleEnergy(balanceMachineId(), "breaking_energy_multiplier", BlockUtil.computeBlockBreakPower(tile.getWorldBC(), pos));
        }

        public void writePayload(FriendlyByteBuf buffer) {
            MessageUtil.writeBlockPos(buffer, pos);
            buffer.writeLong(power);
        }

        public CompoundTag writeToNBT() {
            CompoundTag nbt = new CompoundTag();
            nbt.put("pos", NbtCompat.writeBlockPos(pos));
            nbt.putLong("power", power);
            nbt.putLong("reservedPower", reservedPower);
            return nbt;
        }
    }

    public class PlaceTask {
        public final BlockPos pos;
        public final List<ItemStack> items;
        /** Visual/work progress. */
        public long power;
        /** Exact battery energy reserved for this task and refundable until placement commits. */
        public long reservedPower;

       
        public PlaceTask(BlockPos pos, List<ItemStack> items, long power) {
            this.pos = pos;
            this.items = Optional.ofNullable(items).map(ImmutableList::copyOf).orElse(null);
            this.power = power;
            this.reservedPower = legacyReservedPowerForProgress(power);
        }

       
        public PlaceTask(FriendlyByteBuf buffer) {
            pos = MessageUtil.readBlockPos(buffer);
            items = IntStream.range(0, buffer.readInt())
                .mapToObj(j -> ItemStackUtil.readOptional(buffer))
                .collect(Collectors.toList());
            power = buffer.readLong();
            reservedPower = 0; // render payloads never own server-side reservations
        }

       
        public PlaceTask(CompoundTag nbt, HolderLookup.Provider registries) {
            pos = BuildersNbtUtil.readBlockPos(nbt, "pos");
            items = ImmutableList.copyOf(
                NBTUtilBC.readCompoundList(nbt.get("items"))
                    .map(tag -> ItemStackUtil.parseOptional(registries, tag)).toList()
            );
            power = NbtCompat.getLong(nbt, "power");
            reservedPower = nbt.contains("reservedPower")
                ? Math.max(0, NbtCompat.getLong(nbt, "reservedPower"))
                : legacyReservedPowerForProgress(power);
        }

        public long getTarget() {
            return (long) (Math.sqrt(pos.distSqr(tile.getBuilderPos())) * BalanceConfig.machineMj(balanceMachineId(), "placement_energy_mj_per_block", 10));
        }

        public void writePayload(FriendlyByteBuf buffer) {
            MessageUtil.writeBlockPos(buffer, pos);
            buffer.writeInt(items.size());
            items.forEach(stack -> ItemStackUtil.writeOptional(buffer, stack));
            buffer.writeLong(power);
        }

        public CompoundTag writeToNBT(HolderLookup.Provider registries) {
            CompoundTag nbt = new CompoundTag();
            nbt.put("pos", NbtCompat.writeBlockPos(pos));
            nbt.put("items", NBTUtilBC.writeObjectList(items.stream().map(stack -> ItemStackUtil.saveOptional(stack, registries))));
            nbt.putLong("power", power);
            nbt.putLong("reservedPower", reservedPower);
            return nbt;
        }
    }
}
