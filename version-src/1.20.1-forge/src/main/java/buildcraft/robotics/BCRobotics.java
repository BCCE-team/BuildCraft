package buildcraft.robotics;

import buildcraft.lib.platform.client.PlatformClientModels;
import buildcraft.robotics.BCRoboticsClientRenderers;
import buildcraft.lib.platform.client.PlatformClientRegistration;
import buildcraft.lib.platform.registry.RegistryBinding;
import buildcraft.lib.platform.registry.BCRegistryEntry;
import buildcraft.lib.platform.registry.BCDeferredRegister;
import buildcraft.robotics.internal.api2.RoboticsApi2Bootstrap;
import java.util.List;

import buildcraft.lib.internal.module.BCModules;
import buildcraft.core.BCCore;
import buildcraft.lib.internal.statement.StatementManager;
import buildcraft.robotics.statements.RobotsActionProvider;
import buildcraft.robotics.statements.RobotsTriggerProvider;
import buildcraft.robotics.statements.StatementParameterRobot;
import buildcraft.robotics.statements.StatementParameterMapLocation;
import buildcraft.lib.CreativeTabManager;
import buildcraft.lib.CreativeTabManager.CreativeTabBC;
import buildcraft.robotics.zone.MessageZoneMapRequest;
import buildcraft.robotics.boards.BoardRobotPicker;
import buildcraft.robotics.internal.legacy.robots.RobotManager;
import buildcraft.robotics.item.RobotCreativeTabIcon;
import buildcraft.robotics.client.render.RenderRobot;
import buildcraft.robotics.client.render.RenderZonePlanner;
import buildcraft.robotics.zone.MessageZoneMapResponse;
import buildcraft.robotics.recipes.RobotIntegrationRecipe;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.ModelEvent.BakingCompleted;
import net.minecraftforge.client.event.ModelEvent.RegisterAdditional;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * BuildCraft Robotics bootstrap for Forge 1.20.1.
 *
 * Registers the robotics creative tab, robot items, docking station, boards, zone planner,
 * client/server networking and menu bindings required by the robotics systems.
 */
@Mod(BCRobotics.MODID)
public class BCRobotics {
    public static final String MODID = "buildcraftrobotics";

    /** Robotics creative tab using the stable "buildcraft.boards" identifier. */
    public static final CreativeTabBC TAB_ROBOTICS = CreativeTabManager.createTab("buildcraft.boards");

    private static final BCDeferredRegister<CreativeModeTab> CREATIVE_TABS =
            BCDeferredRegister.create("minecraft:creative_mode_tab", "buildcraft");
    public static final BCRegistryEntry<CreativeModeTab> ROBOTICS_TAB = CREATIVE_TABS.register("boards", () ->
            CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.buildcraft.boards"))
                    .icon(TAB_ROBOTICS::makeIcon)
                    .displayItems((parameters, output) -> TAB_ROBOTICS.accept(List.of(), output::accept))
                    .build());

    public BCRobotics() {
        buildcraft.lib.platform.config.ConfigScreenRegistration.register();
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        modEventBus.addListener(this::init);
        modEventBus.addListener(BCRobotics::registerEntityAttributes);

        BCRoboticsBoards.init();
        RoboticsApi2Bootstrap.bootstrap();
        BCRoboticsPlugs.preInit();
        BCRoboticsBlocks.registry(RegistryBinding.on(modEventBus));
        BCRoboticsItems.registry(RegistryBinding.on(modEventBus));
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                (net.minecraftforge.event.level.ExplosionEvent.Detonate event) -> event.getAffectedEntities().removeIf(
                        entity -> entity instanceof net.minecraft.world.entity.item.ItemEntity item
                                && buildcraft.robotics.item.ItemHardDisk.isDisk(item.getItem())));
        BCRoboticsEntities.registry(RegistryBinding.on(modEventBus));
        BCRoboticsGuis.registry(RegistryBinding.on(modEventBus));
        TAB_ROBOTICS.addItemProvider(BCRoboticsItems::getRoboticsTabItems);
        BCCore.BUILDCRAFT_TAB.addItemProvider(BCRoboticsItems::getMainTabItems);
        RegistryBinding.register(CREATIVE_TABS, modEventBus);

        // Register the zone planner messages used for map request and synchronization.
        buildcraft.lib.net.MessageManager.registerMessageClass(BCModules.ROBOTICS, MessageZoneMapRequest.class,
                MessageZoneMapRequest.HANDLER, MessageZoneMapRequest::toBytes, MessageZoneMapRequest::new,
                Dist.DEDICATED_SERVER);
        buildcraft.lib.net.MessageManager.registerMessageClass(BCModules.ROBOTICS, MessageZoneMapResponse.class,
                MessageZoneMapResponse.HANDLER, MessageZoneMapResponse::toBytes, MessageZoneMapResponse::new,
                Dist.CLIENT);

        RobotManager.registryProvider = SimpleRobotRegistryProvider.INSTANCE;
        SimpleRobotRegistryProvider.registerGameplayEvents();
        RobotManager.registerDockingStation(DockingStationPipe.class, "pipe");
        registerRoboticsAI();
        BoardRobotPicker.onServerStart();

        // No config is registered yet; this keeps the module bootstrap deliberately small.
    }

    private void init(final FMLCommonSetupEvent event) {
        // Register robot statement providers and parameter types
        BCRoboticsStatements.preInit();
        StatementManager.registerActionProvider(new RobotsActionProvider());
        StatementManager.registerTriggerProvider(new RobotsTriggerProvider());
        // Register via the reader overload so both NBT persistence and GUI/network buffer sync are available.
        // Work/load area actions store a Map Location item as a parameter; without the buffer reader, gates can save
        // the parameter but fail to sync/open correctly when that action is configured.
        StatementManager.registerParameter(StatementParameterRobot::readFromNbt);
        StatementManager.registerParameter(StatementParameterMapLocation::readFromNbt);

        RobotIntegrationRecipe.register();
        TAB_ROBOTICS.setItem(RobotCreativeTabIcon.create());
    }

    private static void registerEntityAttributes(EntityAttributeCreationEvent event) {
        event.put(BCRoboticsEntities.ROBOT.get(), buildcraft.robotics.entity.EntityRobot.createAttributes().build());
    }


    private static void registerRoboticsAI() {
        RobotAiRegistration.registerRoboticsAI();
    }

    @Mod.EventBusSubscriber(modid = MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class ClientModEvents {
        private static final ResourceLocation ROBOT_MODEL = new ResourceLocation(MODID, "robot");
        private static final ResourceLocation ROBOT_POWER_MODEL = new ResourceLocation(MODID, "robot_power");
        private static final ResourceLocation BOARD_MODEL = new ResourceLocation(MODID, "board");

        @SubscribeEvent
        public static void registerRobotItemColors(net.minecraftforge.client.event.RegisterColorHandlersEvent.Item event) {
            event.register(buildcraft.robotics.client.RobotBatteryVisuals::itemColor, BCRoboticsItems.ROBOT.get());
        }

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            PlatformClientRegistration.screens(event, BCRoboticsClientGuis::clientInit);
            BCRoboticsSprites.preInit();
            event.enqueueWork(() -> {
                ItemProperties.register(BCRoboticsItems.ROBOT.get(), ROBOT_MODEL,
                        (stack, level, entity, seed) -> RobotCreativeTabIcon.modelValue(stack));
                ItemProperties.register(BCRoboticsItems.ROBOT.get(), ROBOT_POWER_MODEL,
                        (stack, level, entity, seed) -> buildcraft.robotics.client.RobotBatteryVisuals.powerModel(stack));
                ItemProperties.register(BCRoboticsItems.REDSTONE_BOARD.get(), BOARD_MODEL,
                        (stack, level, entity, seed) -> BCRoboticsBoards.getBoardModelValue(stack));
                BCRoboticsModels.init();
            });
        }

        @SubscribeEvent
    public static void registerEntityRenderers(EntityRenderersEvent.RegisterRenderers event) {
        BCRoboticsClientRenderers.register(PlatformClientRegistration.renderers(event));
    }


        @SubscribeEvent
        public static void onModelBakePre(RegisterAdditional event) {
            BCRoboticsModels.onModelBakePre(PlatformClientModels.additional(event));
        }

        @SubscribeEvent
        public static void onModelBake(BakingCompleted event) {
            BCRoboticsModels.onModelBake(PlatformClientModels.completed(event));
        }
    }
}
