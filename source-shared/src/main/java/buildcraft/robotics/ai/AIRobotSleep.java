package buildcraft.robotics.ai;

import buildcraft.lib.balance.BalanceConfig;

import buildcraft.robotics.internal.legacy.robots.AIRobot;
import buildcraft.robotics.internal.legacy.robots.DockingStation;
import buildcraft.robotics.internal.legacy.robots.EntityRobotBase;
import buildcraft.lib.internal.statement.StatementSlot;
import buildcraft.robotics.statements.ActionRobotWakeUp;
import buildcraft.robotics.scheduler.RobotProcessorWorkScheduler;
import buildcraft.robotics.scheduler.RobotCombatTargetScheduler;
import buildcraft.robotics.scheduler.RobotAreaActionScheduler;
import net.minecraft.nbt.CompoundTag;

public class AIRobotSleep extends AIRobot {
    private static int sleepingTimeBalance() { return BalanceConfig.robotInt("general", "sleep_ticks", 600); }
    private int sleptTime;

    public AIRobotSleep(EntityRobotBase robot) {
        super(robot);
    }

    @Override
    public void preempt(AIRobot ai) {
        // A wake-up signal must not bounce a discharged robot back into work. Stay parked until the station has
        // restored the normal safety reserve.
        if (robot.getEnergy() < BalanceConfig.robotSafetyEnergy()) {
            return;
        }

        // A charging station may be a temporary dock, not the robot's original linked/home station. In that case
        // checking only the home gate makes an active Wake Up on the charger ineffective even after charging.
        DockingStation docked = robot.getDockingStation();
        DockingStation home = robot.getLinkedStation();
        if (hasWakeUpAction(docked) || (docked != home && hasWakeUpAction(home))) {
            terminate();
        }
    }

    private static boolean hasWakeUpAction(DockingStation station) {
        if (station == null) {
            return false;
        }
        for (StatementSlot slot : station.getActiveActions()) {
            if (slot.statement instanceof ActionRobotWakeUp) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void update() {
        if (robot.getEnergy() < BalanceConfig.robotSafetyEnergy()) {
            sleptTime = 0;
            return;
        }

        sleptTime++;
        // Idle work can be discovered after the robot last searched. Do not
        // require a gate pulse or a 30-second sleep timer to notice it.
        if (sleptTime % 20 == 0 && (RobotProcessorWorkScheduler.hasAvailableWorkForSleepingRobot(robot)
                || RobotProcessorWorkScheduler.hasAvailableBuilderSource(robot)
                || RobotCombatTargetScheduler.hasAvailableTarget(robot)
                || RobotAreaActionScheduler.hasAvailableTarget(robot))) {
            terminate();
            return;
        }
        if (sleptTime > sleepingTimeBalance()) {
            terminate();
        }
    }

    @Override
    public int getEnergyCost() {
        if (robot.getEnergy() < BalanceConfig.robotSafetyEnergy()) {
            return 0;
        }
        return sleptTime % BalanceConfig.robotInt("general", "sleep_energy_interval_ticks", 10) == 0 ? BalanceConfig.robotCost("sleep_mj_per_tick", 1) : 0;
    }

    @Override
    public boolean canLoadFromNBT() {
        return true;
    }

    @Override
    public void writeSelfToNBT(CompoundTag nbt) {
        nbt.putInt("sleptTime", sleptTime);
    }

    @Override
    public void loadSelfFromNBT(CompoundTag nbt) {
        sleptTime = nbt.getInt("sleptTime");
    }
}
