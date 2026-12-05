/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.lib.gui;

import buildcraft.lib.compat.minecraft.gui.BCContainerScreen;
import buildcraft.lib.internal.core.render.ISprite;
import buildcraft.lib.gui.json.BuildCraftJsonGui;
import buildcraft.lib.gui.json.InventorySlotHolder;
import buildcraft.lib.gui.ledger.LedgerHelp;
import buildcraft.lib.gui.ledger.LedgerOwnership;
import buildcraft.lib.gui.ledger.Ledger_Neptune;
import buildcraft.lib.gui.pos.GuiRectangle;
import buildcraft.lib.gui.pos.IGuiArea;
import buildcraft.lib.gui.statement.GuiElementStatement;
import buildcraft.lib.gui.statement.GuiElementStatementParam;
import buildcraft.lib.gui.statement.GuiElementStatementSource;
import buildcraft.lib.misc.GuiUtil;
import buildcraft.lib.tile.TileBC_Neptune;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

import java.util.List;
import java.util.function.Function;

/** Base screen for BuildCraft menus. */
public abstract class GuiBC8<C extends MenuBC_Neptune> extends BCContainerScreen<C> {
    public final BuildCraftGui mainGui;
    public final C container;
    private GuiGraphics activeGraphics;
    private int persistentElementCount = -1;

    public GuiBC8(C container, Inventory inventory, Component title) {
        this(container, gui -> new BuildCraftGui(gui, BuildCraftGui.createWindowedArea(gui)), inventory, title);
    }

    public GuiBC8(C container, Function<GuiBC8<?>, BuildCraftGui> constructor, Inventory inventory, Component title) {
        super(container, inventory, title);
        this.container = container;
        this.mainGui = constructor.apply(this);
        standardLedgerInit();
    }

    public GuiBC8(C container, ResourceLocation jsonGuiDef, Inventory inventory, Component title) {
        super(container, inventory, title);
        this.container = container;
        BuildCraftJsonGui jsonGui = new BuildCraftJsonGui(this, BuildCraftGui.createWindowedArea(this), jsonGuiDef);
        jsonGui.properties.put("player.inventory", new InventorySlotHolder(container, container.playerInventory));
        this.mainGui = jsonGui;
        standardLedgerInit();
        imageWidth = 10;
        imageHeight = 10;
    }

    private void standardLedgerInit() {
        if (shouldAddOwnerLedger() && container instanceof IMenuBCTile tileMenu) {
            TileBC_Neptune tile = tileMenu.getBCTile();
            if (tile != null) {
                mainGui.shownElements.add(new LedgerOwnership(mainGui, tile, true));
            }
        }
        if (shouldAddHelpLedger()) {
            mainGui.shownElements.add(new LedgerHelp(mainGui, false));
        }
    }

    @Override
    public void init() {
        if (persistentElementCount < 0) {
            persistentElementCount = mainGui.shownElements.size();
        } else if (mainGui.shownElements.size() > persistentElementCount) {
            mainGui.shownElements.subList(persistentElementCount, mainGui.shownElements.size()).clear();
        }
        super.init();
    }

    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTicks) {
        activeGraphics = guiGraphics;
        try {
            super.render(guiGraphics, mouseX, mouseY, partialTicks);
            if (container instanceof IMenuBCTile tileMenu && tileMenu.getBCTile() != null
                && tileMenu.getBCTile().isPhysicsOperationPaused()) {
                net.minecraft.network.chat.Component warning = net.minecraft.network.chat.Component.translatable("gui.buildcraftlib.physics.paused");
                guiGraphics.drawCenteredString(font, warning, width / 2, Math.max(2, topPos - 12), 0xFFFFAA00);
            }
            if (mainGui.currentMenu == null || !mainGui.currentMenu.shouldFullyOverride()) {
                renderTooltip(guiGraphics, mouseX, mouseY);
            }
        } finally {
            activeGraphics = null;
        }
    }

    protected boolean shouldAddOwnerLedger() {
        return true;
    }

    protected boolean shouldAddHelpLedger() {
        return true;
    }

    public void drawGradientRect(GuiGraphics guiGraphics, IGuiArea area, int startColor, int endColor) {
        guiGraphics.fillGradient((int) area.getX(), (int) area.getY(), (int) area.getEndX(),
            (int) area.getEndY(), startColor, endColor);
    }

    /** Compatibility hook for screens that consume the legacy matrix path. */
    @Deprecated
    public void drawGradientRect(PoseStack pose, IGuiArea area, int startColor, int endColor) {
        drawGradientRect(requireGraphics(), area, startColor, endColor);
    }

    public List<Renderable> getButtonList() {
        return renderables;
    }

    public Font getFontRenderer() {
        return font;
    }

    public void drawTexturedModalRect(PoseStack pose, double posX, double posY, double textureX, double textureY,
        double width, double height) {
        int x = Mth.floor(posX);
        int y = Mth.floor(posY);
        int u = Mth.floor(textureX);
        int v = Mth.floor(textureY);
        int w = Mth.floor(width);
        int h = Mth.floor(height);
        Matrix4f matrix = pose.last().pose();
        float u0 = u / 256.0F;
        float u1 = (u + w) / 256.0F;
        float v0 = v / 256.0F;
        float v1 = (v + h) / 256.0F;
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        builder.addVertex(matrix, x, y + h, 0).setUv(u0, v1);
        builder.addVertex(matrix, x + w, y + h, 0).setUv(u1, v1);
        builder.addVertex(matrix, x + w, y, 0).setUv(u1, v0);
        builder.addVertex(matrix, x, y, 0).setUv(u0, v0);
        BufferUploader.drawWithShader(builder.buildOrThrow());
    }

    public void drawString(GuiGraphics guiGraphics, Font fontRenderer, String text, double x, double y, int colour) {
        drawString(guiGraphics, fontRenderer, text, x, y, colour, true);
    }

    public void drawString(GuiGraphics guiGraphics, Font fontRenderer, String text, double x, double y, int colour,
        boolean shadow) {
        guiGraphics.drawString(fontRenderer, text, (int) x, (int) y, colour, shadow);
    }

    @Deprecated
    public void drawString(PoseStack pose, Font fontRenderer, String text, double x, double y, int colour) {
        drawString(requireGraphics(), fontRenderer, text, x, y, colour, true);
    }

    /** @deprecated Pass the current GuiGraphics explicitly. */
    @Deprecated
    public static void drawItemStackAt(ItemStack stack, GuiGraphics guiGraphics, int x, int y) {
        GuiUtil.drawItemStackAt(stack, guiGraphics, x, y);
    }

    @Override
    public void containerTick() {
        super.containerTick();
        mainGui.tick();
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTicks, int mouseX, int mouseY) {
        activeGraphics = guiGraphics;
        // AbstractContainerScreen has already rendered the vanilla background before calling renderBg.
        // Calling renderBackground from here re-enters renderBg on 1.21 and causes an infinite recursion.
        mainGui.drawBackgroundLayer(guiGraphics, partialTicks, mouseX, mouseY, () -> { });
        drawBackgroundLayer(guiGraphics.pose(), mouseX, mouseY, partialTicks);
        mainGui.drawElementBackgrounds(guiGraphics);
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        activeGraphics = guiGraphics;
        PoseStack pose = guiGraphics.pose();
        mainGui.preDrawForeground(pose);
        drawForegroundLayer(pose, mouseX, mouseY);
        mainGui.drawElementForegrounds(() -> drawMenuOverlay(guiGraphics), guiGraphics);
        drawForegroundLayerAboveElements();
        mainGui.postDrawForeground(pose);
    }

    /** Draws the dimming layer used by BuildCraft menus without re-entering AbstractContainerScreen.renderBg. */
    private void drawMenuOverlay(GuiGraphics guiGraphics) {
        PoseStack pose = guiGraphics.pose();
        pose.pushPose();
        // renderLabels is translated into the BuildCraft root coordinate system. Undo that translation for a
        // full-screen overlay, then restore it before drawing the menu itself.
        pose.translate(mainGui.rootElement.getX(), mainGui.rootElement.getY(), 0);
        guiGraphics.fillGradient(0, 0, width, height, 0xC0101010, 0xD0101010);
        pose.popPose();
    }

    public void drawProgress(GuiGraphics guiGraphics, GuiRectangle rect, GuiIcon icon, double widthPercent,
        double heightPercent) {
        double width = rect.width * Math.abs(widthPercent);
        double height = rect.height * Math.abs(heightPercent);
        ISprite sprite = GuiUtil.subRelative(icon.sprite, 0, 0, widthPercent, heightPercent);
        double x = rect.x + mainGui.rootElement.getX();
        double y = rect.y + mainGui.rootElement.getY();
        GuiIcon.draw(guiGraphics, sprite, x, y, x + width, y + height);
    }

    @Deprecated
    public void drawProgress(PoseStack pose, GuiRectangle rect, GuiIcon icon, double widthPercent,
        double heightPercent) {
        drawProgress(requireGraphics(), rect, icon, widthPercent, heightPercent);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int mouseButton) {
        List<IGuiElement> elements = mainGui.getElementsAt(mouseX, mouseY);
        boolean hitsStatementParameter = elements.stream().anyMatch(GuiElementStatementParam.class::isInstance);
        boolean hitsLedger = elements.stream().anyMatch(Ledger_Neptune.class::isInstance);
        boolean hitsStatementSource = mouseButton == 0
            && elements.stream().anyMatch(GuiElementStatementSource.class::isInstance);
        boolean hitsStatementSlot = elements.stream().anyMatch(GuiElementStatement.class::isInstance);
        if (mainGui.currentMenu != null || hitsStatementParameter || hitsStatementSource || hitsStatementSlot || hitsLedger) {
            mainGui.onMouseClicked(mouseX, mouseY, mouseButton);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, mouseButton)
            | mainGui.onMouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (mainGui.currentMenu != null) {
            mainGui.onMouseDragged(mouseX, mouseY, button, dragX, dragY);
            return true;
        }
        boolean result = super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        mainGui.onMouseDragged(mouseX, mouseY, button, dragX, dragY);
        return result;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (mainGui.currentMenu != null) {
            mainGui.onMouseReleased(mouseX, mouseY, button);
            return true;
        }
        boolean result = super.mouseReleased(mouseX, mouseY, button);
        mainGui.onMouseReleased(mouseX, mouseY, button);
        return result;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!mainGui.onKeyTyped(modifiers, InputConstants.getKey(keyCode, scanCode))) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        return true;
    }

    /** Legacy drawing hook used by module GUIs through the lib compatibility path. */
    protected void drawBackgroundLayer(PoseStack pose, int mouseX, int mouseY, float partialTicks) {
    }

    /** Legacy drawing hook used by module GUIs through the lib compatibility path. */
    protected void drawForegroundLayer(PoseStack pose, int mouseX, int mouseY) {
    }

    protected void drawForegroundLayerAboveElements() {
    }

    /** Returns the active GuiGraphics while this screen is being rendered. */
    protected final GuiGraphics getActiveGraphics() {
        return requireGraphics();
    }

    private GuiGraphics requireGraphics() {
        if (activeGraphics == null) {
            throw new IllegalStateException("No active GuiGraphics outside the screen render pass");
        }
        return activeGraphics;
    }
}
