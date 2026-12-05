package buildcraft.builders.gui;

import buildcraft.builders.internal.filler.legacy.IFillerPattern;
import buildcraft.lib.internal.tiles.IControllable.Mode;
import buildcraft.builders.filler.FillerStatementContext;
import buildcraft.builders.menu.ContainerFiller;
import buildcraft.core.BCCoreSprites;
import buildcraft.lib.expression.FunctionContext;
import buildcraft.lib.gui.BuildCraftGui;
import buildcraft.lib.gui.GuiBC8;
import buildcraft.lib.gui.button.IButtonBehaviour;
import buildcraft.lib.gui.button.IButtonClickEventListener;
import buildcraft.lib.gui.json.BuildCraftJsonGui;
import buildcraft.lib.gui.json.InventorySlotHolder;
import buildcraft.lib.gui.json.SpriteDelegate;
import buildcraft.lib.misc.collect.TypedKeyMap;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import buildcraft.lib.gui.help.GuiHelpUtil;

public class GuiFiller extends GuiBC8<ContainerFiller> {
    private static final ResourceLocation LOCATION = ResourceLocation.parse("buildcraftbuilders:gui/filler.json");
    private static final SpriteDelegate SPRITE_PATTERN = new SpriteDelegate();
    private static final SpriteDelegate SPRITE_CONTROL_MODE = new SpriteDelegate();
    private FillerRefreshButton refreshButton;

    public GuiFiller(ContainerFiller container, Inventory inv, Component title) {
        super(container, gui -> new BuildCraftJsonGui(gui, BuildCraftGui.createWindowedArea(gui), LOCATION),
            inv, title, 176, 241);
        BuildCraftJsonGui jsonGui = (BuildCraftJsonGui) mainGui;
        preLoad(jsonGui);
        jsonGui.load();
        refreshButton = new FillerRefreshButton(jsonGui, container);
        GuiHelpUtil.addRoot(mainGui, 8, 85, 162, 54, "buildcraft.help.filler.resources.title", 0xFF_88_CC_88, "buildcraft.help.filler.resources.desc");
        // Pattern, parameters and toggles occupy different areas in filler_base.json.
        // The old 158x30 highlight swallowed the contextual help for all three toggle buttons.
        GuiHelpUtil.addRoot(mainGui, 12, 32, 32, 32, "buildcraft.help.filler.pattern.title", 0xFF_66_AA_FF,
            "buildcraft.help.filler.pattern.desc");
        GuiHelpUtil.addRoot(mainGui, 53, 39, 72, 18, "buildcraft.help.filler.params.title", 0xFF_DD_AA_FF,
            "buildcraft.help.filler.params.desc");
    }

    protected void preLoad(BuildCraftJsonGui json) {
        TypedKeyMap<String, Object> properties = json.properties;
        FunctionContext context = json.context;
        FillerRefreshButton.register(json, container);
        // The 26.x Filler uses the sized BuildCraftJsonGui constructor instead of GuiBC8's
        // JSON-specific constructor, so register the player inventory explicitly before load().
        properties.put("player.inventory", new InventorySlotHolder(container, container.playerInventory));
        properties.put("filler.inventory", new InventorySlotHolder(container, container.getResources()));
        properties.put("statement.container", container.tile);
        properties.put("controllable", container.tile);
        properties.put("controllable.sprite", SPRITE_CONTROL_MODE);
        context.put_o("controllable.mode", Mode.class, () -> container.tile == null ? Mode.OFF : container.tile.getControlMode());
        context.put_b("filler.is_finished", () -> container.tile != null && container.tile.isFinished());
        context.put_b("filler.is_locked", container::isLocked);
        context.put_l("filler.to_break", () -> container.tile == null ? 0 : container.tile.getCountToBreak());
        context.put_l("filler.to_place", () -> container.tile == null ? 0 : container.tile.getCountToPlace());
        properties.put("filler.possible", FillerStatementContext.CONTEXT_ALL);
        properties.put("filler.pattern", container.getPatternStatementClient());
        properties.put("filler.pattern.sprite", SPRITE_PATTERN);

        context.put_b("filler.invert", container::isInverted);
        properties.put("filler.invert", IButtonBehaviour.TOGGLE);
        properties.put("filler.invert", container.isInverted());
        properties.put("filler.invert",
            (IButtonClickEventListener) (b, k) -> container.sendInverted(b.isButtonActive()));

        context.put_b("filler.preview", () -> container.tile != null && container.tile.isPreviewEnabled());
        properties.put("filler.preview", IButtonBehaviour.TOGGLE);
        properties.put("filler.preview", container.tile != null && container.tile.isPreviewEnabled());
        properties.put("filler.preview", (IButtonClickEventListener) (b, k) -> {
            if (container.tile != null) {
                container.tile.sendPreviewEnabled(b.isButtonActive());
            }
        });

        context.put_b("filler.excavate", () -> container.tile != null && container.tile.canExcavate());
        properties.put("filler.excavate", IButtonBehaviour.TOGGLE);
        properties.put("filler.excavate", container.tile != null && container.tile.canExcavate());
        properties.put("filler.excavate",
            (IButtonClickEventListener) (b, k) -> {
                if (container.tile != null) {
                    container.tile.sendCanExcavate(b.isButtonActive());
                }
            });
    }

    @Override
    public void containerTick() {
        super.containerTick();
        if (refreshButton != null) refreshButton.tick();
        IFillerPattern pattern = container.getPatternStatementClient().get();
        SPRITE_PATTERN.delegate = pattern == null ? null : pattern.getSprite();
        SPRITE_CONTROL_MODE.delegate = BCCoreSprites.ACTION_MACHINE_CONTROL.get(container.tile == null ? Mode.OFF : container.tile.getControlMode());
    }
}

