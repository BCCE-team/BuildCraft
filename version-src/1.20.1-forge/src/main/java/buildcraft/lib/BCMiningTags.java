package buildcraft.lib;

import buildcraft.builders.BCBuildersBlocks;
import buildcraft.core.BCCoreBlocks;
import buildcraft.energy.BCEnergyBlocks;
import buildcraft.factory.BCFactoryBlocks;
import buildcraft.robotics.BCRoboticsBlocks;
import buildcraft.silicon.BCSiliconBlocks;
import buildcraft.transport.BCTransportBlocks;
import net.minecraft.world.level.block.Block;

/** Datagen counterpart of the shipped minecraft:mineable/pickaxe tag. */
final class BCMiningTags {
    private BCMiningTags() {}

    static Block[] pickaxeBlocks() {
        return new Block[] {
            BCBuildersBlocks.FILLER.get(),
            BCBuildersBlocks.BUILDER.get(),
            BCBuildersBlocks.ARCHITECT.get(),
            BCBuildersBlocks.LIBRARY.get(),
            BCBuildersBlocks.REPLACER.get(),
            BCBuildersBlocks.QUARRY.get(),
            BCCoreBlocks.ENGINE_BC8.get(),
            BCFactoryBlocks.PUMP_BLOCK.get(),
            BCFactoryBlocks.CHUTE_BLOCK.get(),
            BCFactoryBlocks.FLOOD_GATE_BLOCK.get(),
            BCFactoryBlocks.MINING_WELL_BLOCK.get(),
            BCFactoryBlocks.DISTILLER_BLOCK.get(),
            BCFactoryBlocks.HEATEXCHANGE_BLOCK.get(),
            BCFactoryBlocks.AUTO_BENCH_BLOCK.get(),
            BCSiliconBlocks.LASER_BLOCK.get(),
            BCSiliconBlocks.ASSEMBLY_TABLE_BLOCK.get(),
            BCSiliconBlocks.CHARGING_TABLE_BLOCK.get(),
            BCSiliconBlocks.INTERGRATION_TABLE_BLOCK.get(),
            BCSiliconBlocks.ADVANCED_CRAFTING_TABLE_BLOCK.get(),
            BCSiliconBlocks.PROGRAMMING_TABLE_BLOCK.get(),
            BCTransportBlocks.filterBuffer.get(),
            BCTransportBlocks.pipeHolder.get(),
            BCBuildersBlocks.FRAME.get(),
            BCCoreBlocks.MARKER_PATH.get(),
            BCCoreBlocks.MARKER_VOLUME.get(),
            BCRoboticsBlocks.ZONE_PLANNER.get(),
            BCRoboticsBlocks.REQUESTER.get(),
            BCRoboticsBlocks.ROBOT_PROCESSOR.get(),
            BCEnergyBlocks.DYNAMO_MJ.get(),
            BCEnergyBlocks.CREATE_MOTOR.get(),
            BCBuildersBlocks.CONSTRUCTION_MARKER.get()
        };
    }
}
