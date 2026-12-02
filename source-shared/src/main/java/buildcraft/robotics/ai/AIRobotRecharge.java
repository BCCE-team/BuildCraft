package buildcraft.robotics.ai;

import buildcraft.lib.balance.BalanceConfig;

import buildcraft.robotics.internal.legacy.robots.AIRobot;
import buildcraft.robotics.internal.legacy.robots.DockingStation;
import buildcraft.robotics.internal.legacy.robots.EntityRobotBase;
import buildcraft.robotics.IStationFilter;
import net.minecraft.world.phys.Vec3;

public class AIRobotRecharge extends AIRobot {
    public AIRobotRecharge(EntityRobotBase robot) {
        super(robot);
    }

    @Override
    public void start() {
        robot.getRegistry().releaseResources(robot);
        robot.setDeltaMovement(Vec3.ZERO);

        startDelegateAI(new AIRobotSearchAndGotoStation(robot, new IStationFilter() {
            @Override
            public boolean matches(DockingStation station) {
                return station.providesPower();
            }
            @Override
            public boolean prefersProcessorLinkedStations() { return true; }
        }, null));
    }

    @Override
    public void end() {
        AIRobotSearchStation.cancelChargingWait(robot);
    }

    @Override
    public void onUnload() {
        AIRobotSearchStation.cancelChargingWait(robot);
        super.onUnload();
    }

    @Override
    public int getEnergyCost() {
        return 0;
    }

    @Override
    public void update() {
        if (robot.getEnergy() >= robot.getBattery().getCapacity() - BalanceConfig.robotRechargeMargin((int) robot.getBattery().getCapacity())) {
            terminate();
        }
    }

    @Override
    public void delegateAIEnded(AIRobot ai) {
        if (ai instanceof AIRobotSearchAndGotoStation && !ai.success()) {
            setSuccess(false);
            terminate();
        }
    }
}
