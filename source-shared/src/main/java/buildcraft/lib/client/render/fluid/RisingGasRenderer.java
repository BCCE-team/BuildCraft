/* Copyright (c) 2026 BCCE contributors. MPL-2.0. */
package buildcraft.lib.client.render.fluid;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
//? if mc_26_x {
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
//? } else {
import net.minecraft.world.level.BlockAndTintGetter;
//? }

/** World-only gas mesh. Inverts the vertical geometry of a liquid, not its simulation or textures. */
public final class RisingGasRenderer {
    private static final float EPS = 0.001F;
    private RisingGasRenderer() {}

    //? if mc_26_x {
    public static boolean renderModern(BlockAndTintGetter level, BlockPos pos,
            net.minecraft.client.renderer.block.FluidRenderer.Output output, FluidState state, int tint) {
        var model = Minecraft.getInstance().getModelManager().getFluidStateModelSet().get(state);
        render(level, pos, output.getBuilder(model.layer()), state,
            model.stillMaterial().sprite(), model.flowingMaterial().sprite(), tint);
        return true;
    }
    //? }

    /** Called with the same section-local vertex consumer as Minecraft's fluid renderer. */
    public static void render(BlockAndTintGetter level, BlockPos pos, VertexConsumer consumer,
            FluidState state, TextureAtlasSprite still, TextureAtlasSprite flow, int tint) {
        Fluid fluid = state.getType();
        float center = depth(level, pos, fluid);
        float nw, ne, se, sw;
        if (center >= 1) {
            nw = ne = se = sw = 1;
        } else {
            float north = depth(level, pos.north(), fluid);
            float east = depth(level, pos.east(), fluid);
            float south = depth(level, pos.south(), fluid);
            float west = depth(level, pos.west(), fluid);
            nw = GasSurfaceGeometry.cornerDepth(center, north, west, depth(level, pos.north().west(), fluid));
            ne = GasSurfaceGeometry.cornerDepth(center, north, east, depth(level, pos.north().east(), fluid));
            se = GasSurfaceGeometry.cornerDepth(center, south, east, depth(level, pos.south().east(), fluid));
            sw = GasSurfaceGeometry.cornerDepth(center, south, west, depth(level, pos.south().west(), fluid));
        }
        // NW, NE, SE, SW. The free surface faces down; the cap is anchored at the ceiling.
        float[] depths = {nw, ne, se, sw};
        float[] xs = {0, 1, 1, 0};
        float[] zs = {0, 0, 1, 1};
        float[] ys = new float[4];
        float min = Math.min(Math.min(nw, ne), Math.min(se, sw));
        boolean bottom = !same(level, pos.below(), fluid) && (min < 1 || !occluded(level, pos, Direction.DOWN, 1));
        boolean top = !same(level, pos.above(), fluid) && !occluded(level, pos, Direction.UP, 1);
        // Never inset the endpoints of an internal vertical join: this would cut
        // a thin horizontal crack through a continuous column of rising gas.
        float ceiling = top ? 1 - EPS : 1;
        for (int i = 0; i < 4; i++) {
            ys[i] = Math.min(ceiling, GasSurfaceGeometry.surfaceY(depths[i]) + (bottom ? EPS : 0));
        }
        float x = pos.getX() & 15;
        float y = pos.getY() & 15;
        float z = pos.getZ() & 15;
        if (bottom) {
            float dx = (nw + sw - ne - se) * 0.5F;
            float dz = (nw + ne - sw - se) * 0.5F;
            boolean sloped = Math.abs(dx) + Math.abs(dz) > 0.00001F;
            TextureAtlasSprite sprite = sloped ? flow : still;
            float angle = (float) Math.atan2(dz, dx) - (float) Math.PI / 2;
            float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
            float[] us = new float[4], vs = new float[4];
            for (int i = 0; i < 4; i++) {
                float u = xs[i] - 0.5F, v = zs[i] - 0.5F;
                us[i] = sloped ? 0.5F + (u * cos - v * sin) * 0.5F : xs[i];
                vs[i] = sloped ? 0.5F + (u * sin + v * cos) * 0.5F : zs[i];
            }
            face(level, pos, consumer, sprite, tint, Direction.DOWN, x, y, z,
                xs, ys, zs, us, vs, true);
        }
        if (top) {
            face(level, pos, consumer, still, tint, Direction.UP, x, y, z,
                new float[]{0, 0, 1, 1}, new float[]{ceiling, ceiling, ceiling, ceiling},
                new float[]{0, 1, 1, 0}, new float[]{0, 0, 1, 1}, new float[]{0, 1, 1, 0}, false);
        }
        Direction[] sides = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) & 3;
            Direction side = sides[i];
            if (same(level, pos.relative(side), fluid) || occluded(level, pos, side, Math.max(depths[i], depths[j]))) continue;
            float ox = -side.getStepX() * EPS, oz = -side.getStepZ() * EPS;
            // Mirror the water side UV vertically so the flow points upward as well.
            face(level, pos, consumer, flow, tint, side, x, y, z,
                new float[]{xs[i]+ox, xs[i]+ox, xs[j]+ox, xs[j]+ox},
                new float[]{ys[i], ceiling, ceiling, ys[j]},
                new float[]{zs[i]+oz, zs[i]+oz, zs[j]+oz, zs[j]+oz},
                new float[]{0, 0, 0.5F, 0.5F},
                new float[]{(1-depths[i])*0.5F, 0.5F, 0.5F, (1-depths[j])*0.5F}, true);
        }
    }

    private static boolean same(BlockAndTintGetter level, BlockPos pos, Fluid fluid) {
        return fluid.isSame(level.getFluidState(pos).getType());
    }

    private static float depth(BlockAndTintGetter level, BlockPos pos, Fluid fluid) {
        FluidState state = level.getFluidState(pos);
        if (fluid.isSame(state.getType())) {
            // The vanilla renderer tests the block ABOVE; rising gas tests BELOW instead.
            return same(level, pos.below(), fluid) ? 1 : state.getOwnHeight();
        }
        //? if <1.20 {
        return level.getBlockState(pos).getMaterial().isSolid() ? -1 : 0;
        //? } else {
        return level.getBlockState(pos).isSolid() ? -1 : 0;
        //? }
    }

    private static boolean occluded(BlockAndTintGetter level, BlockPos pos, Direction side, float depth) {
        BlockPos neighborPos = pos.relative(side);
        BlockState neighbor = level.getBlockState(neighborPos);
        if (!neighbor.canOcclude()) return false;
        // A face shape is extruded along its perpendicular axis. Compare it to the
        // top-anchored gas prism rather than the bottom-anchored vanilla liquid prism.
        //? if >=1.21.11 {
        VoxelShape other = neighbor.getFaceOcclusionShape(side.getOpposite());
        //? } else {
        VoxelShape other = neighbor.getFaceOcclusionShape(level, neighborPos, side.getOpposite());
        //? }
        if (other.isEmpty()) return false;
        if (other == Shapes.block()) return true;
        VoxelShape gas = side.getAxis().isVertical() ? Shapes.block() : Shapes.box(0, 1-depth, 0, 1, 1, 1);
        return !Shapes.joinIsNotEmpty(gas, other, BooleanOp.ONLY_FIRST);
    }

    private static void face(BlockAndTintGetter level, BlockPos pos, VertexConsumer consumer,
            TextureAtlasSprite sprite, int tint, Direction normal, float x, float y, float z,
            float[] xs, float[] ys, float[] zs, float[] us, float[] vs, boolean back) {
        int light = light(level, pos, pos.relative(normal));
        //? if mc_26_x {
        float shade = level.cardinalLighting().byFace(normal);
        //? } else {
        float shade = level.getShade(normal, true);
        //? }
        int r = (int) (((tint >> 16) & 255) * shade);
        int g = (int) (((tint >> 8) & 255) * shade);
        int b = (int) ((tint & 255) * shade);
        int a = (tint >>> 24) & 255;
        for (int i = 0; i < 4; i++) {
            vertex(consumer, x+xs[i], y+ys[i], z+zs[i], sprite, us[i], vs[i], r, g, b, a, light, normal);
        }
        if (back) {
            for (int i = 3; i >= 0; i--) {
                vertex(consumer, x+xs[i], y+ys[i], z+zs[i], sprite, us[i], vs[i], r, g, b, a, light, normal.getOpposite());
            }
        }
    }

    private static int light(BlockAndTintGetter level, BlockPos a, BlockPos b) {
        return Math.max(level.getBrightness(LightLayer.SKY, a), level.getBrightness(LightLayer.SKY, b)) << 20
            | Math.max(level.getBrightness(LightLayer.BLOCK, a), level.getBrightness(LightLayer.BLOCK, b)) << 4;
    }

    private static void vertex(VertexConsumer out, float x, float y, float z, TextureAtlasSprite sprite,
            float u, float v, int r, int g, int b, int a, int light, Direction normal) {
        float tu = sprite.getU0() + (sprite.getU1() - sprite.getU0()) * u;
        float tv = sprite.getV0() + (sprite.getV1() - sprite.getV0()) * v;
        //? if <1.21 {
        out.vertex(x, y, z).color(r, g, b, a).uv(tu, tv).uv2(light)
            .normal(normal.getStepX(), normal.getStepY(), normal.getStepZ()).endVertex();
        //? } else {
        out.addVertex(x, y, z).setColor(r, g, b, a).setUv(tu, tv).setLight(light)
            .setNormal(normal.getStepX(), normal.getStepY(), normal.getStepZ());
        //? }
    }
}
