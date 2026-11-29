/* Copyright (c) 2026 BCCE contributors. MPL-2.0. */
package buildcraft.robotics;

import buildcraft.core.BCCore;
import buildcraft.lib.CreativeTabManager;
import buildcraft.lib.CreativeTabManager.CreativeTabBC;
import buildcraft.lib.internal.capabilities.BCCapabilityRegistration;
import buildcraft.lib.internal.core.BuildCraftAPI;
import buildcraft.lib.internal.module.BCModules;
import buildcraft.lib.internal.statement.StatementManager;
import buildcraft.lib.misc.CapUtil;
import buildcraft.lib.platform.storage.FabricEntityStorageLookups;
import buildcraft.lib.net.BCNetworkSide;
import buildcraft.lib.net.MessageManager;
import buildcraft.lib.platform.registry.BCDeferredRegister;
import buildcraft.lib.platform.registry.BCRegistryEntry;
import buildcraft.lib.platform.registry.RegistryBinding;
import buildcraft.robotics.ai.*;
import buildcraft.robotics.boards.*;
import buildcraft.robotics.internal.api2.RoboticsApi2Bootstrap;
import buildcraft.robotics.internal.legacy.robots.RobotManager;
import buildcraft.robotics.item.RobotCreativeTabIcon;
import buildcraft.robotics.recipes.RobotIntegrationRecipe;
import buildcraft.robotics.statements.*;
import buildcraft.robotics.zone.*;
import java.util.List;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;

/** Fabric 26.3 Robotics bootstrap; all IDs and task costs follow 26.3 NeoForge. */
public final class BCRobotics {
    public static final String MODID = "buildcraftrobotics";
    public static final CreativeTabBC TAB_ROBOTICS = CreativeTabManager.createTab("buildcraft.boards");
    private static final BCDeferredRegister<CreativeModeTab> CREATIVE_TABS =
        BCDeferredRegister.create("minecraft:creative_mode_tab", "buildcraft");
    public static final BCRegistryEntry<CreativeModeTab> ROBOTICS_TAB = CREATIVE_TABS.register("boards", () ->
        net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab.builder()
            .title(Component.translatable("itemGroup.buildcraft.boards"))
            .icon(TAB_ROBOTICS::makeIcon)
            .displayItems((parameters, output) -> TAB_ROBOTICS.accept(List.of(), output::accept))
            .build());
    private static boolean initialized;
    private BCRobotics() {}

    public static synchronized void bootstrap() {
        if (initialized) return;
        BuildCraftAPI.withModule(MODID, BCRobotics::bootstrapInternal);
        initialized = true;
    }

    private static void bootstrapInternal() {
        BCRoboticsBoards.init();
        RoboticsApi2Bootstrap.bootstrap();
        BCRoboticsPlugs.preInit();
        BCRoboticsBlocks.BLOCKS.register(RegistryBinding.direct());
        BCRoboticsItems.registry(RegistryBinding.direct());
        BCRoboticsBlocks.BLOCK_ENTITYS.register(RegistryBinding.direct());
        BCRoboticsEntities.registry(RegistryBinding.direct());
        BCRoboticsGuis.registry(RegistryBinding.direct());
        TAB_ROBOTICS.addItemProvider(BCRoboticsItems::getRoboticsTabItems);
        BCCore.BUILDCRAFT_TAB.addItemProvider(BCRoboticsItems::getMainTabItems);
        CREATIVE_TABS.register(RegistryBinding.direct());
        FabricDefaultAttributeRegistry.register(BCRoboticsEntities.ROBOT.get(),
            buildcraft.robotics.entity.EntityRobot.createAttributes());
        // Third-party Fabric fluid machines must be able to see the robot's
        // transactional tank, not just its internal fluid carrier AI.
        FabricEntityStorageLookups.FLUIDS.registerForType(
            (robot, side) -> robot.isRemoved() ? null : robot.resourceHandler(),
            BCRoboticsEntities.ROBOT.get());
        BCCapabilityRegistration.registerBlockEntity(CapUtil.CAP_ITEMS, BCRoboticsBlocks.ZONE_PLANNER_TILE.get());
        BCCapabilityRegistration.registerBlockEntity(CapUtil.CAP_ITEMS, BCRoboticsBlocks.REQUESTER_TILE.get());
        BCCapabilityRegistration.registerBlockEntity(CapUtil.CAP_ITEMS, BCRoboticsBlocks.ROBOT_PROCESSOR_TILE.get());
        var processor = BCRoboticsBlocks.ROBOT_PROCESSOR_TILE.get();
        BCCapabilityRegistration.registerBlockEntity(buildcraft.lib.internal.mj.MjCapabilities.CAP_CONNECTOR, processor);
        BCCapabilityRegistration.registerBlockEntity(buildcraft.lib.internal.mj.MjCapabilities.CAP_RECEIVER, processor);
        BCCapabilityRegistration.registerBlockEntity(buildcraft.lib.internal.mj.MjCapabilities.CAP_REDSTONE_RECEIVER, processor);
        BCCapabilityRegistration.registerBlockEntity(buildcraft.lib.internal.mj.MjCapabilities.CAP_READABLE, processor);
        BCCapabilityRegistration.registerBlockEntity(CapUtil.CAP_FE, processor);

        MessageManager.registerMessageClass(
            BCModules.ROBOTICS, MessageZoneMapRequest.class,
            MessageZoneMapRequest.HANDLER, MessageZoneMapRequest::toBytes,
            MessageZoneMapRequest::new, BCNetworkSide.SERVER);
        MessageManager.registerClientboundMessageClass(
            BCModules.ROBOTICS, MessageZoneMapResponse.class, null,
            MessageZoneMapResponse::toBytes, MessageZoneMapResponse::new);
        RobotManager.registryProvider = SimpleRobotRegistryProvider.INSTANCE;
        SimpleRobotRegistryProvider.registerGameplayEvents();
        RobotManager.registerDockingStation(DockingStationPipe.class, "pipe");
        registerRoboticsAI();
        BoardRobotPicker.onServerStart();
        BCRoboticsStatements.preInit();
        StatementManager.registerActionProvider(new RobotsActionProvider());
        StatementManager.registerTriggerProvider(new RobotsTriggerProvider());
        StatementManager.registerParameter(StatementParameterRobot::readFromNbt, StatementParameterRobot::readFromBuf);
        StatementManager.registerParameter(StatementParameterMapLocation::readFromNbt, StatementParameterMapLocation::readFromBuf);
        RobotIntegrationRecipe.register();
        TAB_ROBOTICS.setItem(RobotCreativeTabIcon::create);
    }

    private static void registerRoboticsAI() {
        RobotAiRegistration.registerRoboticsAI();
    }

    public static void bootstrapClientNetwork() {
        MessageManager.setHandler(MessageZoneMapResponse.class, MessageZoneMapResponse.HANDLER, BCNetworkSide.CLIENT);
    }
}
