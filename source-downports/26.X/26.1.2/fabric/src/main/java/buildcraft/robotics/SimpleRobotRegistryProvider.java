package buildcraft.robotics;

import buildcraft.lib.platform.events.PlatformEvents;
import buildcraft.lib.platform.events.BCEvents;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import com.mojang.serialization.Codec;

import javax.annotation.Nullable;

import buildcraft.robotics.internal.legacy.robots.DockingStation;
import buildcraft.robotics.internal.legacy.robots.EntityRobotBase;
import buildcraft.robotics.internal.legacy.robots.IRobotRegistry;
import buildcraft.robotics.internal.legacy.robots.IRobotRegistryProvider;
import buildcraft.robotics.internal.legacy.robots.ResourceId;
import buildcraft.robotics.internal.legacy.robots.RobotManager;
import buildcraft.robotics.entity.EntityRobot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import buildcraft.lib.compat.SavedDataCompat;
import net.minecraft.resources.Identifier;
import buildcraft.lib.compat.NbtCompat;

public enum SimpleRobotRegistryProvider implements IRobotRegistryProvider {
    INSTANCE;

    // Values hold their Level and docking stations strongly: weak keys alone cannot release old worlds.
    private final Map<Level, SimpleRobotRegistry> clientRegistries = Collections.synchronizedMap(new WeakHashMap<>());

    /** Keep only the current client world (Fabric client lifecycle); null clears on disconnect. */
    public void retainClientLevel(@Nullable Level currentLevel) {
        synchronized (clientRegistries) {
            if (currentLevel == null) {
                clientRegistries.clear();
            } else if (clientRegistries.size() > 1 || !clientRegistries.containsKey(currentLevel)) {
                if (!clientRegistries.isEmpty()) {
                    clientRegistries.keySet().removeIf(level -> level != currentLevel);
                }
            }
        }
    }

    public IRobotRegistry getRegistry(Level level) {
        if (level instanceof ServerLevel serverLevel && !level.isClientSide()) {
            return SimpleRobotRegistry.get(serverLevel);
        }

        return clientRegistries.computeIfAbsent(level, SimpleRobotRegistry::new);
    }


    public void onChunkUnload(BCEvents.ChunkUnload event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.isClientSide()) {
            return;
        }

        SimpleRobotRegistry.get(level).onChunkUnload(event.pos());
    }

    private static final class SimpleRobotRegistry extends SavedData implements IRobotRegistry {
        private static final String DATA_NAME = "buildcraft_robotics_registry";
        private static final Codec<SimpleRobotRegistry> CODEC = CompoundTag.CODEC.xmap(
            SimpleRobotRegistry::fromTag,
            SimpleRobotRegistry::toTag
        );
        private static final SavedDataType<SimpleRobotRegistry> TYPE = new SavedDataType<>(
            Identifier.withDefaultNamespace(DATA_NAME),
            SimpleRobotRegistry::new,
            CODEC,
            null
        );

        @Nullable
        private Level level;
        private final Map<Long, EntityRobotBase> robots = new HashMap<>();
        private final buildcraft.robotics.internal.legacy.robots.RobotIdentityLedger packedIdentities =
                new buildcraft.robotics.internal.legacy.robots.RobotIdentityLedger();

        public buildcraft.robotics.internal.legacy.robots.RobotIdentityLedger robotIdentities() {
            return packedIdentities;
        }
        private final Set<Long> unloadedRobotIds = new HashSet<>();
        // A restored reservation has no proof its robot entity still exists. Give
        // chunks time to load before reclaiming orphaned claims after a restart.
        private static final long RESTORED_LEASE_GRACE_TICKS = 20L * 60L * 10L;
        private final Map<Long, Long> restoredLeaseDeadlines = new HashMap<>();
        private boolean restoredLeasesInitialized;
        private final Map<ResourceId, Long> resources = new HashMap<>();
        private final Map<StationKey, DockingStation> stations = new LinkedHashMap<>();
        private final Map<ChunkPos, Map<StationKey, DockingStation>> stationsByChunk = new HashMap<>();
        private Collection<DockingStation> stationSnapshot;
        private Collection<EntityRobotBase> robotSnapshot;
        private long nextRobotId = 1;

        private SimpleRobotRegistry() {
        }

        private SimpleRobotRegistry(@Nullable Level level) {
            setLevel(level);
        }

        private static SimpleRobotRegistry get(ServerLevel level) {
            SavedDataCompat.migrateLegacyFlatFile(level, TYPE, DATA_NAME);
            SimpleRobotRegistry registry = level.getDataStorage().computeIfAbsent(TYPE);
            if (registry.level != level) {
                registry.setLevel(level);
            }
            return registry;
        }

        private static SimpleRobotRegistry fromTag(CompoundTag nbt) {
            SimpleRobotRegistry registry = new SimpleRobotRegistry();
            registry.readFromNBT(nbt);
            return registry;
        }

        private CompoundTag toTag() {
            CompoundTag nbt = new CompoundTag();
            writeToNBT(nbt);
            return nbt;
        }

        private void setLevel(@Nullable Level level) {
            if (this.level == level) {
                return;
            }
            this.level = level;
            if (level != null && !level.isClientSide() && !restoredLeasesInitialized) {
                restoredLeasesInitialized = true;
                long deadline = level.getGameTime() + RESTORED_LEASE_GRACE_TICKS;
                for (Long robotId : unloadedRobotIds) {
                    restoredLeaseDeadlines.put(robotId, deadline);
                }
            }
            for (DockingStation station : stations.values()) {
                station.setLevel(level);
            }
        }

        public long getNextRobotId() {
            registryMarkDirty();
            return nextRobotId++;
        }

        public void registerRobot(EntityRobotBase robot) {
            if (robot == null) {
                return;
            }

            if (robot.getRobotId() == EntityRobotBase.NULL_ROBOT_ID) {
                if (robot instanceof EntityRobot entityRobot) {
                    entityRobot.setUniqueRobotId(getNextRobotId());
                } else {
                    return;
                }
            }

            long robotId = robot.getRobotId();
            boolean changed = false;

            EntityRobotBase previous = robots.get(robotId);
            if (previous != robot) {
                robots.put(robotId, robot);
                robotSnapshot = null;
                changed = true;
            }
            if (unloadedRobotIds.remove(robotId)) {
                changed = true;
            }
            if (restoredLeaseDeadlines.remove(robotId) != null) {
                changed = true;
            }
            if (changed) {
                registryMarkDirty();
            }
        }

        public void killRobot(EntityRobotBase robot) {
            if (robot != null) {
                releaseResources(robot, true, false);
                unloadedRobotIds.remove(robot.getRobotId());
                restoredLeaseDeadlines.remove(robot.getRobotId());
                if (robots.remove(robot.getRobotId()) != null) robotSnapshot = null;
                registryMarkDirty();
            }
        }

        public void unloadRobot(EntityRobotBase robot) {
            if (robot != null) {
                // Keep generic block/task reservations while the entity is temporarily absent because its chunk
                // unloaded. The same robot will reclaim the live entity slot when its chunk loads again.
                unloadedRobotIds.add(robot.getRobotId());
                // Runtime chunk unload is not evidence of a dead robot: its lease
                // must survive until the same entity's chunk is loaded again.
                restoredLeaseDeadlines.remove(robot.getRobotId());
                releaseStations(robot, false, true);
                if (robots.remove(robot.getRobotId()) != null) robotSnapshot = null;
                registryMarkDirty();
            }
        }

        public EntityRobotBase getLoadedRobot(long id) {
            return robots.get(id);
        }

        public Collection<EntityRobotBase> getLoadedRobots() {
            if (robotSnapshot == null) robotSnapshot = Collections.unmodifiableList(new ArrayList<>(robots.values()));
            return robotSnapshot;
        }

        public boolean isTaken(ResourceId resourceId) {
            return robotIdTaking(resourceId) != EntityRobotBase.NULL_ROBOT_ID;
        }

        public long robotIdTaking(ResourceId resourceId) {
            Long robotId = resources.get(resourceId);
            if (robotId == null) {
                return EntityRobotBase.NULL_ROBOT_ID;
            }

            // Station and generic work reservations intentionally survive temporary robot entity unloads.
            // Only claims resurrected from a save without a returning robot expire.
            if (expireOrphanedRestoredLease(robotId)) {
                return EntityRobotBase.NULL_ROBOT_ID;
            }
            if (resourceId instanceof StationResourceId) {
                return robotId;
            }

            EntityRobotBase robot = robots.get(robotId);
            if (robot == null) {
                if (unloadedRobotIds.contains(robotId)) {
                    return robotId;
                }
                release(resourceId);
                return EntityRobotBase.NULL_ROBOT_ID;
            }
            if (!robot.isAlive()) {
                release(resourceId);
                return EntityRobotBase.NULL_ROBOT_ID;
            }
            return robotId;
        }

        private boolean expireOrphanedRestoredLease(long robotId) {
            Long deadline = restoredLeaseDeadlines.get(robotId);
            if (deadline == null || level == null || level.getGameTime() < deadline || robots.containsKey(robotId)) {
                return false;
            }
            restoredLeaseDeadlines.remove(robotId);
            unloadedRobotIds.remove(robotId);
            resources.entrySet().removeIf(entry -> entry.getValue() == robotId);
            for (DockingStation station : stations.values()) {
                if (station != null && station.linkedId() == robotId) {
                    station.forceRelease();
                }
            }
            registryMarkDirty();
            return true;
        }

        public EntityRobotBase robotTaking(ResourceId resourceId) {
            long robotId = robotIdTaking(resourceId);
            return robotId == EntityRobotBase.NULL_ROBOT_ID ? null : robots.get(robotId);
        }

        public boolean take(ResourceId resourceId, EntityRobotBase robot) {
            if (robot == null) return false;
            return take(resourceId, robot.getRobotId());
        }

        public boolean take(ResourceId resourceId, long robotId) {
            if (resourceId == null || robotId == EntityRobotBase.NULL_ROBOT_ID) {
                return false;
            }

            Long current = resources.get(resourceId);
            if (current == null || current == robotId) {
                resources.put(resourceId, robotId);
                registryMarkDirty();
                return true;
            }
            return false;
        }

        public void release(ResourceId resourceId) {
            if (resourceId != null && resources.remove(resourceId) != null) {
                registryMarkDirty();
            }
        }

        public void releaseResources(EntityRobotBase robot) {
            releaseResources(robot, false, false);
        }

        private void releaseResources(EntityRobotBase robot, boolean forceAll, boolean resetEntities) {
            if (robot == null) return;
            long robotId = robot.getRobotId();

            resources.entrySet().removeIf(entry -> !(entry.getKey() instanceof StationResourceId) && entry.getValue() == robotId);
            releaseStations(robot, forceAll, resetEntities);
            registryMarkDirty();
        }

        private void releaseStations(EntityRobotBase robot, boolean forceAll, boolean resetEntities) {
            if (robot == null) return;
            long robotId = robot.getRobotId();
            for (DockingStation station : stations.values()) {
                if (station == null || station.robotIdTaking() != robotId) {
                    continue;
                }

                if (forceAll || station.canRelease()) {
                    station.unsafeRelease(robot);
                    resources.remove(new StationResourceId(station), robotId);
                } else if (resetEntities) {
                    station.invalidateRobotTakingEntity();
                }
            }
        }

        public DockingStation getStation(int x, int y, int z, @Nullable Direction side) {
            return stations.get(new StationKey(new BlockPos(x, y, z), side));
        }

        public Collection<DockingStation> getStations() {
            // Station validation may remove stale entries (for example while a builder replaces a pipe containing a
            // robot station). Returning a live values view lets that removal invalidate an AI search iterator and
            // produce a ConcurrentModificationException every robot tick. A snapshot keeps one search cycle stable;
            // registry changes are visible to the next cycle.
            if (stationSnapshot == null) stationSnapshot = Collections.unmodifiableList(new ArrayList<>(stations.values()));
            return stationSnapshot;
        }

        public void registerStation(DockingStation station) {
            if (station == null) return;
            putStation(station);
            if (station.linkedId() != EntityRobotBase.NULL_ROBOT_ID) {
                resources.put(new StationResourceId(station), station.linkedId());
            }
            registryMarkDirty();
        }

        private void putStation(DockingStation station) {
            station.setLevel(level);
            StationKey key = new StationKey(new BlockPos(station.x(), station.y(), station.z()), station.side());
            if (stations.put(key, station) != station) {
                stationsByChunk.computeIfAbsent(stationChunk(station), ignored -> new LinkedHashMap<>()).put(key, station);
                stationSnapshot = null;
            }
        }

        public void removeStation(DockingStation station) {
            if (station == null) return;

            EntityRobotBase robot = station.robotTaking();
            if (robot != null) {
                // A destroyed station can be both the robot's home station and its current dock. Clear both
                // references so the robot cannot remain snapped to a station that no longer exists.
                if (robot.getDockingStation() == station) {
                    robot.undock();
                }
                if (station.isMainStation() || robot.getLinkedStation() == station) {
                    robot.setMainStation(null);
                }
                station.unsafeRelease(robot);
            }

            resources.entrySet().removeIf(entry -> entry.getKey() instanceof StationResourceId id && id.matches(station));
            StationKey key = new StationKey(new BlockPos(station.x(), station.y(), station.z()), station.side());
            if (stations.remove(key) != null) {
                ChunkPos chunk = stationChunk(station);
                Map<StationKey, DockingStation> bucket = stationsByChunk.get(chunk);
                if (bucket != null) {
                    bucket.remove(key);
                    if (bucket.isEmpty()) stationsByChunk.remove(chunk);
                }
                stationSnapshot = null;
            }
            registryMarkDirty();
        }

        public void take(DockingStation station, long robotId) {
            if (station != null && robotId != EntityRobotBase.NULL_ROBOT_ID) {
                resources.put(new StationResourceId(station), robotId);
                registryMarkDirty();
            }
        }

        public void release(DockingStation station, long robotId) {
            if (station != null && resources.remove(new StationResourceId(station), robotId)) {
                registryMarkDirty();
            }
        }

        public void writeToNBT(CompoundTag nbt) {
            nbt.putLong("nextRobotId", nextRobotId);
            ListTag packedList = new ListTag();
            for (var entry : packedIdentities.snapshot().entrySet()) {
                CompoundTag packedTag = new CompoundTag();
                packedTag.putLong("id", entry.getKey());
                packedTag.putString("proof", entry.getValue());
                packedList.add(packedTag);
            }
            nbt.put("packedRobots", packedList);
            ListTag controllerList = new ListTag();
            for (var entry : packedIdentities.controllerSnapshot().entrySet()) {
                CompoundTag controllerTag = new CompoundTag();
                controllerTag.putLong("id", entry.getKey());
                controllerTag.putString("disk", entry.getValue());
                controllerList.add(controllerTag);
            }
            nbt.put("robotControllers", controllerList);

            ListTag resourceList = new ListTag();
            for (Map.Entry<ResourceId, Long> entry : resources.entrySet()) {
                ResourceId resourceId = entry.getKey();
                if (resourceId instanceof StationResourceId || RobotManager.getResourceIdName(resourceId.getClass()) == null) {
                    continue;
                }

                CompoundTag resourceTag = new CompoundTag();
                resourceId.writeToNBT(resourceTag);

                CompoundTag entryTag = new CompoundTag();
                entryTag.put("resourceId", resourceTag);
                entryTag.putLong("robotId", entry.getValue());
                resourceList.add(entryTag);
            }
            nbt.put("resourceList", resourceList);

            ListTag stationList = new ListTag();
            for (DockingStation station : stations.values()) {
                if (station == null) {
                    continue;
                }
                String stationType = RobotManager.getDockingStationName(station.getClass());
                if (stationType == null) {
                    continue;
                }

                CompoundTag stationTag = new CompoundTag();
                station.writeToNBT(stationTag);
                stationTag.putString("stationType", stationType);
                stationList.add(stationTag);
            }
            nbt.put("stationList", stationList);
        }

        public void readFromNBT(CompoundTag nbt) {
            robots.clear();
            robotSnapshot = null;
            unloadedRobotIds.clear();
            restoredLeaseDeadlines.clear();
            restoredLeasesInitialized = false;
            resources.clear();
            stations.clear();
            stationsByChunk.clear();
            stationSnapshot = null;

            if (NbtCompat.contains(nbt, "nextRobotId", Tag.TAG_LONG)) {
                nextRobotId = Math.max(1, NbtCompat.getLong(nbt, "nextRobotId"));
            } else if (NbtCompat.contains(nbt, "nextRobotID", Tag.TAG_LONG)) {
                nextRobotId = Math.max(1, NbtCompat.getLong(nbt, "nextRobotID"));
            } else {
                nextRobotId = 1;
            }

            packedIdentities.clear();
            ListTag packedList = NbtCompat.getList(nbt, "packedRobots");
            for (int i = 0; i < packedList.size(); i++) {
                CompoundTag packedTag = NbtCompat.getCompound(packedList, i);
                long id = NbtCompat.getLong(packedTag, "id");
                packedIdentities.restore(id, NbtCompat.getString(packedTag, "proof"));
                if (id > 0 && id < Long.MAX_VALUE) nextRobotId = Math.max(nextRobotId, id + 1);
            }

            ListTag controllerList = NbtCompat.getList(nbt, "robotControllers");
            for (int i = 0; i < controllerList.size(); i++) {
                CompoundTag controllerTag = NbtCompat.getCompound(controllerList, i);
                long id = NbtCompat.getLong(controllerTag, "id");
                packedIdentities.restoreController(id, NbtCompat.getString(controllerTag, "disk"));
                if (id > 0 && id < Long.MAX_VALUE) nextRobotId = Math.max(nextRobotId, id + 1);
            }

            ListTag resourceList = NbtCompat.getList(nbt, "resourceList");
            for (int i = 0; i < resourceList.size(); i++) {
                CompoundTag entryTag = NbtCompat.getCompound(resourceList, i);
                ResourceId resourceId = ResourceId.load(NbtCompat.getCompound(entryTag, "resourceId"));
                if (resourceId != null) {
                    long robotId = NbtCompat.getLong(entryTag, "robotId");
                    resources.put(resourceId, robotId);
                    unloadedRobotIds.add(robotId);
                }
            }

            ListTag stationList = NbtCompat.getList(nbt, "stationList");
            for (int i = 0; i < stationList.size(); i++) {
                CompoundTag stationTag = NbtCompat.getCompound(stationList, i);
                Class<? extends DockingStation> stationClass;
                if (!NbtCompat.contains(stationTag, "stationType", Tag.TAG_STRING)) {
                    stationClass = DockingStationPipe.class;
                } else {
                    stationClass = RobotManager.getDockingStationByName(NbtCompat.getString(stationTag, "stationType"));
                    if (stationClass == null) {
                        continue;
                    }
                }

                try {
                    DockingStation station = stationClass.getDeclaredConstructor().newInstance();
                    station.readFromNBT(stationTag);
                    putStation(station);
                    if (station.linkedId() != EntityRobotBase.NULL_ROBOT_ID) {
                        resources.put(new StationResourceId(station), station.linkedId());
                        unloadedRobotIds.add(station.linkedId());
                    }
                } catch (ReflectiveOperationException exception) {
                    buildcraft.lib.internal.debug.BCLog.logger.warn("Failed to load robot docking station from NBT", exception);
                }
            }
        }

        public void registryMarkDirty() {
            setDirty();
        }

        private static ChunkPos stationChunk(DockingStation station) {
            return new ChunkPos(station.x() >> 4, station.z() >> 4);
        }

        private void onChunkUnload(ChunkPos chunkPos) {
            // Robots move between chunks independently of registration; use their live position.
            for (EntityRobotBase robot : getLoadedRobots()) {
                if (robot != null && chunkPos.equals(robot.chunkPosition())) {
                    robot.onChunkUnload();
                }
            }

            Map<StationKey, DockingStation> bucket = stationsByChunk.get(chunkPos);
            if (bucket != null) {
                // Callback may remove a station, so retain snapshot iteration for this chunk only.
                for (DockingStation station : new ArrayList<>(bucket.values())) station.onChunkUnload();
            }
        }
    }

    private record StationKey(BlockPos pos, @Nullable Direction side) {
    }

    private static final class StationResourceId extends ResourceId {
        private final BlockPos pos;
        @Nullable
        private final Direction side;

        private StationResourceId(DockingStation station) {
            this.pos = new BlockPos(station.x(), station.y(), station.z());
            this.side = station.side();
        }

        public boolean equals(Object obj) {
            if (!(obj instanceof StationResourceId other)) return false;
            return pos.equals(other.pos) && side == other.side;
        }

        private boolean matches(DockingStation station) {
            return station != null
                    && pos.equals(new BlockPos(station.x(), station.y(), station.z()))
                    && side == station.side();
        }

        public int hashCode() {
            return 31 * pos.hashCode() + (side == null ? 0 : side.hashCode());
        }
    }
    private static boolean gameplayEventsRegistered;
    public static synchronized void registerGameplayEvents() {
        if (gameplayEventsRegistered) return;
        gameplayEventsRegistered = true;
        PlatformEvents.chunkUnload(INSTANCE::onChunkUnload);
        PlatformEvents.levelUnload(event -> {
            if (event.getLevel() instanceof Level level && !(level instanceof ServerLevel)) {
                INSTANCE.clientRegistries.remove(level);
            }
        });
    }
}
