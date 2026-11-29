package buildcraft.robotics.boards;

import buildcraft.robotics.internal.RobotBlockTargetReader;

import buildcraft.robotics.internal.RobotBlockTarget;

import java.util.ArrayList;
import java.util.List;

import buildcraft.robotics.internal.legacy.boards.RedstoneBoardRobot;
import buildcraft.lib.internal.core.BlockIndex;
import buildcraft.robotics.internal.legacy.robots.AIRobot;
import buildcraft.robotics.internal.legacy.robots.EntityRobotBase;
import buildcraft.robotics.internal.legacy.robots.ResourceIdBlock;
import buildcraft.robotics.ai.AIRobotGotoSleep;
import buildcraft.robotics.scheduler.RobotProcessorWorkScheduler;
import buildcraft.robotics.scheduler.ProcessorCandidateBoard;
import buildcraft.robotics.ai.AIRobotSearchAndGotoBlock;
import buildcraft.robotics.statements.ActionRobotFilter;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.Level;

public abstract class BoardRobotGenericSearchBlock extends RedstoneBoardRobot implements ProcessorCandidateBoard {
    private BlockIndex blockFound;
    private final List<Block> blockFilter = new ArrayList<>();

    public BoardRobotGenericSearchBlock(EntityRobotBase robot) {
        super(robot);
    }

    @Override
    public final String processorWorkCategory() { return getNBTHandler().getID(); }

    @Override
    public final boolean processorSupportsQueue() { return true; }

    @Override
    public boolean processorScanCandidate(Level level, BlockPos pos) {
        return isExpectedBlock(level, pos);
    }

    @Override
    public final boolean processorTargetEligible(Level level, BlockPos pos) {
        return isEligibleForProcessorTarget(level, pos);
    }

    @Override
    public final boolean processorAcceptsHints() { return acceptsProcessorCandidateHints(); }

    /** Must be safe to call from search code and avoid causing chunk loads. */
    public abstract boolean isExpectedBlock(Level level, BlockPos pos);

    /**
     * Only workers opting in (currently Miner) rank targets by shortest
     * obstacle-aware path. Other boards retain their original search behavior.
     */
    protected boolean prioritizeShortestPath() {
        return false;
    }

    /**
     * Check the final candidate against this robot's board, tool and gate filter.
     * The shared scanner only finds opportunities; this method retains ownership
     * of the profession-specific validation. The existing AI rechecks on use.
     */
    public final boolean isEligibleForProcessorTarget(Level level, BlockPos pos) {
        if (!level.isLoaded(pos) || !isExpectedBlock(level, pos)) return false;
        updateFilter();
        return matchesGateFilter(level, pos);
    }

    /** Preserve the exact shortest-reachable-route semantics of specialized miners. */
    public final boolean acceptsProcessorCandidateHints() {
        return !prioritizeShortestPath();
    }

    @Override
    public void update() {
        updateFilter();
        startDelegateAI(new AIRobotSearchAndGotoBlock(robot, false, (level, pos) -> {
            if (!isExpectedBlock(level, pos)
                    || !RobotProcessorWorkScheduler.allowsRobotTarget(robot, pos)) {
                return false;
            }
            if (robot.getRegistry() != null && robot.getRegistry().isTaken(new ResourceIdBlock(pos))) {
                return false;
            }
            return matchesGateFilter(level, pos);
        }, 0, prioritizeShortestPath()));
    }

    @Override
    public void delegateAIEnded(AIRobot ai) {
        if (ai instanceof AIRobotSearchAndGotoBlock search) {
            if (search.success()) {
                blockFound = search.getBlockFound();
            } else {
                startDelegateAI(new AIRobotGotoSleep(robot));
            }
        }
    }

    @Override
    public void end() {
        releaseBlockFound(true);
    }

    protected BlockIndex blockFound() {
        return blockFound;
    }

    protected void releaseBlockFound(boolean success) {
        if (blockFound != null) {
            if (robot.getRegistry() != null) {
                robot.getRegistry().release(new ResourceIdBlock(blockFound));
            }
            blockFound = null;
        }
    }

    public final void updateFilter() {
        blockFilter.clear();
        if (robot.getLinkedStation() == null) {
            return;
        }

        for (ItemStack stack : ActionRobotFilter.getGateFilterStacks(robot.getLinkedStation())) {
            if (stack.getItem() instanceof BlockItem blockItem) {
                blockFilter.add(blockItem.getBlock());
            }
        }
    }

    protected boolean matchesGateFilter(Level level, BlockPos pos) {
        return blockFilter.isEmpty() || blockFilter.contains(level.getBlockState(pos).getBlock());
    }

    @Override
    public void writeSelfToNBT(CompoundTag nbt) {
        RobotBlockTarget.write(nbt, "indexStored", blockFound);
    }

    @Override
    public void loadSelfFromNBT(CompoundTag nbt) {
        if (nbt.contains("indexStored")) {
            blockFound = RobotBlockTargetReader.read(nbt, "indexStored");
        }
    }
}
