package buildcraft.fabric;
import buildcraft.builders.BCBuildersBlocks;
import buildcraft.core.BCCoreBlocks;
import buildcraft.factory.BCFactoryBlocks;
import buildcraft.silicon.BCSiliconBlocks;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.minecraft.client.renderer.RenderType;
final class FabricBlockTransparency {
    private FabricBlockTransparency() {}
    static void register() {
        BlockRenderLayerMap.INSTANCE.putBlocks(RenderType.cutout(), BCBuildersBlocks.FRAME.get(), BCBuildersBlocks.CONSTRUCTION_MARKER.get(),
            BCCoreBlocks.MARKER_PATH.get(), BCCoreBlocks.MARKER_VOLUME.get(),
            BCFactoryBlocks.TANK_BLOCK.get(), BCFactoryBlocks.CHUTE_BLOCK.get(), BCFactoryBlocks.DISTILLER_BLOCK.get());
        BlockRenderLayerMap.INSTANCE.putBlocks(RenderType.translucent(), BCFactoryBlocks.HEATEXCHANGE_BLOCK.get(), BCSiliconBlocks.PROGRAMMING_TABLE_BLOCK.get());
    }
}
