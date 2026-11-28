package buildcraft.lib.client.render.compat;

import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import buildcraft.lib.client.render.laser.LegacyLaserBlockEntityRenderer;

/** 1.21.1 invokes the immediate block entity renderer directly. */
public interface LegacyBlockEntityRenderer<T extends BlockEntity> extends BlockEntityRenderer<T> {
    @Override default boolean shouldRenderOffScreen(T tile) {
        return this instanceof LegacyLaserBlockEntityRenderer<?>;
    }
    default AABB getRenderBoundingBox(T tile) { return new AABB(tile.getBlockPos()); }
}
