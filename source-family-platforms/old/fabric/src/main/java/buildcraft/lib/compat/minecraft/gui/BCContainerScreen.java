package buildcraft.lib.compat.minecraft.gui;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;

/** Native input lifecycle boundary shared by BC8 menus and component-based screens. */
public abstract class BCContainerScreen<T extends AbstractContainerMenu> extends AbstractContainerScreen<T> {
    protected BCContainerScreen(T menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    public final int bcLeftPos() { return leftPos; }
    public final int bcTopPos() { return topPos; }
    public final int bcImageWidth() { return imageWidth; }
    public final int bcImageHeight() { return imageHeight; }
    public static int leftOf(AbstractContainerScreen<?> screen) { return screen.leftPos; }
    public static int topOf(AbstractContainerScreen<?> screen) { return screen.topPos; }
    public static int widthOf(AbstractContainerScreen<?> screen) { return screen.imageWidth; }
    public static int heightOf(AbstractContainerScreen<?> screen) { return screen.imageHeight; }
}
