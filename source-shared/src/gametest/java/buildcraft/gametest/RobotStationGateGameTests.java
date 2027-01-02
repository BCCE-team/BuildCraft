package buildcraft.gametest;

import buildcraft.api.v2.fluid.FluidVariant;
import buildcraft.api.v2.fluid.FluidVolume;
import buildcraft.core.BCCoreStatements;
import buildcraft.core.statements.StatementParameterItemStackExact;
import buildcraft.factory.BCFactoryBlocks;
import buildcraft.lib.fluid.FuelApiBridge;
import buildcraft.lib.internal.statement.IActionInternal;
import buildcraft.lib.internal.statement.StatementMouseClick;
import buildcraft.lib.statement.ActionWrapper;
import buildcraft.lib.statement.TriggerWrapper;
import buildcraft.robotics.BCRoboticsBoards;
import buildcraft.robotics.BCRoboticsPlugs;
import buildcraft.robotics.BCRoboticsStatements;
import buildcraft.robotics.ai.AIRobotLoad;
import buildcraft.robotics.ai.AIRobotUnload;
import buildcraft.robotics.ai.AIRobotUnloadFluids;
import buildcraft.robotics.entity.EntityRobot;
import buildcraft.robotics.internal.legacy.robots.DockingStation;
import buildcraft.robotics.plug.RobotStationPluggable;
import buildcraft.silicon.BCSiliconPlugs;
import buildcraft.silicon.gate.EnumGateLogic;
import buildcraft.silicon.gate.EnumGateMaterial;
import buildcraft.silicon.gate.EnumGateModifier;
import buildcraft.silicon.gate.GateVariant;
import buildcraft.silicon.plug.PluggableGate;
import buildcraft.transport.BCTransportPipes;
import buildcraft.transport.tile.TilePipeHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

/** Real station attachments, gate selection, gate ticks and robot transfer entry points. */
public final class RobotStationGateGameTests {
    private RobotStationGateGameTests() {}

    public static void pickerRequiresActiveMatchingGate(GameTestHelper helper) {
        TilePipeHolder home = PipeGameTestSupport.placePipe(helper,
                new BlockPos(1, 1, 1), BCTransportPipes.structure);
        TilePipeHolder destination = PipeGameTestSupport.placePipe(helper,
                new BlockPos(3, 1, 3), BCTransportPipes.cobbleItem);
        BlockPos chestPos = new BlockPos(4, 1, 3);
        helper.setBlock(chestPos, Blocks.CHEST.defaultBlockState());
        DockingStation homeDock = dock(home);
        DockingStation targetDock = dock(destination);
        PluggableGate homeGate = gate(home);
        EntityRobot picker = new EntityRobot(helper.getLevel(), BCRoboticsBoards.getByKey("picker"));
        picker.setItem(0, new ItemStack(Items.APPLE, 3));
        require(helper, homeDock != null && targetDock != null, "station placement failed");

        helper.runAfterDelay(8, () -> {
            require(helper, !AIRobotUnload.unload(picker, targetDock, false)
                    && !AIRobotUnload.unload(picker, targetDock, true)
                    && picker.getItem(0).getCount() == 3, "picker unloaded with no gate");
            require(helper, targetDock.getItemOutput().injectItem(new ItemStack(Items.APPLE), true,
                    Direction.UP, null, 0.08D).getCount() == 1, "station endpoint bypassed the missing gate");


            require(helper, !offers(homeGate, BCRoboticsStatements.ACTION_STATION_ACCEPT_ITEMS)
                    && !offers(homeGate, BCRoboticsStatements.ACTION_STATION_REQUEST_ITEMS)
                    && !offers(homeGate, BCRoboticsStatements.ACTION_STATION_ACCEPT_FLUIDS)
                    && !offers(homeGate, BCRoboticsStatements.ACTION_STATION_PROVIDE_ITEMS),
                    "structure station offered transport gate actions");
            PluggableGate targetGate = gate(destination);
            require(helper, offers(targetGate, BCRoboticsStatements.ACTION_STATION_ACCEPT_ITEMS)
                    && offers(targetGate, BCRoboticsStatements.ACTION_STATION_REQUEST_ITEMS)
                    && !offers(targetGate, BCRoboticsStatements.ACTION_STATION_ACCEPT_FLUIDS)
                    && !offers(targetGate, BCRoboticsStatements.ACTION_STATION_PROVIDE_ITEMS),
                    "item pipe offered the wrong gate actions");
            rule(targetGate, BCRoboticsStatements.ACTION_STATION_REQUEST_ITEMS, ItemStack.EMPTY);

            helper.runAfterDelay(5, () -> {
                require(helper, !AIRobotUnload.unload(picker, targetDock, true), "inactive request accepted cargo");
                helper.setBlock(new BlockPos(3, 1, 4), Blocks.REDSTONE_BLOCK.defaultBlockState());

                helper.runAfterDelay(5, () -> {
                    require(helper, !AIRobotUnload.unload(picker, targetDock, true), "empty request accepted all items");
                    rule(targetGate, BCRoboticsStatements.ACTION_STATION_REQUEST_ITEMS, new ItemStack(Items.CARROT));
                    helper.runAfterDelay(5, () -> {
                        require(helper, !AIRobotUnload.unload(picker, targetDock, true), "nonmatching request accepted cargo");
                        rule(targetGate, BCRoboticsStatements.ACTION_STATION_REQUEST_ITEMS, new ItemStack(Items.APPLE));
                        helper.runAfterDelay(5, () -> {
                            require(helper, AIRobotUnload.previewAcceptance(picker, targetDock,
                                    new ItemStack(Items.APPLE), false) == 1, "matching request rejected cargo preview");
                            require(helper, AIRobotUnload.unload(picker, targetDock, true)
                                    && picker.getItem(0).isEmpty(), "active matching request rejected real cargo");
                            // Let the first travelling parcel clear the destination before testing a
                            // different gate action. Otherwise pipe backpressure could mask a filter bug.
                            helper.runAfterDelay(150, () -> {
                                picker.setItem(0, new ItemStack(Items.CARROT, 2));
                                rule(targetGate, BCRoboticsStatements.ACTION_STATION_ACCEPT_ITEMS, new ItemStack(Items.APPLE));
                                helper.runAfterDelay(5, () -> {
                                    require(helper, !AIRobotUnload.unload(picker, targetDock, true), "nonmatching accept filter accepted cargo");
                                    rule(targetGate, BCRoboticsStatements.ACTION_STATION_ACCEPT_ITEMS, new ItemStack(Items.CARROT));
                                    helper.runAfterDelay(5, () -> {
                                        require(helper, AIRobotUnload.unload(picker, targetDock, false)
                                                && picker.getItem(0).getCount() == 2, "active accept preview mutated cargo");
                                        require(helper, AIRobotUnload.unload(picker, targetDock, true)
                                                && picker.getItem(0).isEmpty(), "active matching gate rejected real cargo");
                                        helper.setBlock(new BlockPos(3, 1, 4), Blocks.AIR.defaultBlockState());
                                        helper.runAfterDelay(5, () -> {
                                            picker.setItem(0, new ItemStack(Items.CARROT));
                                            require(helper, !AIRobotUnload.unload(picker, targetDock, true)
                                                    && picker.getItem(0).getCount() == 1, "deactivated gate kept accepting cargo");
                                        });
                                    });
                                });
                            });
                        });
                    });
                });
            });
        });
        helper.runAfterDelay(300, () -> {
            ChestBlockEntity chest = (ChestBlockEntity) GameTestCompat.getBlockEntity(helper, chestPos);
            require(helper, PipeGameTestSupport.countItem(chest, Items.APPLE) == 3
                    && PipeGameTestSupport.countItem(chest, Items.CARROT) == 2,
                    "real robot payload was not delivered exactly once");
            helper.succeed();
        });
    }

    public static void extractionRequiresConnectedInventoryAndActiveProvideGate(GameTestHelper helper) {
        TilePipeHolder pipe = PipeGameTestSupport.placePipe(helper,
                new BlockPos(3, 1, 3), BCTransportPipes.woodItem);
        DockingStation station = dock(pipe);
        PluggableGate gate = gate(pipe);
        EntityRobot robot = new EntityRobot(helper.getLevel(), BCRoboticsBoards.EMPTY);
        BlockPos chestPos = new BlockPos(4, 1, 3);

        helper.runAfterDelay(8, () -> {
            require(helper, !offers(gate, BCRoboticsStatements.ACTION_STATION_PROVIDE_ITEMS),
                    "wooden pipe with no extraction inventory offered Provide items");
            helper.setBlock(chestPos, Blocks.CHEST.defaultBlockState());
            ChestBlockEntity chest = (ChestBlockEntity) GameTestCompat.getBlockEntity(helper, chestPos);
            chest.setItem(0, new ItemStack(Items.APPLE, 4));
            chest.setChanged();
            helper.runAfterDelay(8, () -> {
                require(helper, offers(gate, BCRoboticsStatements.ACTION_STATION_PROVIDE_ITEMS),
                        "connected wooden extraction pipe did not offer Provide items");
                require(helper, !AIRobotLoad.load(robot, station, stack -> true, 1, true)
                        && chest.getItem(0).getCount() == 4, "robot extracted without Provide items");
                rule(gate, BCRoboticsStatements.ACTION_STATION_PROVIDE_ITEMS, new ItemStack(Items.APPLE));
                helper.runAfterDelay(5, () -> {
                    require(helper, !AIRobotLoad.load(robot, station, stack -> true, 1, true),
                            "robot extracted while Provide items was inactive");
                    helper.setBlock(new BlockPos(3, 1, 4), Blocks.REDSTONE_BLOCK.defaultBlockState());
                    helper.runAfterDelay(5, () -> {
                        require(helper, AIRobotLoad.load(robot, station, stack -> true, 1, false)
                                && chest.getItem(0).getCount() == 4, "provide simulation rejected or moved actual cargo");
                        require(helper, AIRobotLoad.load(robot, station, stack -> true, 1, true)
                                && chest.getItem(0).getCount() == 3, "active Provide items failed to load exact cargo");
                        helper.setBlock(new BlockPos(3, 1, 4), Blocks.AIR.defaultBlockState());
                        helper.runAfterDelay(5, () -> {
                            require(helper, !AIRobotLoad.load(robot, station, stack -> true, 1, true)
                                    && chest.getItem(0).getCount() == 3, "deactivated gate kept extracting");
                            helper.succeed();
                        });
                    });
                });
            });
        });
    }

    public static void fluidAcceptanceRequiresActiveGate(GameTestHelper helper) {
        TilePipeHolder pipe = PipeGameTestSupport.placePipe(helper,
                new BlockPos(3, 1, 3), BCTransportPipes.cobbleFluid);
        helper.setBlock(new BlockPos(4, 1, 3), BCFactoryBlocks.TANK_BLOCK.get().defaultBlockState());
        DockingStation station = dock(pipe);
        var water = FuelApiBridge.stackOf(FluidVolume.of(
                FluidVariant.of(ResourceLocation.tryParse("minecraft:water")), 100));
        EntityRobot robot = new EntityRobot(helper.getLevel(), BCRoboticsBoards.EMPTY);

        helper.runAfterDelay(8, () -> {
            require(helper, station.getFluidOutput().fill(water.copy(), false) == 0,
                    "station accepted fluid without gate");
            require(helper, AIRobotUnloadFluids.previewAcceptance(robot, station, water, false) == 0,
                    "robot could select a fluid dock without gate");
            PluggableGate gate = gate(pipe);
            require(helper, offers(gate, BCRoboticsStatements.ACTION_STATION_ACCEPT_FLUIDS)
                    && !offers(gate, BCRoboticsStatements.ACTION_STATION_ACCEPT_ITEMS)
                    && !offers(gate, BCRoboticsStatements.ACTION_STATION_REQUEST_ITEMS)
                    && !offers(gate, BCRoboticsStatements.ACTION_STATION_PROVIDE_ITEMS),
                    "fluid dock offered the wrong gate actions");
            rule(gate, BCRoboticsStatements.ACTION_STATION_ACCEPT_FLUIDS, ItemStack.EMPTY);
            helper.runAfterDelay(5, () -> {
                require(helper, station.getFluidOutput().fill(water.copy(), false) == 0,
                        "inactive fluid gate accepted a transfer");
                helper.setBlock(new BlockPos(3, 1, 4), Blocks.REDSTONE_BLOCK.defaultBlockState());
                helper.runAfterDelay(5, () -> {
                    require(helper, AIRobotUnloadFluids.previewAcceptance(robot, station, water, false) > 0,
                            "active fluid gate rejected robot's acceptance preview");
                    require(helper, station.getFluidOutput().fill(water.copy(), false) > 0,
                            "active fluid gate rejected transfer");
                    helper.setBlock(new BlockPos(3, 1, 4), Blocks.AIR.defaultBlockState());
                    helper.runAfterDelay(5, () -> {
                        require(helper, station.getFluidOutput().fill(water.copy(), true) == 0,
                                "deactivated fluid gate still accepted simulated transfer");
                        helper.succeed();
                    });
                });
            });
        });
    }

    private static DockingStation dock(TilePipeHolder holder) {
        RobotStationPluggable plug = new RobotStationPluggable(BCRoboticsPlugs.robotStation, holder, Direction.UP);
        holder.replacePluggable(Direction.UP, plug);
        return plug.getStation();
    }

    private static PluggableGate gate(TilePipeHolder holder) {
        PluggableGate gate = new PluggableGate(BCSiliconPlugs.gate, holder, Direction.NORTH,
                new GateVariant(EnumGateLogic.OR, EnumGateMaterial.GOLD, EnumGateModifier.DIAMOND));
        holder.replacePluggable(Direction.NORTH, gate);
        return gate;
    }

    private static boolean offers(PluggableGate gate, IActionInternal action) {
        return gate.logic.getAllValidActions().stream().anyMatch(wrapper -> wrapper.getDelegate() == action);
    }

    private static void rule(PluggableGate gate, IActionInternal action, ItemStack filter) {
        gate.logic.statements[0].trigger.set(TriggerWrapper.wrap(BCCoreStatements.TRIGGER_REDSTONE_ACTIVE, null));
        gate.logic.statements[0].action.set(ActionWrapper.wrap(action, null));
        if (!filter.isEmpty()) {
            var parameter = new StatementParameterItemStackExact().onClick(gate.logic,
                    action, filter, new StatementMouseClick(0, false));
            gate.logic.statements[0].action.set(0, parameter);
        }
    }

    private static void require(GameTestHelper helper, boolean ok, String message) {
        if (!ok) helper.fail(message);
    }
}
