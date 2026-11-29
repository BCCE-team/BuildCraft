package buildcraft.robotics.ai;

import static buildcraft.robotics.internal.RobotPathChecks.isSoft;

import static buildcraft.robotics.internal.RobotPathChecks.distanceSqr;

import buildcraft.robotics.internal.RobotWorldAccess;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

import buildcraft.lib.internal.core.BlockIndex;
import buildcraft.robotics.RobotTrace;
import buildcraft.robotics.internal.legacy.robots.EntityRobotBase;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Picker-level pathing that travels through soft or non-colliding blocks. */
public class AIRobotGotoBlock extends AIRobotGoto {
    private LinkedList<BlockIndex> path;
    private double prevDistance = Double.MAX_VALUE;
    private int finalX, finalY, finalZ;
    private double maxDistance;
    private BlockIndex lastBlockInPath;
    private boolean loadedFromNBT;
    private int stuckTicks;
    private int repathAttempts;
    private static final int MAX_REPATH_ATTEMPTS = 3;

    // Only station/charging returns opt in. Work-target path quotas are untouched.
    private static final int RETURN_NODES_PER_TICK = 1024;
    private static final int RETURN_CHUNK_RETRY_TICKS = 40;
    private boolean stationReturn;
    private int returnStationX, returnStationY, returnStationZ;
    private RobotStationPathPlanner stationPlanner;
    private WorkPathSearch workPathSearch;
    private static final int WORK_NODES_PER_TICK = 1024;
    private static final Direction[] DIRECTIONS = Direction.values();

    public AIRobotGotoBlock(EntityRobotBase robot) {
        super(robot);
    }

    public AIRobotGotoBlock(EntityRobotBase robot, int x, int y, int z) {
        this(robot, x, y, z, 0);
    }

    public AIRobotGotoBlock(EntityRobotBase robot, int x, int y, int z, double maxDistance) {
        super(robot);
        this.finalX = x;
        this.finalY = y;
        this.finalZ = z;
        this.maxDistance = maxDistance;
    }

    public AIRobotGotoBlock(EntityRobotBase robot, LinkedList<BlockIndex> path) {
        super(robot);
        this.path = path;
        if (!path.isEmpty()) {
            BlockIndex last = path.getLast();
            finalX = last.x;
            finalY = last.y;
            finalZ = last.z;
            setNextInPath();
        }
    }

    /**
     * Search the actually passable terrain for a route to any open face of the
     * docking pipe. Unlike work searches this one can search winding paths over
     * multiple ticks, without a small straight-line radius cutoff.
     */
    public AIRobotGotoBlock forStationReturn(int stationX, int stationY, int stationZ) {
        stationReturn = true;
        returnStationX = stationX;
        returnStationY = stationY;
        returnStationZ = stationZ;
        return this;
    }

    @Override
    public void start() {
        robot.undock();
    }

    @Override
    public int getEnergyCost() {
        // Deliberation is not travel: no battery cost before a route is ready.
        return path == null ? 0 : super.getEnergyCost();
    }

    @Override
    public void update() {
        if (loadedFromNBT) {
            setNextInPath();
            loadedFromNBT = false;
        }
        if (path == null) {
            long now = robotLevel().getGameTime();
            if (now < nextRepathTick) return;
            if (stationReturn) {
                if (stationPlanner == null) {
                    stationPlanner = new RobotStationPathPlanner(robotLevel(), robot.blockPosition(),
                        new BlockPos(returnStationX, returnStationY, returnStationZ),
                        new BlockPos(finalX, finalY, finalZ));
                    if (RobotTrace.enabled()) RobotTrace.event(robot, "RETURN_PATH_START",
                        "station=(%d,%d,%d) start=%s", returnStationX, returnStationY,
                        returnStationZ, robot.blockPosition());
                }
                RobotStationPathPlanner.Result result = stationPlanner.advance(robotLevel(), RETURN_NODES_PER_TICK);
                if (result == RobotStationPathPlanner.Result.SEARCHING) return;
                if (result == RobotStationPathPlanner.Result.WAITING_FOR_CHUNKS) {
                    if (RobotTrace.enabled()) RobotTrace.event(robot, "RETURN_PATH_WAIT_CHUNKS",
                        "visited=%d retryIn=%d", stationPlanner.exploredNodes(), RETURN_CHUNK_RETRY_TICKS);
                    stationPlanner = null;
                    nextRepathTick = now + RETURN_CHUNK_RETRY_TICKS;
                    return;
                }
                if (result == RobotStationPathPlanner.Result.NO_ROUTE) {
                    if (RobotTrace.enabled()) RobotTrace.event(robot, "RETURN_PATH_NO_ROUTE",
                        "visited=%d station=(%d,%d,%d)", stationPlanner.exploredNodes(),
                        returnStationX, returnStationY, returnStationZ);
                    stationPlanner = null;
                    setSuccess(false);
                    terminate();
                    return;
                }
                path = stationPlanner.path();
                if (RobotTrace.enabled()) RobotTrace.event(robot, "RETURN_PATH_FOUND",
                    "visited=%d waypoints=%d", stationPlanner.exploredNodes(), path.size());
                stationPlanner = null;
            } else {
                if (!advanceWorkPath()) return;
            }
            if (path == null || path.isEmpty()) {
                setSuccess(false);
                terminate();
                return;
            }
            lastBlockInPath = path.getLast();
            setNextInPath();
        }

        if (path != null && !path.isEmpty()) {
            double distance = distanceTo(nextX, nextY, nextZ);
            boolean notProgressing = distance >= prevDistance - 0.005D;
            // Station returns reach the center of every voxel before turning.
            // The ordinary work route keeps its historic 0.18-block tolerance.
            if (distance <= (stationReturn ? 0.05D : 0.18D)) {
                repathAttempts = 0;
                path.removeFirst();
                setNextInPath();
            } else if (notProgressing && ++stuckTicks > 8) {
                robot.setDeltaMovement(Vec3.ZERO);
                if (++repathAttempts > MAX_REPATH_ATTEMPTS) {
                    setSuccess(false);
                    terminate();
                    return;
                }
                path = null;
                stationPlanner = null;
                nextRepathTick = robotLevel().getGameTime() + 20;
                prevDistance = Double.MAX_VALUE;
            } else {
                stuckTicks = notProgressing ? stuckTicks : 0;
                prevDistance = Math.min(prevDistance, distance);
                if (stationReturn) {
                    // Blocks can change AFTER the waypoint was planned. Do not
                    // keep flying into a newly placed solid block.
                    BlockPos waypoint = new BlockPos(Mth.floor(nextX), Mth.floor(nextY), Mth.floor(nextZ));
                    if (!waypoint.equals(robot.blockPosition()) && !isSoft(robotLevel(), waypoint)) {
                        path = null;
                        stationPlanner = null;
                        robot.setDeltaMovement(Vec3.ZERO);
                        nextRepathTick = robotLevel().getGameTime() + 20;
                        return;
                    }
                    // A tight turn at a cave corner must not drift through rock.
                    setDestination(robot, nextX, nextY, nextZ);
                    Vec3 motion = robot.getDeltaMovement();
                    double velocity = motion.length();
                    if (velocity > distance && velocity > 0.0D) {
                        robot.setDeltaMovement(motion.scale(distance / velocity));
                    }
                }
            }
        }

        if (path != null && path.isEmpty()) {
            robot.setDeltaMovement(Vec3.ZERO);
            terminate();
        }
    }

    private double distanceTo(double x, double y, double z) {
        double dx = robot.getX() - x;
        double dy = robot.getY() - y;
        double dz = robot.getZ() - z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private void setNextInPath() {
        if (path != null && !path.isEmpty()) {
            BlockIndex next = path.getFirst();
            prevDistance = Double.MAX_VALUE;
            stuckTicks = 0;

            // The robot may START inside a pipe, but must not fly through a newly
            // blocked waypoint. The old isFirst check also accepted hard blocks
            // that appeared midway through an existing route.
            if (next.toBlockPos().equals(robot.blockPosition()) || isSoft(robotLevel(), next.toBlockPos())) {
                setDestination(robot, next.x + 0.5D, next.y + 0.5D, next.z + 0.5D);
                robot.aimItemAt(next.x, next.y, next.z);
            } else {
                path = null;
                stationPlanner = null;
                robot.setDeltaMovement(Vec3.ZERO);
            }
        }
    }

    private long nextRepathTick;

    /** Resume the original path search instead of doing thousands of block reads in one tick. */
    private boolean advanceWorkPath() {
        robot.setDeltaMovement(Vec3.ZERO);
        BlockPos start = robot.blockPosition();
        BlockPos target = new BlockPos(finalX, finalY, finalZ);
        if (start.equals(target)) {
            workPathSearch = null;
            path = new LinkedList<>();
            path.add(new BlockIndex(target));
            return true;
        }
        Level level = robotLevel();
        if (!isSoft(level, target)) { workPathSearch = null; return true; }
        if (workPathSearch == null || !workPathSearch.start.equals(start)) {
            int hardLimit = maxDistance > 0 ? Math.max(1, (int) Math.ceil(maxDistance)) : 256;
            workPathSearch = new WorkPathSearch(start, target, hardLimit);
        }
        if (!workPathSearch.advance(level, WORK_NODES_PER_TICK)) return false;
        path = workPathSearch.result;
        workPathSearch = null;
        return true;
    }

    private static final class WorkPathSearch {
        final BlockPos start, target;
        final long hardLimitSqr;
        final int maxVisited;
        PriorityQueue<PathNode> open;
        Map<BlockPos, BlockPos> parent;
        Map<BlockPos, Integer> bestCost;
        Set<BlockPos> closed;
        RobotStationPathPlanner.AxisProbe direct;
        LinkedList<BlockIndex> result;
        long sequence;

        WorkPathSearch(BlockPos start, BlockPos target, int hardLimit) {
            this.start = start.immutable();
            this.target = target.immutable();
            hardLimitSqr = (long) hardLimit * hardLimit;
            maxVisited = (int) Math.min(8192L, Math.max(512L, (long) hardLimit * 8L));
            direct = new RobotStationPathPlanner.AxisProbe(start, target);
        }

        boolean advance(Level level, int budget) {
            if (direct != null) {
                budget = direct.advance(level, budget);
                if (!direct.done) return false;
                result = direct.path;
                direct = null;
                if (result != null) return true;
            }
            // The common open-air route does not need any A* collections.
            if (budget <= 0) return false;
            if (open == null) {
                open = new PriorityQueue<>((a, b) -> {
                    int score = Double.compare(a.score(), b.score());
                    return score != 0 ? score : Long.compare(a.sequence(), b.sequence());
                });
                parent = new HashMap<>();
                bestCost = new HashMap<>();
                closed = new HashSet<>();
                bestCost.put(start, 0);
                open.add(new PathNode(start, heuristic(start, target), sequence++));
            }
            while (budget-- > 0 && !open.isEmpty() && closed.size() < maxVisited) {
                PathNode node = open.poll();
                BlockPos current = node.pos();
                if (!closed.add(current)) continue;
                if (current.equals(target)) { result = reconstruct(start, target, parent); return true; }
                int currentCost = bestCost.getOrDefault(current, Integer.MAX_VALUE);
                int newCost = currentCost + 1;
                for (Direction dir : DIRECTIONS) {
                    BlockPos next = current.relative(dir);
                    if (closed.contains(next) || distanceSqr(next, start) > hardLimitSqr) continue;
                    if (newCost >= bestCost.getOrDefault(next, Integer.MAX_VALUE) || !isSoft(level, next)) continue;
                    bestCost.put(next, newCost);
                    parent.put(next, current);
                    open.add(new PathNode(next, newCost + heuristic(next, target), sequence++));
                }
            }
            return open.isEmpty() || closed.size() >= maxVisited;
        }
    }

    private static LinkedList<BlockIndex> reconstruct(BlockPos start, BlockPos target, Map<BlockPos, BlockPos> parent) {
        List<BlockPos> reversed = new ArrayList<>();
        BlockPos cur = target;
        while (cur != null && !cur.equals(start)) {
            reversed.add(cur);
            cur = parent.get(cur);
        }
        Collections.reverse(reversed);
        LinkedList<BlockIndex> out = new LinkedList<>();
        for (BlockPos pos : reversed) out.add(new BlockIndex(pos));
        return out;
    }

    private static double heuristic(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) + Math.abs(a.getY() - b.getY()) + Math.abs(a.getZ() - b.getZ());
    }

    private record PathNode(BlockPos pos, double score, long sequence) { }

    // The old family includes both 1.19.2 (field) and 1.20.1 (method).
    private Level robotLevel() {
        return RobotWorldAccess.robotLevel(robot);
    }

    @Override
    public void end() {
        robot.setDeltaMovement(Vec3.ZERO);
        stationPlanner = null;
        workPathSearch = null;
    }

    @Override
    public boolean canLoadFromNBT() {
        return true;
    }

    @Override
    public void writeSelfToNBT(CompoundTag nbt) {
        nbt.putInt("finalX", finalX);
        nbt.putInt("finalY", finalY);
        nbt.putInt("finalZ", finalZ);
        nbt.putDouble("maxDistance", maxDistance);
        nbt.putBoolean("stationReturn", stationReturn);
        if (stationReturn) {
            nbt.putInt("returnStationX", returnStationX);
            nbt.putInt("returnStationY", returnStationY);
            nbt.putInt("returnStationZ", returnStationZ);
        }
    }

    @Override
    public void loadSelfFromNBT(CompoundTag nbt) {
        finalX = nbt.getInt("finalX");
        finalY = nbt.getInt("finalY");
        finalZ = nbt.getInt("finalZ");
        maxDistance = nbt.getDouble("maxDistance");
        stationReturn = nbt.getBoolean("stationReturn");
        if (stationReturn) {
            returnStationX = nbt.getInt("returnStationX");
            returnStationY = nbt.getInt("returnStationY");
            returnStationZ = nbt.getInt("returnStationZ");
        }
        stationPlanner = null; // Rebuild the transient search after a reload.
        workPathSearch = null;
        loadedFromNBT = true;
    }
}
