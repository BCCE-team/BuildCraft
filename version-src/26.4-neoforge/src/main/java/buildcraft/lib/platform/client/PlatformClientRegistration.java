package buildcraft.lib.platform.client;

import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.TextureAtlasStitchedEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/** Client registry adapters scoped to the currently writable registry. */
public final class PlatformClientRegistration {
    private PlatformClientRegistration() {}

    public static ClientRegistration.Setup setup(FMLClientSetupEvent event) {
        return work -> event.enqueueWork(work);
    }

    public static ClientRegistration.Renderers renderers(RegisterEvent event) {
        return new ClientRegistration.Renderers() {
            public <T extends BlockEntity, S extends BlockEntityRenderState> void registerBlockEntityRenderer(
                    BlockEntityType<? extends T> type, BlockEntityRendererProvider<T, S> factory) {
                if (event.getRegistryKey().equals(ClientRegistries.BLOCK_ENTITY_RENDERER)) {
                    Registry.register(BuiltInClientRegistries.BLOCK_ENTITY_RENDERER,
                        BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type), factory);
                }
            }
            public <T extends Entity> void registerEntityRenderer(EntityType<? extends T> type, EntityRendererProvider<T> factory) {
                if (event.getRegistryKey().equals(ClientRegistries.ENTITY_RENDERER)) {
                    Registry.register(BuiltInClientRegistries.ENTITY_RENDERER,
                        BuiltInRegistries.ENTITY_TYPE.getKey(type), factory);
                }
            }
        };
    }

    public static ClientRegistration.Screens screens(RegisterEvent event) {
        return new ClientRegistration.Screens() {
            public <M extends AbstractContainerMenu, S extends Screen & MenuAccess<M>> void register(
                    MenuType<? extends M> type, ClientRegistration.ScreenFactory<M, S> factory) {
                if (event.getRegistryKey().equals(ClientRegistries.MENU_SCREEN)) {
                    Registry.register(BuiltInClientRegistries.MENU_SCREEN, BuiltInRegistries.MENU.getKey(type),
                        (MenuScreens.ScreenConstructor<M, S>) factory::create);
                }
            }
        };
    }

    public static ClientModelProperties.Ranges rangeProperties(RegisterEvent event) {
        return (id, codec) -> {
            if (event.getRegistryKey().equals(ClientRegistries.RANGE_SELECT_ITEM_MODEL_PROPERTY_TYPE))
                Registry.register(BuiltInClientRegistries.RANGE_SELECT_ITEM_MODEL_PROPERTY_TYPE, id, codec);
        };
    }

    public static ClientModelProperties.Tints tintSources(RegisterEvent event) {
        return (id, codec) -> {
            if (event.getRegistryKey().equals(ClientRegistries.ITEM_TINT_SOURCE_TYPE))
                Registry.register(BuiltInClientRegistries.ITEM_TINT_SOURCE_TYPE, id, codec);
        };
    }

    public static ClientRegistration.BlockColours blockColours(RegisterColorHandlersEvent.BlockTintSources event) {
        return (colour, blocks) -> event.register(java.util.List.of(colour), blocks);
    }

    public static ClientAtlas.After atlas(TextureAtlasStitchedEvent event) {
        return new ClientAtlas.After(event.getAtlas());
    }
}
