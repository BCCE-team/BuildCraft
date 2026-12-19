package buildcraft.energy.client.gui;

import buildcraft.api.v2.BuildCraftApi;
import buildcraft.api.v2.BuildCraftServices;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;

import buildcraft.lib.internal.mj.MjCapabilities;
import buildcraft.core.BCCoreItems;
import buildcraft.energy.menu.ContainerDynamoMJ;
import buildcraft.energy.tile.TileDynamoMJ;
import buildcraft.lib.gui.GuiBC8;
import buildcraft.lib.gui.GuiElementSimple;
import buildcraft.lib.gui.GuiIcon;
import buildcraft.lib.gui.elem.ToolTip;
import buildcraft.lib.gui.help.DummyHelpElement;
import buildcraft.lib.gui.help.ElementHelpInfo;
import buildcraft.lib.gui.help.ElementHelpInfo.HelpPosition;
import buildcraft.lib.gui.pos.GuiRectangle;
import buildcraft.lib.misc.GuiUtil;
import buildcraft.lib.misc.LocaleUtil;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** MJ -> FE Dynamo screen, preserving the original BuildCraft 8 layout and help elements. */
public class GuiDynamoMJ extends GuiBC8<ContainerDynamoMJ> {
    private static final ResourceLocation TEXTURE = ResourceLocation.parse("buildcraftenergy:textures/gui/mj_dynamo_gui.png");
    private static final GuiIcon GUI = new GuiIcon(TEXTURE, 0, 0, 176, 177);
    private static final GuiIcon MJ = new GuiIcon(TEXTURE, 192, 0, 16, 60);
    private static final GuiIcon FE = new GuiIcon(TEXTURE, 176, 0, 16, 60);
    private static final GuiIcon OVERLAY = new GuiIcon(TEXTURE, 39, 18, 80, 23);
    private static final GuiRectangle RECT_UPGRADES = new GuiRectangle(42, 42, 74, 20);
    private static final GuiRectangle RECT_UPGRADE_TYPES = new GuiRectangle(42, 20, 74, 20);
    private static final GuiRectangle RECT_MJ_BATTERY = new GuiRectangle(138, 17, 8, 62);
    private static final GuiRectangle RECT_FE_BATTERY = new GuiRectangle(151, 17, 8, 62);

    public GuiDynamoMJ(ContainerDynamoMJ container, Inventory inventory, Component title) {
        super(container, inventory, title);
        imageWidth = 176;
        imageHeight = 177;
        inventoryLabelX = 8;
        inventoryLabelY = 81;
        mainGui.shownElements.add(new LedgerDynamoMJ(mainGui, container.tile, true));
        mainGui.shownElements.add(new DummyHelpElement(
            RECT_UPGRADES.offset(mainGui.rootElement),
            new ElementHelpInfo("buildcraft.help.fe_engine.upgrades.title", 0xFF_FF_FF_FF,
                "buildcraft.help.fe_engine.upgrades.desc")
        ));
        mainGui.shownElements.add(new GuiElementSimple(mainGui, RECT_UPGRADE_TYPES.offset(mainGui.rootElement)) {
            @Override
            public void addToolTips(List<ToolTip> tooltips) {
                if (!contains(mainGui.mouse)) return;
                TileDynamoMJ.getMjPerTick(container.upgrades);
                List<Component> lines = new ArrayList<>();
                lines.add(Component.literal(LocaleUtil.localize("buildcraft.gui.fe_engine.upgrade_types")));
                for (Map.Entry<Item, Long> entry : TileDynamoMJ.FE_UPGRADES.entrySet()) {
                    String itemName = new ItemStack(entry.getKey()).getHoverName().getString();
                    long fe = BuildCraftApi.service(BuildCraftServices.ENERGY).conversion().microMjToWholeFe(entry.getValue());
                    lines.add(Component.literal(itemName + " = +").append(LocaleUtil.localizeFeFlow(fe)));
                }
                tooltips.add(new ToolTip(lines));
            }
        });
        mainGui.shownElements.add(new GuiElementSimple(mainGui, RECT_MJ_BATTERY.offset(mainGui.rootElement)) {
            @Override
            public void addHelpElements(List<HelpPosition> elements) {
                elements.add(new ElementHelpInfo("buildcraft.help.converter.mj_buffer.title",
                    0xFF_FF_FF_FF, "buildcraft.help.mj_dynamo.mj_buffer.desc").target(this));
            }

            @Override
            public void addToolTips(List<ToolTip> tooltips) {
                TileDynamoMJ tile = container.tile;
                if (tile != null && contains(mainGui.mouse)) {
                    tooltips.add(new ToolTip(ConverterGaugeText.mj(tile.getMjStored(), tile.getMjCapacity())));
                }
            }
        });
        mainGui.shownElements.add(new GuiElementSimple(mainGui, RECT_FE_BATTERY.offset(mainGui.rootElement)) {
            @Override
            public void addHelpElements(List<HelpPosition> elements) {
                String mj = LocaleUtil.localizeMj(TileDynamoMJ.getMjPerTick(container.upgrades)).getString();
                String fe = LocaleUtil.localizeFeFlow(TileDynamoMJ.getFeGenerationRate(container.upgrades)).getString();
                String conversion = LocaleUtil.localize("buildcraft.help.mj_dynamo.fe_battery.desc") + "\n" + mj + " \u2192 " + fe;
                elements.add(ElementHelpInfo.preTranslated(
                    LocaleUtil.localize("buildcraft.help.mj_dynamo.fe_battery.title"),
                    0xFF_FF_FF_FF, conversion).target(this));
            }

            @Override
            public void addToolTips(List<ToolTip> tooltips) {
                if (container.tile != null && contains(mainGui.mouse)) {
                    tooltips.add(new ToolTip(Component.literal(
                        LocaleUtil.localizeFe(container.tile.getCurrentFe()).getString() + " / "
                            + LocaleUtil.localizeFe(TileDynamoMJ.MAX_FE).getString())));
                }
            }
        });
        addGearIcon(BCCoreItems.GEAR_IRON.get(), 60, 22);
        addGearIcon(BCCoreItems.GEAR_GOLD.get(), 83, 22);
    }

    private void addGearIcon(Item item, int x, int y) {
        mainGui.shownElements.add(new GuiElementSimple(mainGui, new GuiRectangle(x, y, 16, 16).offset(mainGui.rootElement)) {
            @Override
            public void drawBackground(GuiGraphics guiGraphics, float partialTicks) {
                guiGraphics.renderItem(new ItemStack(item), (int) getX(), (int) getY());
            }
        });
    }

    @Override
    protected void drawForegroundLayer(PoseStack pose, int mouseX, int mouseY) {
        GuiGraphics guiGraphics = getActiveGraphics();
        // BuildCraftGui temporarily removes AbstractContainerScreen's GUI translation before this hook.
        // Draw labels in the same absolute root coordinates used by the original BC8 GUI.
        double titleX = mainGui.rootElement.getCenterX() - font.width(title) / 2.0;
        double titleY = mainGui.rootElement.getY() + 6;
        guiGraphics.drawString(font, title, (int) titleX, (int) titleY, 0x404040, false);
        guiGraphics.drawString(font, playerInventoryTitle,
            (int) mainGui.rootElement.getX() + inventoryLabelX,
            (int) mainGui.rootElement.getY() + inventoryLabelY, 0x404040, false);
    }

    @Override
    protected void drawBackgroundLayer(PoseStack pose, int mouseX, int mouseY, float partialTicks) {
        GUI.drawAt(getActiveGraphics(), mainGui.rootElement);
        TileDynamoMJ tile = container.tile;
        if (tile != null) {
            drawBattery(getActiveGraphics(), MJ, RECT_MJ_BATTERY, tile.getMjStored(), tile.getMjCapacity());
            drawBattery(getActiveGraphics(), FE, RECT_FE_BATTERY, tile.getCurrentFe(), TileDynamoMJ.MAX_FE);
        }

        GuiGraphics guiGraphics = getActiveGraphics();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.setShaderColor(1, 1, 1, 0.65f);
        OVERLAY.drawAt(guiGraphics, mainGui.rootElement.offset(39, 18));
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();

    }

    private void drawBattery(GuiGraphics graphics, GuiIcon sprite, GuiRectangle frame, long stored, long capacity) {
        if (stored <= 0 || capacity <= 0) return;
        // The one-pixel frame stays visible; the fill grows from the bottom.
        double innerHeight = frame.height - 2;
        double scale = minecraft.getWindow().getGuiScale();
        double height = Math.round(innerHeight * Math.min(1.0, stored / (double) capacity) * scale) / scale;
        if (height <= 0) return;
        sprite.drawCutInside(graphics, new GuiRectangle(frame.x + 1, frame.y + 1 + innerHeight - height,
            frame.width - 2, height).offset(mainGui.rootElement));
    }
}
