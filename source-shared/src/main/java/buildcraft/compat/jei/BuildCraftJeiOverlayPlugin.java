package buildcraft.compat.jei;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import buildcraft.lib.client.gui.ClientGuiModeNavigation;
import buildcraft.lib.gui.GuiBC8;
import buildcraft.lib.gui.GuiJeiExclusions;
import buildcraft.lib.internal.debug.BCLog;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.handlers.IGlobalGuiHandler;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;

/** Independent of recipe and transfer registration, including failures in those callbacks. */
@JeiPlugin
public final class BuildCraftJeiOverlayPlugin implements IModPlugin {
    private static final ResourceLocation UID = ResourceLocation.tryParse("buildcraftlib:jei_gui_overlays");
    private final Set<Class<?>> reportedScreens = new HashSet<>();

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        // The global route does not depend on JEI resolving the generic GuiBC8 handler.
        // Keep the normal container handler in the recipe plugin as an independent route.
        // JEI merges their exclusion rectangles; equal rectangles are harmless.
        registration.addGlobalGuiHandler(new IGlobalGuiHandler() {
            @Override
            public List<Rect2i> getGuiExtraAreas() {
                if (!(ClientGuiModeNavigation.currentScreen() instanceof GuiBC8<?> screen)) {
                    return List.of();
                }
                List<Rect2i> areas = GuiJeiExclusions.collect(screen.mainGui);
                if (!areas.isEmpty() && reportedScreens.add(screen.getClass())) {
                    BCLog.explicitEvent("JEI GUI overlay protection: {} at {}x{}, {}",
                        screen.getClass().getSimpleName(), screen.width, screen.height,
                        areas.stream().map(a -> a.getX() + "," + a.getY() + ":" + a.getWidth() + "x" + a.getHeight()).toList());
                }
                return areas;
            }
        });
        BCLog.explicitEvent("JEI independent GUI overlay handler registered");
    }
}
