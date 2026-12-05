package buildcraft.builders.gui;

import buildcraft.builders.menu.ContainerFiller;
import buildcraft.lib.gui.button.GuiAbstractButton;
import buildcraft.lib.gui.button.GuiButtonDrawable;
import buildcraft.lib.gui.button.IButtonBehaviour;
import buildcraft.lib.gui.button.IButtonClickEventListener;
import buildcraft.lib.gui.elem.ToolTip;
import buildcraft.lib.gui.json.BuildCraftJsonGui;
import net.minecraft.network.chat.Component;

/** Momentary, server-authoritative Filler refresh button, shared by all GUI families. */
public final class FillerRefreshButton {
    private final ContainerFiller container;
    private final GuiButtonDrawable button;
    private int lastTooltipState = Integer.MIN_VALUE;

    public static void register(BuildCraftJsonGui json, ContainerFiller container) {
        json.properties.put("filler.refresh", new IButtonBehaviour() {
            @Override
            public void mousePressed(GuiAbstractButton button, int key) {
                if (key == 0 && button.enabled && button.visible) button.notifyButtonClicked(key);
            }

            @Override
            public void mouseReleased(GuiAbstractButton button, int key) {}
        });
        json.properties.put("filler.refresh", (IButtonClickEventListener) (trigger, key) -> {
            if (key == 0 && container.sendRefresh() && trigger instanceof GuiAbstractButton button) {
                button.enabled = false;
                button.setToolTip(new ToolTip(Component.translatable("tip.filler.refresh.pending")));
            }
        });
    }

    public FillerRefreshButton(BuildCraftJsonGui json, ContainerFiller container) {
        this.container = container;
        // No nested tooltip/help elements: custom.button_refresh is the real GuiButtonDrawable.
        this.button = json.properties.get("custom.button_refresh", GuiButtonDrawable.class);
        update();
    }

    public void tick() {
        container.tickRefreshRequest();
        update();
    }

    private void update() {
        if (button == null) return; // A resource pack may override filler.json.
        int state = container.getRefreshState();
        button.enabled = container.canRequestRefresh();
        if (state == 0 && !button.enabled) state = -2; // local request pending
        if (state == lastTooltipState) return;
        lastTooltipState = state;
        Component text;
        if (state > 0) text = Component.translatable("tip.filler.refresh.cooldown", state);
        else if (state == 0) text = Component.translatable("tip.filler.refresh");
        else if (state == -2) text = Component.translatable("tip.filler.refresh.pending");
        else text = Component.translatable("tip.filler.refresh.unavailable");
        button.setToolTip(new ToolTip(text));
    }
}
