package buildcraft.transport.pipe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import buildcraft.gametest.PipeGameTestSupport;
import buildcraft.lib.BCLib;
import buildcraft.transport.BCTransportPipes;
import buildcraft.transport.internal.pipe.IPipeHolder.PipeMessageReceiver;
import buildcraft.transport.tile.TilePipeHolder;

/** Regression coverage for topology invalidation and connection-state packets. */
@GameTestHolder(BCLib.MODID)
@PrefixGameTestTemplate(false)
public final class PipeTopologySettleGameTests {
    private static final Field UPDATE_MARKED = field(Pipe.class, "updateMarked");
    private static final Field NETWORK_UPDATES = field(TilePipeHolder.class, "networkUpdates");
    private static final Method UPDATE_CONNECTIONS;

    static {
        try {
            UPDATE_CONNECTIONS = Pipe.class.getDeclaredMethod("updateConnections");
            UPDATE_CONNECTIONS.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private PipeTopologySettleGameTests() {}

    @GameTest(templateNamespace = BCLib.MODID, template = PipeGameTestSupport.LARGE_EMPTY_TEMPLATE, timeoutTicks = 60)
    public static void settledPipeRowIsNotRescannedWhenANeighbourSaves(GameTestHelper helper) {
        TilePipeHolder[] row = new TilePipeHolder[7];
        for (int x = 0; x < row.length; x++) {
            row[x] = PipeGameTestSupport.placePipe(helper, new BlockPos(x, 1, 3), BCTransportPipes.diamondPower);
        }
        int[] marked = { 0, 0 };
        for (int tick = 10; tick < 40; tick++) {
            helper.runAfterDelay(tick, () -> {
                for (TilePipeHolder holder : row) {
                    if (marked(holder)) marked[0]++;
                }
                row[3].setChanged();
                if (marked(row[2]) || marked(row[4])) marked[1]++;
            });
        }
        helper.runAfterDelay(41, () -> {
            for (int x = 0; x + 1 < row.length; x++) {
                require(helper, row[x].getPipe().isConnected(Direction.EAST)
                    && row[x + 1].getPipe().isConnected(Direction.WEST), "broken settled pipe connection");
            }
            require(helper, marked[0] == 0, marked[0] + " settled pipe-ticks were marked for topology rescan");
            require(helper, marked[1] == 0, marked[1] + " neighbour saves marked a pipe for topology rescan");
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = BCLib.MODID, template = PipeGameTestSupport.LARGE_EMPTY_TEMPLATE, timeoutTicks = 50)
    public static void settledPipeStillConnectsAndDisconnects(GameTestHelper helper) {
        TilePipeHolder first = PipeGameTestSupport.placePipe(helper, new BlockPos(2, 1, 3), BCTransportPipes.diamondPower);
        TilePipeHolder[] east = new TilePipeHolder[1];
        TilePipeHolder[] above = new TilePipeHolder[1];
        helper.runAfterDelay(10, () -> {
            east[0] = PipeGameTestSupport.placePipe(helper, new BlockPos(3, 1, 3), BCTransportPipes.diamondPower);
            above[0] = PipeGameTestSupport.placePipe(helper, new BlockPos(2, 2, 3), BCTransportPipes.diamondPower);
        });
        helper.runAfterDelay(15, () -> {
            require(helper, first.getPipe().isConnected(Direction.EAST) && east[0].getPipe().isConnected(Direction.WEST),
                "new horizontal connection was missed");
            require(helper, first.getPipe().isConnected(Direction.UP) && above[0].getPipe().isConnected(Direction.DOWN),
                "new vertical connection was missed");
            helper.setBlock(new BlockPos(3, 1, 3), Blocks.AIR.defaultBlockState());
            helper.setBlock(new BlockPos(2, 2, 3), Blocks.AIR.defaultBlockState());
        });
        helper.runAfterDelay(25, () -> {
            require(helper, !first.getPipe().isConnected(Direction.EAST) && !first.getPipe().isConnected(Direction.UP),
                "removing pipes left stale connections");
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = BCLib.MODID, template = PipeGameTestSupport.LARGE_EMPTY_TEMPLATE, timeoutTicks = 50)
    public static void paintingSettledPipeUpdatesBothSides(GameTestHelper helper) {
        TilePipeHolder centre = PipeGameTestSupport.placePipe(helper, new BlockPos(3, 1, 3), BCTransportPipes.stoneItem);
        TilePipeHolder east = PipeGameTestSupport.placePipe(helper, new BlockPos(4, 1, 3), BCTransportPipes.stoneItem);
        TilePipeHolder above = PipeGameTestSupport.placePipe(helper, new BlockPos(3, 2, 3), BCTransportPipes.stoneItem);
        east.getPipe().setColour(DyeColor.LIME);
        above.getPipe().setColour(DyeColor.LIME);
        helper.runAfterDelay(10, () -> {
            require(helper, centre.getPipe().isConnected(Direction.EAST) && centre.getPipe().isConnected(Direction.UP),
                "uncoloured pipe did not connect");
            centre.getPipe().setColour(DyeColor.PINK);
        });
        helper.runAfterDelay(15, () -> {
            require(helper, !centre.getPipe().isConnected(Direction.EAST) && !east.getPipe().isConnected(Direction.WEST),
                "painting did not disconnect horizontal neighbours");
            require(helper, !centre.getPipe().isConnected(Direction.UP) && !above.getPipe().isConnected(Direction.DOWN),
                "painting did not disconnect vertical neighbours");
            centre.getPipe().setColour(DyeColor.LIME);
        });
        helper.runAfterDelay(25, () -> {
            require(helper, centre.getPipe().isConnected(Direction.EAST) && east.getPipe().isConnected(Direction.WEST)
                && centre.getPipe().isConnected(Direction.UP) && above.getPipe().isConnected(Direction.DOWN),
                "matching colours did not reconnect");
            helper.succeed();
        });
    }

    @GameTest(templateNamespace = BCLib.MODID, template = PipeGameTestSupport.LARGE_EMPTY_TEMPLATE, timeoutTicks = 40)
    public static void unchangedScanDoesNotQueueBehaviourPacket(GameTestHelper helper) {
        TilePipeHolder holder = PipeGameTestSupport.placePipe(helper, new BlockPos(3, 1, 3), BCTransportPipes.stoneItem);
        helper.runAfterDelay(10, () -> {
            require(helper, !behaviourQueued(holder), "isolated pipe did not finish its initial sync");
            holder.getPipe().markForUpdate();
            scan(holder);
            require(helper, !behaviourQueued(holder), "unchanged scan queued a behaviour packet");
            holder.getPipe().setColour(DyeColor.LIME);
            scan(holder);
            require(helper, behaviourQueued(holder), "colour change without a topology change was not synced");
        });
        helper.runAfterDelay(15, () -> {
            require(helper, !behaviourQueued(holder), "colour sync did not finish");
            holder.getPipe().markForUpdate();
            scan(holder);
            require(helper, !behaviourQueued(holder), "unchanged post-colour scan queued a packet");
            helper.succeed();
        });
    }

    private static Field field(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static boolean marked(TilePipeHolder holder) {
        try {
            return UPDATE_MARKED.getBoolean(holder.getPipe());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean behaviourQueued(TilePipeHolder holder) {
        try {
            return ((Set<?>) NETWORK_UPDATES.get(holder)).contains(PipeMessageReceiver.BEHAVIOUR);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void scan(TilePipeHolder holder) {
        try {
            UPDATE_CONNECTIONS.invoke(holder.getPipe());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) helper.fail(message);
    }
}
