package buildcraft.robotics.ai;

import buildcraft.robotics.internal.legacy.boards.RedstoneBoardRobot;
import buildcraft.lib.balance.BalanceConfig;
import buildcraft.robotics.internal.api2.ApiTaskAI;
import buildcraft.robotics.internal.legacy.robots.RobotManager;
import buildcraft.robotics.RobotTrace;
import buildcraft.robotics.scheduler.RobotProcessorWorkScheduler;
import buildcraft.robotics.statements.ActionStationForbidRobot;
import net.minecraft.nbt.CompoundTag;
import buildcraft.robotics.internal.legacy.robots.AIRobot;
import buildcraft.robotics.internal.legacy.robots.DockingStation;
import buildcraft.robotics.internal.legacy.robots.EntityRobotBase;
import net.minecraft.core.Direction;

/** Main robotics AI loop matching BuildCraft 7.1.x behavior. */
public class AIRobotMain extends AIRobot {
    private static double moveSpeedPerTickBalance() { return BalanceConfig.robot("general", "movement_blocks_per_tick", 0.15); }

    private AIRobot overridingAI;
    private int rechargeCooldown;
    /** Cache a short-lived estimate. Registry station iteration is not free when
     * dozens of robots tick on the same server; never search all docks per tick. */
    private int chargeRouteRefreshTicks;
    private int chargedReturnThreshold = BalanceConfig.robotSafetyEnergy();

    public AIRobotMain(EntityRobotBase robot) {
        super(robot);
    }

    @Override
    public int getEnergyCost() {
        return 0;
    }

    @Override
    public void preempt(AIRobot ai) {
        // Lost-home recovery is a separate emergency: a missing station must be resolved before work/recharge.
        if (ai instanceof AIRobotReturnToLostStation) {
            return;
        }

        int energy = robot.getEnergy();
        DockingStation docked = robot.getDockingStation();
        boolean dockedAtCharger = docked != null && docked.providesPower();
        DockingStation home = robot.getLinkedStation();

        // A home station is not necessarily a charging station. The old low-energy return sent robots home
        // unconditionally, even when the nearby powered station was somewhere else. Such robots reached AIRobotSleep
        // and could never reach SAFETY_ENERGY or respond to Wake Up. Retain the early-return energy reserve, but let
        // AIRobotRecharge locate the nearest *powered* station, just as original BuildCraft did.
        // A prepared ore job can require more energy than the ordinary
        // return-only reserve. Recharge BEFORE starting it, not mid-break.
        // Never overrule explicit Gate control or a currently executing break.
        boolean workRecharge = overridingAI == null && !dockedAtCharger
                && (ai == robot.getBoard() || ai instanceof AIRobotSleep
                        || ai instanceof AIRobotGotoSleep || ai instanceof AIRobotSearchAndGotoBlock
                        || ai instanceof AIRobotSearchNearestBlock)
                && RobotProcessorWorkScheduler.shouldRechargeBeforeWork(robot);
        boolean needsRecharge = energy < BalanceConfig.robotSafetyEnergy()
                || energy <= getNearestChargerReturnThreshold() || workRecharge;

        if (ai instanceof AIRobotGotoSleep || ai instanceof AIRobotSleep) {
            // Older saves may already contain the non-charging sleep/return path. A robot sleeping at a powered dock
            // should stay there until charged; a robot stranded at an unpowered dock must search for a charger.
            // Keep a zero-energy emergency return to a powered home in progress, as in the previous safety fix.
            if (!dockedAtCharger && needsRecharge
                    && !(ai instanceof AIRobotGotoSleep && energy <= EntityRobotBase.SHUTDOWN_ENERGY
                         && home != null && home.providesPower())) {
                overridingAI = null;
                startDelegateAI(energy <= EntityRobotBase.SHUTDOWN_ENERGY
                        ? new AIRobotShutdown(robot) : new AIRobotRecharge(robot));
            }
            return;
        }

        if (energy <= EntityRobotBase.SHUTDOWN_ENERGY && !dockedAtCharger) {
            if (!(ai instanceof AIRobotShutdown)) {
                startDelegateAI(new AIRobotShutdown(robot));
            }
        } else if (needsRecharge) {
            if (!(ai instanceof AIRobotRecharge) && !(ai instanceof AIRobotShutdown)) {
                if (rechargeCooldown-- <= 0) {
                    // Recharge is an abort, not a pause: do not resume stale gate/board work before charging.
                    overridingAI = null;
                    startDelegateAI(new AIRobotRecharge(robot));
                }
            }
        } else if (!(ai instanceof AIRobotRecharge)) {
            if (overridingAI != null && ai != overridingAI) {
                startDelegateAI(overridingAI);
            }
        }
    }

    private int getReturnEnergyThreshold(DockingStation station) {
        Direction side = station.side();
        int dx = side == null ? 0 : side.getStepX();
        int dy = side == null ? 0 : side.getStepY();
        int dz = side == null ? 0 : side.getStepZ();

        double targetX = station.x() + 0.5D + dx * 0.5D;
        double targetY = station.y() + 0.5D + dy * 0.5D;
        double targetZ = station.z() + 0.5D + dz * 0.5D;
        double pathBlocks = Math.abs(robot.getX() - targetX)
                + Math.abs(robot.getY() - targetY)
                + Math.abs(robot.getZ() - targetZ);

        String key = robot.getBoard() == null ? "empty" : robot.getBoard().getNBTHandler().getID();
        double speed = moveSpeedPerTickBalance() * BalanceConfig.robot(key, "movement_speed_multiplier", 1);
        long movementTicks = (long) Math.ceil(pathBlocks / speed);
        long estimatedMovement = movementTicks * BalanceConfig.robotMovementCost(key);
        long withMargin = estimatedMovement + estimatedMovement / 2L + 100L * BalanceConfig.robotInt("general", "return_reserve_mj", 20);
        long threshold = Math.max(BalanceConfig.robotSafetyEnergy(), withMargin);
        return (int) Math.min(robot.getBattery().getCapacity() - 1L, threshold);
    }

    /**
     * Estimate the energy required to return to an AVAILABLE powered dock,
     * rather than only the robot's home. In particular, a home station that
     * cannot charge must not suppress an early return to a remote charger.
     *
     * This calculation is advisory: AIRobotRecharge still performs the real
     * station/permission/occupancy checks and pathfinding on its own. No chunk
     * is loaded to evaluate a potential charger.
     */
    private int getNearestChargerReturnThreshold() {
        if (--chargeRouteRefreshTicks > 0) return chargedReturnThreshold;
        chargeRouteRefreshTicks = 20;
        int freeThreshold = Integer.MAX_VALUE;
        int occupiedThreshold = Integer.MAX_VALUE;
        DockingStation home = robot.getLinkedStation();
        if (home != null && home.providesPower() && home.isInitialized()
                && !ActionStationForbidRobot.isForbidden(home, robot)) {
            int threshold = getReturnEnergyThreshold(home);
            if (!home.isTaken() || home.robotIdTaking() == robot.getRobotId()) {
                freeThreshold = threshold;
            } else {
                occupiedThreshold = threshold;
            }
        }
        if (robot.getRegistry() != null) {
            for (DockingStation station : robot.getRegistry().getStations()) {
                if (station == null || !station.isInitialized() || !station.providesPower()
                        || ActionStationForbidRobot.isForbidden(station, robot)) continue;
                int threshold = getReturnEnergyThreshold(station);
                if (!station.isTaken() || station.robotIdTaking() == robot.getRobotId()) {
                    freeThreshold = Math.min(freeThreshold, threshold);
                } else {
                    occupiedThreshold = Math.min(occupiedThreshold, threshold);
                }
            }
        }
        // The robot must have enough energy for a currently free charger. If
        // all chargers are occupied, estimate the closest waiting destination;
        // the station AI will wait without spending its emergency energy.
        int estimate = freeThreshold != Integer.MAX_VALUE ? freeThreshold : occupiedThreshold;
        chargedReturnThreshold = estimate == Integer.MAX_VALUE
                ? BalanceConfig.robotSafetyEnergy() : estimate;
        return chargedReturnThreshold;
    }

    @Override
    public void update() {
        RedstoneBoardRobot board = robot.getBoard();
        if (board != null) {
            AIRobot next = board.createWorkAI();
            if (next != null) startDelegateAI(next);
        }
    }

    @Override
    public void delegateAIEnded(AIRobot ai) {
        if (ai instanceof AIRobotRecharge && !ai.success()) {
            rechargeCooldown = BalanceConfig.robotInt("general", "recharge_retry_ticks", 120);
        }
        if (ai == overridingAI) {
            overridingAI = null;
        }
    }

    public void setOverridingAI(AIRobot ai) {
        if (ai instanceof AIRobotGoAndLinkToDock requested) {
            AIRobot current = overridingAI != null ? overridingAI : getDelegateAI();
            if (current instanceof AIRobotGoAndLinkToDock existing && existing.sameDestination(requested)) {
                existing.refreshGateSignal();
                if (RobotTrace.enabled() && !existing.isHoldingAtStation()) RobotTrace.event(robot, "GATE_COMMAND_UNCHANGED",
                        "active=%s requested=%s", RobotTrace.name(current), RobotTrace.name(ai));
                return;
            }
        }
        if (RobotTrace.enabled()) RobotTrace.event(robot, "GATE_COMMAND",
                "old=%s new=%s", RobotTrace.name(overridingAI), RobotTrace.name(ai));
        if (overridingAI != null && overridingAI != ai && overridingAI != getDelegateAI()) {
            overridingAI.abort();
        }
        overridingAI = ai;
    }

    public AIRobot getOverridingAI() {
        return overridingAI;
    }

    @Override
    public void writeSelfToNBT(CompoundTag nbt) {
        if (overridingAI instanceof ApiTaskAI && overridingAI != getDelegateAI()) {
            CompoundTag pending = new CompoundTag();
            overridingAI.writeToNBT(pending);
            nbt.put("queuedApiTask", pending);
        }
    }

    @Override
    public void loadSelfFromNBT(CompoundTag nbt) {
        overridingAI = null;
        if (nbt.get("queuedApiTask") instanceof CompoundTag queued) {
            AIRobot loaded = AIRobot.loadAI(queued, robot);
            if (loaded instanceof ApiTaskAI) overridingAI = loaded;
        }
    }

    @Override
    public boolean canLoadFromNBT() {
        return true;
    }
}
