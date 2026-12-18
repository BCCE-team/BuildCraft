"""26.4 NeoForge client registry lifecycle and fluid/sound API migrations."""
from __future__ import annotations

import re

# NeoForge fires RegisterEvent for the client registries after common registries
# have been populated. Never resolve menu/entity suppliers on unrelated events.
_EVENT_REGISTRIES = {
    "RegisterMenuScreensEvent": ("MENU_SCREEN",),
    "RegisterRangeSelectItemModelPropertyEvent": ("RANGE_SELECT_ITEM_MODEL_PROPERTY_TYPE",),
    "EntityRenderersEvent.RegisterRenderers": ("BLOCK_ENTITY_RENDERER", "ENTITY_RENDERER"),
    "RegisterColorHandlersEvent.ItemTintSources": ("ITEM_TINT_SOURCE_TYPE",),
}
_EVENT_OWNERS = {
    "BCBuilders.java", "BCCoreClientModEvents.java", "BCEnergyClientProxy.java",
    "BCFactory.java", "BCRobotics.java", "BCSilicon.java", "BCTransportEventDist.java",
}


def migrate_neoforge_264(text: str, *, relative: str) -> str:
    filename = relative.rsplit("/", 1)[-1]
    # The new MenuProvider hook replaces NeoForge's two-argument openMenu overload.
    # Preserve the per-call payload and order for all position/hand/side-backed menus.
    text = re.sub(
        r"\b(splayer|serverPlayer|player)\.openMenu\((\w+),\s*(?=\w+\s*->)",
        r"buildcraft.lib.platform.registry.MenuPayloadOpening.open(\1, \2, ",
        text,
    )
    if filename == "BlockBCTile_Neptune.java":
        # .9-beta removed the block-entity-only hook. Keep the existing vanilla
        # updateShape/neighborChanged callbacks; do not make BCCE consume comparator updates.
        text = re.sub(
            r"(?m)^[ \t]*//Only Update for tileEntity changed\n"
            r"[ \t]*public void onNeighborChange\([^\n]*\) \{\n.*?"
            r"^[ \t]*super\.onNeighborChange\([^\n]*\);\n[ \t]*\}\n",
            "",
            text,
            flags=re.S,
        )
    if filename == "Tank.java":
        text = text.replace("bucketItem.content", "bucketItem.getContent()")
    if filename == "ChangingItemStack.java":
        text = text.replace("Tags.Items.ORES", "Tags.BlockItems.ORES.item()")
    if filename == "BoardRobotMiner.java":
        text = text.replace("Tags.Blocks.ORES", "Tags.BlockItems.ORES.block()")
    if filename in _EVENT_OWNERS:
        text = re.sub(r"^import net\.neoforged\.neoforge\.client\.event\.(?:RegisterMenuScreensEvent|RegisterRangeSelectItemModelPropertyEvent|EntityRenderersEvent|RegisterDebugEntriesEvent);\n", "", text, flags=re.M)
        text = re.sub(r"^(package [\w.]+;)$",
                      r"\1\n\nimport net.minecraft.client.core.registries.ClientRegistries;\nimport net.neoforged.neoforge.registries.RegisterEvent;",
                      text, count=1, flags=re.M)
        for event_type, registries in _EVENT_REGISTRIES.items():
            pattern = rf"^([ \t]*)(public static void \w+\()(?:(?:net\.neoforged\.neoforge\.client\.event\.)?){re.escape(event_type)} (\w+)(\) \{{)"
            def replace(m: re.Match[str]) -> str:
                indent, prefix, arg, suffix = m.groups()
                guard = " && ".join(f"!{arg}.getRegistryKey().equals(ClientRegistries.{key})" for key in registries)
                return indent + prefix + "RegisterEvent " + arg + suffix + f"\n{indent}    if ({guard}) return;"
            text = re.sub(pattern, replace, text, flags=re.M)
        if filename == "BCRobotics.java":
            for id in ("ROBOT_MODEL", "ROBOT_POWER_MODEL", "BOARD_MODEL"):
                text = text.replace(f"event.register({id},", f"PlatformClientRegistration.rangeProperties(event).register({id},")
            text = text.replace('event.register(Identifier.fromNamespaceAndPath(MODID, "robot_charge"),', 'PlatformClientRegistration.tintSources(event).register(Identifier.fromNamespaceAndPath(MODID, "robot_charge"),')
        if filename == "BCCoreClientModEvents.java":
            text = text.replace("private static final Identifier BUILDCRAFT_TARGET_DEBUG = Identifier.fromNamespaceAndPath(BCCore.MODID, \"target_debug\");", "private static final net.minecraft.resources.ResourceKey<net.minecraft.client.gui.components.debug.DebugScreenEntry> BUILDCRAFT_TARGET_DEBUG =\n        net.minecraft.resources.ResourceKey.create(ClientRegistries.DEBUG_SCREEN_ENTRY, Identifier.fromNamespaceAndPath(BCCore.MODID, \"target_debug\"));")
            text = text.replace("registerDebugEntries(RegisterDebugEntriesEvent event) {\n        event.register(BUILDCRAFT_TARGET_DEBUG,\n            (displayer, level, clientChunk, serverChunk) -> RenderTickListener.renderDebugInfo(displayer));\n        event.includeInProfile", "registerDebugEntries(RegisterEvent event) {\n        if (!event.getRegistryKey().equals(ClientRegistries.DEBUG_SCREEN_ENTRY)) return;\n        event.register(ClientRegistries.DEBUG_SCREEN_ENTRY, BUILDCRAFT_TARGET_DEBUG.identifier(),\n            () -> (displayer, level, clientChunk, serverChunk) -> RenderTickListener.renderDebugInfo(displayer));\n    }\n\n    @SubscribeEvent\n    public static void appendDebugProfiles(net.neoforged.neoforge.client.event.AppendDebugScreenProfilesEvent event) {\n        event.includeInProfile")
    if filename == "BCFluid.java":
        if "getTickDelay(LevelReader" in text and "import net.minecraft.world.level.LevelReader;" not in text:
            text = text.replace("import net.minecraft.world.level.Level;", "import net.minecraft.world.level.Level;\nimport net.minecraft.world.level.LevelReader;")
    if filename == "BCEnergyFluids.java":
        # Bucket fill is now Fluid.Properties.soundEvent, already configured below.
        text = re.sub(r"^\s*\.sound\(SoundActions\.BUCKET_FILL, SoundEvents\.BUCKET_FILL\)\n", "", text, flags=re.M)
    if filename == "SoundUtil.java":
        text = re.sub(r"(\w+\.getFluid\(\))\.getSound\(SoundActions\.BUCKET_FILL\)", r"\1.getPickupSound().orElse(null)", text)
    if filename == "BlueprintTooltipOverlay.java":
        text = text.replace("minecraft.mouseHandler.xpos(), minecraft.getWindow().getWidth()", "minecraft.mouseHandler.getScaledXPos(minecraft.getWindow()), minecraft.getWindow().getGuiScaledWidth()")
    if filename == "SpriteHolderRegistry.java":
        # GPU textures and the atlas's sprite-name dump are separate in 26.4.
        text = text.replace("        TextureAtlas atlas = client.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);\n        try {\n            atlas.dumpContents(atlas.location(), client.gameDirectory.toPath());\n        } catch (IOException error) {", "        try {\n            client.getTextureManager().dumpTextures(client.gameDirectory.toPath());\n            client.getAtlasManager().dumpAllSprites(client.gameDirectory.toPath());\n        } catch (Exception error) {")
    return text
