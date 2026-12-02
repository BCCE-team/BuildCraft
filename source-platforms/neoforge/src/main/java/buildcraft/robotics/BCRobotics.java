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
//? if >=1.21.4 {
import com.mojang.serialization.MapCodec;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperty;
import net.minecraft.world.entity.ItemOwner;
import net.neoforged.neoforge.client.event.RegisterRangeSelectItemModelPropertyEvent;
import javax.annotation.Nullable;
//?} else {
import net.minecraft.client.renderer.item.ItemProperties;
//?}
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.ModelEvent.BakingCompleted;
import net.neoforged.neoforge.client.event.ModelEvent.RegisterAdditional;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import buildcraft.lib.internal.capabilities.BCCapabilityRegistration;

/**
 * BuildCraft Robotics bootstrap for NeoForge.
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

    public BCRobotics(IEventBus modEventBus, ModContainer modContainer) {
        buildcraft.lib.platform.config.ConfigScreenRegistration.register(modContainer);
        modEventBus.addListener(this::init);
        modEventBus.addListener(BCRobotics::registerEntityAttributes);
        modEventBus.addListener(BCRobotics::registerCapabilities);
        // Prevent fishing rods from hooking any BCCE robot while keeping normal interactions intact.
        NeoForge.EVENT_BUS.addListener(BCRobotics::preventRobotFishingHook);

        BCRoboticsBoards.init();
        RoboticsApi2Bootstrap.bootstrap();
        BCRoboticsPlugs.preInit();
        BCRoboticsBlocks.registry(RegistryBinding.on(modEventBus));
        BCRoboticsItems.registry(RegistryBinding.on(modEventBus));
        //? if <1.21.11 {
        NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.level.ExplosionEvent.Detonate event) -> event.getAffectedEntities().removeIf(
                        entity -> entity instanceof net.minecraft.world.entity.item.ItemEntity item
                                && buildcraft.robotics.item.ItemHardDisk.isDisk(item.getItem())));
        //?}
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

    private static void preventRobotFishingHook(ProjectileImpactEvent event) {
        if (event.getProjectile() instanceof FishingHook
                && event.getRayTraceResult() instanceof EntityHitResult hit
                && hit.getEntity() instanceof buildcraft.robotics.entity.EntityRobot) {
            event.setCanceled(true);
        }
    }

    private void init(final FMLCommonSetupEvent event) {
        // Register robot statement providers and parameter types
        BCRoboticsStatements.preInit();
        StatementManager.registerActionProvider(new RobotsActionProvider());
        StatementManager.registerTriggerProvider(new RobotsTriggerProvider());
        // Register via the reader overload so both NBT persistence and GUI/network buffer sync are available.
        // Work/load area actions store a Map Location item as a parameter; without the buffer reader, gates can save
        // the parameter but fail to sync/open correctly when that action is configured.
        StatementManager.registerParameter(StatementParameterRobot::readFromNbt, StatementParameterRobot::readFromBuf);
        StatementManager.registerParameter(StatementParameterMapLocation::readFromNbt, StatementParameterMapLocation::readFromBuf);

        RobotIntegrationRecipe.register();
        TAB_ROBOTICS.setItem(RobotCreativeTabIcon.create());
    }


    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        var processor = BCRoboticsBlocks.ROBOT_PROCESSOR_TILE.get();
        BCCapabilityRegistration.registerBlockEntity(event, buildcraft.lib.internal.mj.MjCapabilities.CAP_CONNECTOR, processor);
        BCCapabilityRegistration.registerBlockEntity(event, buildcraft.lib.internal.mj.MjCapabilities.CAP_RECEIVER, processor);
        BCCapabilityRegistration.registerBlockEntity(event, buildcraft.lib.internal.mj.MjCapabilities.CAP_REDSTONE_RECEIVER, processor);
        BCCapabilityRegistration.registerBlockEntity(event, buildcraft.lib.internal.mj.MjCapabilities.CAP_READABLE, processor);
        BCCapabilityRegistration.registerBlockEntity(
            event, Capabilities.ItemHandler.BLOCK, BCRoboticsBlocks.ZONE_PLANNER_TILE.get()
        );
        BCCapabilityRegistration.registerBlockEntity(
            event, Capabilities.ItemHandler.BLOCK, BCRoboticsBlocks.REQUESTER_TILE.get()
        );
        BCCapabilityRegistration.registerBlockEntity(
            event, Capabilities.ItemHandler.BLOCK, BCRoboticsBlocks.ROBOT_PROCESSOR_TILE.get()
        );
    }

    private static void registerEntityAttributes(EntityAttributeCreationEvent event) {
        event.put(BCRoboticsEntities.ROBOT.get(), buildcraft.robotics.entity.EntityRobot.createAttributes().build());
    }


    private static void registerRoboticsAI() {
        RobotAiRegistration.registerRoboticsAI();
    }

    @EventBusSubscriber(modid = MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class ClientModEvents {
        private static final ResourceLocation ROBOT_MODEL = ResourceLocation.fromNamespaceAndPath(MODID, "robot");
        private static final ResourceLocation ROBOT_POWER_MODEL = ResourceLocation.fromNamespaceAndPath(MODID, "robot_power");
        private static final ResourceLocation BOARD_MODEL = ResourceLocation.fromNamespaceAndPath(MODID, "board");

        @SubscribeEvent
        public static void registerMenuScreens(RegisterMenuScreensEvent event) {
            BCRoboticsClientGuis.clientInit(PlatformClientRegistration.screens(event));
        }

        //? if <1.21.4 {
        @SubscribeEvent
        public static void registerRobotItemColors(net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Item event) {
            event.register(buildcraft.robotics.client.RobotBatteryVisuals::itemColor, BCRoboticsItems.ROBOT.get());
        }

        //?}
        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {

            BCRoboticsSprites.preInit();
            event.enqueueWork(() -> {
                //? if <1.21.4 {
                ItemProperties.register(BCRoboticsItems.ROBOT.get(), ROBOT_MODEL,
                        (stack, level, entity, seed) -> RobotCreativeTabIcon.modelValue(stack));
                ItemProperties.register(BCRoboticsItems.ROBOT.get(), ROBOT_POWER_MODEL,
                        (stack, level, entity, seed) -> buildcraft.robotics.client.RobotBatteryVisuals.powerModel(stack));
                ItemProperties.register(BCRoboticsItems.REDSTONE_BOARD.get(), BOARD_MODEL,
                        (stack, level, entity, seed) -> BCRoboticsBoards.getBoardModelValue(stack));
                //?}
                BCRoboticsModels.init();
            });
        }

        //? if >=1.21.4 {
        @SubscribeEvent
        public static void registerItemModelProperties(RegisterRangeSelectItemModelPropertyEvent event) {
            event.register(ROBOT_MODEL, RobotModelProperty.MAP_CODEC);
            event.register(ROBOT_POWER_MODEL, RobotPowerProperty.MAP_CODEC);
            event.register(BOARD_MODEL, BoardModelProperty.MAP_CODEC);
        }

        @SubscribeEvent
        public static void registerRobotItemTints(net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.ItemTintSources event) {
            event.register(ResourceLocation.fromNamespaceAndPath(MODID, "robot_charge"),
                buildcraft.robotics.client.RobotChargeItemTintSource.MAP_CODEC);
        }

        public record RobotPowerProperty() implements RangeSelectItemModelProperty {
            public static final MapCodec<RobotPowerProperty> MAP_CODEC = MapCodec.unit(new RobotPowerProperty());

            @Override
            public float get(net.minecraft.world.item.ItemStack stack, @Nullable ClientLevel level, @Nullable ItemOwner owner, int seed) {
                return buildcraft.robotics.client.RobotBatteryVisuals.powerModel(stack);
            }

            @Override
            public MapCodec<RobotPowerProperty> type() {
                return MAP_CODEC;
            }
        }

        public record RobotModelProperty() implements RangeSelectItemModelProperty {
            public static final MapCodec<RobotModelProperty> MAP_CODEC = MapCodec.unit(new RobotModelProperty());

            @Override
            public float get(net.minecraft.world.item.ItemStack stack, @Nullable ClientLevel level, @Nullable ItemOwner owner, int seed) {
                return RobotCreativeTabIcon.modelValue(stack);
            }

            @Override
            public MapCodec<RobotModelProperty> type() {
                return MAP_CODEC;
            }
        }

        public record BoardModelProperty() implements RangeSelectItemModelProperty {
            public static final MapCodec<BoardModelProperty> MAP_CODEC = MapCodec.unit(new BoardModelProperty());

            @Override
            public float get(net.minecraft.world.item.ItemStack stack, @Nullable ClientLevel level, @Nullable ItemOwner owner, int seed) {
                return BCRoboticsBoards.getBoardModelValue(stack);
            }

            @Override
            public MapCodec<BoardModelProperty> type() {
                return MAP_CODEC;
            }
        }

        //?}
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
