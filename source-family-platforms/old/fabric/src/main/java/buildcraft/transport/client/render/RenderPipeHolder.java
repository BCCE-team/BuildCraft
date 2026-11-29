/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.transport.client.render;

import buildcraft.transport.internal.pipe.IPipeBehaviourRenderer;
import buildcraft.transport.internal.pipe.IPipeFlowRenderer;
import buildcraft.transport.internal.pipe.PipeBehaviour;
import buildcraft.transport.internal.pipe.PipeFlow;
import buildcraft.transport.internal.pluggable.IPlugDynamicRenderer;
import buildcraft.transport.internal.pluggable.PipePluggable;
import buildcraft.transport.client.PipeRegistryClient;
import buildcraft.transport.pipe.Pipe;
import buildcraft.transport.tile.TilePipeHolder;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;



public class RenderPipeHolder implements BlockEntityRenderer<TilePipeHolder> {
	

	public static final Direction[] renderFacing = {Direction.UP,Direction.NORTH,Direction.WEST,Direction.SOUTH,Direction.EAST,Direction.DOWN};
	public static final int[] CENTER_UV = {4,12,4,12};
	public static final int[] EAST_UV = {0,8,4,16};
	public static final int[] WEST_UV = {0,8,4,16};
	public static final int[] SOUTH_UV = {0,8,4,16};
	public static final int[] NORTH_UV = {0,8,4,16};
	public static final int[] UP_UV = {4,12,0,4};
	public static final int[] DOWN_UV = {4,12,12,16};
	
	
    @Override public int getViewDistance() { return PipeContentRendering.viewDistance(); }

	public RenderPipeHolder(BlockEntityRendererProvider.Context ctx) {
    }
	
	@Override
	public void render(TilePipeHolder pipe, float partialTicks, PoseStack matrix, MultiBufferSource buffer,
			int combinedLight, int combinedOverlay) {
        Pipe p = pipe.getPipe();
        if (p == null || p == Pipe.EMPTY || pipe.isRemoved() || pipe.getLevel() == null) return;
        var profiler = Minecraft.getInstance().getProfiler();
        profiler.push("bc");
        profiler.push("pipe");
        profiler.push("wire");
        matrix.pushPose();
        try {
            PipeWireRenderer.renderWires(pipe, partialTicks, matrix, buffer, combinedLight, combinedOverlay);
            profiler.popPush("pluggable");
            renderPluggables(pipe, partialTicks, matrix, buffer, combinedLight, combinedOverlay);
            profiler.popPush("contents");
            renderContents(pipe, partialTicks, matrix, buffer, combinedLight, combinedOverlay);
            buildcraft.lib.client.render.ApiPresentationModels.pipeFrame(pipe, partialTicks).ifPresent(frame -> {
                if (buildcraft.lib.client.render.ApiPresentationModels.animatedPipe(p)
                    || buildcraft.lib.client.render.ApiPresentationModels.model(frame.model())
                        != buildcraft.lib.client.render.ApiPresentationModels.pipeBaseModel(p)) {
                    buildcraft.lib.client.render.ApiPresentationModels.render(frame, matrix, buffer, combinedLight, combinedOverlay);
                }
            });
        } finally {
            matrix.popPose();
            profiler.pop();
            profiler.pop();
            profiler.pop();
        }
    }
    private static void renderPluggables(TilePipeHolder pipe,  float partialTicks, PoseStack matrix, MultiBufferSource buffer,
			int combinedLight, int combinedOverlay) {
        for (Direction face : Direction.values()) {
            PipePluggable plug = pipe.getPluggable(face);
            if (plug == null || plug == PipePluggable.EMPTY) {
                continue;
            }
            renderPlug(plug, partialTicks, matrix, buffer, combinedLight, combinedOverlay);
        }
    }

    private static <P extends PipePluggable> void renderPlug(P plug, float partialTicks, PoseStack matrix, MultiBufferSource buffer,
			int combinedLight, int combinedOverlay) {
        IPlugDynamicRenderer<P> renderer = PipeRegistryClient.getPlugRenderer(plug);
        if (renderer != null) {
        	Minecraft.getInstance().getProfiler().push(plug.getClass().getSimpleName());
            matrix.pushPose();
            try {
                renderer.render(plug, partialTicks, matrix, buffer, combinedLight, combinedOverlay);
            } finally {
                matrix.popPose();
                Minecraft.getInstance().getProfiler().pop();
            }
        }
    }

    private static void renderContents(TilePipeHolder pipe, float partialTicks, PoseStack matrix, MultiBufferSource buffer,
			int combinedLight, int combinedOverlay) {
        Pipe p = pipe.getPipe();
        if (p == null) {
            return;
        }
        if (p.flow != null && PipeContentRendering.visible(pipe.getBlockPos(),
            Minecraft.getInstance().gameRenderer.getMainCamera().getPosition())) {
            renderFlow(p.flow,  partialTicks, matrix, buffer, combinedLight, combinedOverlay);
        }
        if (p.behaviour != null) {
            renderBehaviour(p.behaviour, partialTicks, matrix, buffer, combinedLight, combinedOverlay);
        }
    }

    private static <F extends PipeFlow> void renderFlow(F flow, float partialTicks, PoseStack matrix, MultiBufferSource buffer,
			int combinedLight, int combinedOverlay) {
        IPipeFlowRenderer<F> renderer = PipeRegistryClient.getFlowRenderer(flow);
        if (renderer != null) {
        	Minecraft.getInstance().getProfiler().push(flow.getClass().getSimpleName());
            matrix.pushPose();
            try {
                renderer.render(flow, partialTicks, matrix, buffer, combinedLight, combinedOverlay);
            } finally {
                matrix.popPose();
                Minecraft.getInstance().getProfiler().pop();
            }
        }
    }

    private static <B extends PipeBehaviour> void renderBehaviour(B behaviour, float partialTicks, PoseStack matrix, MultiBufferSource buffer,
			int combinedLight, int combinedOverlay) {
        IPipeBehaviourRenderer<B> renderer = PipeRegistryClient.getBehaviourRenderer(behaviour);
        if (renderer != null) {
            Minecraft.getInstance().getProfiler().push(behaviour.getClass().getSimpleName());
            matrix.pushPose();
            try {
                renderer.render(behaviour, partialTicks, matrix, buffer, combinedLight, combinedOverlay);
            } finally {
                matrix.popPose();
                Minecraft.getInstance().getProfiler().pop();
            }
        }
    }


}
