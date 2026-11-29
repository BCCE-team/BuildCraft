package buildcraft.robotics.internal.api2;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Optional;
import buildcraft.api.v2.BuildCraftApi;
import buildcraft.api.v2.BuildCraftRegistries;
import buildcraft.api.v2.robot.RobotResource;
import buildcraft.api.v2.robot.RobotResourceLease;
import buildcraft.api.v2.robot.RobotResourceType;
import buildcraft.api.v2.robot.RobotEventContext;
import buildcraft.api.v2.robot.RobotEventDecision;
import buildcraft.api.v2.robot.RobotEventListener;
import net.minecraft.world.level.Level;

/** Shared API resource lease validation and deterministic event dispatch. */
final class RobotResourceAcquisition {
    private RobotResourceAcquisition() {}

    static <R extends RobotResource> Optional<RobotResourceLease> acquireRegistered(
        RobotResourceType<R> type, Level level, long robotId, RobotResource resource, long amount
    ) {
        if (amount <= 0 || !type.resourceType().isInstance(resource)) return Optional.empty();
        try {
            Optional<RobotResourceLease> acquired = type.acquirer().acquire(
                level, robotId, type.resourceType().cast(resource), amount);
            if (acquired == null || acquired.isEmpty()) return Optional.empty();
            RobotResourceLease lease = acquired.get();
            if (lease != null && lease.active() && lease.robotId() == robotId
                    && lease.amount() > 0 && lease.amount() <= amount
                    && resource.typeId().equals(lease.resource().typeId())) return acquired;
            if (lease != null) lease.close();
        } catch (RuntimeException error) {
            buildcraft.lib.internal.debug.BCLog.logger.warn("Robot resource acquisition failed: " + type.id(), error);
        }
        return Optional.empty();
    }

    static RobotEventDecision evaluateEvent(RobotEventContext context) {
        RobotEventDecision decision = RobotEventDecision.PASS;
        var entries = new ArrayList<>(BuildCraftApi.registry(BuildCraftRegistries.ROBOT_EVENT_LISTENERS).entries());
        entries.sort(Comparator.comparing(entry -> entry.id().toString()));
        for (var entry : entries) {
            RobotEventListener listener = entry.value();
            try {
                RobotEventDecision next = listener.onRobotEvent(context);
                if (next != null) decision = decision.merge(next);
            } catch (RuntimeException error) {
                buildcraft.lib.internal.debug.BCLog.logger.warn("Robot event listener failed: " + entry.id(), error);
            }
            if (decision.isTerminal()) break;
        }
        return decision;
    }
}
