/* Copyright (c) 2026 BCCE contributors. MPL-2.0. */
package buildcraft.robotics.client;

import buildcraft.lib.platform.client.PlatformClientRegistration;
import buildcraft.robotics.BCRobotics;
import buildcraft.robotics.BCRoboticsBoards;
import buildcraft.robotics.item.RobotCreativeTabIcon;
import buildcraft.robotics.BCRoboticsClientGuis;
import buildcraft.robotics.BCRoboticsClientRenderers;
import buildcraft.robotics.BCRoboticsModels;
import buildcraft.robotics.BCRoboticsSprites;
import javax.annotation.Nullable;
import net.minecraft.client.multiplayer.ClientLevel;

/** Registrations must remain in the physical client entrypoint only. */
public final class FabricRoboticsClient {
    private FabricRoboticsClient() {}
    private static boolean initialized;
    public static synchronized void bootstrap() {
        if (initialized) return;
        initialized = true;
        BCRobotics.bootstrapClientNetwork();
        // Fabric's common level-unload event only covers ServerLevel. Track the physical client's world instead.
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client ->
            buildcraft.robotics.SimpleRobotRegistryProvider.INSTANCE.retainClientLevel(client.level));
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
            buildcraft.robotics.SimpleRobotRegistryProvider.INSTANCE.retainClientLevel(null));
        BCRoboticsSprites.preInit();
        BCRoboticsModels.init();
        BCRoboticsClientGuis.clientInit(PlatformClientRegistration.screens());
        BCRoboticsClientRenderers.register(PlatformClientRegistration.renderers());
        var robot = buildcraft.robotics.BCRoboticsItems.ROBOT.get();
        var board = buildcraft.robotics.BCRoboticsItems.REDSTONE_BOARD.get();
        net.minecraft.client.renderer.item.ItemProperties.register(robot, net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("buildcraftrobotics", "robot"), (stack, level, entity, seed) -> RobotCreativeTabIcon.modelValue(stack));
        net.minecraft.client.renderer.item.ItemProperties.register(robot, net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("buildcraftrobotics", "robot_power"), (stack, level, entity, seed) -> RobotBatteryVisuals.powerModel(stack));
        net.minecraft.client.renderer.item.ItemProperties.register(board, net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("buildcraftrobotics", "board"), (stack, level, entity, seed) -> BCRoboticsBoards.getBoardModelValue(stack));
    }
}
