package buildcraft.lib.client.config;

import buildcraft.lib.client.gui.ClientGuiModeNavigation;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/** Client only. The key is unbound until the player assigns it in Controls. */
public final class ConfigurationKey {
    private ConfigurationKey() {}
    public static final String CATEGORY = "key.categories.buildcraft";
    public static final KeyMapping OPEN = new KeyMapping("key.buildcraft.open_configuration", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);

    public static void tick() {
        Minecraft client=Minecraft.getInstance();
        while (OPEN.consumeClick()) {
            if(client.level!=null && ClientGuiModeNavigation.currentScreen()==null && !OPEN.isUnbound()) {
                ClientGuiModeNavigation.show(new BuildCraftConfigurationScreen(null));
            }
        }
    }
}
