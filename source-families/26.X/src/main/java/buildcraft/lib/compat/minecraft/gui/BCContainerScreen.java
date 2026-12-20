package buildcraft.lib.compat.minecraft.gui;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

/** Native input lifecycle boundary shared by BC8 menus and component-based screens. */
public abstract class BCContainerScreen<T extends AbstractContainerMenu> extends AbstractContainerScreen<T> {
    protected BCContainerScreen(T menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

//? if neoforge && (>=26.3) {
    protected BCContainerScreen(T menu, Inventory inventory, Component title, int imageWidth, int imageHeight) {
        super(menu, inventory, title, imageWidth, imageHeight);
    }

//? } else {
//?}
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        try (BCInputState.Scope ignored = BCInputState.pushShift(event.hasShiftDown())) {
//? if neoforge && (>=26.3) {
            return mouseClicked(event.x(), event.y(), BCGuiInput.legacyButton(event.button())) || super.mouseClicked(event, doubleClick);
//? } else {
            return mouseClicked(event.x(), event.y(), event.button()) || super.mouseClicked(event, doubleClick);
//?}
        }
    }

    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        try (BCInputState.Scope ignored = BCInputState.pushShift(event.hasShiftDown())) {
//? if neoforge && (>=26.3) {
            return mouseDragged(event.x(), event.y(), BCGuiInput.legacyButton(event.button()), dragX, dragY)
//? } else {
            return mouseDragged(event.x(), event.y(), event.button(), dragX, dragY)
//?}
                || super.mouseDragged(event, dragX, dragY);
        }
    }

    public boolean mouseReleased(MouseButtonEvent event) {
        try (BCInputState.Scope ignored = BCInputState.pushShift(event.hasShiftDown())) {
//? if neoforge && (>=26.3) {
            return mouseReleased(event.x(), event.y(), BCGuiInput.legacyButton(event.button())) || super.mouseReleased(event);
//? } else {
            return mouseReleased(event.x(), event.y(), event.button()) || super.mouseReleased(event);
//?}
        }
    }

    public boolean keyPressed(KeyEvent event) {
        try (BCInputState.Scope ignored = BCInputState.pushShift(event.hasShiftDown())) {
//? if neoforge && (>=26.3) {
            return keyPressed(event.key(), event.keycode(), event.modifiers()) || super.keyPressed(event);
//? } else {
            return keyPressed(event.key(), event.scancode(), event.modifiers()) || super.keyPressed(event);
//?}
        }
    }

    public boolean charTyped(CharacterEvent event) {
        return (event.codepoint() <= Character.MAX_VALUE
//? if neoforge && (>=26.3) {
            && charTyped((char) event.codepoint(), 0)) || super.charTyped(event);
//? } else {
            && charTyped((char) event.codepoint(), event.modifiers())) || super.charTyped(event);
//?}
    }

    /** Reposition native slot widgets after the recipe book moves the machine horizontally. */
    protected final void syncRecipeBookSlotPositions() {
//? if >=26.4 {
        updateScreenPositions();
//?}
    }

    // Stable internal callbacks. Only this boundary constructs or consumes native event records.
    public boolean mouseClicked(double x, double y, int button) { return false; }
    public boolean mouseDragged(double x, double y, int button, double dragX, double dragY) { return false; }
    public boolean mouseReleased(double x, double y, int button) { return false; }
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) { return false; }
    public boolean charTyped(char codePoint, int modifiers) { return false; }
}
