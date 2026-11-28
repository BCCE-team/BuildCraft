/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
 */
package buildcraft.builders.client.render;

import com.mojang.blaze3d.vertex.PoseStack;

import buildcraft.builders.snapshot.ITileForSnapshotBuilder;
import buildcraft.builders.snapshot.SnapshotBuilder;
import buildcraft.lib.client.render.laser.LaserRenderer_BC8;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;

import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.Vec3;

/** Native 1.21.1 snapshot item rendering used by builder/filler/construction-marker renderers. */
public final class RenderSnapshotBuilder {
    private RenderSnapshotBuilder() {
    }

    public static <T extends ITileForSnapshotBuilder> void render(
        SnapshotBuilder<T> snapshotBuilder,
        Level world,
        BlockPos tilePos,
        float partialTicks,
        PoseStack matrix,
        MultiBufferSource buffer, ItemRenderer itemRenderer
    ) {
        renderTasks(snapshotBuilder, world, tilePos, partialTicks, matrix, buffer, itemRenderer, false);
    }

    /** Submit BCU-sized construction cubes without affecting Builder or marker rendering. */
    public static <T extends ITileForSnapshotBuilder> void renderFiller(
        SnapshotBuilder<T> snapshotBuilder, Level world, BlockPos tilePos,
        float partialTicks, PoseStack matrix, MultiBufferSource buffer, ItemRenderer itemRenderer
    ) {
        renderTasks(snapshotBuilder, world, tilePos, partialTicks, matrix, buffer, itemRenderer, true);
    }

    private static <T extends ITileForSnapshotBuilder> void renderTasks(
        SnapshotBuilder<T> snapshotBuilder, Level world, BlockPos tilePos,
        float partialTicks, PoseStack matrix, MultiBufferSource buffer, ItemRenderer itemRenderer, boolean filler
    ) {
        matrix.pushPose();
        matrix.translate(-tilePos.getX(), -tilePos.getY(), -tilePos.getZ());
        for (SnapshotBuilder<T>.PlaceTask placeTask : snapshotBuilder.clientPlaceTasks) {
            if (placeTask.pos == null || placeTask.items == null) continue;
            Vec3 current = snapshotBuilder.getPlaceTaskItemPos(placeTask);
            Vec3 previous = snapshotBuilder.prevClientPlaceTasks.stream()
                .filter(task -> task.pos.equals(placeTask.pos))
                .map(snapshotBuilder::getPlaceTaskItemPos)
                .findFirst().orElse(current);
            Vec3 pos = previous.lerp(current, partialTicks);

            matrix.pushPose();
            matrix.translate(pos.x, pos.y, pos.z);
            if (filler) matrix.scale(.30F, .30F, .30F);
            int seed = 0;
            for (ItemStack item : placeTask.items) {
                if (item == null || item.isEmpty()) continue;
                if (filler && item.getItem() instanceof BlockItem blockItem
                    && blockItem.getBlock().defaultBlockState().getRenderShape()
                        == RenderShape.MODEL) {
                    // 1.21.1 draws the installed block model for flying Filler
                    // cubes. 1.21.1 must render that SAME model instead of
                    // the inventory item (lever/rail/torch items are different).
                    matrix.pushPose();
                    matrix.translate(-0.5F, -0.5F, -0.5F);
                    int packedLight = LaserRenderer_BC8.computeLightmap(pos.x, pos.y, pos.z, 0);
                    Minecraft.getInstance().getBlockRenderer().renderSingleBlock(blockItem.getBlock().defaultBlockState(), matrix, buffer, packedLight, OverlayTexture.NO_OVERLAY);
                    matrix.popPose();
                } else {
                    itemRenderer.renderStatic(item, filler ? ItemDisplayContext.FIXED : ItemDisplayContext.GROUND,
                        15728640, OverlayTexture.NO_OVERLAY, matrix, buffer, world, seed++);
                }
            }
            matrix.popPose();
        }
        matrix.popPose();
    }
}
